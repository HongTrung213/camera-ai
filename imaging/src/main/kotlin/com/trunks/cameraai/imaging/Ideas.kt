package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.tan

/** How high to hold the camera, by the body of the person in front of it. */
enum class Eye { KNEE, HIP, CHEST, FACE, ABOVE }

/**
 * One way of photographing people: a pose, and from where to take it.
 *
 * @param pose name of the drawing in poses.txt
 * @param places where it looks natural; empty when it does anywhere
 * @param away the person looks away, so their face does not need light
 */
data class Idea(val pose: String, val eye: Eye, val mm: Int, val places: Set<Place>, val people: Int = 1, val selfie: Boolean = false, val away: Boolean = false)

object Ideas {
    private val OUT = setOf(Place.SEA, Place.LAKE, Place.MOUNTAIN, Place.GRASS, Place.SNOW, Place.SUNSET)
    private val TOWN = setOf(Place.STREET, Place.BUILDING, Place.WALL, Place.TEMPLE, Place.NIGHT)
    private val GREEN = setOf(Place.FOREST, Place.FLOWERS, Place.GRASS)

    val ALL = listOf(
        Idea("pocket", Eye.HIP, 50, TOWN),
        Idea("hip", Eye.HIP, 50, TOWN + Place.HOME + Place.GRASS),
        Idea("walk", Eye.HIP, 50, GREEN + Place.SEA + Place.STREET + Place.TEMPLE + Place.NIGHT + Place.LAKE + Place.SNOW),
        Idea("back", Eye.HIP, 50, OUT + Place.TEMPLE + Place.FLOWERS, away = true),
        Idea("open", Eye.KNEE, 23, OUT, away = true),
        Idea("wall", Eye.HIP, 50, setOf(Place.WALL, Place.STREET, Place.BUILDING, Place.HOME, Place.NIGHT)),
        Idea("steps", Eye.CHEST, 50, setOf(Place.STAIRS, Place.TEMPLE, Place.STREET, Place.BUILDING)),
        Idea("stepup", Eye.HIP, 50, setOf(Place.STAIRS, Place.TEMPLE)),
        Idea("chin", Eye.FACE, 50, setOf(Place.CAFE)),
        Idea("cup", Eye.FACE, 50, setOf(Place.CAFE, Place.WINDOW, Place.HOME)),
        Idea("ground", Eye.CHEST, 50, GREEN + Place.SEA + Place.LAKE),
        Idea("crouch", Eye.CHEST, 35, setOf(Place.STREET, Place.WALL, Place.SPORT, Place.NIGHT)),
        Idea("flower", Eye.CHEST, 75, setOf(Place.FLOWERS, Place.FOREST)),
        Idea("hat", Eye.HIP, 50, setOf(Place.SEA, Place.SUNSET, Place.FLOWERS, Place.GRASS)),
        Idea("cross", Eye.CHEST, 50, setOf(Place.BUILDING, Place.WALL, Place.HOME)),
        Idea("sill", Eye.CHEST, 50, setOf(Place.WINDOW, Place.HOME, Place.CAFE)),
        Idea("tiny", Eye.HIP, 23, setOf(Place.MOUNTAIN, Place.SEA, Place.LAKE, Place.BUILDING, Place.TEMPLE, Place.SUNSET, Place.SNOW), away = true),
        Idea("collar", Eye.CHEST, 75, setOf(Place.NIGHT, Place.STREET, Place.SNOW, Place.WALL)),
        Idea("jaw", Eye.FACE, 75, emptySet()),
        Idea("hold2", Eye.HIP, 50, OUT + GREEN + Place.STREET, people = 2, away = true),
        Idea("face2", Eye.HIP, 50, OUT + GREEN + Place.TEMPLE + Place.STREET, people = 2),
        Idea("lean2", Eye.CHEST, 50, setOf(Place.CAFE, Place.HOME, Place.STAIRS, Place.GRASS, Place.NIGHT), people = 2),
        Idea("three", Eye.HIP, 35, emptySet(), people = 3),
        Idea("selfie2", Eye.ABOVE, 23, emptySet(), people = 2, selfie = true),
        Idea("selfie", Eye.ABOVE, 23, emptySet(), selfie = true),
    )

    /** What suits a place first, then the poses that do anywhere, then the rest. */
    fun suggest(place: Place?, people: Int, selfie: Boolean): List<Idea> {
        if (selfie) return ALL.filter { it.selfie }.sortedBy { (it.people > 1) != (people > 1) } + ALL.filter { it.pose in CLOSE }
        return ALL.filter { !it.selfie }.sortedBy { idea ->
            (if (idea.people == people.coerceIn(1, 3)) 0 else 4) + (if (place != null && place in idea.places) 0 else if (idea.places.isEmpty() || place == null && idea.pose in ANYWHERE) 1 else 2)
        }
    }

    internal val ANYWHERE = setOf("pocket", "hip", "walk")
    /** Poses an outstretched arm is long enough for. */
    internal val CLOSE = setOf("jaw", "collar", "cup")

    /** Kinds of pictures without people that suit a place, the best first. */
    fun views(place: Place?): List<SkillId> = when (place) {
        Place.SEA, Place.LAKE -> listOf(SkillId.LANDSCAPE, SkillId.WATER, SkillId.SUNSET)
        Place.MOUNTAIN, Place.GRASS, Place.SNOW -> listOf(SkillId.LANDSCAPE, SkillId.SUNSET)
        Place.FOREST -> listOf(SkillId.PLANT, SkillId.LANDSCAPE)
        Place.FLOWERS -> listOf(SkillId.PLANT, SkillId.LANDSCAPE)
        Place.CAFE -> listOf(SkillId.FOOD, SkillId.PRODUCT)
        Place.HOME, Place.WINDOW, Place.WALL -> listOf(SkillId.PRODUCT, SkillId.PLANT)
        Place.STREET -> listOf(SkillId.STREET, SkillId.BUILDING)
        Place.STAIRS, Place.BUILDING, Place.TEMPLE -> listOf(SkillId.BUILDING, SkillId.STREET)
        Place.NIGHT -> listOf(SkillId.NIGHT_CITY, SkillId.STREET)
        Place.SUNSET -> listOf(SkillId.SUNSET, SkillId.LANDSCAPE)
        Place.SPORT -> listOf(SkillId.STREET, SkillId.LANDSCAPE)
        null -> listOf(SkillId.PRODUCT, SkillId.LANDSCAPE, SkillId.BUILDING)
    }
}

/**
 * Where the camera stands.
 *
 * @param eye its height above the ground in heights of the person in the picture
 * @param metres from the person, if they are of average height
 */
data class Standpoint(val eye: Float, val metres: Float)

/** Works out where the camera is from how a body of known proportions appears. */
object Surveyor {
    const val PERSON = 1.62f
    /** Length of a 4:3 picture's long side on film with the same diagonal, in mm. */
    const val LONG_SIDE = 34.6f

    /** Heights of the joints of someone standing. */
    val UPRIGHT = mapOf(Joint.HEAD to .935f, Joint.LEFT_SHOULDER to .815f, Joint.LEFT_HIP to .52f, Joint.LEFT_KNEE to .28f, Joint.LEFT_ANKLE to .04f)

    /** Pairs of the picture's y and the height above the ground, for the parts of [body] that can be seen. */
    private fun levels(body: Body, heights: Map<Joint, Float>) = heights.mapNotNull { (joint, height) ->
        (if (joint == Joint.HEAD) body[joint] else body.middle(joint, joint.other))?.let { it.y to height }
    }

    /**
     * @param heights of the joints above the ground, in body heights
     * @param pitch where the camera points in degrees, 0 is level
     * @param mm focal length on full frame
     * @param tall height of the picture in the same measure, [LONG_SIDE] for an upright 4:3 picture
     * @return null when too little of the body can be seen
     */
    fun locate(body: Body, heights: Map<Joint, Float>, pitch: Float, mm: Float, tall: Float): Standpoint? {
        val seen = levels(body, heights)
        if (seen.size < 3 || seen.maxOf { it.second } - seen.minOf { it.second } < .3f || mm <= 0) return null
        // Along an upright body the slope of the line of sight grows evenly with the height.
        val slopes = seen.map { (y, _) -> tan(Math.toRadians(pitch.toDouble()) + atan(((.5f - y) * tall / mm).toDouble())).toFloat() }
        val h = seen.map { it.second }.average().toFloat()
        val s = slopes.average().toFloat()
        var up = 0f
        var both = 0f
        seen.forEachIndexed { i, (_, height) -> up += (height - h) * (height - h); both += (height - h) * (slopes[i] - s) }
        val perHeight = both / up
        if (perHeight < .02f || perHeight > 4f) return null
        return Standpoint(h - s / perHeight, PERSON / perHeight)
    }

    fun isStanding(body: Body): Boolean? {
        val shoulder = body.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)?.y ?: return null
        val hip = body.middle(Joint.LEFT_HIP, Joint.RIGHT_HIP)?.y ?: return null
        val knee = listOfNotNull(body[Joint.LEFT_KNEE], body[Joint.RIGHT_KNEE]).maxOfOrNull { it.y } ?: return null
        return knee - hip > (hip - shoulder) * .55f
    }
}

enum class Step { PEOPLE, HEIGHT, DISTANCE, PLACE, LIGHT, POSE }

enum class Say {
    COME_IN, SECOND_PERSON, LOWER, RAISE, STEP_BACK, STEP_CLOSER, USE_LENS, LEVEL_LEFT, LEVEL_RIGHT,
    TURN_LEFT, TURN_RIGHT, TURN_UP, TURN_DOWN, FACE_LIGHT, COPY_POSE, READY,
}

/**
 * How far the picture is from the idea.
 *
 * @param say the one thing to do now
 * @param amount metres to walk or the focal length to use, with those words
 * @param stand where the camera is, when it can be told
 * @param match how much of the pose is right, 0..1
 */
data class Coaching(val done: Map<Step, Boolean>, val say: Say, val amount: Float = 0f, val stand: Standpoint? = null, val match: Float? = null)

/** What the coach needs to know about the picture. [tilt] is how far the phone is turned clockwise from level. */
class View(val bodies: List<Body>, val aspect: Float, val mm: Float, val tall: Float, val pitch: Float?, val tilt: Float?, val dark: Boolean = false)

/** Leads the photographer, and then the person in the picture, to an [Idea]. */
class IdeaCoach(val idea: Idea, val shape: PoseShape, val flipped: Boolean = false) {
    private var before: Map<Step, Boolean> = emptyMap()
    private val people = shape.figures.sortedBy { it.dx * if (flipped) -1 else 1 }

    /** Height of the camera in body heights. */
    val eye: Float = shape.figures.first().joints.let { at ->
        val head = at.getValue(Joint.HEAD).y
        val chest = at.getValue(Joint.LEFT_SHOULDER).y - .1f
        when (idea.eye) {
            Eye.KNEE -> .28f
            Eye.HIP -> .53f
            Eye.CHEST -> chest
            Eye.FACE -> head
            Eye.ABOVE -> head + .18f
        }
    }

    /** Metres from the person. */
    val metres: Float = Surveyor.PERSON * idea.mm / (shape.height * Surveyor.LONG_SIDE)

    private val sits = Surveyor.isStanding(Body(shape.figures.first().joints.mapValues { Spot(it.value.x, 1 - it.value.y) })) == false

    fun next(view: View): Coaching {
        val done = LinkedHashMap<Step, Boolean>()
        var first: Pair<Say, Float>? = null
        /** What was right stays right until it is clearly wrong. */
        fun room(step: Step) = if (before[step] == true) 1.4f else 1f
        fun check(step: Step, say: Say?, amount: Float = 0f) {
            done[step] = say == null && done[step] != false
            if (say != null && first == null) first = say to amount
        }

        val bodies = view.bodies.sortedBy { b -> b.at.values.map { it.x }.average() }
        check(Step.PEOPLE, if (bodies.isEmpty()) Say.COME_IN else if (bodies.size < people.size) Say.SECOND_PERSON else null)
        if (bodies.size < people.size) return Coaching(done, first!!.first).also { before = done }

        val placing = shape.place(view.aspect, flipped)
        val wanted = people.map(placing::body)
        val main = bodies.first()
        // Where the camera is can only be told when the body is held as expected.
        val upright = Surveyor.isStanding(main)
        val early = sits && upright == true
        if (early) check(Step.POSE, Say.COPY_POSE)
        val heights = if (upright == true) Surveyor.UPRIGHT else if (sits && upright == false) Surveyor.UPRIGHT.keys.associateWith { shape.figures.first().joints.getValue(it).y } else null
        val stand = if (heights == null || view.pitch == null) null else Surveyor.locate(main, heights, view.pitch, view.mm, view.tall)
        val size = size(bodies, wanted)
        if (!early) {
            if (idea.eye == Eye.ABOVE && view.pitch != null) check(Step.HEIGHT, if (view.pitch < -8 / room(Step.HEIGHT)) null else Say.RAISE)
            if (stand != null) {
                val off = stand.eye - eye
                check(Step.HEIGHT, if (abs(off) < .13f * room(Step.HEIGHT)) null else if (off > 0) Say.LOWER else Say.RAISE)
                val far = stand.metres / metres
                val least = .72f / room(Step.DISTANCE)
                val most = 1.4f * room(Step.DISTANCE)
                check(Step.DISTANCE, if (far < least) Say.STEP_BACK else if (far > most) Say.STEP_CLOSER else null, abs(stand.metres - metres))
                if (size != null && done[Step.DISTANCE] == true) check(Step.DISTANCE, if (size in .84f / room(Step.DISTANCE)..1.2f * room(Step.DISTANCE)) null else Say.USE_LENS, view.mm / size)
            } else if (size != null) {
                // At arm's length the size changes with every movement of the hand.
                val more = room(Step.DISTANCE) * if (idea.selfie) 1.35f else 1f
                check(Step.DISTANCE, if (size < .82f / more) Say.STEP_CLOSER else if (size > 1.24f * more) Say.STEP_BACK else null)
            }
            place(bodies, wanted)?.let { (dx, dy) ->
                val limit = room(Step.PLACE) * if (idea.selfie) 1.6f else 1f
                val level = view.tilt == null || abs(view.tilt) < 2.5f * limit || abs(view.tilt) > 25
                check(
                    Step.PLACE, when {
                        !level -> if (view.tilt!! > 0) Say.LEVEL_LEFT else Say.LEVEL_RIGHT
                        // Aiming one way moves people the other way in the picture.
                        abs(dx) > .09f * limit && abs(dx) >= abs(dy) -> if (dx > 0) Say.TURN_RIGHT else Say.TURN_LEFT
                        abs(dy) > .08f * limit -> if (dy > 0) Say.TURN_DOWN else Say.TURN_UP
                        else -> null
                    },
                )
            }
            if (!idea.away) check(Step.LIGHT, if (view.dark) Say.FACE_LIGHT else null)
        }
        val match = match(bodies, wanted, view.aspect)
        if (!early && match != null) check(Step.POSE, if (match >= .7f / room(Step.POSE)) null else Say.COPY_POSE)
        before = done
        return Coaching(done, first?.first ?: Say.READY, first?.second ?: 0f, stand, match)
    }

    /** How much of the pose [bodies] show already, wherever they are, 0..1. */
    fun likeness(bodies: List<Body>, aspect: Float): Float? {
        val placing = shape.place(aspect, flipped)
        return match(bodies.take(people.size).sortedBy { b -> b.at.values.map { it.x }.average() }, people.map(placing::body), aspect)
    }

    private fun pairs(bodies: List<Body>, wanted: List<Body>) = wanted.zip(bodies).flatMap { (w, b) -> w.at.mapNotNull { (joint, spot) -> b[joint]?.let { spot to it } } }

    /** Size of the people against the drawing, by the trunk and legs, which do not change with the arms. */
    private fun size(bodies: List<Body>, wanted: List<Body>): Float? = wanted.zip(bodies).mapNotNull { (w, b) ->
        val both = TRUNK.mapNotNull { joint -> val p = if (joint == Joint.HEAD) w[joint] else w.middle(joint, joint.other); val q = if (joint == Joint.HEAD) b[joint] else b.middle(joint, joint.other); if (p == null || q == null || p.y > 1.02f) null else p to q }
        if (both.size < 2) return@mapNotNull null
        val top = both.minBy { it.first.y }
        val low = both.maxBy { it.first.y }
        if (low.first.y - top.first.y < .08f) null else (low.second.y - top.second.y) / (low.first.y - top.first.y)
    }.takeIf { it.isNotEmpty() }?.average()?.toFloat()?.takeIf { it > .05f }

    private fun place(bodies: List<Body>, wanted: List<Body>): Pair<Float, Float>? {
        val both = pairs(bodies, wanted).filter { it.first.y <= 1 }
        if (both.size < 3) return null
        return both.map { it.second.x - it.first.x }.average().toFloat() to both.map { it.second.y - it.first.y }.average().toFloat()
    }

    /** The part of the arms and legs that are held as drawn. The mirror image counts as well. */
    private fun match(bodies: List<Body>, wanted: List<Body>, aspect: Float): Float? {
        fun turn(b: Body, limb: Pair<Joint, Joint>, mirrored: Boolean): Float? {
            val p = b[if (mirrored) limb.first.other else limb.first] ?: return null
            val q = b[if (mirrored) limb.second.other else limb.second] ?: return null
            val dx = (q.x - p.x) * aspect * if (mirrored) -1 else 1
            return Math.toDegrees(atan2(dx, q.y - p.y).toDouble()).toFloat()
        }
        return listOf(false, true).mapNotNull { mirrored ->
            val marks = wanted.zip(bodies).flatMap { (w, b) ->
                LIMBS.mapNotNull { limb ->
                    val from = w[limb.first] ?: return@mapNotNull null
                    val to = w[limb.second] ?: return@mapNotNull null
                    if (to.y > 1 || abs(to.x - from.x) * aspect + abs(to.y - from.y) < shape.height * .07f) return@mapNotNull null
                    val a = turn(w, limb, false) ?: return@mapNotNull null
                    val c = turn(b, limb, mirrored) ?: return@mapNotNull null
                    val gap = abs((a - c + 540) % 360 - 180)
                    // Arms make the pose; legs that stand look much the same.
                    (if (limb.first.ordinal < 6) 2f else 1f) to (1 - (gap - 18) / 40).coerceIn(0f, 1f)
                }
            }
            if (marks.size < 4) null else marks.map { it.first * it.second }.sum() / marks.map { it.first }.sum()
        }.maxOrNull()
    }

    private companion object {
        val TRUNK = listOf(Joint.HEAD, Joint.LEFT_SHOULDER, Joint.LEFT_HIP, Joint.LEFT_KNEE, Joint.LEFT_ANKLE)
        val LIMBS = listOf(
            Joint.LEFT_SHOULDER to Joint.LEFT_ELBOW, Joint.RIGHT_SHOULDER to Joint.RIGHT_ELBOW, Joint.LEFT_ELBOW to Joint.LEFT_WRIST, Joint.RIGHT_ELBOW to Joint.RIGHT_WRIST,
            Joint.LEFT_HIP to Joint.LEFT_KNEE, Joint.RIGHT_HIP to Joint.RIGHT_KNEE, Joint.LEFT_KNEE to Joint.LEFT_ANKLE, Joint.RIGHT_KNEE to Joint.RIGHT_ANKLE,
        )
    }
}
