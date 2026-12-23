package com.trunks.cameraai.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMathTest {
    // One camera that hides three lenses, the usual way phones offer them.
    private val joined = Lens("0", 23f, listOf(15f, 23f, 75f), .6f, 30f)
    private val main = Lens("0", 23f, listOf(23f), 1f, 10f)
    private val tele = Lens("2", 75f, listOf(75f), 1f, 10f)
    private val wide = Lens("3", 15f, listOf(15f), 1f, 10f)

    @Test fun `offers the real lenses and the classic lengths between them`() {
        assertEquals(listOf(15, 23, 35, 50, 75, 90, 120), Optics.stops(listOf(joined)))
        assertEquals(listOf(15, 23, 35, 50, 75, 90, 120), Optics.stops(listOf(main, tele, wide)))
        assertEquals(listOf(23, 35, 50), Optics.stops(listOf(main)))
    }

    @Test fun `picks the lens that crops least`() {
        assertEquals(LensChoice("0", 35 / 23f), Optics.choose(listOf(joined), 35f))
        assertEquals(LensChoice("0", 50 / 23f), Optics.choose(listOf(main, tele, wide), 50f))
        assertEquals(LensChoice("2", 1.2f), Optics.choose(listOf(main, tele, wide), 90f))
        assertEquals(LensChoice("3", 1f), Optics.choose(listOf(main, tele, wide), 15f))
        // The joined camera reaches the same lens, so there is no need to switch cameras.
        assertEquals("0", Optics.choose(listOf(joined, tele, wide), 75f)!!.cameraId)
        assertEquals("0", Optics.choose(listOf(tele, joined), 15f)!!.cameraId)
    }

    @Test fun `zoom scale of a phone with three lenses`() {
        for (lenses in listOf(listOf(joined), listOf(main, tele, wide))) {
            val z = ZoomScale.of(lenses)!!
            assertEquals(listOf("0.6", "1", "2", "3.2", "5"), z.quick.map(z::label))
            assertEquals(75f, z.settle(76f), .01f)
            assertEquals(60f, z.settle(60f), .01f)
        }
        assertNull(ZoomScale.of(emptyList()))
    }

    @Test fun `equivalent focal length`() = assertEquals(23f, Optics.equivalentMm(6.8f, 10.24f, 7.68f), .3f)

    @Test fun `fixing one exposure value keeps the brightness`() {
        val metered = Exposure(200, ExposureScale.SECOND / 100)
        val iso = 50..6400
        val time = 100_000L..ExposureScale.SECOND
        assertNull(ExposureScale.resolve(null, null, metered, iso, time))
        assertEquals(Exposure(100, ExposureScale.SECOND / 50), ExposureScale.resolve(100, null, metered, iso, time))
        assertEquals(Exposure(800, ExposureScale.SECOND / 400), ExposureScale.resolve(null, ExposureScale.SECOND / 400, metered, iso, time))
        assertEquals(6400, ExposureScale.resolve(null, 100_000L, metered, iso, time)!!.iso)
    }

    @Test fun `shutter labels`() {
        assertEquals("1/125", ExposureScale.label(ExposureScale.SECOND / 125))
        assertEquals("2s", ExposureScale.label(2 * ExposureScale.SECOND))
        assertEquals("1/2", ExposureScale.label(ExposureScale.SECOND / 2))
    }

    @Test fun `takes each page once`() {
        val trigger = SteadyTrigger(3)
        val page = Quad.INSET
        val shots = List(20) { trigger.next(page) }
        assertEquals(1, shots.count { it })
        assertFalse(shots[2])
        trigger.next(null)
        assertTrue(List(5) { trigger.next(page) }.any { it })
    }

    @Test fun `light meter settles on the right exposure`() {
        // A picture two stops too dark at the start, for a pretend camera whose picture follows the usual curve.
        var now = Exposure(100, ExposureScale.SECOND / 100)
        val right = 400.0
        repeat(20) {
            val luma = 110 * Math.pow(now.iso / right, 1 / 2.2)
            now = LightMeter.follow(now, fixesIso = false, LightMeter.stopsOff(luma, 110.0), 50..6400, 1000L..ExposureScale.SECOND)
        }
        assertEquals(right, now.iso.toDouble(), 50.0)
        assertEquals(ExposureScale.SECOND / 100, now.shutterNs)
    }
}
