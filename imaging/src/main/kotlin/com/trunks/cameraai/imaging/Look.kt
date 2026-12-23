package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

/** An RGB offset, each -1..1, added where the tone is dark or bright. */
data class Tint(val r: Float, val g: Float, val b: Float) {
    operator fun get(channel: Int) = when (channel) { 0 -> r; 1 -> g; else -> b }
}

/**
 * A colour style. The preview draws it on the graphics chip from [table], [mix] and [vignette], and [apply] does the
 * same sums on the photo, so both look alike. Only the grain and the glow are added to the photo alone.
 *
 * These are our own recipes in the spirit of film and older cameras, not copies of any maker's profile.
 */
enum class Look(
    private val params: ColorParams = ColorParams(),
    private val fade: Float = 0f,
    private val darks: Tint = Tint(0f, 0f, 0f),
    private val lights: Tint = Tint(0f, 0f, 0f),
    val vignette: Float = 0f,
    private val grain: Float = 0f,
    /** How the colours lean into each other: moves red towards yellow, green towards blue-green and blue towards cyan. */
    private val lean: Tint = Tint(0f, 0f, 0f),
    private val glow: Float = 0f,
    private val glowTint: Tint = Tint(1f, 1f, 1f),
) {
    NONE,
    /** Quiet colour, firm contrast, darker corners. */
    TRUE_TONE(ColorParams(contrast = .28f, saturation = -.12f, highlights = -.25f, shadows = -.08f), vignette = .28f),
    VIVID(ColorParams(contrast = .3f, saturation = .3f, shadows = .18f, warmth = .06f)),

    // Digital cameras
    DSLR_NEUTRAL(ColorParams(contrast = .16f, saturation = .06f, highlights = -.3f, shadows = .12f), lean = Tint(.03f, .04f, .03f)),
    DSLR_PORTRAIT(ColorParams(exposure = .08f, contrast = .06f, saturation = -.04f, warmth = .1f, highlights = -.3f, shadows = .15f), lights = Tint(.02f, .005f, -.01f), lean = Tint(.1f, .05f, .02f)),
    EARLY_CCD(ColorParams(exposure = .1f, contrast = .35f, saturation = .22f, warmth = -.08f, highlights = .15f), .02f, Tint(-.01f, .0f, .04f), Tint(.0f, .015f, .02f), .08f, .012f, Tint(-.04f, .02f, .1f)),

    // Colour film
    WARM_FILM(ColorParams(contrast = .1f, saturation = .05f, warmth = .22f, highlights = -.2f), .05f, Tint(.0f, .01f, .02f), Tint(.03f, .01f, -.05f), .12f, .018f, Tint(.06f, .04f, .04f)),
    PORTRAIT_FILM(ColorParams(exposure = .12f, contrast = -.02f, saturation = -.1f, warmth = .12f, highlights = -.35f, shadows = .15f), .045f, Tint(.0f, .012f, .015f), Tint(.025f, .01f, -.02f), .06f, .014f, Tint(.12f, .08f, .06f), .08f),
    GOLD_FILM(ColorParams(contrast = .18f, saturation = .16f, warmth = .34f), .04f, Tint(.02f, .0f, -.01f), Tint(.04f, .025f, -.07f), .14f, .022f, Tint(.12f, .0f, .08f)),
    GREEN_FILM(ColorParams(contrast = .15f, saturation = -.08f), .05f, Tint(-.02f, .03f, .015f), Tint(.02f, .015f, -.02f), .1f, .015f, Tint(.02f, .1f, .08f)),
    SLIDE_FILM(ColorParams(contrast = .5f, saturation = .34f, shadows = -.1f, highlights = -.1f), .0f, Tint(.0f, -.01f, .02f), Tint(.01f, .0f, .0f), .14f, .008f),
    /** Tungsten cinema film: cool darks, warm lamps with a red halo. */
    CINEMA_NIGHT(ColorParams(contrast = .16f, saturation = .04f, warmth = -.22f, highlights = -.25f, shadows = .1f), .045f, Tint(-.02f, .012f, .035f), Tint(.05f, .01f, -.03f), .16f, .02f, Tint(.05f, .08f, .06f), .75f, Tint(1f, .32f, .12f)),
    BLUE_HOUR(ColorParams(contrast = .15f, saturation = .05f, warmth = -.25f), .03f, Tint(-.02f, 0f, .05f), Tint(.02f, 0f, -.01f), .15f),
    INSTANT(ColorParams(exposure = .1f, contrast = -.1f, saturation = -.18f, warmth = .1f, highlights = -.2f), .1f, Tint(-.01f, .02f, .04f), Tint(.03f, .02f, -.04f), .22f, .016f, Tint(.08f, .08f, .1f), .18f),
    FADED(ColorParams(contrast = -.2f, saturation = -.25f, warmth = .12f), .12f, Tint(.02f, 0f, .03f), Tint(.02f, .01f, -.03f), .08f, .024f),

    // Black and white film
    MONO(ColorParams(contrast = .3f, saturation = -1f, highlights = -.1f), vignette = .12f),
    MONO_HARD(ColorParams(contrast = .85f, saturation = -1f, shadows = -.2f), vignette = .3f, grain = .032f);

    /** The colour mix as three rows. Each row adds up to 1, so greys stay grey. */
    val mix: FloatArray by lazy {
        val turn = floatArrayOf(1f, 0f, 0f, lean.r, 1 - lean.r - lean.g, lean.g, 0f, lean.b, 1 - lean.b)
        val s = 1 + params.saturation
        val luma = floatArrayOf(.299f, .587f, .114f)
        val full = FloatArray(9) { i -> luma[i % 3] * (1 - s) + if (i / 3 == i % 3) s else 0f }
        FloatArray(9) { i -> (0..2).sumOf { k -> (full[i / 3 * 3 + k] * turn[k * 3 + i % 3]).toDouble() }.toFloat() }
    }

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
        val out = preview(rgb)
        if (glow > 0) glow(out, glow.toDouble(), Scalar(glowTint.r.toDouble(), glowTint.g.toDouble(), glowTint.b.toDouble()), if (glowTint.b < 1) 150.0 else 0.0)
        if (grain > 0) addGrain(out)
        return out
    }

    /** The part the preview shows as well: everything but glow and grain. */
    fun preview(rgb: Mat): Mat {
        if (this == NONE) return rgb.clone()
        val out = ColorAdjuster.applyTable(rgb, table)
        val m = Mat(3, 3, CvType.CV_32F).apply { put(0, 0, mix) }
        Core.transform(out, out, m)
        m.release()
        if (vignette > 0) darkenCorners(out)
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
            uniform float3x3 mixer;
            uniform float vignette;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                float3 v = float3(table.eval(float2(c.r * 255.0 + 0.5, 0.5)).r,
                                  table.eval(float2(c.g * 255.0 + 0.5, 0.5)).g,
                                  table.eval(float2(c.b * 255.0 + 0.5, 0.5)).b);
                v = clamp(mixer * v, 0.0, 1.0);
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
                luma < 60 -> CINEMA_NIGHT
                main == null -> VIVID
                main.isPerson -> if (main.box.area > .15f) PORTRAIT_FILM else TRUE_TONE
                main.classId in FOOD || main.classId in TABLEWARE -> WARM_FILM
                main.classId in ANIMALS -> TRUE_TONE
                else -> SLIDE_FILM
            }
        }
    }
}
