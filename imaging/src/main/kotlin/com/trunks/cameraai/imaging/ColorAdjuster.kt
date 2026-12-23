package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfInt
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Every value runs from -1 to 1; 0 leaves the photo as it is. */
data class ColorParams(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
) {
    val isNeutral get() = this == ColorParams()
}

object ColorAdjuster {
    private const val WARMTH_GAIN = 0.18

    /** Returns a new image; [rgb] is not changed. */
    fun apply(rgb: Mat, p: ColorParams): Mat {
        if (p.isNeutral) return rgb.clone()
        val out = applyTable(rgb, table(p))
        if (p.saturation != 0f) saturate(out, 1.0 + p.saturation)
        return out
    }

    /** The per-channel curves for 0..255, as RGB triples. Everything in [p] except the saturation. */
    internal fun table(p: ColorParams): ByteArray {
        val table = ByteArray(256 * 3)
        val gains = doubleArrayOf(1 + WARMTH_GAIN * p.warmth, 1 + 0.02 * p.warmth, 1 - WARMTH_GAIN * p.warmth)
        for (i in 0..255) for (c in 0..2) {
            table[i * 3 + c] = (tone(i / 255.0 * gains[c], p) * 255).roundToInt().toByte()
        }
        return table
    }

    internal fun applyTable(rgb: Mat, table: ByteArray): Mat {
        val lut = Mat(1, 256, CvType.CV_8UC3).apply { put(0, 0, table) }
        return Mat().also { Core.LUT(rgb, lut, it); lut.release() }
    }

    /** Tone curve on 0..1. It always rises, so it never inverts or bands the image. */
    internal fun tone(input: Double, p: ColorParams): Double {
        var v = input.coerceIn(0.0, 1.0)
        val gain = 2.0.pow(p.exposure * 1.6)
        v = v * gain / (1 + v * (gain - 1))
        v += p.shadows * 1.2 * v * (1 - v).pow(3)
        v += p.highlights * 1.2 * v.pow(3) * (1 - v)
        v = v.coerceIn(0.0, 1.0)
        val s = v * v * (3 - 2 * v)
        v = if (p.contrast >= 0) v + (s - v) * p.contrast else v + (0.5 - v) * -p.contrast * 0.5
        return v.coerceIn(0.0, 1.0)
    }

    internal fun saturate(rgb: Mat, s: Double) {
        val luma = doubleArrayOf(0.299, 0.587, 0.114)
        val m = Mat(3, 3, CvType.CV_64F)
        for (r in 0..2) for (c in 0..2) m.put(r, c, luma[c] * (1 - s) + if (r == c) s else 0.0)
        Core.transform(rgb, rgb, m)
        m.release()
    }

    /** Reads the photo and proposes settings, so the user can see and change what "auto" did. */
    fun auto(rgb: Mat): ColorParams {
        val small = shrink(rgb, 512)
        val gray = Mat()
        Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGB2GRAY)
        val hist = Mat()
        Imgproc.calcHist(listOf(gray), MatOfInt(0), Mat(), hist, MatOfInt(256), MatOfFloat(0f, 256f))
        val counts = FloatArray(256).also { hist.get(0, 0, it) }
        val total = counts.sum()
        fun percentile(q: Double): Double {
            var sum = 0.0
            for (i in 0..255) { sum += counts[i]; if (sum >= q * total) return i / 255.0 }
            return 1.0
        }
        val low = percentile(0.02).coerceIn(0.004, 0.996)
        val mid = percentile(0.5).coerceIn(0.02, 0.98)
        val high = percentile(0.98).coerceIn(0.004, 0.996)

        // Solve the exposure curve for the gain that takes the median to a mid tone, then go part of the way.
        val target = 0.46
        val gain = target * (1 - mid) / (mid * (1 - target))
        val exposure = (ln(gain) / ln(2.0) / 1.6 * 0.6).coerceIn(-0.6, 0.8)
        val contrast = ((0.85 - (high - low)) * 0.9).coerceIn(0.0, 0.6)

        // The brightest areas are usually white or grey, so their tint is the tint of the light. Averaging the
        // whole photo instead would turn a wooden table or a green field grey.
        val bright = Mat()
        Core.compare(gray, Scalar(percentile(0.95) * 255), bright, Core.CMP_GE)
        val mean = Core.mean(small, bright).`val`
        bright.release()
        // Solve the warmth that makes those areas neutral, then go most of the way.
        val warmth = ((mean[2] - mean[0]) / (mean[0] + mean[2] + 1) / WARMTH_GAIN * 0.8).coerceIn(-0.6, 0.6)
        val hsv = Mat()
        Imgproc.cvtColor(small, hsv, Imgproc.COLOR_RGB2HSV)
        val sat = Core.mean(hsv).`val`[1] / 255.0
        // A nearly grey photo is probably meant to be grey, so leave its colour alone.
        val saturation = if (sat < 0.06) 0.0 else ((0.42 - sat) * 0.6).coerceIn(0.0, 0.2)
        listOf(small, gray, hist, hsv).forEach { it.release() }
        return ColorParams(
            exposure = exposure.toFloat(), contrast = contrast.toFloat(),
            highlights = if (high > 0.97) -0.2f else 0f, shadows = if (low < 0.03) 0.2f else 0f,
            saturation = saturation.toFloat(), warmth = if (sat < 0.06) 0f else warmth.toFloat(),
        )
    }
}

/** Copy of [src] whose long side is at most [longSide]. */
fun shrink(src: Mat, longSide: Int): Mat {
    val scale = longSide.toDouble() / maxOf(src.cols(), src.rows())
    if (scale >= 1) return src.clone()
    return Mat().also { Imgproc.resize(src, it, org.opencv.core.Size(), scale, scale, Imgproc.INTER_AREA) }
}
