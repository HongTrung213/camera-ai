package com.trunks.cameraai.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class SkillCoachTest {
    private fun person(l: Float, t: Float, r: Float, b: Float) = Detection(Box(l, t, r, b), 0, .9f)
    private val goal = Goal(Wanted.PERSON, -15f..10f, Box(.15f, .2f, .65f, 1f))

    private fun hint(vararg d: Detection, pitch: Float? = 0f, roll: Float? = 0f, goal: Goal = this.goal, aspect: Float = .75f) =
        SkillCoach.teach(goal, Scene(d.toList(), roll, 120.0, 0f, pitch), aspect).hint

    @Test fun `goes through level, angle, size and place`() {
        val right = person(.15f, .2f, .65f, 1f)
        assertEquals(Hint.GOOD, hint(right))
        assertEquals(Hint.ROTATE_COUNTERCLOCKWISE, hint(right, roll = 6f, pitch = -40f))
        assertEquals(Hint.POINT_HIGHER, hint(right, pitch = -40f))
        assertEquals(Hint.POINT_LOWER, hint(right, pitch = 30f))
        assertEquals(Hint.FIND_SUBJECT, hint())
        assertEquals(Hint.MOVE_CLOSER, hint(person(.35f, .5f, .5f, .8f)))
        assertEquals(Hint.MOVE_BACK, hint(person(0f, 0f, 1f, 1f)))
        assertEquals(Hint.TILT_UP, hint(person(.15f, 0f, .65f, .8f)))
    }

    @Test fun `subject may stand on the other side`() {
        assertEquals(Hint.GOOD, hint(person(.35f, .2f, .85f, 1f)))
        assertEquals(.6f, SkillCoach.teach(goal, Scene(listOf(person(.35f, .2f, .85f, 1f)), 0f, 120.0)).frame!!.centerX, .01f)
    }

    @Test fun `frame gets narrower in a wide picture`() = assertEquals(Hint.GOOD, hint(person(.26f, .2f, .54f, 1f), aspect = 4 / 3f))

    @Test fun `unknown pitch and missing subject do not block a landscape`() = assertEquals(Hint.GOOD, hint(pitch = null, goal = Goal(Wanted.NOTHING, -10f..10f)))

    @Test fun `suggests by who is in the picture`() {
        fun s(vararg d: Detection) = SkillCoach.suggest(SceneKind.PERSON, d.toList())
        assertEquals(SkillId.PORTRAIT, s(person(.2f, .2f, .8f, 1f)))
        assertEquals(SkillId.FULL_BODY, s(person(.35f, .1f, .65f, .95f)))
        assertEquals(SkillId.GROUP, s(person(.1f, .2f, .4f, .9f), person(.5f, .2f, .8f, .9f)))
        assertEquals(SkillId.PORTRAIT, s(person(.2f, .2f, .8f, 1f), person(.9f, .4f, .97f, .6f)))
        assertEquals(null, SkillCoach.suggest(SceneKind.OTHER, emptyList()))
    }

    @Test fun `picks the angle for the dish unless the phone is held for one already`() {
        val goals = listOf(Goal(Wanted.TABLE, -60f..-30f), Goal(Wanted.TABLE, -90f..-76f), Goal(Wanted.TABLE, -14f..6f))
        fun best(classId: Int, pitch: Float?) = SkillCoach.bestAngle(SkillId.FOOD, goals, listOf(Detection(Box(.2f, .2f, .8f, .8f), classId, .9f)), pitch)
        assertEquals(1, best(53, -68f))
        assertEquals(2, best(55, -22f))
        assertEquals(0, best(45, -25f))
        assertEquals(0, best(53, -45f))
        assertEquals(0, best(53, null))
    }
}
