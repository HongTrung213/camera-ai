package com.trunks.cameraai.imaging

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

class DirectorTest {
    companion object {
        @BeforeClass @JvmStatic fun load() = nu.pattern.OpenCV.loadLocally()

        private val scene by lazy { ImagingTest.sample("coffee") }

        private fun composer() = System.getProperty("models").let { Composer(File(it, "frame_body.onnx").readBytes(), File(it, "frame_head.onnx").readBytes()) }
    }

    /** What a camera sees that points at a spot of the photo, all in parts of its width. */
    private fun view(x: Double, y: Double, width: Double): Mat {
        val w = width * scene.cols()
        val s = 640 / w
        val m = Mat(2, 3, CvType.CV_64F)
        m.put(0, 0, s, 0.0, -(x * scene.cols() - w / 2) * s, 0.0, s, -(y * scene.cols() - w * 3 / 8) * s)
        return Mat().also { Imgproc.warpAffine(scene, it, m, Size(640.0, 480.0)); m.release() }
    }

    /** Likes one part best. */
    private fun fond(of: Box): (Mat, List<Box>) -> FloatArray = { _, parts -> FloatArray(parts.size) { 3f + if (parts[it].iou(of) > .8f) parts[it].iou(of) else 0f } }

    @Test fun `leads to the picked framing and stays there`() {
        val wanted = Framer.PARTS.first { it.width > .75f && it.width < .77f && it.left > .2f && it.top > .2f }
        val director = Director(fond(wanted))
        var x = .42; var y = .3; var width = .6; var now = 0L
        val said = ArrayList<Hint>()
        var last = director.next(view(x, y, width), emptyList(), .1f, now)
        assertEquals(Stage.LOOKING, last.stage)
        repeat(90) {
            now += 70
            if (last.stage == Stage.CHOOSING) {
                // Nothing on the picture before the user has picked one.
                assertNull(last.target)
                director.pick(0, now)
            }
            last = director.next(view(x, y, width), emptyList(), .1f, now)
            if (said.lastOrNull() != last.hint) said += last.hint
            last.target?.let {
                x += (it.centerX - .5f) * width * .2
                y += (it.centerY - .5f) * width * .75 * .2
                if (last.centred && last.zoom > 1.05f) width *= .97
            }
        }
        assertEquals(Stage.READY, last.stage)
        assertEquals(Hint.GOOD, said.last())
        // It arrived where the wanted part was, and said few things on the way.
        assertEquals(.42 + (wanted.centerX - .5) * .6, x, .04)
        assertEquals(.6 * wanted.width, width, .06)
        assertTrue("$said", said.size <= 6)
    }

    @Test fun `waits while the camera moves and starts anew when it turns away`() {
        val director = Director { _, parts -> FloatArray(parts.size) { 3f } }
        for (t in 0L..1000L step 100) assertEquals(Stage.LOOKING, director.next(view(.3, .3, .5), emptyList(), 1.5f, t).stage)
        for (t in 1100L..1600L step 100) director.next(view(.3, .3, .5), emptyList(), .1f, t)
        assertEquals(Stage.READY, director.next(view(.3, .3, .5), emptyList(), .1f, 1700).stage)
        assertEquals(Stage.READY, director.next(view(.31, .3, .5), emptyList(), .1f, 1800).stage)
        for (i in 1..6) director.next(view(.31 + i * .03, .3, .5), emptyList(), .8f, 1800L + i * 70)
        assertEquals(Hint.SEARCHING, director.next(view(.5, .3, .5), emptyList(), .8f, 2300).hint)
    }

    @Test fun `a bare wall is not a good picture`() {
        val director = Director { _, parts -> FloatArray(parts.size) { 3f } }
        val wall = Mat(480, 640, CvType.CV_8UC3, Scalar(180.0, 175.0, 170.0))
        director.next(wall, emptyList(), 0f, 0)
        assertEquals(Hint.NOTHING_HERE, director.next(wall, emptyList(), 0f, 500).hint)
    }

    @Test fun `another framing can be chosen`() {
        val a = Framer.PARTS.first { it.width < .7f }
        val b = Framer.PARTS.last()
        val director = Director { m, parts -> val x = fond(a)(m, parts); val y = fond(b)(m, parts); FloatArray(parts.size) { maxOf(x[it], y[it] - .1f) } }
        director.next(view(.4, .3, .6), emptyList(), 0f, 0)
        val first = director.next(view(.4, .3, .6), emptyList(), 0f, 500)
        assertEquals(Stage.CHOOSING, first.stage)
        assertTrue("${first.options}", first.options.size in 2..3 && first.reasons.size == first.options.size)
        val at = first.options.indexOfFirst { it.centerX > .55f }
        director.pick(at, 550)
        val second = director.next(view(.4, .3, .6), emptyList(), 0f, 600)
        assertEquals(at, second.chosen)
        assertTrue(second.target!!.centerX > .55f)
        director.leave(650)
        assertNull(director.next(view(.4, .3, .6), emptyList(), 0f, 700).target)
    }

    @Test fun `says which way to turn when the subject is cut`() {
        val director = Director { _, parts -> FloatArray(parts.size) { 3f } }
        val cup = listOf(Detection(Box(.7f, .3f, 1f, .7f), 41, .9f))
        director.next(view(.3, .3, .5), cup, 0f, 0)
        val told = director.next(view(.3, .3, .5), cup, 0f, 500)
        assertEquals(Stage.CHOOSING, told.stage)
        assertEquals(Hint.PAN_RIGHT, told.hint)
        assertTrue(told.options.isEmpty())
    }

    @Test fun `every framing has a reason`() {
        val aside = Detection(Box(.6f, .3f, .8f, .6f), 41, .9f)
        assertEquals(Better.CENTRED, Framer.reason(Box(.4f, .15f, 1f, .75f), listOf(aside)))
        assertEquals(Better.CLOSER, Framer.reason(Box(.2f, .2f, .8f, .8f), listOf(Detection(Box(.4f, .4f, .6f, .6f), 41, .9f))))
        assertEquals(Better.LESS_SKY, Framer.reason(Box(.1f, .3f, .8f, 1f), emptyList()))
        assertEquals(Better.LESS_GROUND, Framer.reason(Box(.1f, 0f, .8f, .7f), emptyList()))
        assertEquals(Better.SIMPLER, Framer.reason(Box(.2f, .2f, .8f, .8f), emptyList()))
    }

    @Test fun `subject cut by the edge comes into the picture first`() {
        fun thing(l: Float, t: Float, r: Float, b: Float, id: Int = 0) = Detection(Box(l, t, r, b), id, .9f)
        assertTrue(Framer.makeWhole(listOf(thing(.3f, 0f, .7f, .9f)))!!.centerY < .5f)
        assertTrue(Framer.makeWhole(listOf(thing(.7f, .2f, 1f, .9f)))!!.centerX > .5f)
        assertTrue(Framer.makeWhole(listOf(thing(.4f, .6f, .6f, 1f)))!!.centerY > .5f)
        assertTrue(Framer.makeWhole(listOf(thing(0f, .2f, 1f, .8f, 41)))!!.width > 1f)
        assertNull("a portrait may end at the bottom", Framer.makeWhole(listOf(thing(.3f, .1f, .7f, 1f))))
        assertNull(Framer.makeWhole(emptyList()))
        assertNull("not at the cost of the other one", Framer.makeWhole(listOf(thing(0f, .2f, .3f, .9f), thing(.65f, .2f, .98f, .9f))))
    }

    @Test fun `no part that cuts a person at the feet or the head is chosen`() {
        val person = Detection(Box(.35f, .1f, .6f, .93f), 0, .9f)
        val best = Framer.choose(FloatArray(Framer.PARTS.size) { 3f }, listOf(person)).best
        val all = Framer.PARTS.associateWith { Framer.rules(it, person, listOf(person)) }
        assertTrue(all.filter { it.key.bottom > .8f && it.key.bottom < .9f }.values.max() < all.getValue(Framer.WHOLE))
        assertTrue(best.all { it.box.top <= .1f })
    }

    @Test fun `network prefers a whole cup to a piece of the table`() = composer().use { c ->
        val marks = c.rate(scene, listOf(Framer.WHOLE, Box(.1f, 0f, .95f, 1f), Box(0f, 0f, .35f, .6f), Box(.7f, .4f, 1f, 1f)))
        println("marks ${marks.toList()}")
        assertTrue(marks.all { it in 0f..6f })
        assertTrue(minOf(marks[0], marks[1]) > maxOf(marks[2], marks[3]) + .5f)
    }

    @Test fun `tracker follows the scene`() {
        val tracker = SceneTracker()
        assertTrue(tracker.start(view(.4, .3, .6)))
        for (i in 1..10) assertTrue(tracker.next(view(.4 + i * .008, .3, .6 * (1 - i * .01))))
        val part = tracker.place(Box(.4f, .4f, .6f, .6f))
        assertEquals(.5 - .08 / .54, part.centerX.toDouble(), .015)
        assertEquals(.2 / .9, part.width.toDouble(), .01)
        val other = Mat().also { Core.bitwise_not(ImagingTest.sample("astronaut"), it); Imgproc.resize(it, it, Size(640.0, 480.0)) }
        assertTrue(!tracker.next(other) || !tracker.next(view(.2, .2, .3)))
    }

    @Test fun `boxes stay for a moment when the detector misses them`() {
        val eyes = SteadyEyes()
        val cup = Detection(Box(.3f, .3f, .6f, .6f), 41, .8f)
        eyes.next(listOf(cup))
        repeat(3) { assertEquals(1, eyes.next(emptyList()).size) }
        val moved = eyes.next(listOf(cup.copy(box = Box(.33f, .3f, .63f, .6f)))).single()
        assertEquals(.318f, moved.box.left, .002f)
        repeat(4) { assertNotNull(eyes.next(emptyList()).single()) }
        assertEquals(0, eyes.next(emptyList()).size)
    }
}
