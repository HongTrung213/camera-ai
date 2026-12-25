package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Judges how well parts of a picture are composed, with the GAIC network (grid anchor based image cropping). It learned
 * from people who marked crops of photos from 1 to 5. Not thread safe.
 *
 * @param body turns the picture into a map of features
 * @param head marks one part from the features inside and outside it
 */
class Composer(body: ByteArray, head: ByteArray, threads: Int = 2) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private fun open(model: ByteArray, threads: Int): OrtSession = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val body = open(body, threads)
    private val head = open(head, threads)

    /** Marks from about 1 (poor) to 5 (excellent) for each of [parts] of an 8-bit RGB picture. */
    fun rate(rgb: Mat, parts: List<Box>): FloatArray {
        val scale = SIDE / min(rgb.cols(), rgb.rows())
        val w = (rgb.cols() * scale / 32).roundToInt() * 32
        val h = (rgb.rows() * scale / 32).roundToInt() * 32
        val features = features(rgb, w, h)
        val fw = w / STRIDE
        val fh = h / STRIDE
        val regions = FloatArray(parts.size * 2 * CHANNELS * GRID * GRID)
        val points = FloatArray(POINTS * POINTS)
        parts.forEachIndexed { n, box ->
            val left = floor(box.left * w) / STRIDE
            val top = floor(box.top * h) / STRIDE
            val right = ceil(box.right * w) / STRIDE
            val bottom = ceil(box.bottom * h) / STRIDE
            for (c in 0 until CHANNELS) {
                // What is inside the part.
                for (i in 0 until POINTS) for (j in 0 until POINTS) {
                    points[i * POINTS + j] = sample(features, c, fw, fh, left + j * (right - left + 1) / (POINTS - 1), top + i * (bottom - top + 1) / (POINTS - 1))
                }
                pool(points, regions, (n * 2 * CHANNELS + c) * GRID * GRID)
                // What it leaves out.
                for (i in 0 until POINTS) for (j in 0 until POINTS) {
                    val x = j * (fw - 1.001f) / (POINTS - 1)
                    val y = i * (fh - 1.001f) / (POINTS - 1)
                    points[i * POINTS + j] = if (x in left..right && y in top..bottom) 0f else sample(features, c, fw, fh, x, y)
                }
                pool(points, regions, (n * 2 * CHANNELS + CHANNELS + c) * GRID * GRID)
            }
        }
        val shape = longArrayOf(parts.size.toLong(), 2L * CHANNELS, GRID.toLong(), GRID.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(regions), shape).use { tensor ->
            head.run(mapOf("regions" to tensor)).use { result ->
                val out = (result[0] as OnnxTensor).floatBuffer
                FloatArray(parts.size) { out.get(it) * MARK_SPREAD + MARK_MEAN }
            }
        }
    }

    private fun features(rgb: Mat, w: Int, h: Int): FloatArray {
        val small = Mat()
        Imgproc.resize(rgb, small, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
        check(small.type() == CvType.CV_8UC3)
        val bytes = ByteArray(w * h * 3)
        small.get(0, 0, bytes)
        small.release()
        val plane = w * h
        val data = FloatArray(plane * 3)
        for (c in 0..2) for (i in 0 until plane) data[c * plane + i] = ((bytes[i * 3 + c].toInt() and 0xff) / 256f - MEAN[c]) / SPREAD[c]
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, h.toLong(), w.toLong())).use { tensor ->
            body.run(mapOf("image" to tensor)).use { result ->
                val out = (result[0] as OnnxTensor).floatBuffer
                FloatArray(out.remaining()).also { out.get(it) }
            }
        }
    }

    private fun sample(f: FloatArray, channel: Int, w: Int, h: Int, x: Float, y: Float): Float {
        if (x < 0 || y < 0 || x >= w || y >= h) return 0f
        val x0 = min(x.toInt(), w - 2)
        val y0 = min(y.toInt(), h - 2)
        val a = x - x0
        val b = y - y0
        val at = (channel * h + y0) * w + x0
        return (f[at] * (1 - a) + f[at + 1] * a) * (1 - b) + (f[at + w] * (1 - a) + f[at + w + 1] * a) * b
    }

    private fun pool(points: FloatArray, out: FloatArray, start: Int) {
        for (i in 0 until GRID) for (j in 0 until GRID) {
            val at = i * POINTS + j
            out[start + i * GRID + j] = (points[at] + points[at + 1] + points[at + POINTS] + points[at + POINTS + 1]) / 4
        }
    }

    override fun close() { body.close(); head.close() }

    private companion object {
        const val SIDE = 256f
        const val STRIDE = 16
        const val CHANNELS = 8
        const val GRID = 9
        const val POINTS = GRID + 1
        const val MARK_MEAN = 2.95f
        const val MARK_SPREAD = .8f
        val MEAN = floatArrayOf(.485f, .456f, .406f)
        val SPREAD = floatArrayOf(.229f, .224f, .225f)
    }
}

/** A way to frame the scene, relative to the picture it was found in. It may reach beyond that picture. */
data class Framing(val box: Box, val mark: Float)

/** @param now the mark of the picture as it is; @param best other framings, the best first */
data class Framings(val now: Float, val best: List<Framing>) {
    val gain get() = (best.firstOrNull()?.mark ?: now) - now
}

/** Why a framing is better than the present picture. */
enum class Better { CENTRED, THIRD, CLOSER, LESS_SKY, LESS_GROUND, SIMPLER }

/** Looks for the best framing inside a picture: the network's marks, put right with what is known about the subjects. */
object Framer {
    val WHOLE = Box(0f, 0f, 1f, 1f)
    /** The smallest part worth cutting out of a finished photo. */
    private const val SMALLEST_CUT = .68f
    /** Photographers fill the frame more than the network does: found on 523 photos with framings chosen by experts. */
    private const val CLOSER_BONUS = .3f
    /** Cutting a finished photo costs pixels, so that has to be worth it. */
    private const val CUT_COST = .9f
    /** An improvement below this can not be seen. */
    const val LEAST_GAIN = .18f
    /** Parts that share more than this with the picture look the same as it. */
    private const val SAME = .82f

    /** Parts of the same shape as the picture, the picture itself first. */
    val PARTS: List<Box> = buildList {
        add(WHOLE)
        for (size in listOf(.94f, .88f, .82f, .76f, .72f, SMALLEST_CUT, .6f, .52f)) {
            val steps = ((1 - size) / .055f).roundToInt().coerceAtLeast(1)
            for (i in 0..steps) for (j in 0..steps) {
                val x = (1 - size) * i / steps
                val y = (1 - size) * j / steps
                add(Box(x, y, x + size, y + size))
            }
        }
    }

    /**
     * @param marks the network's mark for each of [PARTS]
     * @param cut the parts are to be cut out of a finished photo, instead of going there with the camera
     */
    fun choose(marks: FloatArray, found: List<Detection>, count: Int = 3, cut: Boolean = false): Framings {
        val main = CompositionCoach.pickSubject(found)
        val things = found.filter { !it.isBackdrop && main != null && (it === main || it.box.area > main.box.area * .3f) }
        val closer = if (cut) -CUT_COST else CLOSER_BONUS
        val total = FloatArray(PARTS.size) { if (cut && PARTS[it].width < SMALLEST_CUT) Float.NEGATIVE_INFINITY else marks[it] + rules(PARTS[it], main, things) + (1 - PARTS[it].width) * closer }
        val best = ArrayList<Framing>()
        for (i in PARTS.indices.drop(1).sortedByDescending { total[it] }) {
            if (best.size == count || total[i] < total[0]) break
            val box = settle(i, total)
            if (box.iou(WHOLE) > SAME || best.any { it.box.iou(box) > .62f }) continue
            best += Framing(box, total[i])
        }
        return Framings(total[0], best)
    }

    /** The middle of the neighbours that are nearly as good, which moves less from one frame to the next. */
    private fun settle(at: Int, total: FloatArray): Box {
        var sum = 0f
        val edges = FloatArray(3)
        for (i in 1 until PARTS.size) {
            if (total[i] < total[at] - .12f || PARTS[i].iou(PARTS[at]) < .8f) continue
            val weight = exp((total[i] - total[at]) * 20)
            sum += weight
            edges[0] += PARTS[i].left * weight
            edges[1] += PARTS[i].top * weight
            edges[2] += PARTS[i].width * weight
        }
        val (x, y, size) = edges.map { it / sum }
        return Box(x, y, x + size, y + size)
    }

    /** Marks to add for the subjects: none may be cut in a bad place, and the main one should stand well. */
    internal fun rules(part: Box, main: Detection?, things: List<Detection>): Float {
        main ?: return 0f
        var sum = 0f
        for (thing in things) {
            val seen = part.overlap(thing.box) / thing.box.area
            val own = thing === main
            sum -= when {
                seen > .97f -> 0f
                seen < .06f -> if (own) 2f else .05f
                thing.isPerson && thing.box.top >= part.top && thing.box.left >= part.left - .02f && thing.box.right <= part.right + .02f -> {
                    // A person may be cut at the waist or the chest, but not at the feet or the neck.
                    val tall = (part.bottom - thing.box.top) / thing.box.height
                    if (tall > .8f || tall < .3f) .6f else .1f
                }
                else -> if (own) .8f else .35f
            }
        }
        // The same subject as it would appear in this part.
        val x = (main.box.centerX - part.left) / part.width
        val top = (main.box.top - part.top) / part.height
        val y = if (main.isPerson) top + main.box.height / part.height * .14f else (main.box.centerY - part.top) / part.height
        fun near(value: Float, vararg guides: Float) = guides.minOf { abs(value - it) }.let { exp(-(it / .07f) * (it / .07f)) }
        sum += .3f * near(x, .5f) + .2f * near(x, 1 / 3f, 2 / 3f) + .2f * if (main.isPerson) near(y, .22f, .3f, .38f) else near(y, 1 / 3f, .5f, 2 / 3f)
        if (top < .025f && main.box.top > .01f) sum -= .3f
        val size = sqrt(main.box.area / part.area)
        if (size < .3f) sum -= (.3f - size) * 1.5f
        return sum
    }

    /** What a photo of [part] does better than the whole picture, in one plain reason. */
    fun reason(part: Box, found: List<Detection>): Better {
        val main = CompositionCoach.pickSubject(found)
        if (main != null) {
            val before = abs(main.box.centerX - .5f)
            val x = (main.box.centerX - part.left) / part.width
            if (abs(x - .5f) < .07f && before > .07f) return Better.CENTRED
            if (abs(abs(x - .5f) - 1 / 6f) < .05f && abs(before - 1 / 6f) > .05f) return Better.THIRD
            return Better.CLOSER
        }
        // Without a subject the picture is about the view: say what is left out.
        val above = part.top
        val below = 1 - part.bottom
        return if (above > below * 1.8f) Better.LESS_SKY else if (below > above * 1.8f) Better.LESS_GROUND else Better.SIMPLER
    }

    /**
     * Where to look when the main subject reaches beyond the picture: the picture moved over it, or null when it is
     * whole enough. A subject cut on two opposite sides needs more room, so then the part is larger than the picture.
     */
    fun makeWhole(found: List<Detection>): Box? {
        val main = CompositionCoach.pickSubject(found) ?: return null
        val box = main.box
        val left = box.left < EDGE
        val right = box.right > 1 - EDGE
        val top = box.top < EDGE
        // People and animals are often cut at the bottom on purpose, and so are things that fill the picture.
        // Low in the picture, under a lot of empty space, they look cut off by mistake.
        val low = box.top > .4f
        val bottom = box.bottom > 1 - EDGE && box.height < .8f && (low || !main.isPerson)
        if (box.area > .8f && !main.isPerson) return null
        if (left && right || top && bottom) return Box(-.15f, -.15f, 1.15f, 1.15f)
        val dx = if (left) -.18f else if (right) .18f else 0f
        val dy = if (top) -.16f else if (bottom) (if (main.isPerson) .25f else .16f) else 0f
        if (dx == 0f && dy == 0f) return null
        val moved = Box(dx, dy, 1 + dx, 1 + dy)
        // Not at the cost of something else that is whole now.
        val others = found.filter { it !== main && !it.isBackdrop && it.box.area > main.box.area * .4f }
        return moved.takeIf { others.none { o -> moved.overlap(o.box) < o.box.area * .75f } }
    }

    private const val EDGE = .018f

    private fun Box.overlap(o: Box) = max(0f, min(right, o.right) - max(left, o.left)) * max(0f, min(bottom, o.bottom) - max(top, o.top))
}
