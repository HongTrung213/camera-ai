package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvException
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.core.TermCriteria
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Joins several photos of a dark scene into one with less noise, then brightens it. Hand shake is lined up, and
 * things that moved are taken from the first photo only. Photos are added one at a time to save memory.
 */
class NightStacker(first: Mat) : AutoCloseable {
    val size: Size = first.size()
    private val sum = Mat().also { first.convertTo(it, CvType.CV_32FC3) }
    private val weight = Mat(size, CvType.CV_32F, Scalar(1.0))
    private val scale = (ALIGN_SIDE / maxOf(first.cols(), first.rows())).coerceAtMost(1.0)
    private val reference = small(first)
    private val noise = noiseOf(first)

    /** How many photos are in the picture, the first one included. */
    var used = 1
        private set

    /** Adds a photo. Returns false when it does not line up, in which case it is left out. */
    fun add(photo: Mat): Boolean {
        require(photo.size() == size) { "every photo must have the same size" }
        val view = small(photo)
        val shift = Mat.eye(2, 3, CvType.CV_32F)
        val matched = try {
            Video.findTransformECC(reference, view, shift, Video.MOTION_EUCLIDEAN, TermCriteria(TermCriteria.COUNT + TermCriteria.EPS, 60, 1e-5), Mat(), 5)
        } catch (e: CvException) {
            0.0 // it did not converge
        }
        // The move was measured on the small copy.
        for (row in 0..1) shift.put(row, 2, shift.get(row, 2)[0] / scale)
        val far = maxOf(abs(shift.get(0, 2)[0]), abs(shift.get(1, 2)[0])) > maxOf(size.width, size.height) * .1
        if (matched < .6 || far) { view.release(); shift.release(); return false }

        val lined = Mat()
        Imgproc.warpAffine(photo, lined, shift, size, Imgproc.INTER_LINEAR or Imgproc.WARP_INVERSE_MAP, Core.BORDER_CONSTANT, Scalar.all(0.0))
        val inside = Mat(size, CvType.CV_8U, Scalar(255.0))
        Imgproc.warpAffine(inside, inside, shift, size, Imgproc.INTER_NEAREST or Imgproc.WARP_INVERSE_MAP, Core.BORDER_CONSTANT, Scalar.all(0.0))

        val trust = trust(lined)
        trust.setTo(Scalar(0.0), Mat().also { Core.bitwise_not(inside, it) })
        val three = Mat()
        Core.merge(listOf(trust, trust, trust), three)
        lined.convertTo(lined, CvType.CV_32FC3)
        Core.multiply(lined, three, lined)
        Core.add(sum, lined, sum)
        Core.add(weight, trust, weight)
        listOf(view, shift, lined, inside, trust, three).forEach { it.release() }
        used++
        return true
    }

    /** 1 where the photo agrees with the first one, falling to 0 where something moved. */
    private fun trust(lined: Mat): Mat {
        val view = small(lined)
        val diff = Mat()
        Core.absdiff(view, reference, diff)
        diff.convertTo(diff, CvType.CV_32F)
        // The blurred copies hold much less noise than single pixels, so a difference beyond this is real movement.
        val allowed = 3.0 + noise * .6
        Core.multiply(diff, diff, diff, -1 / (2 * allowed * allowed))
        Core.exp(diff, diff)
        Imgproc.erode(diff, diff, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0)))
        Imgproc.GaussianBlur(diff, diff, Size(7.0, 7.0), 0.0)
        val full = Mat()
        Imgproc.resize(diff, full, size, 0.0, 0.0, Imgproc.INTER_LINEAR)
        view.release()
        diff.release()
        return full
    }

    private fun small(photo: Mat): Mat {
        val gray = Mat()
        Imgproc.cvtColor(photo, gray, Imgproc.COLOR_RGB2GRAY)
        if (scale < 1) Imgproc.resize(gray, gray, Size(), scale, scale, Imgproc.INTER_AREA)
        Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
        return gray
    }

    /** Spread of the pixel noise, from how much each pixel differs from its neighbours (Immerkaer's method). */
    private fun noiseOf(photo: Mat): Double {
        val gray = Mat()
        Imgproc.cvtColor(photo, gray, Imgproc.COLOR_RGB2GRAY)
        val kernel = Mat(3, 3, CvType.CV_32F).apply { put(0, 0, floatArrayOf(1f, -2f, 1f, -2f, 4f, -2f, 1f, -2f, 1f)) }
        val out = Mat()
        Imgproc.filter2D(gray, out, CvType.CV_32F, kernel)
        Core.absdiff(out, Scalar(0.0), out)
        val mean = Core.mean(out).`val`[0]
        listOf(gray, kernel, out).forEach { it.release() }
        return sqrt(Math.PI / 2) * mean / 6
    }

    /** The joined picture without brightening. */
    fun merge(): Mat = average().let { f -> Mat().also { f.convertTo(it, CvType.CV_8UC3); f.release() } }

    private fun average(): Mat {
        val three = Mat()
        Core.merge(listOf(weight, weight, weight), three)
        return Mat().also { Core.divide(sum, three, it); three.release() }
    }

    /** The finished night photo. */
    fun finish(): Mat {
        val picture = average()
        Core.multiply(picture, Scalar.all(1 / 255.0), picture)
        val mid = medianLuma(picture).coerceIn(.01, .9)
        // Brighten towards a dim but readable level; night should still look like night.
        val target = (mid * 3).coerceIn(.16, .3).coerceAtLeast(mid)
        // More photos carry more light, so they can be lifted further before the noise shows.
        val gain = (target * (1 - mid) / (mid * (1 - target))).coerceIn(1.0, 2.5 + used * .5)
        // v * g / (1 + v * (g - 1)): lifts the dark parts and keeps lamps from burning out.
        val below = Mat()
        Core.multiply(picture, Scalar.all(gain - 1), below)
        Core.add(below, Scalar.all(1.0), below)
        Core.divide(picture, below, picture, gain)
        val out = Mat()
        picture.convertTo(out, CvType.CV_8UC3, 255.0)
        picture.release()
        below.release()
        calmColour(out)
        val strength = (ln(gain) / ln(2.0) * .1).coerceIn(0.0, .25).toFloat()
        return ColorAdjuster.apply(out, ColorParams(contrast = .1f + strength, saturation = strength * .4f)).also { out.release() }
    }

    private fun medianLuma(picture: Mat): Double {
        val small = Mat()
        Imgproc.resize(picture, small, Size(200.0, 200.0), 0.0, 0.0, Imgproc.INTER_AREA)
        val v = FloatArray(200 * 200 * 3).also { small.get(0, 0, it) }
        small.release()
        val luma = FloatArray(200 * 200) { v[it * 3] * .299f + v[it * 3 + 1] * .587f + v[it * 3 + 2] * .114f }
        luma.sort()
        return luma[luma.size / 2].toDouble()
    }

    /** Takes out coloured speckles. The eye sees colour coarsely, so this costs no visible detail. */
    private fun calmColour(rgb: Mat) {
        val ycc = Mat()
        Imgproc.cvtColor(rgb, ycc, Imgproc.COLOR_RGB2YCrCb)
        val planes = ArrayList<Mat>()
        Core.split(ycc, planes)
        val sigma = (3.0 / sqrt(used.toDouble()) * (maxOf(rgb.cols(), rgb.rows()) / 2000.0).pow(.5)).coerceIn(.8, 5.0)
        for (c in 1..2) { Imgproc.medianBlur(planes[c], planes[c], 5); Imgproc.GaussianBlur(planes[c], planes[c], Size(0.0, 0.0), sigma) }
        Core.merge(planes, ycc)
        Imgproc.cvtColor(ycc, rgb, Imgproc.COLOR_YCrCb2RGB)
        planes.forEach { it.release() }
        ycc.release()
    }

    override fun close() = listOf(sum, weight, reference).forEach { it.release() }

    private companion object { const val ALIGN_SIDE = 900.0 }
}
