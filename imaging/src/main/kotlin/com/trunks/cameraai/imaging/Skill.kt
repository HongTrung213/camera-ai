package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.sqrt
import org.opencv.core.Mat

/** Kinds of pictures the app can teach. */
enum class SkillId { PORTRAIT, FULL_BODY, GROUP, KIDS, PET, FOOD, PRODUCT, PLANT, LANDSCAPE, SUNSET, BUILDING, STREET, NIGHT_CITY, WATER }

/** What the photo is about, for finding it among everything the detector sees. */
enum class Wanted { PERSON, PEOPLE, PET, TABLE, ANY, NOTHING }

/**
 * How one way of taking the picture should look.
 *
 * @param pitch where the camera should point in degrees: 0 is level, -90 straight down
 * @param frame where the subject should be in an upright 3:4 picture; it may also be mirrored to the other side
 * @param mm focal length to use, or null for the present one
 */
data class Goal(val wanted: Wanted, val pitch: ClosedFloatingPointRange<Float>? = null, val frame: Box? = null, val mm: Int? = null)

enum class CheckKind { LEVEL, ANGLE, SIZE, PLACE }

data class Check(val kind: CheckKind, val ok: Boolean, val hint: Hint)

/** @param frame the place for the subject, on the side it is nearest to */
data class Lesson(val checks: List<Check>, val subject: Box?, val frame: Box?) {
    /** The first thing to put right. */
    val hint get() = checks.firstOrNull { !it.ok }?.hint ?: Hint.GOOD
}

object SkillCoach {
    private val TABLE = 39..55
    private val PETS = 14..23

    /** @param aspect width of the picture over its height */
    fun teach(goal: Goal, scene: Scene, aspect: Float = .75f): Lesson {
        val subject = find(scene.detections, goal.wanted)
        val frame = goal.frame?.let { place(it, subject, aspect) }
        val checks = ArrayList<Check>()
        scene.rollDegrees?.let(CompositionCoach::tiltFromLevel)?.let {
            checks += Check(CheckKind.LEVEL, abs(it) < 2f, if (it > 0) Hint.ROTATE_COUNTERCLOCKWISE else Hint.ROTATE_CLOCKWISE)
        }
        val pitch = scene.pitchDegrees
        if (goal.pitch != null && pitch != null) {
            checks += Check(CheckKind.ANGLE, pitch in goal.pitch, if (pitch > goal.pitch.endInclusive) Hint.POINT_LOWER else Hint.POINT_HIGHER)
        }
        if (frame != null) {
            if (subject == null) checks += Check(CheckKind.SIZE, false, Hint.FIND_SUBJECT) else {
                val size = sqrt(subject.area / frame.area)
                checks += Check(CheckKind.SIZE, size in .78f..1.28f, if (size < 1) Hint.MOVE_CLOSER else Hint.MOVE_BACK)
                // Aiming the camera one way moves the subject the other way in the frame.
                val dx = subject.centerX - frame.centerX
                val dy = subject.centerY - frame.centerY
                val hint = if (abs(dx) >= abs(dy)) (if (dx > 0) Hint.PAN_RIGHT else Hint.PAN_LEFT) else if (dy > 0) Hint.TILT_DOWN else Hint.TILT_UP
                checks += Check(CheckKind.PLACE, abs(dx) < .09f && abs(dy) < .1f, hint)
            }
        }
        return Lesson(checks, subject, frame)
    }

    private fun place(frame: Box, subject: Box?, aspect: Float): Box {
        // The same shape takes less of the width in a wide picture.
        val half = (frame.width / 2 * .75f / aspect).coerceAtMost(.49f)
        val mirrored = subject != null && abs(1 - frame.centerX - subject.centerX) < abs(frame.centerX - subject.centerX)
        val x = (if (mirrored) 1 - frame.centerX else frame.centerX).coerceIn(half, 1 - half)
        return Box(x - half, frame.top, x + half, frame.bottom)
    }

    private fun find(all: List<Detection>, wanted: Wanted): Box? {
        fun largest(test: (Detection) -> Boolean) = all.filter { it.box.area > .01f && test(it) }.maxByOrNull { it.box.area * it.score }?.box
        return when (wanted) {
            Wanted.PERSON -> largest { it.isPerson }
            Wanted.PEOPLE -> crowd(all)?.let { p -> Box(p.minOf { it.left }, p.minOf { it.top }, p.maxOf { it.right }, p.maxOf { it.bottom }) }
            Wanted.PET -> largest { it.classId in PETS }
            Wanted.TABLE -> largest { it.classId in TABLE }
            Wanted.ANY -> largest { !it.isBackdrop }
            Wanted.NOTHING -> null
        }
    }

    /** The people the photo is about, without small passers-by in the distance. */
    private fun crowd(all: List<Detection>): List<Box>? {
        val people = all.filter { it.isPerson && it.box.area > .01f }.map { it.box }
        val main = people.maxOfOrNull { it.area } ?: return null
        return people.filter { it.area > main * .3f }
    }

    private val FLAT = setOf(53) // pizza
    private val HIGH = setOf(39, 40, 41, 48, 52, 55) // bottle, glasses, sandwich, hot dog, cake

    /**
     * Number of the angle to teach when the user has not picked one: the one the phone is held for already, or what
     * suits the thing in the picture, or the nearest.
     */
    fun bestAngle(id: SkillId, goals: List<Goal>, found: List<Detection>, pitch: Float?): Int {
        if (pitch == null) return 0
        fun away(goal: Goal) = goal.pitch?.let { maxOf(it.start - pitch, pitch - it.endInclusive, 0f) } ?: 0f
        val fitting = goals.indexOfFirst { away(it) == 0f }
        if (fitting >= 0) return fitting
        if (id == SkillId.FOOD) {
            val main = found.filter { it.classId in TABLE }.maxByOrNull { it.box.area * it.score }?.classId
            if (main in FLAT) return goals.indices.minBy { goals[it].pitch!!.start }
            if (main in HIGH) return goals.indices.maxBy { goals[it].pitch!!.start }
        }
        return goals.indices.minBy { away(goals[it]) }
    }

    /** @param aspect as in [teach]; boxes are relative, so the shape of a person depends on it */
    fun suggest(kind: SceneKind, found: List<Detection>, aspect: Float = .75f): SkillId? = when (kind) {
        SceneKind.PERSON -> {
            val people = crowd(found).orEmpty()
            val body = people.maxByOrNull { it.area }
            val shape = body?.let { it.height / it.width / aspect } ?: 0f
            if (people.size > 1) SkillId.GROUP else if (shape > 2.3f) SkillId.FULL_BODY else SkillId.PORTRAIT
        }
        SceneKind.FOOD -> SkillId.FOOD
        SceneKind.PET -> SkillId.PET
        SceneKind.LEAVES -> SkillId.PLANT
        SceneKind.SKY -> SkillId.LANDSCAPE
        SceneKind.SUNSET -> SkillId.SUNSET
        SceneKind.NIGHT -> SkillId.NIGHT_CITY
        SceneKind.OTHER -> null
    }
}

object Burst {
    /** Photo numbers, the one with the crispest subject first. The pictures should all have the same, small size. */
    fun rank(photos: List<Mat>, found: List<List<Detection>>): List<Int> = photos.indices.sortedByDescending { i ->
        val main = found[i].filter { !it.isBackdrop }.maxByOrNull { it.box.area * it.score * if (it.isPerson) 2 else 1 }
        Sharpness.measure(photos[i], main?.box ?: Box(.15f, .15f, .85f, .85f))
    }
}
