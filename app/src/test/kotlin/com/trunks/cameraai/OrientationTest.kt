package com.trunks.cameraai

import com.trunks.cameraai.imaging.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrientationTest {
    @Test fun `gravity gives the clockwise turn`() {
        assertEquals(0f, rollOf(0f, 9.8f, 0f)!!, .1f)
        // Left side up means the phone was turned clockwise: "up" points along -x.
        assertEquals(90f, rollOf(-9.8f, 0f, 0f)!!, .1f)
        assertEquals(-90f, rollOf(9.8f, 0f, 0f)!!, .1f)
        assertNull(rollOf(0f, .5f, 9.8f))
    }

    @Test fun `boxes map back to the portrait frame`() {
        // The top left corner of a portrait frame ends up top right after a clockwise turn.
        assertEquals(Box(0f, 0f, .2f, .1f), rounded(Box(.9f, 0f, 1f, .2f).turnedBack(1)))
        assertEquals(Box(0f, 0f, .2f, .1f), rounded(Box(.8f, .9f, 1f, 1f).turnedBack(2)))
        assertEquals(Box(0f, 0f, .2f, .1f), rounded(Box(0f, .8f, .1f, 1f).turnedBack(3)))
    }

    private fun rounded(b: Box) = listOf(b.left, b.top, b.right, b.bottom).map { Math.round(it * 1000) / 1000f }.let { Box(it[0], it[1], it[2], it[3]) }

    @Test fun `pitch is zero when upright and down when flat`() {
        assertEquals(0f, pitchOf(0f, 9.8f, 0f)!!, .1f)
        assertEquals(-90f, pitchOf(0f, 0f, 9.8f)!!, .1f)
        assertEquals(null, pitchOf(0f, 0f, 0f))
    }
}
