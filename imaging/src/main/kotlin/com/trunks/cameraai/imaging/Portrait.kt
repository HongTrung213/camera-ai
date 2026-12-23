package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Depth Anything V2 (small) on ONNX Runtime: works out from one photo how near everything is. */
class DepthModel(modelPath: String, threads: Int = 4) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(modelPath, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val inputName = session.inputNames.first()

    /** A small CV_32F picture of nearness, from 0 for the farthest point to 1 for the nearest. */
    fun measure(rgb: Mat): Mat {
        // The network takes sides that are multiples of 14 and was trained at about 518.
        val scale = SIDE.toDouble() / maxOf(rgb.cols(), rgb.rows())
        val w = ((rgb.cols() * scale / 14).roundToInt() * 14).coerceAtLeast(14)
        val h = ((rgb.rows() * scale / 14).roundToInt() * 14).coerceAtLeast(14)
        val small = Mat()
        Imgproc.resize(rgb, small, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val bytes = ByteArray(w * h * 3).also { small.get(0, 0, it) }
        small.release()
        val plane = w * h
        val data = FloatArray(plane * 3)
        for (i in 0 until plane) for (c in 0..2) data[c * plane + i] = ((bytes[i * 3 + c].toInt() and 0xff) / 255f - MEAN[c]) / SPREAD[c]
        val out = FloatArray(plane)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, h.toLong(), w.toLong())).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { (it[0] as OnnxTensor).floatBuffer.get(out) }
        }
        val low = out.min()
        val range = (out.max() - low).coerceAtLeast(1e-6f)
        for (i in out.indices) out[i] = (out[i] - low) / range
        return Mat(h, w, CvType.CV_32F).apply { put(0, 0, out) }
    }

    override fun close() = session.close()

    private companion object {
        const val SIDE = 518
        val MEAN = floatArrayOf(.485f, .456f, .406f)
        val SPREAD = floatArrayOf(.229f, .224f, .225f)
    }
}

/** How out-of-focus lights and edges are drawn. */
enum class Bokeh { ROUND, SWIRL, SOFT, HEXAGON }

/**
 * @param aperture f-number, 1.2 to 16; smaller blurs more
 * @param focus nearness that is sharp, 0..1
 */
data class PortraitSettings(val aperture: Float = 2f, val focus: Float = .5f, val bokeh: Bokeh = Bokeh.ROUND)

object Portrait {
    /** The nearness of a spot, taken from a small area around it. */
    fun nearnessAt(depth: Mat, x: Float, y: Float): Float = median(depth, Box((x - .02f).coerceIn(0f, .95f), (y - .02f).coerceIn(0f, .95f), (x + .02f).coerceIn(.05f, 1f), (y + .02f).coerceIn(.05f, 1f)))

    /** What to focus on when the user has not chosen: the main subject, or else the middle of the picture. */
    fun autoFocus(depth: Mat, found: List<Detection>): Float {
        val main = found.filter { it.box.area > .02f }.maxByOrNull { it.box.area * it.score * (if (it.isPerson) 3f else 1f) }?.box
            ?: return median(depth, Box(.35f, .35f, .65f, .65f))
        // The upper middle of a person is the face, and it avoids what they hold in front.
        val top = if (found.any { it.isPerson && it.box == main }) .08f to .3f else .3f to .7f
        return median(depth, Box(main.left + main.width * .35f, main.top + main.height * top.first, main.right - main.width * .35f, main.top + main.height * top.second))
    }

    private fun median(depth: Mat, box: Box): Float {
        val r = box.toRect(depth.cols(), depth.rows())
        val part = depth.submat(r).clone()
        val values = FloatArray(part.cols() * part.rows()).also { part.get(0, 0, it) }
        part.release()
        values.sort()
        return values[values.size / 2]
    }

    /** Blurs everything in front of and behind the focus. Returns a new picture of the same size. */
    fun render(rgb: Mat, depth: Mat, s: PortraitSettings): Mat {
        // Blurred areas hold no fine detail, so they are made at a moderate size and scaled up.
        val work = shrink(rgb, 1600)
        val near = refine(depth, work)
        val amount = blurAmount(near, s.focus)
        near.release()
        val radius = (maxOf(work.cols(), work.rows()) * .034 / s.aperture * 1.4).coerceIn(1.0, 60.0)

        // Lights add up in proportion to their brightness, which is what turns small lamps into discs.
        val light = Mat()
        work.convertTo(light, CvType.CV_32FC3, 1 / 255.0)
        Core.pow(light, 3.0, light)

        val blurred = ArrayList<Mat>()
        for (step in 1..STEPS) blurred += blurLayer(light, amount, radius * step / STEPS, (step - 1f) / STEPS, s.bokeh)
        val mixed = mix(work, blurred, amount)
        blurred.forEach { it.release() }

        // Full-size photo where it is sharp, scaled-up blur where it is not.
        val cover = Mat()
        Imgproc.threshold(amount, cover, 1.0 / STEPS, 1.0 / STEPS, Imgproc.THRESH_TRUNC)
        Core.multiply(cover, Scalar(STEPS.toDouble()), cover)
        val out = blend(rgb, mixed, cover)
        if (s.bokeh == Bokeh.SOFT) glow(out, .35)
        listOf(work, amount, light, mixed, cover).forEach { it.release() }
        return out
    }

    private const val STEPS = 4
    private const val WARP_FILL_OUTLIERS = 8 // not named in OpenCV's Java classes

    /** Sharpens the outlines of the small depth picture by following the edges in the photo (a guided filter). */
    private fun refine(depth: Mat, photo: Mat): Mat {
        val guide = Mat()
        Imgproc.cvtColor(photo, guide, Imgproc.COLOR_RGB2GRAY)
        guide.convertTo(guide, CvType.CV_32F, 1 / 255.0)
        val d = Mat()
        Imgproc.resize(depth, d, photo.size(), 0.0, 0.0, Imgproc.INTER_CUBIC)
        val r = (maxOf(photo.cols(), photo.rows()) / 130).coerceAtLeast(2) * 2.0 + 1
        fun mean(m: Mat) = Mat().also { Imgproc.boxFilter(m, it, CvType.CV_32F, Size(r, r)) }
        fun product(a: Mat, b: Mat) = Mat().also { Core.multiply(a, b, it) }
        val meanG = mean(guide)
        val meanD = mean(d)
        val gg = product(guide, guide)
        val gd = product(guide, d)
        val varG = mean(gg).also { val sq = product(meanG, meanG); Core.subtract(it, sq, it); sq.release() }
        val cov = mean(gd).also { val pr = product(meanG, meanD); Core.subtract(it, pr, it); pr.release() }
        Core.add(varG, Scalar(6e-4), varG)
        val a = Mat().also { Core.divide(cov, varG, it) }
        val b = Mat().also { val pr = product(a, meanG); Core.subtract(meanD, pr, it); pr.release() }
        val meanA = mean(a)
        val meanB = mean(b)
        val out = product(meanA, guide).also { Core.add(it, meanB, it) }
        listOf(guide, d, meanG, meanD, gg, gd, varG, cov, a, b, meanA, meanB).forEach { it.release() }
        return out
    }

    /** 0 where the picture is in focus, rising to 1 where it is fully blurred. */
    private fun blurAmount(near: Mat, focus: Float): Mat {
        val out = Mat()
        Core.absdiff(near, Scalar(focus.toDouble()), out)
        // A person is not flat, so a range of depths counts as in focus.
        Core.subtract(out, Scalar(DEPTH_OF_FIELD), out)
        Core.multiply(out, Scalar(1 / FALLOFF), out)
        Core.min(out, Scalar(1.0), out)
        Core.max(out, Scalar(0.0), out)
        Imgproc.GaussianBlur(out, out, Size(5.0, 5.0), 0.0)
        return out
    }

    private const val DEPTH_OF_FIELD = 0.09
    private const val FALLOFF = 0.22

    /** Blurs only what lies outside the focus, so the subject's colours do not bleed into the background. */
    private fun blurLayer(light: Mat, amount: Mat, radius: Double, from: Float, bokeh: Bokeh): Mat {
        val weight = Mat()
        Core.subtract(amount, Scalar(from * .6), weight)
        Core.multiply(weight, Scalar(6.0), weight)
        Core.min(weight, Scalar(1.0), weight)
        Core.max(weight, Scalar(0.0005), weight)
        val three = Mat()
        Core.merge(listOf(weight, weight, weight), three)
        val part = Mat()
        Core.multiply(light, three, part)
        val kernel = kernel(radius, bokeh)
        for (m in listOf(part, three)) {
            Imgproc.filter2D(m, m, -1, kernel, Point(-1.0, -1.0), 0.0, Core.BORDER_REFLECT)
            if (bokeh == Bokeh.SWIRL) swirl(m, radius)
        }
        Core.divide(part, three, part)
        Core.max(part, Scalar.all(0.0), part)
        Core.pow(part, 1 / 3.0, part)
        listOf(weight, three, kernel).forEach { it.release() }
        return part
    }

    private fun kernel(radius: Double, bokeh: Bokeh): Mat {
        val r = if (bokeh == Bokeh.SWIRL) radius * .55 else radius
        val half = Math.ceil(r).toInt().coerceAtLeast(1)
        val fine = 8 // drawn larger and shrunk, for smooth edges
        val side = half * 2 + 1
        val big = Mat.zeros(side * fine, side * fine, CvType.CV_32F)
        val c = side * fine / 2.0
        if (bokeh == Bokeh.HEXAGON) {
            val corners = Array(6) { Point(c + cos(it * PI / 3) * r * fine, c + sin(it * PI / 3) * r * fine) }
            Imgproc.fillConvexPoly(big, MatOfPoint(*corners), Scalar(1.0))
        } else {
            Imgproc.circle(big, Point(c, c), (r * fine).roundToInt(), Scalar(1.0), -1)
        }
        val out = Mat()
        Imgproc.resize(big, out, Size(side.toDouble(), side.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        big.release()
        Core.divide(out, Core.sumElems(out), out)
        return out
    }

    /** Smears around the centre, more towards the edges, as some old portrait lenses do. */
    private fun swirl(m: Mat, radius: Double) {
        // Mirror the picture outwards until a full circle fits, so the corners have something to be smeared with.
        val reach = Math.ceil(Math.hypot(m.cols() / 2.0, m.rows() / 2.0)).toInt() + 2
        val padX = reach - m.cols() / 2
        val padY = reach - m.rows() / 2
        val wide = Mat()
        Core.copyMakeBorder(m, wide, padY, padY, padX, padX, Core.BORDER_REFLECT)
        val centre = Point(wide.cols() / 2.0, wide.rows() / 2.0)
        val polar = Mat()
        Imgproc.warpPolar(wide, polar, Size(reach.toDouble(), reach * 2.0), centre, reach.toDouble(), Imgproc.INTER_LINEAR + WARP_FILL_OUTLIERS)
        val length = (radius * 1.3).roundToInt() * 2 + 1
        // The angle wraps round, so blur a copy with its ends joined.
        val wrapped = Mat()
        Core.copyMakeBorder(polar, wrapped, length, length, 0, 0, Core.BORDER_WRAP)
        Imgproc.blur(wrapped, wrapped, Size(1.0, length.toDouble()))
        val middle = wrapped.submat(length, length + polar.rows(), 0, polar.cols())
        Imgproc.warpPolar(middle, wide, wide.size(), centre, reach.toDouble(), Imgproc.INTER_LINEAR + WARP_FILL_OUTLIERS + Imgproc.WARP_INVERSE_MAP)
        val inner = wide.submat(padY, padY + m.rows(), padX, padX + m.cols())
        inner.copyTo(m)
        listOf(wide, polar, wrapped, middle, inner).forEach { it.release() }
    }

    /** For each point, fades between the two blur steps on either side of its amount. */
    private fun mix(sharp: Mat, blurred: List<Mat>, amount: Mat): Mat {
        val out = Mat()
        sharp.convertTo(out, CvType.CV_32FC3, 1 / 255.0)
        val t = Mat()
        val three = Mat()
        val rest = Mat()
        val a = Mat()
        blurred.forEachIndexed { i, layer ->
            Core.multiply(amount, Scalar(STEPS.toDouble()), t)
            Core.subtract(t, Scalar(i.toDouble()), t)
            Core.min(t, Scalar(1.0), t)
            Core.max(t, Scalar(0.0), t)
            Core.merge(listOf(t, t, t), three)
            Core.subtract(Mat.ones(three.size(), CvType.CV_32F).let { one -> Mat().also { Core.merge(listOf(one, one, one), it); one.release() } }, three, rest)
            Core.multiply(out, rest, out)
            Core.multiply(layer, three, a)
            Core.add(out, a, out)
        }
        out.convertTo(out, CvType.CV_8UC3, 255.0)
        listOf(t, three, rest, a).forEach { it.release() }
        return out
    }

    private fun blend(sharp: Mat, soft: Mat, cover: Mat): Mat {
        val big = Mat()
        Imgproc.resize(soft, big, sharp.size(), 0.0, 0.0, Imgproc.INTER_CUBIC)
        val alpha = Mat()
        Imgproc.resize(cover, alpha, sharp.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        alpha.convertTo(alpha, CvType.CV_8U, 255.0)
        return blend8(sharp, big, alpha).also { big.release(); alpha.release() }
    }

    /** [b] where [alpha] is 255 and [a] where it is 0. Uses 8-bit steps, because full photos are large. */
    private fun blend8(a: Mat, b: Mat, alpha: Mat): Mat {
        val on = Mat()
        Core.merge(listOf(alpha, alpha, alpha), on)
        val off = Mat()
        Core.bitwise_not(on, off)
        val x = Mat()
        Core.multiply(b, on, x, 1 / 255.0)
        val out = Mat()
        Core.multiply(a, off, out, 1 / 255.0)
        Core.add(out, x, out)
        listOf(on, off, x).forEach { it.release() }
        return out
    }
}

/** Lets bright areas spill softly over their surroundings. [tint] is the colour of the spill. */
internal fun glow(rgb: Mat, strength: Double, tint: Scalar = Scalar(1.0, 1.0, 1.0), threshold: Double = 0.0) {
    val small = shrink(rgb, 800)
    if (threshold > 0) Core.subtract(small, Scalar.all(threshold), small)
    val r = maxOf(small.cols(), small.rows()) / 90.0
    Imgproc.GaussianBlur(small, small, Size(0.0, 0.0), r)
    Core.multiply(small, Scalar(tint.`val`[0] * strength, tint.`val`[1] * strength, tint.`val`[2] * strength), small)
    val full = Mat()
    Imgproc.resize(small, full, rgb.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
    // Screen: 1 - (1 - a)(1 - b), which brightens without clipping.
    val a = Mat()
    Core.bitwise_not(rgb, a)
    Core.bitwise_not(full, full)
    Core.multiply(a, full, a, 1 / 255.0)
    Core.bitwise_not(a, rgb)
    listOf(small, full, a).forEach { it.release() }
}
