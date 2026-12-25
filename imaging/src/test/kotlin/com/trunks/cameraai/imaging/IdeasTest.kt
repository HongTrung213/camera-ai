package com.trunks.cameraai.imaging

import java.io.File
import kotlin.math.atan
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class IdeasTest {
    companion object {
        private val models = File(System.getProperty("models"))
        private val shapes = PoseShape.parse(File(models, "poses.txt").readText()).associateBy { it.id }

        @BeforeClass @JvmStatic
        fun load() = nu.pattern.OpenCV.loadLocally()
    }

    private val Idea.shape get() = shapes.getValue(pose)

    /** What a camera sees of [figures], held at [eye] body heights, [metres] away and pointing [pitch] degrees up. */
    private fun view(figures: List<Figure>, eye: Float, metres: Float, pitch: Float, mm: Float, turn: Float = 0f, tilt: Float = 0f): View {
        val bodies = figures.map { f ->
            Body(
                f.joints.mapValues { (_, spot) ->
                    val up = Math.toDegrees(atan(((spot.y - eye) * Surveyor.PERSON / metres).toDouble())) - pitch
                    val side = Math.toDegrees(atan(((spot.x + f.dx) * Surveyor.PERSON / metres).toDouble())) - turn
                    Spot(.5f + tan(Math.toRadians(side)).toFloat() * mm / Surveyor.LONG_SIDE / .75f, .5f - tan(Math.toRadians(up)).toFloat() * mm / Surveyor.LONG_SIDE)
                }.filterValues { it.x in 0f..1f && it.y in 0f..1f },
            )
        }
        return View(bodies.filter { it.at.isNotEmpty() }, .75f, mm, Surveyor.LONG_SIDE, pitch, tilt)
    }

    /** The slant that puts the shoulders where the drawing has them. */
    private fun slant(coach: IdeaCoach) = coach.shape.let { s ->
        val height = s.figures.first().joints.getValue(Joint.LEFT_SHOULDER).y
        val there = atan((height - coach.eye) * Surveyor.PERSON / coach.metres)
        val wanted = atan((.5f - (s.ground - height * s.height)) * Surveyor.LONG_SIDE / coach.idea.mm)
        Math.toDegrees((there - wanted).toDouble()).toFloat()
    }

    @Test fun `every idea has a drawing that fits the picture`() {
        assertEquals(Ideas.ALL.map { it.pose }.toSet(), shapes.keys)
        for (idea in Ideas.ALL) for (aspect in listOf(9 / 20f, 9 / 16f, .75f, 1f, 4 / 3f)) {
            val shape = idea.shape
            assertEquals(idea.people, shape.figures.size)
            val placing = shape.place(aspect)
            val heads = shape.figures.map { placing.at(it.joints.getValue(Joint.HEAD), it.dx) }
            assertTrue("${idea.pose} at $aspect: $heads", heads.all { it.x in .08f..0.92f && it.y in .08f..0.9f })
        }
    }

    @Test fun `tells where the camera is`() {
        val figure = shapes.getValue("pocket").figures
        for (eye in listOf(.28f, .53f, .9f)) for (metres in listOf(1.8f, 3.2f, 5f)) for (pitch in listOf(-8f, 0f, 6f)) {
            val body = view(figure, eye, metres, pitch, 23f).bodies.first()
            val stand = Surveyor.locate(body, Surveyor.UPRIGHT, pitch, 23f, Surveyor.LONG_SIDE)!!
            assertEquals(eye, stand.eye, .04f)
            assertEquals(metres, stand.metres, metres * .06f)
        }
    }

    @Test fun `is content at the right spot with every idea`() {
        for (idea in Ideas.ALL) {
            val coach = IdeaCoach(idea, idea.shape)
            val seen = view(idea.shape.figures, coach.eye, coach.metres, slant(coach), idea.mm.toFloat())
            val said = coach.next(seen)
            assertEquals("${idea.pose} $said", Say.READY, said.say)
        }
    }

    @Test fun `leads step by step`() {
        val idea = Ideas.ALL.first { it.pose == "hip" }
        val coach = IdeaCoach(idea, idea.shape)
        val pose = idea.shape.figures
        val other = shapes.getValue("open").figures
        fun say(figures: List<Figure>, eye: Float, metres: Float, pitch: Float, mm: Float = 50f, turn: Float = 0f) = coach.next(view(figures, eye, metres, pitch, mm, turn))
        assertEquals(Say.COME_IN, coach.next(View(emptyList(), .75f, 50f, Surveyor.LONG_SIDE, 0f, 0f)).say)
        // From eye level and too near, as most people start.
        assertEquals(Say.LOWER, say(pose, .93f, coach.metres, -4f).say)
        say(pose, .53f, 1.5f, 0f, 23f).let { assertEquals(Say.STEP_BACK, it.say); assertEquals(coach.metres - 1.5f, it.amount, .2f) }
        say(pose, .53f, coach.metres, slant(coach), 23f).let { assertEquals(Say.USE_LENS, it.say); assertEquals(50f, it.amount, 5f) }
        assertEquals(Say.TURN_RIGHT, say(pose, .53f, coach.metres, slant(coach), turn = -7f).say)
        assertEquals(Say.COPY_POSE, say(other, .53f, coach.metres, slant(coach)).say)
        assertEquals(Say.READY, say(pose, .53f, coach.metres, slant(coach)).say)
        // A mirrored pose is as good.
        assertEquals(Say.READY, IdeaCoach(idea, idea.shape, true).next(view(pose, .53f, coach.metres, slant(coach), 50f)).say)
    }

    @Test fun `asks to sit down first and for a second person`() {
        val sit = Ideas.ALL.first { it.pose == "ground" }
        assertEquals(Say.COPY_POSE, IdeaCoach(sit, sit.shape).next(view(shapes.getValue("pocket").figures, .9f, 3f, 0f, 23f)).say)
        val pair = Ideas.ALL.first { it.people == 2 }
        assertEquals(Say.SECOND_PERSON, IdeaCoach(pair, pair.shape).next(view(shapes.getValue("pocket").figures, .5f, 3f, 0f, 50f)).say)
    }

    @Test fun `suggests what suits the place`() {
        assertTrue(Ideas.suggest(Place.CAFE, 1, false).take(2).all { Place.CAFE in it.places })
        assertTrue(Ideas.suggest(Place.SEA, 2, false).first().people == 2)
        assertTrue(Ideas.suggest(Place.SEA, 1, false).first().people == 1)
        assertTrue(Ideas.suggest(null, 0, true).first().selfie)
        assertEquals(Ideas.ALL.count { !it.selfie }, Ideas.suggest(null, 0, false).size)
    }

    private fun goals(id: SkillId) = when (id) {
        SkillId.FOOD -> listOf(Goal(Wanted.TABLE, -60f..-30f), Goal(Wanted.TABLE, -90f..-76f))
        SkillId.PRODUCT -> listOf(Goal(Wanted.ANY, -34f..-10f))
        else -> listOf(Goal(Wanted.NOTHING, -10f..10f))
    }

    private fun people(vararg poses: String) = view(poses.flatMap { shapes.getValue(it).figures }, .9f, 4f, -8f, 23f).bodies

    /** Shows [glance] for some time, in steps like those of the camera. */
    private fun Proposer.watch(glance: Glance, from: Long, millis: Long): Proposal? { for (t in from..from + millis step 100) next(glance, t); return now }

    @Test fun `proposes a pose as soon as somebody is there`() {
        val it = Proposer(shapes, ::goals)
        val empty = Glance(Place.SEA, 0)
        val one = Glance(Place.SEA, 1, people("pocket"))
        assertEquals(SkillId.LANDSCAPE, (it.watch(empty, 0, 1000) as Proposal.Way).id)
        val pose = it.watch(one, 1100, 600) as Proposal.Pose
        assertTrue("$pose", Place.SEA in pose.idea.places && pose.idea.people == 1)
        // Missed for a second: nothing changes. Gone for good: back to the view.
        assertEquals(pose, it.watch(empty, 1800, 1000))
        assertEquals(pose, it.watch(one, 2900, 1000))
        assertTrue(it.watch(empty, 4000, 3000) is Proposal.Way)
        val pair = it.watch(Glance(Place.SEA, 2, people("face2")), 7100, 600) as Proposal.Pose
        assertEquals(2, pair.idea.people)
        assertTrue(it.watch(Glance(Place.SEA, 5), 7800, 3000).let { p -> p is Proposal.Way && p.id == SkillId.GROUP })
    }

    @Test fun `poses suit whether the person sits`() {
        fun pose(place: Place?, front: Boolean, vararg who: String) = (Proposer(shapes, ::goals).watch(Glance(place, people(*who).size, people(*who), front = front), 0, 3500) as Proposal.Pose).idea.pose
        assertTrue(pose(Place.STREET, false, "crouch") in setOf("steps", "crouch"))
        assertTrue(pose(Place.STREET, false, "pocket") !in setOf("steps", "crouch"))
        val face = Body(mapOf(Joint.HEAD to Spot(.5f, .35f), Joint.LEFT_SHOULDER to Spot(.3f, .65f), Joint.RIGHT_SHOULDER to Spot(.7f, .65f)))
        assertEquals("jaw", (Proposer(shapes, ::goals).watch(Glance(Place.SEA, 1, listOf(face)), 0, 1000) as Proposal.Pose).idea.pose)
        assertEquals("three", pose(Place.HOME, false, "three"))
        assertEquals("selfie", pose(null, true, "pocket"))
        assertEquals("selfie2", pose(Place.SEA, true, "face2"))
    }

    @Test fun `leaves the choice to the user`() {
        val it = Proposer(shapes, ::goals)
        val empty = Glance(Place.STREET, 0)
        val one = Glance(Place.STREET, 1, people("pocket"))
        val first = it.watch(one, 0, 1000) as Proposal.Pose
        it.another()
        val second = it.watch(one, 1100, 5000) as Proposal.Pose
        assertTrue(second.idea != first.idea && second.idea.people == 1 && it.byHand)
        // The model walks over to the spot.
        assertEquals(second, it.watch(empty, 6200, 6000))
        assertTrue(it.watch(empty, 12300, 14000) !is Proposal.Pose)
        // Tapped away: quiet until the scene is another one.
        it.watch(one, 27000, 1000)
        it.pick(null)
        assertNull(it.watch(one, 28100, 9000))
        assertTrue(it.watch(empty, 37200, 3000) is Proposal.Way)
        // Chosen before anybody is there.
        val own = Proposal.Pose(Ideas.ALL.first { i -> i.pose == "wall" }, Ideas.ALL)
        it.pick(own)
        assertEquals(own, it.watch(empty, 40300, 30000))
        assertEquals(own, it.watch(one, 70400, 5000))
    }

    @Test fun `asks for food only when there is some`() {
        val cup = Detection(Box(.3f, .3f, .6f, .6f), 41, .9f)
        assertEquals(SkillId.BUILDING, (Proposer(shapes, ::goals).watch(Glance(Place.CAFE, 0, pitch = -40f), 0, 3000) as Proposal.Way).id)
        assertNull(Proposer(shapes, ::goals).watch(Glance(null, 0), 0, 3000))
        assertEquals(Proposal.Way(SkillId.FOOD, 0), Proposer(shapes, ::goals).watch(Glance(Place.CAFE, 0, pitch = -40f, found = listOf(cup)), 0, 3000))
        // Whoever goes over to another good angle is helped there.
        val it = Proposer(shapes, ::goals)
        it.watch(Glance(Place.CAFE, 0, pitch = -40f, found = listOf(cup)), 0, 1000)
        assertEquals(Proposal.Way(SkillId.FOOD, 1), it.watch(Glance(Place.CAFE, 0, pitch = -85f, found = listOf(cup)), 1100, 3000))
    }

    @Test fun `finds the joints of a person`() = BodyReader(File(models, "body.onnx").readBytes()).use { reader ->
        val photo = ImagingTest.sample("astronaut")
        val person = ImagingTest.detector().use { d -> d.detect(photo).first { it.isPerson }.box }
        val body = reader.read(photo, person).also { println("astronaut $it") }
        val head = body[Joint.HEAD]!!
        assertTrue(head.x in .38f..0.5f && head.y in .15f..0.32f)
        assertTrue(body[Joint.LEFT_SHOULDER]!!.x < head.x && body[Joint.RIGHT_SHOULDER]!!.x > head.x)
        // The picture ends above the knees.
        assertNull(body[Joint.LEFT_ANKLE])
    }

    @Test fun `recognises a cafe table`() = PlaceReader(File(models, "place.onnx").readBytes(), File(models, "place_words.bin").readBytes()).use { reader ->
        val likely = reader.read(ImagingTest.sample("coffee"))
        assertEquals(1f, likely.sum(), .001f)
        assertEquals(Place.CAFE, Place.entries.maxBy { likely[it.ordinal] })
        assertNotNull(PlaceMemory().next(likely))
        Unit
    }
}
