package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.roundToInt

enum class Hint {
    HOLD_STILL, TOO_DARK, TOO_BRIGHT, ROTATE_CLOCKWISE, ROTATE_COUNTERCLOCKWISE,
    MOVE_BACK, MOVE_CLOSER, TILT_UP, TILT_DOWN, PAN_LEFT, PAN_RIGHT,
    LOWER_TO_EYES, RAISE_TO_EYES, LOWER_TO_PET, LOOK_DOWN, FROM_ABOVE,
    POINT_LOWER, POINT_HIGHER, FIND_SUBJECT, SEARCHING, NOTHING_HERE, GOOD,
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

object CompositionCoach {
    /** Signed distance to the nearest upright or sideways position, -45..45. */
    fun tiltFromLevel(roll: Float): Float = roll - (roll / 90f).roundToInt() * 90f

    /** What the photo is about. */
    fun pickSubject(all: List<Detection>): Detection? =
        all.filter { it.box.area > 0.01f && !it.isBackdrop }.maxByOrNull { d ->
            val offCentre = abs(d.box.centerX - 0.5f) + abs(d.box.centerY - 0.5f)
            d.box.area * d.score * (if (d.isPerson) 2f else 1f) * (1f - 0.5f * offCentre)
        }

    /** The height and slant that usually suit this kind of subject, or null when the present one does. */
    fun angle(subject: Detection, pitch: Float): Hint? = when {
        // Of someone far away the slant hardly shows.
        subject.box.area < .06f -> null
        subject.isPerson -> if (pitch < -22) Hint.LOWER_TO_EYES else if (pitch > 25) Hint.RAISE_TO_EYES else null
        subject.classId in PETS -> if (pitch < -25) Hint.LOWER_TO_PET else null
        // Food looks best from about 45 degrees or from straight above.
        subject.classId in TABLE -> if (pitch in -18f..15f) Hint.LOOK_DOWN else if (pitch in -76f..-60f) Hint.FROM_ABOVE else null
        else -> null
    }

    private val PETS = 15..16
    private val TABLE = 40..55
}

/** Shows a new hint only once it has been stable for a few frames, so the text does not flicker. */
typealias HintStabilizer = Steady<Hint>
