package com.trunks.cameraai.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class CompositionCoachTest {
    private fun thing(l: Float, t: Float, r: Float, b: Float, person: Boolean = false) =
        listOf(Detection(Box(l, t, r, b), if (person) 0 else 41, .9f))

    private fun hint(d: List<Detection> = emptyList(), roll: Float? = 0f, luma: Double = 120.0, shake: Float = 0f) =
        CompositionCoach.advise(Scene(d, roll, luma, shake)).hint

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
    @Test fun `light and shake come first`() {
        assertEquals(Hint.TOO_DARK, hint(roll = 5f, luma = 20.0))
        assertEquals(Hint.HOLD_STILL, hint(luma = 20.0, shake = 2f))
    }

    @Test fun `hint changes only after it is stable`() {
        val s = HintStabilizer(3)
        assertEquals(Hint.GOOD, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.GOOD, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.PAN_LEFT, s.next(Hint.PAN_LEFT))
        assertEquals(Hint.PAN_LEFT, s.next(Hint.GOOD))
    }
}
