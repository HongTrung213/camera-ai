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
 */
class Glance(val place: Place?, val people: Int, val bodies: List<Body> = emptyList(), val aspect: Float = .75f, val front: Boolean = false)

/** @param order the other poses for the same people and place, the best first */
data class Proposal(val idea: Idea, val order: List<Idea>)

/** Picks a pose as soon as it is clear who is in front of the camera, and holds on to it until that changes. */
class Proposer(private val shapes: Map<String, PoseShape>) {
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
            crowd = seen
            if (seen != Crowd.NOBODY) met = true
            // Who picked a pose keeps it while people come and go. Anything else was for the scene that is over.
            if (byHand && now != null) return now
            return propose(glance)
        }
        if (byHand) return if (now != null && met && seen == Crowd.NOBODY && time - freshSince > GONE) propose(glance) else now
        // The place or what the person does may have changed so much that something else suits better.
        val held = now
        val better = held != null && cost(held.idea, glance) >= ideas(glance).minOf { cost(it, glance) } + 1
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
        val pose = now ?: return
        val same = pose.order.filter { it.people == pose.idea.people }
        if (same.size > 1) pick(pose.copy(idea = same[(same.indexOf(pose.idea) + 1) % same.size]))
    }

    /** Starts afresh, as after changing the camera. */
    fun forget() { now = null; byHand = false; met = false; crowd = null; fresh = null; started = null; worseSince = null }

    private fun propose(glance: Glance): Proposal? {
        worseSince = null
        byHand = false
        now = when (Crowd.of(glance.people)) {
            // A drawing for so many would only be in the way.
            Crowd.NOBODY, Crowd.MANY -> null
            else -> ideas(glance).sortedBy { cost(it, glance) + (1 - likeness(it, glance)) * .6f }.let { Proposal(it.first(), it) }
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
        val aside = if (glance.front && !idea.selfie) .7f else 0f
        return people + there + held + near + aside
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

    private companion object {
        const val SOON = 500L
        const val LONG = 2500L
        const val PATIENCE = 2500L
        /** The model may need a while to walk to the spot. */
        const val GONE = 15000L
    }
}

/** Lets the way to a good framing come first and the pose after it, as both at once would be too much to follow. */
class AngleFirst {
    private var since: Long? = null
    private var looked = false

    /** Whether it is the pose's turn. */
    var over = false
        private set

    /**
     * @param stage how far the search for a framing is, or null when there is none
     * @param time in milliseconds
     * @return whether framings have to be looked for anew, because somebody has just come into the picture
     */
    fun next(stage: Stage?, time: Long): Boolean {
        val start = since
        if (start == null) {
            since = time
            over = stage == null
            return !over
        }
        // What was found before somebody came does not count.
        if (stage == Stage.LOOKING || stage == Stage.GUIDING) looked = true
        if (stage == null || looked && stage != Stage.LOOKING && stage != Stage.GUIDING || time - start > ENOUGH) over = true
        return false
    }

    /** There is no pose to wait for. */
    fun forget() { since = null; looked = false; over = false }

    private companion object {
        /** Nobody should have to stand around for longer without a pose. */
        const val ENOUGH = 12_000L
    }
}
