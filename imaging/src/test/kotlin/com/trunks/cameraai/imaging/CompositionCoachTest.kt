package com.trunks.cameraai.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class CompositionCoachTest {
    private fun thing(l: Float, t: Float, r: Float, b: Float, person: Boolean = false) =
        listOf(Detection(Box(l, t, r, b), if (person) 0 else 41, .9f))

    private fun hint(d: List<Detection> = emptyList(), roll: Float? = 0f, luma: Double = 120.0, shake: Float = 0f, pitch: Float? = null) =
        CompositionCoach.advise(Scene(d, roll, luma, shake, pitch)).hint

    @Test fun `centred and level is good`() = assertEquals(Hint.GOOD, hint(thing(.3f, .3f, .7f, .7f)))
    @Test fun `subject on a third is good`() = assertEquals(Hint.GOOD, hint(thing(.18f, .3f, .48f, .7f)))
    @Test fun `subject far right asks to pan right`() = assertEquals(Hint.PAN_RIGHT, hint(thing(.7f, .3f, .98f, .7f)))
    @Test fun `subject far left asks to pan left`() = assertEquals(Hint.PAN_LEFT, hint(thing(.02f, .3f, .3f, .7f)))
    @Test fun `phone turned clockwise asks to turn back`() = assertEquals(Hint.ROTATE_COUNTERCLOCKWISE, hint(roll = 5f))
    @Test fun `sideways and level is good`() = assertEquals(Hint.GOOD, hint(roll = 90.5f))
    @Test fun `sideways and tilted is noticed`() = assertEquals(Hint.ROTATE_CLOCKWISE, hint(roll = -94f))
    @Test fun `lying flat has no tilt`() = assertEquals(Hint.GOOD, hint(roll = null))
    @Test fun `small subject asks to come closer`() = assertEquals(Hint.MOVE_CLOSER, hint(thing(.45f, .45f, .6f, .6f)))
    @Test fun `person cut at both sides asks to step back`() = assertEquals(Hint.MOVE_BACK, hint(thing(0f, .1f, 1f, 1f, true)))
    @Test fun `cut head asks to tilt up`() = assertEquals(Hint.TILT_UP, hint(thing(.3f, 0f, .7f, .9f, true)))
    @Test fun `table under the cup is not the subject`() =
        assertEquals(Hint.GOOD, hint(thing(.3f, .3f, .7f, .7f) + Detection(Box(0f, 0f, 1f, 1f), 60, .9f)))
    @Test fun `light and shake come first`() {
        assertEquals(Hint.TOO_DARK, hint(roll = 5f, luma = 20.0))
        assertEquals(Hint.HOLD_STILL, hint(luma = 20.0, shake = 2f))
    }

    @Test fun `hint changes only after it is stable`() {
        val s = HintStabilizer(Hint.GOOD, 3)
        assertEquals(Hint.GOOD, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.GOOD, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.PAN_LEFT, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.PAN_LEFT, s.next(Hint.GOOD))
    }

    @Test fun `angle suits the subject`() {
        val face = thing(.3f, .1f, .7f, .8f, true)
        assertEquals(Hint.LOWER_TO_EYES, hint(face, pitch = -40f))
        assertEquals(Hint.GOOD, hint(face, pitch = -5f))
        val cup = thing(.3f, .3f, .7f, .7f)
        assertEquals(Hint.LOOK_DOWN, hint(cup, pitch = 0f))
        assertEquals(Hint.GOOD, hint(cup, pitch = -45f))
        assertEquals(Hint.FROM_ABOVE, hint(cup, roll = null, pitch = -70f))
        assertEquals(Hint.GOOD, hint(cup, roll = null, pitch = -88f))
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
