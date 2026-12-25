package com.trunks.cameraai.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class CompositionCoachTest {
    private fun thing(l: Float, t: Float, r: Float, b: Float, person: Boolean = false) =
        listOf(Detection(Box(l, t, r, b), if (person) 0 else 41, .9f))

    @Test fun `tilt is measured from the nearest side`() {
        assertEquals(5f, CompositionCoach.tiltFromLevel(5f), .01f)
        assertEquals(-4f, CompositionCoach.tiltFromLevel(-94f), .01f)
        assertEquals(.5f, CompositionCoach.tiltFromLevel(90.5f), .01f)
    }

    @Test fun `table under the cup is not the subject`() =
        assertEquals(41, CompositionCoach.pickSubject(thing(.3f, .3f, .7f, .7f) + Detection(Box(0f, 0f, 1f, 1f), 60, .9f))?.classId)

    @Test fun `hint changes only after it is stable`() {
        val s = HintStabilizer(Hint.GOOD, 3)
        assertEquals(Hint.GOOD, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.GOOD, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.PAN_LEFT, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.PAN_LEFT, s.next(Hint.GOOD))
    }

    @Test fun `angle suits the subject`() {
        val face = thing(.3f, .1f, .7f, .8f, true).first()
        assertEquals(Hint.LOWER_TO_EYES, CompositionCoach.angle(face, -40f))
        assertEquals(null, CompositionCoach.angle(face, -5f))
        val cup = thing(.3f, .3f, .7f, .7f).first()
        assertEquals(Hint.LOOK_DOWN, CompositionCoach.angle(cup, 0f))
        assertEquals(null, CompositionCoach.angle(cup, -45f))
        assertEquals(Hint.FROM_ABOVE, CompositionCoach.angle(cup, -70f))
        assertEquals(null, CompositionCoach.angle(cup, -88f))
    }

    @Test fun `focal length suits the subject`() {
        val stops = listOf(15, 23, 35, 50, 75, 120)
        fun suggest(d: List<Detection>, mm: Float, kind: SceneKind) = FocalCoach.suggest(d.first(), kind, mm, stops)
        assertEquals(FocalAdvice(75, FocalReason.FACE_SHAPE), suggest(thing(.1f, .05f, .9f, .99f, true), 23f, SceneKind.PERSON))
        assertEquals(null, suggest(thing(.1f, .05f, .9f, .99f, true), 75f, SceneKind.PERSON))
        assertEquals(FocalAdvice(50, FocalReason.LESS_STRETCH), suggest(thing(.2f, .2f, .8f, .8f), 23f, SceneKind.FOOD))
        assertEquals(FocalAdvice(75, FocalReason.REACH), suggest(thing(.45f, .4f, .55f, .55f, true), 23f, SceneKind.PERSON))
        assertEquals(FocalAdvice(35, FocalReason.ROOM), suggest(thing(0f, 0f, .9f, .9f), 50f, SceneKind.OTHER))
        assertEquals(null, suggest(thing(.45f, .4f, .55f, .55f), 120f, SceneKind.OTHER))
    }
}
