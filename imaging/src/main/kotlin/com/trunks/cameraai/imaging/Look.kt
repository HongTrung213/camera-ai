package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

/** An RGB offset, each -1..1, added where the tone is dark or bright. */
data class Tint(val r: Float, val g: Float, val b: Float) {
    operator fun get(channel: Int) = when (channel) { 0 -> r; 1 -> g; else -> b }
}

/**
 * A colour style. The preview draws it on the graphics chip from [table], [saturation] and [vignette], and
 * [apply] does the same sums on the photo, so both look alike. Only the grain is added to the photo alone.
 */
enum class Look(
    private val params: ColorParams = ColorParams(),
    private val fade: Float = 0f,
    private val darks: Tint = Tint(0f, 0f, 0f),
    private val lights: Tint = Tint(0f, 0f, 0f),
    val vignette: Float = 0f,
    private val grain: Float = 0f,
) {
    NONE,
    /** Quiet colour, firm contrast, darker corners. */
    TRUE_TONE(ColorParams(contrast = .28f, saturation = -.12f, highlights = -.25f, shadows = -.08f), vignette = .28f),
    VIVID(ColorParams(contrast = .3f, saturation = .3f, shadows = .18f, warmth = .06f)),
    WARM_FILM(ColorParams(contrast = .1f, saturation = .05f, warmth = .22f, highlights = -.2f), .05f, Tint(.0f, .01f, .02f), Tint(.03f, .01f, -.05f), .12f, .018f),
    GREEN_FILM(ColorParams(contrast = .15f, saturation = -.08f), .05f, Tint(-.02f, .03f, .015f), Tint(.02f, .015f, -.02f), .1f, .015f),
    BLUE_HOUR(ColorParams(contrast = .15f, saturation = .05f, warmth = -.25f), .03f, Tint(-.02f, 0f, .05f), Tint(.02f, 0f, -.01f), .15f),
    FADED(ColorParams(contrast = -.2f, saturation = -.25f, warmth = .12f), .12f, Tint(.02f, 0f, .03f), Tint(.02f, .01f, -.03f), .08f, .024f),
    MONO(ColorParams(contrast = .3f, saturation = -1f, highlights = -.1f), vignette = .12f),
    MONO_HARD(ColorParams(contrast = .85f, saturation = -1f, shadows = -.2f), vignette = .3f, grain = .032f);

    val saturation: Float get() = 1 + params.saturation

    /** Curves for 0..255 as RGB triples. */
    val table: ByteArray by lazy {
        val base = ColorAdjuster.table(params)
        ByteArray(base.size) { i ->
            val v = (base[i].toInt() and 0xff) / 255f
            val tinted = v + darks[i % 3] * (1 - v) * (1 - v) + lights[i % 3] * v * v
            ((fade + tinted * (1 - fade)) * 255).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    fun apply(rgb: Mat): Mat {
        if (this == NONE) return rgb.clone()
        val out = ColorAdjuster.applyTable(rgb, table)
        if (saturation != 1f) ColorAdjuster.saturate(out, saturation.toDouble())
        if (vignette > 0) darkenCorners(out)
        if (grain > 0) addGrain(out)
        return out
    }

    private fun darkenCorners(rgb: Mat) {
        // The shade changes slowly, so it is worked out on a small grid and scaled up.
        val side = 96
        val shade = FloatArray(side * side) { i ->
            val x = (i % side + .5f) / side * 2 - 1
            val y = (i / side + .5f) / side * 2 - 1
            shade(x, y, vignette)
        }
        val small = Mat(side, side, CvType.CV_32F).apply { put(0, 0, shade) }
        val strip = Mat()
        val full = Mat()
        Imgproc.resize(small, full, rgb.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        full.convertTo(full, CvType.CV_8U, 255.0)
        Core.merge(listOf(full, full, full), strip)
        Core.multiply(rgb, strip, rgb, 1 / 255.0)
        listOf(small, strip, full).forEach { it.release() }
    }

    private fun addGrain(rgb: Mat) {
        // Grain is sized for a 1500 pixel picture, so it looks the same at any resolution.
        val scale = maxOf(1.0, maxOf(rgb.cols(), rgb.rows()) / 1500.0)
        val noise = Mat(Size(Math.ceil(rgb.cols() / scale), Math.ceil(rgb.rows() / scale)), CvType.CV_16S)
        Core.randn(noise, 0.0, grain * 255.0)
        val full = Mat()
        Imgproc.resize(noise, full, rgb.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val three = Mat()
        Core.merge(listOf(full, full, full), three)
        Core.add(rgb, three, rgb, Mat(), CvType.CV_8U)
        listOf(noise, full, three).forEach { it.release() }
    }

    companion object {
        /** Brightness factor at ([x], [y]), both -1..1 from the centre. */
        fun shade(x: Float, y: Float, strength: Float): Float {
            val d = ((x * x + y * y) / 2).coerceIn(0f, 1f)
            return 1 - strength * d * d
        }

        /** The same picture maths in Android's shader language. */
        const val SHADER = """
            uniform shader content;
            uniform shader table;
            uniform float2 size;
            uniform float saturation;
            uniform float vignette;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                float3 v = float3(table.eval(float2(c.r * 255.0 + 0.5, 0.5)).r,
                                  table.eval(float2(c.g * 255.0 + 0.5, 0.5)).g,
                                  table.eval(float2(c.b * 255.0 + 0.5, 0.5)).b);
                float l = dot(v, float3(0.299, 0.587, 0.114));
                v = clamp(float3(l) + (v - float3(l)) * saturation, 0.0, 1.0);
                float2 q = p / size * 2.0 - 1.0;
                float d = clamp(dot(q, q) / 2.0, 0.0, 1.0);
                return half4(half3(v * (1.0 - vignette * d * d)), 1.0);
            }
        """

        private val FOOD = 46..55
        private val TABLEWARE = 39..45
        private val ANIMALS = 14..23

        /** A style that suits what is in front of the camera. */
        fun suggest(found: List<Detection>, luma: Double): Look {
            val main = found.filter { it.box.area > .03f }.maxByOrNull { it.box.area * it.score }
            return when {
                luma < 60 -> BLUE_HOUR
                main == null -> VIVID
                main.isPerson -> if (main.box.area > .15f) WARM_FILM else TRUE_TONE
                main.classId in FOOD || main.classId in TABLEWARE -> WARM_FILM
                main.classId in ANIMALS -> TRUE_TONE
                else -> VIVID
            }
        }
    }
}
