package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.roundToInt

enum class Hint {
    HOLD_STILL, TOO_DARK, TOO_BRIGHT, ROTATE_CLOCKWISE, ROTATE_COUNTERCLOCKWISE,
    MOVE_BACK, MOVE_CLOSER, TILT_UP, TILT_DOWN, PAN_LEFT, PAN_RIGHT,
    LOWER_TO_EYES, RAISE_TO_EYES, LOWER_TO_PET, LOOK_DOWN, FROM_ABOVE,
    POINT_LOWER, POINT_HIGHER, FIND_SUBJECT, GOOD,
}

/**
 * What the camera sees right now, in the upright preview frame.
 *
 * @param rollDegrees how far the phone is turned clockwise from upright, or null when it lies flat
 * @param shake angular speed in rad/s
 * @param pitchDegrees where the camera points: 0 is level, -90 straight down, 90 straight up; null when unknown
 */
data class Scene(
    val detections: List<Detection>,
    val rollDegrees: Float?,
    val luma: Double,
    val shake: Float = 0f,
    val pitchDegrees: Float? = null,
)

/** @param targetX the vertical guide the subject should sit on, 0..1, when there is a subject */
data class Advice(val hint: Hint, val subject: Detection?, val targetX: Float?, val tiltDegrees: Float?)

object CompositionCoach {
    fun advise(scene: Scene): Advice {
        val subject = pickSubject(scene.detections)
        val tilt = scene.rollDegrees?.let(::tiltFromLevel)
        val targetX = subject?.let { s -> GUIDES.minBy { abs(it - s.box.centerX) } }
        return Advice(pickHint(scene, subject, tilt, targetX), subject, targetX, tilt)
    }

    /** Signed distance to the nearest upright or sideways position, -45..45. */
    fun tiltFromLevel(roll: Float): Float = roll - (roll / 90f).roundToInt() * 90f

    private fun pickSubject(all: List<Detection>): Detection? =
        all.filter { it.box.area > 0.01f && !it.isBackdrop }.maxByOrNull { d ->
            val offCentre = abs(d.box.centerX - 0.5f) + abs(d.box.centerY - 0.5f)
            d.box.area * d.score * (if (d.isPerson) 2f else 1f) * (1f - 0.5f * offCentre)
        }

    private fun pickHint(scene: Scene, subject: Detection?, tilt: Float?, targetX: Float?): Hint {
        if (scene.shake > 0.6f) return Hint.HOLD_STILL
        if (scene.luma < 40) return Hint.TOO_DARK
        if (scene.luma > 220) return Hint.TOO_BRIGHT
        if (tilt != null && abs(tilt) in 1.5f..20f) {
            return if (tilt > 0) Hint.ROTATE_COUNTERCLOCKWISE else Hint.ROTATE_CLOCKWISE
        }
        val box = subject?.box ?: return Hint.GOOD
        val cutSides = listOf(box.left < 0.01f, box.right > 0.99f, box.top < 0.01f).count { it }
        if (box.area > 0.85f || cutSides >= 2) return Hint.MOVE_BACK
        if (box.area < 0.05f) return Hint.MOVE_CLOSER
        // Aiming the camera one way moves the subject the other way in the frame.
        if (subject.isPerson) {
            if (box.top < 0.02f) return Hint.TILT_UP
            if (box.top > 0.4f && box.bottom > 0.95f) return Hint.TILT_DOWN
        } else {
            if (box.centerY < 0.25f) return Hint.TILT_UP
            if (box.centerY > 0.78f) return Hint.TILT_DOWN
        }
        val offset = box.centerX - targetX!!
        if (abs(offset) > 0.06f) return if (offset > 0) Hint.PAN_RIGHT else Hint.PAN_LEFT
        return scene.pitchDegrees?.let { angle(subject, it) } ?: Hint.GOOD
    }

    /** The height and slant that usually suit this kind of subject, once the framing is right. */
    private fun angle(subject: Detection, pitch: Float): Hint? = when {
        subject.isPerson -> if (pitch < -22) Hint.LOWER_TO_EYES else if (pitch > 25) Hint.RAISE_TO_EYES else null
        subject.classId in PETS -> if (pitch < -25) Hint.LOWER_TO_PET else null
        // Food looks best from about 45 degrees or from straight above.
        subject.classId in TABLE -> if (pitch in -18f..15f) Hint.LOOK_DOWN else if (pitch in -76f..-60f) Hint.FROM_ABOVE else null
        else -> null
    }

    private val PETS = 15..16
    private val TABLE = 40..55

    private val GUIDES = floatArrayOf(1 / 3f, 0.5f, 2 / 3f).toList()
}

/** Shows a new hint only once it has been stable for a few frames, so the text does not flicker. */
typealias HintStabilizer = Steady<Hint>
