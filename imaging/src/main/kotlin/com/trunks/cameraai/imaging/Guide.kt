package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.log2
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** What kind of picture is in front of the camera. */
enum class SceneKind { PERSON, FOOD, PET, LEAVES, SKY, SUNSET, NIGHT, OTHER }

enum class ColorTip { BRIGHTER, DARKER, WARMER, COOLER, PUNCHIER, CALMER_LIGHTS }

/** A colour proposal: corrections for this light, and a look that suits the subject. */
data class ColorAdvice(val kind: SceneKind = SceneKind.OTHER, val first: ColorParams = ColorParams(), val look: Look = Look.NONE) {
    /** The corrections worth telling the user about, strongest first. */
    val tips: List<ColorTip> get() = listOf(
        first.exposure to (if (first.exposure > 0) ColorTip.BRIGHTER else ColorTip.DARKER),
        first.warmth to (if (first.warmth > 0) ColorTip.WARMER else ColorTip.COOLER),
        first.contrast to ColorTip.PUNCHIER,
        -first.highlights * .5f to ColorTip.CALMER_LIGHTS,
    ).filter { abs(it.first) > .08f }.sortedByDescending { abs(it.first) }.map { it.second }
}

object ColorGuide {
    /** How strongly the assistant applies the look it chose. */
    const val STRENGTH = .7f

    private val FOOD = 46..55
    private val TABLEWARE = 39..45
    private val PETS = 14..23

    /** @param known the kind of picture when it is known already */
    fun advise(frame: Mat, found: List<Detection>, known: SceneKind? = null): ColorAdvice {
        val kind = known ?: kind(frame, found)
        val auto = ColorAdjuster.auto(frame)
        // A dark evening and a red sunset are meant to look like that, so correct them only a little.
        val first = when (kind) {
            SceneKind.NIGHT -> auto.copy(exposure = auto.exposure.coerceIn(-.1f, .15f), warmth = auto.warmth * .4f)
            SceneKind.SUNSET -> auto.copy(exposure = auto.exposure.coerceIn(-.2f, .1f), warmth = auto.warmth.coerceAtLeast(0f))
            else -> auto
        }
        return ColorAdvice(kind, first, look(kind))
    }

    fun look(kind: SceneKind): Look = when (kind) {
        SceneKind.PERSON -> Look.PORTRAIT_FILM
        SceneKind.FOOD -> Look.WARM_FILM
        SceneKind.PET -> Look.DSLR_NEUTRAL
        SceneKind.LEAVES -> Look.GREEN_FILM
        SceneKind.SKY -> Look.SLIDE_FILM
        SceneKind.SUNSET -> Look.GOLD_FILM
        SceneKind.NIGHT -> Look.CINEMA_NIGHT
        SceneKind.OTHER -> Look.TRUE_TONE
    }

    fun kind(frame: Mat, found: List<Detection>): SceneKind {
        val main = found.filter { it.box.area > .03f && !it.isBackdrop }.maxByOrNull { it.box.area * it.score * if (it.isPerson) 2 else 1 }
        if (meanLuma(frame) < 55) return SceneKind.NIGHT
        when {
            main == null -> Unit
            main.isPerson -> return SceneKind.PERSON
            main.classId in FOOD || main.classId in TABLEWARE -> return SceneKind.FOOD
            main.classId in PETS -> return SceneKind.PET
        }
        val small = Mat()
        Imgproc.resize(frame, small, Size(96.0, 96.0), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.cvtColor(small, small, Imgproc.COLOR_RGB2HSV)
        // OpenCV counts hue in steps of two degrees.
        fun share(part: Mat, low: Scalar, high: Scalar): Double {
            val hit = Mat()
            Core.inRange(part, low, high, hit)
            return (Core.countNonZero(hit) / hit.total().toDouble()).also { hit.release() }
        }
        val top = small.rowRange(0, 48)
        val kind = when {
            share(top, Scalar(3.0, 110.0, 140.0), Scalar(24.0, 255.0, 255.0)) > .4 && share(small, Scalar(0.0, 0.0, 0.0), Scalar(180.0, 255.0, 90.0)) > .2 -> SceneKind.SUNSET
            share(top, Scalar(92.0, 40.0, 110.0), Scalar(125.0, 255.0, 255.0)) > .35 -> SceneKind.SKY
            share(small, Scalar(28.0, 50.0, 30.0), Scalar(85.0, 255.0, 255.0)) > .35 -> SceneKind.LEAVES
            else -> SceneKind.OTHER
        }
        top.release()
        small.release()
        return kind
    }

    /** Moves from [from] towards [to], so that the preview does not jump with every frame. */
    fun ease(from: ColorParams, to: ColorParams, part: Float = .3f): ColorParams {
        fun mix(a: Float, b: Float) = a + (b - a) * part
        return ColorParams(
            mix(from.exposure, to.exposure), mix(from.contrast, to.contrast), mix(from.highlights, to.highlights),
            mix(from.shadows, to.shadows), mix(from.saturation, to.saturation), mix(from.warmth, to.warmth),
        )
    }
}

/** How the assistant takes the photo: a single one, or several joined into one. */
enum class ShotPlan { ONE, NIGHT, HDR }

object ShotPlanner {
    fun plan(frame: Mat, kind: SceneKind): ShotPlan {
        if (kind == SceneKind.NIGHT || meanLuma(frame) < 48) return ShotPlan.NIGHT
        // Animals rarely wait for three photos.
        if (kind == SceneKind.PET) return ShotPlan.ONE
        val gray = Mat()
        Imgproc.cvtColor(frame, gray, Imgproc.COLOR_RGB2GRAY)
        fun share(low: Double, high: Double): Double {
            val hit = Mat()
            Core.inRange(gray, Scalar(low), Scalar(high), hit)
            return (Core.countNonZero(hit) / hit.total().toDouble()).also { hit.release() }
        }
        val both = share(0.0, 28.0) > .12 && share(250.0, 255.0) > .04
        gray.release()
        return if (both) ShotPlan.HDR else ShotPlan.ONE
    }
}

enum class FocalReason { FACE_SHAPE, REACH, ROOM, LESS_STRETCH }

/** A focal length worth trying instead of the present one. */
data class FocalAdvice(val mm: Int, val reason: FocalReason)

object FocalCoach {
    /** @param mm the present focal length; @param stops the lengths on offer */
    fun suggest(subject: Detection?, kind: SceneKind, mm: Float, stops: List<Int>): FocalAdvice? {
        if (subject == null || mm <= 0 || stops.isEmpty()) return null
        val box = subject.box
        val size = maxOf(box.width, box.height)
        fun advice(wanted: Float, reason: FocalReason): FocalAdvice? {
            val stop = stops.minBy { abs(log2(it / wanted)) }
            // A small step is not worth interrupting for, and neither is one that goes the wrong way.
            if (abs(log2(stop / mm)) < .3f || (stop > mm) != (wanted > mm)) return null
            return FocalAdvice(stop, reason)
        }
        val cut = listOf(box.left < .01f, box.right > .99f, box.top < .01f).count { it }
        return when {
            // Close to a wide lens a face looks stretched; a longer one from further away does not.
            subject.isPerson && size > .55f && mm < 40 -> advice(if (size > .85f) 75f else 50f, FocalReason.FACE_SHAPE)
            kind == SceneKind.FOOD && size > .45f && mm < 32 -> advice(50f, FocalReason.LESS_STRETCH)
            size < .3f -> advice(mm * (.5f / size).coerceAtMost(4f), FocalReason.REACH)
            cut >= 2 && mm > 30 -> advice(mm * .6f, FocalReason.ROOM)
            else -> null
        }
    }
}

/** Reports a new value only after it came [frames] times in a row. */
class Steady<T>(first: T, private val frames: Int) {
    private var shown = first
    private var candidate = first
    private var count = 0

    fun next(value: T): T {
        if (value == candidate) count++ else { candidate = value; count = 1 }
        if (count >= frames) shown = candidate
        return shown
    }
}
