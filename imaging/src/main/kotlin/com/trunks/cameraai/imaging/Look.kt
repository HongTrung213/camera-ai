package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** An RGB offset, each -1..1, added where the tone is dark or bright. */
data class Tint(val r: Float, val g: Float, val b: Float) {
    operator fun get(channel: Int) = when (channel) { 0 -> r; 1 -> g; else -> b }
}

/**
 * Changes only the colours around [hue] degrees (red 0, skin 25, yellow 55, leaves 100, sky 210).
 *
 * @param turn degrees to move the hue
 * @param rich factor for the saturation
 * @param light added to the brightness of strong colours
 */
data class Band(val hue: Float, val reach: Float, val turn: Float = 0f, val rich: Float = 1f, val light: Float = 0f)

/**
 * How a look is made.
 *
 * @param fade lifts black, as on old prints
 * @param roof the brightest white, below 1 for paper and film that never reach pure white
 * @param soften how much colour bright areas lose, as film does when it gets a lot of light
 * @param mono weights of red, green and blue for black and white, like a colour filter in front of the lens
 */
data class Recipe(
    val tone: ColorParams = ColorParams(),
    val bands: List<Band> = emptyList(),
    val darks: Tint = Tint(0f, 0f, 0f),
    val lights: Tint = Tint(0f, 0f, 0f),
    val fade: Float = 0f,
    val roof: Float = 1f,
    val soften: Float = 0f,
    val mono: Tint? = null,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val glow: Float = 0f,
    val glowTint: Tint = Tint(1f, 1f, 1f),
)

enum class LookGroup { DIGITAL, FILM, CINEMA, MONO }

private val SKIN = Band(24f, 26f, rich = .92f, light = .03f)

/**
 * A colour style. These are our own recipes in the spirit of film and older cameras, not copies of any maker's profile.
 * The preview shows everything except the grain and the glow, which are added to the photo alone.
 */
enum class Look(val group: LookGroup, val recipe: Recipe) {
    NONE(LookGroup.DIGITAL, Recipe()),
    /** Quiet colour, deep blacks, calm greens. */
    TRUE_TONE(LookGroup.DIGITAL, Recipe(
        ColorParams(contrast = .34f, highlights = -.3f, shadows = -.06f, saturation = -.04f),
        listOf(Band(0f, 28f, 2f, 1.08f, -.04f), Band(55f, 28f, -6f, .88f), Band(105f, 50f, -6f, .7f, -.07f), Band(212f, 45f, -3f, .86f, -.07f)),
        darks = Tint(-.004f, 0f, .01f), lights = Tint(.008f, .003f, -.006f), soften = .15f, vignette = .26f,
    )),
    VIVID(LookGroup.DIGITAL, Recipe(
        ColorParams(contrast = .28f, highlights = -.15f, shadows = .2f, saturation = .22f),
        listOf(SKIN, Band(105f, 45f, 5f, 1.08f, -.03f), Band(212f, 42f, -3f, 1.15f, -.08f)),
    )),
    /** Bright, airy, clean skin. */
    CLEAR(LookGroup.DIGITAL, Recipe(
        ColorParams(exposure = .2f, contrast = -.04f, highlights = -.3f, shadows = .3f, saturation = -.05f, warmth = -.06f),
        listOf(Band(24f, 28f, 1f, .86f, .06f), Band(100f, 50f, 14f, .8f, .06f), Band(212f, 45f, -10f, .95f, .08f)),
        darks = Tint(.0f, .008f, .018f), fade = .02f, soften = .2f,
    )),
    DSLR_NEUTRAL(LookGroup.DIGITAL, Recipe(
        ColorParams(contrast = .16f, highlights = -.3f, shadows = .14f, saturation = .05f),
        listOf(Band(24f, 26f, 1f, .96f, .02f), Band(105f, 45f, 3f, .92f), Band(212f, 42f, -2f, 1.05f, -.04f)), soften = .1f,
    )),
    DSLR_PORTRAIT(LookGroup.DIGITAL, Recipe(
        ColorParams(exposure = .1f, contrast = .08f, highlights = -.32f, shadows = .18f, warmth = .06f),
        listOf(Band(24f, 28f, 2f, .88f, .06f), Band(0f, 22f, 6f, .92f, .02f), Band(105f, 50f, 8f, .74f), Band(212f, 42f, -4f, .85f)),
        lights = Tint(.014f, .004f, -.008f), soften = .2f,
    )),
    /** The punchy, slightly cool colour of early digital compacts. */
    EARLY_CCD(LookGroup.DIGITAL, Recipe(
        ColorParams(exposure = .1f, contrast = .4f, highlights = .12f, saturation = .16f, warmth = -.08f),
        listOf(Band(0f, 26f, -5f, 1.14f), Band(105f, 45f, 12f, 1.05f), Band(212f, 45f, -9f, 1.22f, -.04f)),
        darks = Tint(-.006f, 0f, .03f), lights = Tint(-.004f, .008f, .012f), fade = .012f, vignette = .08f, grain = .012f,
    )),

    WARM_FILM(LookGroup.FILM, Recipe(
        ColorParams(contrast = .14f, highlights = -.25f, shadows = .08f, warmth = .2f),
        listOf(Band(24f, 28f, 3f, .97f, .03f), Band(105f, 55f, -14f, .78f), Band(212f, 45f, -12f, .72f)),
        darks = Tint(-.006f, .008f, .014f), lights = Tint(.022f, .01f, -.035f), fade = .035f, roof = .985f, soften = .25f, vignette = .12f, grain = .016f,
    )),
    /** Soft skin, pale warm highlights, muted greens. */
    PORTRAIT_FILM(LookGroup.FILM, Recipe(
        ColorParams(exposure = .14f, contrast = .04f, highlights = -.36f, shadows = .16f, saturation = -.05f, warmth = .1f),
        listOf(Band(24f, 28f, 3f, .9f, .06f), Band(0f, 24f, 7f, .92f, .02f), Band(105f, 55f, -10f, .7f, .02f), Band(212f, 45f, -12f, .72f, .05f)),
        darks = Tint(0f, .01f, .016f), lights = Tint(.018f, .009f, -.016f), fade = .035f, roof = .985f, soften = .3f, vignette = .05f, grain = .012f, glow = .07f,
    )),
    /** Consumer film in the sun: golden light, rich reds. */
    GOLD_FILM(LookGroup.FILM, Recipe(
        ColorParams(contrast = .22f, highlights = -.18f, saturation = .1f, warmth = .3f),
        listOf(Band(0f, 26f, 6f, 1.08f), Band(50f, 26f, -5f, 1.12f, .03f), Band(105f, 50f, -18f, .86f), Band(212f, 45f, -14f, .78f)),
        darks = Tint(.012f, 0f, -.004f), lights = Tint(.028f, .018f, -.05f), fade = .03f, roof = .985f, soften = .15f, vignette = .14f, grain = .02f,
    )),
    /** Cool greens and clean whites. */
    GREEN_FILM(LookGroup.FILM, Recipe(
        ColorParams(exposure = .06f, contrast = .18f, highlights = -.22f, shadows = .1f, saturation = -.04f, warmth = -.04f),
        listOf(Band(24f, 26f, 1f, .92f, .03f), Band(60f, 24f, 8f, .85f), Band(110f, 50f, 18f, .92f, -.02f), Band(212f, 45f, -12f, .9f)),
        darks = Tint(-.016f, .02f, .014f), lights = Tint(.006f, .012f, -.004f), fade = .035f, roof = .985f, soften = .2f, vignette = .08f, grain = .014f,
    )),
    /** Slide film: hard contrast and saturated skies and leaves. */
    SLIDE_FILM(LookGroup.FILM, Recipe(
        ColorParams(contrast = .5f, highlights = -.2f, shadows = -.02f, saturation = .22f),
        listOf(Band(24f, 24f, 0f, .9f), Band(0f, 22f, -3f, 1.1f), Band(105f, 48f, 8f, 1.12f, -.07f), Band(212f, 45f, 3f, 1.2f, -.12f)),
        darks = Tint(.002f, -.006f, .014f), vignette = .14f, grain = .007f,
    )),
    INSTANT(LookGroup.FILM, Recipe(
        ColorParams(exposure = .12f, contrast = -.04f, highlights = -.25f, saturation = -.16f, warmth = .06f),
        listOf(Band(24f, 28f, 4f, .95f, .03f), Band(105f, 55f, 10f, .75f), Band(212f, 50f, -20f, .8f, .04f)),
        darks = Tint(-.012f, .018f, .034f), lights = Tint(.026f, .018f, -.03f), fade = .085f, roof = .955f, soften = .25f, vignette = .22f, grain = .014f, glow = .16f,
    )),
    FADED(LookGroup.FILM, Recipe(
        ColorParams(contrast = -.1f, saturation = -.24f, warmth = .12f),
        listOf(Band(105f, 60f, -16f, .7f), Band(212f, 50f, -18f, .65f)),
        darks = Tint(.018f, 0f, .024f), lights = Tint(.018f, .008f, -.03f), fade = .105f, roof = .95f, soften = .2f, vignette = .1f, grain = .022f,
    )),

    /** Warm skin against blue-green shadows, for daylight. */
    CINEMA_DAY(LookGroup.CINEMA, Recipe(
        ColorParams(contrast = .22f, highlights = -.34f, shadows = .06f, saturation = -.06f, warmth = .04f),
        listOf(Band(24f, 30f, 0f, 1.08f, .02f), Band(60f, 26f, -12f, .85f), Band(110f, 50f, 22f, .6f, -.05f), Band(212f, 50f, -20f, .9f, -.05f)),
        darks = Tint(-.03f, .008f, .032f), lights = Tint(.024f, .008f, -.022f), fade = .025f, roof = .98f, soften = .2f, vignette = .16f, grain = .01f,
    )),
    /** Tungsten cinema film: cool darks, warm lamps with a red halo. */
    CINEMA_NIGHT(LookGroup.CINEMA, Recipe(
        ColorParams(contrast = .2f, highlights = -.28f, shadows = .12f, warmth = -.2f),
        listOf(Band(24f, 28f, -4f, 1.05f, .02f), Band(110f, 50f, 24f, .8f), Band(212f, 50f, -14f, 1.05f)),
        darks = Tint(-.024f, .01f, .036f), lights = Tint(.034f, .006f, -.018f), fade = .035f, roof = .985f, soften = .15f, vignette = .16f, grain = .018f, glow = .75f, glowTint = Tint(1f, .32f, .12f),
    )),
    BLUE_HOUR(LookGroup.CINEMA, Recipe(
        ColorParams(contrast = .18f, highlights = -.2f, shadows = .04f, saturation = -.04f, warmth = -.28f),
        listOf(Band(24f, 28f, 0f, 1.12f, .02f), Band(105f, 50f, 26f, .7f), Band(215f, 50f, 4f, 1.05f, -.03f)),
        darks = Tint(-.02f, -.002f, .045f), lights = Tint(.016f, .002f, -.006f), fade = .02f, soften = .1f, vignette = .16f,
    )),

    MONO(LookGroup.MONO, Recipe(ColorParams(contrast = .3f, highlights = -.16f, shadows = .04f), mono = Tint(.36f, .5f, .14f), vignette = .1f, grain = .008f)),
    /** As with a red filter: dark skies, bright skin, deep blacks. */
    MONO_HARD(LookGroup.MONO, Recipe(ColorParams(contrast = .82f, highlights = -.1f, shadows = -.16f), mono = Tint(.6f, .34f, .06f), vignette = .28f, grain = .028f)),
    MONO_WARM(LookGroup.MONO, Recipe(
        ColorParams(contrast = .2f, highlights = -.2f), mono = Tint(.34f, .5f, .16f), darks = Tint(.03f, .002f, -.024f), lights = Tint(.028f, .002f, -.04f), fade = .03f, roof = .975f, vignette = .16f, grain = .014f,
    )),
    MONO_COOL(LookGroup.MONO, Recipe(
        ColorParams(contrast = .36f, highlights = -.2f), mono = Tint(.3f, .52f, .18f), darks = Tint(-.012f, -.002f, .03f), lights = Tint(-.004f, .002f, .008f), fade = .015f, vignette = .14f, grain = .01f,
    ));

    val vignette get() = recipe.vignette

    /**
     * Returns a new picture; [rgb] is not changed.
     *
     * @param strength 0 leaves the photo as it is and 1 gives the full look
     * @param first corrections made before the look
     */
    fun apply(rgb: Mat, strength: Float = 1f, first: ColorParams = ColorParams()): Mat {
        val out = preview(rgb, strength, first)
        val r = recipe
        if (r.glow > 0) glow(out, (r.glow * strength).toDouble(), Scalar(r.glowTint.r.toDouble(), r.glowTint.g.toDouble(), r.glowTint.b.toDouble()), if (r.glowTint.b < 1) 150.0 else 0.0)
        if (r.grain > 0) addGrain(out, r.grain * strength)
        return out
    }

    /** The part the preview shows as well: everything but glow and grain. */
    fun preview(rgb: Mat, strength: Float = 1f, first: ColorParams = ColorParams()): Mat {
        val out = rgb.clone()
        if ((this == NONE || strength == 0f) && first.isNeutral) return out
        cube(strength, first).apply(out)
        if (vignette * strength > 0) darkenCorners(out, vignette * strength)
        return out
    }

    fun cube(strength: Float = 1f, first: ColorParams = ColorParams()): ColorCube {
        val before = Grader(Recipe(first))
        val grade = Grader(recipe)
        val kept = FloatArray(3)
        return ColorCube.of { v ->
            if (!first.isNeutral) before.change(v)
            if (this != NONE) {
                v.copyInto(kept)
                grade.change(v)
                for (c in 0..2) v[c] = kept[c] + (v[c] - kept[c]) * strength
            }
        }
    }

    companion object {
        /** Brightness factor at ([x], [y]), both -1..1 from the centre. */
        fun shade(x: Float, y: Float, strength: Float): Float {
            val d = ((x * x + y * y) / 2).coerceIn(0f, 1f)
            return 1 - strength * d * d
        }

        /**
         * The same picture maths in Android's shader language. The cube is laid out as a row of 33 squares, one for
         * each step of blue; the chip mixes red and green by itself and the shader mixes the two nearest blues.
         */
        const val SHADER = """
            uniform shader content;
            uniform shader cube;
            uniform float2 size;
            uniform float vignette;
            half4 main(float2 p) {
                float3 c = clamp(content.eval(p).rgb, 0.0, 1.0) * 32.0;
                float b = min(floor(c.b), 31.0);
                float3 near = cube.eval(float2(b * 33.0 + c.r + 0.5, c.g + 0.5)).rgb;
                float3 far = cube.eval(float2((b + 1.0) * 33.0 + c.r + 0.5, c.g + 0.5)).rgb;
                float2 q = p / size * 2.0 - 1.0;
                float d = clamp(dot(q, q) / 2.0, 0.0, 1.0);
                return half4(half3(mix(near, far, c.b - b) * (1.0 - vignette * d * d)), 1.0);
            }
        """

        private fun darkenCorners(rgb: Mat, vignette: Float) {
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

        private fun addGrain(rgb: Mat, grain: Float) {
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
    }
}

/** Works out the new colour for one colour at a time. */
private class Grader(private val r: Recipe) {
    private val curve = ColorAdjuster.table(r.tone.copy(saturation = 0f)).let { t -> FloatArray(t.size) { (t[it].toInt() and 0xff) / 255f } }

    private fun curve(v: Float, channel: Int): Float {
        val at = v.coerceIn(0f, 1f) * 255
        val i = minOf(at.toInt(), 254)
        return curve[i * 3 + channel] + (curve[i * 3 + 3 + channel] - curve[i * 3 + channel]) * (at - i)
    }

    fun change(v: FloatArray) {
        // A filter for black and white acts on the light, so before the curve.
        r.mono?.let { m -> val y = v[0] * m.r + v[1] * m.g + v[2] * m.b; v.fill(y) }
        for (c in 0..2) v[c] = curve(v[c], c)
        if (r.mono == null) colour(v)
        val y = luma(v).coerceIn(0f, 1f)
        for (c in 0..2) {
            val tinted = v[c] + r.darks[c] * (1 - y) * (1 - y) + r.lights[c] * y * y
            v[c] = (r.fade + tinted * (r.roof - r.fade)).coerceIn(0f, 1f)
        }
    }

    private fun colour(v: FloatArray) {
        val high = maxOf(v[0], v[1], v[2])
        val low = minOf(v[0], v[1], v[2])
        val chroma = high - low
        if (chroma < 1e-4f) return
        val hue = 60 * when (high) {
            v[0] -> ((v[1] - v[2]) / chroma + 6) % 6
            v[1] -> (v[2] - v[0]) / chroma + 2
            else -> (v[0] - v[1]) / chroma + 4
        }
        var turn = 0f
        var rich = 1 + r.tone.saturation
        var light = 0f
        for (b in r.bands) {
            val away = abs((hue - b.hue + 540) % 360 - 180) / b.reach
            if (away >= 1) continue
            val w = (1 + cos(away * Math.PI.toFloat())) / 2
            turn += b.turn * w
            rich *= 1 + (b.rich - 1) * w
            light += b.light * w * chroma
        }
        val before = luma(v)
        // Strong colours gain less, so that a red flower keeps its folds.
        if (rich > 1) rich = 1 + (rich - 1) * (1 - chroma * .7f)
        val bright = ((before - .6f) / .4f).coerceIn(0f, 1f)
        rich *= 1 - r.soften * bright * bright * (3 - 2 * bright)

        // Turn the colour around the grey axis.
        val angle = Math.toRadians(turn.toDouble())
        val c = cos(angle).toFloat()
        val s = sin(angle).toFloat() / sqrt(3f)
        val dr = v[0] - before; val dg = v[1] - before; val db = v[2] - before
        val k = (dr + dg + db) / 3 * (1 - c)
        v[0] = dr * c + (db - dg) * s + k
        v[1] = dg * c + (dr - db) * s + k
        v[2] = db * c + (dg - dr) * s + k
        val drift = luma(v)
        for (i in 0..2) v[i] = before + light + (v[i] - drift) * rich
        fit(v)
    }

    /** Pulls a colour that left the range back towards grey, which keeps its hue. */
    private fun fit(v: FloatArray) {
        val y = luma(v).coerceIn(0f, 1f)
        val high = maxOf(v[0], v[1], v[2])
        val low = minOf(v[0], v[1], v[2])
        var k = 1f
        if (high > 1) k = minOf(k, (1 - y) / (high - y))
        if (low < 0) k = minOf(k, y / (y - low))
        if (k < 1) for (i in 0..2) v[i] = y + (v[i] - y) * k
    }

    private fun luma(v: FloatArray) = .299f * v[0] + .587f * v[1] + .114f * v[2]
}
