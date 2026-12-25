package com.trunks.cameraai.imaging

/** How many people the photo is about, as far as it matters for the pose. */
enum class Crowd {
    NOBODY, ONE, TWO, THREE, MANY;

    companion object { fun of(people: Int) = entries[people.coerceIn(0, 4)] }
}

/**
 * What the picture shows at the moment.
 *
 * @param bodies the largest people first
 * @param pitch where the camera points, 0 is level
 * @param skill the kind of picture it looks like
 */
class Glance(
    val place: Place?, val people: Int, val bodies: List<Body> = emptyList(), val aspect: Float = .75f, val pitch: Float? = null, val front: Boolean = false,
    val skill: SkillId? = null, val found: List<Detection> = emptyList(),
)

/** What to do now: strike a pose, or without people hold the camera in one of the ways of a skill. */
sealed interface Proposal {
    /** @param order the other poses for the same people and place, the best first */
    data class Pose(val idea: Idea, val order: List<Idea>) : Proposal
    data class Way(val id: SkillId, val number: Int) : Proposal
}

/**
 * Picks a pose or an angle as soon as it is clear what is in front of the camera, and holds on to it until that changes.
 *
 * @param goals the ways of taking each kind of picture
 */
class Proposer(private val shapes: Map<String, PoseShape>, private val goals: (SkillId) -> List<Goal>) {
    var now: Proposal? = null
        private set
    /** Who the present proposal is for. */
    var crowd: Crowd? = null
        private set

    /** Whether the user chose [now], or chose to have nothing. */
    var byHand = false
        private set
    /** Whether people were there since the user chose. */
    private var met = false

    private val sits = shapes.mapValues { (_, shape) -> Surveyor.isStanding(Body(shape.figures.first().joints.mapValues { Spot(it.value.x, 1 - it.value.y) })) == false }
    private var fresh: Crowd? = null
    private var freshSince = 0L
    private var started: Long? = null
    private var worseSince: Long? = null

    /** @param time in milliseconds */
    fun next(glance: Glance, time: Long): Proposal? {
        val start = started ?: time.also { started = it }
        val seen = Crowd.of(glance.people)
        if (seen != fresh) { fresh = seen; freshSince = time }
        // Somebody who appears is worth a word at once; somebody who is missed for a moment has not left.
        val wait = if (crowd == null || crowd == Crowd.NOBODY) SOON else LONG
        if (seen != crowd) {
            // Without the place the pose would be a guess, so give it a moment.
            if (time - freshSince < wait || glance.place == null && time - start < PATIENCE) return now
            val before = crowd
            crowd = seen
            if (seen != Crowd.NOBODY) met = true
            // Who picked a pose keeps it while people come and go. Anything else was for the scene that is over.
            if (byHand && (now is Proposal.Pose || now != null && before == null)) return now
            return propose(glance)
        }
        if (byHand) return if (now is Proposal.Pose && met && seen == Crowd.NOBODY && time - freshSince > GONE) propose(glance) else now
        // The place or what the person does may have changed so much that something else suits better.
        val held = now
        val better = when (held) {
            is Proposal.Pose -> cost(held.idea, glance) >= ideas(glance).minOf { cost(it, glance) } + 1
            is Proposal.Way -> way(glance).let { it != null && it != held && (it.id != held.id || !fits(held, glance)) }
            null -> way(glance) != null && seen == Crowd.NOBODY
        }
        if (!better) worseSince = null else if (time - (worseSince ?: time.also { worseSince = it }) >= LONG) return propose(glance)
        return now
    }

    /** The user's own choice, or null to be left alone until other people or things come into the picture. */
    fun pick(own: Proposal?) {
        now = own
        byHand = true
        met = crowd != null && crowd != Crowd.NOBODY
        worseSince = null
    }

    /** The next pose for the same number of people. */
    fun another() {
        val pose = now as? Proposal.Pose ?: return
        val same = pose.order.filter { it.people == pose.idea.people }
        if (same.size > 1) pick(pose.copy(idea = same[(same.indexOf(pose.idea) + 1) % same.size]))
    }

    /** Starts afresh, as after changing the camera. */
    fun forget() { now = null; byHand = false; met = false; crowd = null; fresh = null; started = null; worseSince = null }

    private fun propose(glance: Glance): Proposal? {
        worseSince = null
        byHand = false
        now = when (Crowd.of(glance.people)) {
            Crowd.NOBODY -> way(glance)
            // A drawing for so many would only be in the way.
            Crowd.MANY -> if (glance.front) null else Proposal.Way(SkillId.GROUP, 0)
            else -> ideas(glance).sortedBy { cost(it, glance) + (1 - likeness(it, glance)) * .6f }.let { Proposal.Pose(it.first(), it) }
        }
        return now
    }

    private fun ideas(glance: Glance) = Ideas.ALL.filter { it.selfie == glance.front || glance.front && it.pose in Ideas.CLOSE }

    /** How badly an idea suits; one that needs nothing changed but the pose is below 1. */
    fun cost(idea: Idea, glance: Glance): Float {
        val people = if (idea.people == glance.people.coerceIn(1, 3)) 0f else 4f
        val place = glance.place
        val there = if (idea.selfie) 0f else if (place == null) (if (idea.places.isEmpty() || idea.pose in Ideas.ANYWHERE) 0f else 1f) else if (place in idea.places) 0f else if (idea.places.isEmpty()) .9f else 2f
        val stands = glance.bodies.firstOrNull()?.let(Surveyor::isStanding)
        // Someone who sits can stay so when the picture ends above the legs.
        val legs = shapes.getValue(idea.pose).ground <= 1
        val held = if (stands != null && sits.getValue(idea.pose) == stands && (stands || legs)) 1.5f else 0f
        // Someone who fills the picture would have to be photographed from much farther away.
        val near = if (!idea.selfie && legs && glance.bodies.firstOrNull()?.let(::fills) == true) 1f else 0f
        return people + there + held + near
    }

    /** Whether the whole of a person would not fit into the picture, by the distance from the face to the shoulders. */
    private fun fills(body: Body): Boolean {
        val head = body[Joint.HEAD] ?: return false
        val shoulders = body.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER) ?: return false
        return shoulders.y - head.y > .12f
    }

    /** How near the people are to the pose already, so that the easiest of several good ones comes first. */
    private fun likeness(idea: Idea, glance: Glance): Float {
        val shape = shapes.getValue(idea.pose)
        if (glance.bodies.size < shape.figures.size) return 0f
        return IdeaCoach(idea, shape).likeness(glance.bodies, glance.aspect) ?: 0f
    }

    private fun way(glance: Glance): Proposal.Way? {
        if (glance.front) return null
        val fromPicture = glance.skill?.takeIf { it !in PEOPLE }
        val usual = when (glance.place) {
            null -> emptyList()
            // A room without anything special in it is best taken like a building, straight and even.
            in INDOORS -> Ideas.views(glance.place) - SkillId.PLANT + SkillId.BUILDING
            else -> Ideas.views(glance.place)
        }
        val id = (listOfNotNull(fromPicture) + usual).firstOrNull { id ->
            goals(id).all { goal -> goal.wanted == Wanted.NOTHING || SkillCoach.find(glance.found, goal.wanted) != null }
        } ?: return null
        return Proposal.Way(id, SkillCoach.bestAngle(id, goals(id), glance.found, glance.pitch))
    }

    private fun fits(way: Proposal.Way, glance: Glance): Boolean = goals(way.id)[way.number].pitch?.let { glance.pitch == null || glance.pitch in it.start - 6..it.endInclusive + 6 } ?: true

    private companion object {
        val PEOPLE = setOf(SkillId.PORTRAIT, SkillId.FULL_BODY, SkillId.GROUP, SkillId.KIDS)
        val INDOORS = setOf(Place.CAFE, Place.HOME, Place.WINDOW, Place.WALL)
        const val SOON = 500L
        const val LONG = 2500L
        const val PATIENCE = 2500L
        /** The model may need a while to walk to the spot. */
        const val GONE = 15000L
    }
}
