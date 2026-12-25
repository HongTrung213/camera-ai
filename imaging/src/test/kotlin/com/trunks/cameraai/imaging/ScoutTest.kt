package com.trunks.cameraai.imaging

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

class ScoutTest {
    companion object {
        @BeforeClass @JvmStatic fun load() = nu.pattern.OpenCV.loadLocally()
    }

    private fun Scout.even() = choose(FloatArray(parts.size) { 3f })
    private fun person(l: Float, t: Float, r: Float, b: Float) = Detection(Box(l, t, r, b), 0, .9f)

    @Test fun `each idea is offered once and does what it says`() {
        val thing = Box(.55f, .5f, .75f, .7f)
        val shots = Scout(emptyList(), thing, Lay(null)).even()
        assertTrue("$shots", shots.size >= 2)
        assertEquals(shots.size, shots.map { it.why }.distinct().size)
        for ((box, why) in shots) {
            val x = (thing.centerX - box.left) / box.width
            when (why) {
                Better.CENTRED -> assertEquals(.5f, x, .07f)
                Better.THIRD -> assertEquals(1 / 6f, abs(x - .5f), .07f)
                else -> assertEquals(Better.CLOSER, why)
            }
        }
        for (a in shots) for (b in shots) if (a !== b) assertTrue(a.box.iou(b.box) <= .72f)
    }

    @Test fun `nothing is cut that was whole`() {
        val scout = Scout(listOf(person(.3f, .2f, .45f, .8f), person(.5f, .25f, .66f, .82f)), null, Lay(null))
        assertEquals(.3f, scout.subject!!.left, 0f)
        assertEquals(.66f, scout.subject!!.right, 0f)
        for (part in scout.parts) assertTrue("$part", part.left < .3f && part.right > .66f && part.top < .2f && part.bottom > .82f)
    }

    @Test fun `one person may be cut at the hips but keeps the head`() {
        val one = person(.4f, .15f, .6f, .9f)
        val parts = Scout(listOf(one), null, Lay(null)).parts
        assertTrue(parts.any { it.bottom < .65f })
        assertTrue(parts.all { it.top < .15f })
        assertTrue("never at the knees or the feet", parts.none { it.bottom in .62f..0.9f })
    }

    @Test fun `a view gets its horizon on a third`() {
        val scout = Scout(emptyList(), null, Lay(.5f))
        val shots = scout.choose(FloatArray(scout.parts.size) { if (it == 0) 3f else 3.5f })
        assertTrue(shots.isNotEmpty())
        for ((box, why) in shots) assertEquals(if (why == Better.LESS_SKY) 1 / 3f else 2 / 3f, (.5f - box.top) / box.height, .05f)
        assertTrue("a good one stays as it is", Scout(emptyList(), null, Lay(1 / 3f)).parts.none { abs((1 / 3f - it.top) / it.height - 1 / 3f) < .02f && it.width < 1 })
    }

    @Test fun `turns the camera towards something at the side`() {
        val shots = Scout(emptyList(), Box(.7f, .4f, .98f, .7f), Lay(null)).choose(FloatArray(400) { if (it == 0) 5f else 2f })
        assertEquals(listOf(Better.THIRD, Better.CENTRED), shots.map { it.why })
        assertTrue(shots.all { it.box.right > 1f && it.box.width in .99f..1.01f })
        assertTrue("in the middle is fine", Scout(emptyList(), Box(.35f, .35f, .65f, .65f), Lay(null)).choose(FloatArray(400) { if (it == 0) 5f else 2f }).isEmpty())
    }

    @Test fun `people come before what is more striking`() {
        val balloon = Box(.1f, .1f, .5f, .5f)
        assertEquals(.6f, Scout(listOf(person(.6f, .3f, .8f, .9f)), balloon, Lay(null)).subject!!.left, 0f)
        assertEquals(balloon, Scout(listOf(Detection(Box(.7f, .7f, .85f, .85f), 41, .5f)), balloon, Lay(null)).subject)
    }

    @Test fun `finds the horizon and what stands out`() {
        val view = Mat(480, 640, CvType.CV_8UC3, Scalar(150.0, 190.0, 240.0))
        view.submat(300, 480, 0, 640).setTo(Scalar(60.0, 90.0, 40.0))
        assertEquals(300 / 480f, Lay.of(view).horizon!!, .03f)
        assertTrue("the plain halves count for little", Lay.of(view).fullness(Box(0f, .5f, 1f, .75f)) > 1.5f)
        view.setTo(Scalar(150.0, 190.0, 240.0))
        assertNull(Lay.of(view).horizon)
        SubjectFinder(File(System.getProperty("models"), "subject.onnx").readBytes()).use { finder ->
            assertNull(finder.find(view))
            val red = Mat(480, 640, CvType.CV_8UC3, Scalar(200.0, 205.0, 200.0))
            Imgproc.circle(red, org.opencv.core.Point(420.0, 200.0), 70, Scalar(210.0, 30.0, 30.0), -1)
            val box = finder.find(red)
            assertNotNull(box)
            assertEquals(420 / 640f, box!!.centerX, .03f)
            assertEquals(200 / 480f, box.centerY, .03f)
        }
    }
}
