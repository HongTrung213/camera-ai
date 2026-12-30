package com.trunks.cameraai.imaging

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.QRCodeEncoder

class LibraryTest {
    companion object { @org.junit.BeforeClass @JvmStatic fun load() = nu.pattern.OpenCV.loadLocally() }

    private val models = File("../app/src/main/assets")

    private fun tags(name: String): List<SceneTag> {
        val photo = ImagingTest.sample(name)
        val near = PictureReader(File(models, "place.onnx").readBytes()).use { SceneWords(File(models, "scenes.bin").readBytes()).match(it.read(photo)) }
        assertEquals(1f, near.sum(), .001f)
        return SceneJudge.tags(near, ImagingTest.detector().use { it.detect(photo) }).also { println("LAB $name $it") }
    }

    @Test fun `names what the samples show`() {
        assertEquals(SceneTag.DRINK, tags("coffee").first())
        assertEquals(SceneTag.CAT, tags("chelsea").first())
        assertEquals(SceneTag.PAPER, tags("receipt").first())
        assertEquals(SceneTag.PERSON, tags("astronaut").first())
    }

    private fun near(vararg some: Pair<SceneTag, Float>) = FloatArray(SceneTag.LEARNT + 1).also { all -> some.forEach { (t, v) -> all[t.ordinal] = v }; all[SceneTag.LEARNT] = 1 - all.sum() }

    @Test fun `is silent when it is not sure`() {
        assertTrue(SceneJudge.tags(near(SceneTag.SEA to .2f, SceneTag.LAKE to .2f), emptyList()).isEmpty())
        val memory = SceneMemory()
        assertNull(memory.next(near(SceneTag.SEA to .4f), emptyList()))
        assertEquals(SceneTag.SEA, memory.next(near(SceneTag.SEA to .9f), emptyList()))
        assertEquals("one odd frame changes nothing", SceneTag.SEA, memory.next(near(SceneTag.STREET to .5f), emptyList()))
        repeat(4) { memory.next(near(), emptyList()) }
        assertNull(memory.tag)
    }

    @Test fun `counts the people`() {
        val one = Detection(Box(.3f, .1f, .6f, .9f), 0, .9f)
        val far = Detection(Box(.9f, .4f, .95f, .65f), 0, .9f)
        assertEquals(listOf(SceneTag.PERSON), SceneJudge.tags(near(), listOf(one, far)))
        assertEquals(listOf(SceneTag.GROUP), SceneJudge.tags(near(), listOf(one, one.copy(box = Box(.6f, .1f, .9f, .9f)))))
    }

    private fun Mat.soft(by: Double) = Mat().also { Imgproc.GaussianBlur(this, it, Size(0.0, 0.0), by) }

    @Test fun `finds blurred photos but not blurred backgrounds`() {
        for (name in listOf("coffee", "chelsea", "astronaut")) {
            val photo = ImagingTest.sample(name)
            assertTrue(name, Tidy.sharpness(photo) > Tidy.BLURRED)
            assertTrue(name, Tidy.sharpness(photo.soft(photo.cols() / 130.0)) < Tidy.BLURRED)
        }
        val portrait = ImagingTest.sample("astronaut")
        val soft = portrait.soft(9.0)
        val face = Box(.35f, .05f, .6f, .45f).toRect(portrait.cols(), portrait.rows())
        portrait.submat(face).copyTo(soft.submat(face))
        assertTrue(Tidy.sharpness(soft) > Tidy.BLURRED)
        assertTrue("nothing to be sharp", Tidy.sharpness(Mat(400, 400, portrait.type(), org.opencv.core.Scalar(90.0, 120.0, 200.0))) > Tidy.BLURRED)
    }

    @Test fun `finds tries at the same photo`() {
        val a = ImagingTest.sample("coffee")
        val b = a.submat(4, a.rows(), 6, a.cols()).clone().also { Core.add(it, org.opencv.core.Scalar(8.0, 8.0, 8.0), it) }
        val c = ImagingTest.sample("chelsea")
        assertTrue(Tidy.alike(Tidy.print(a), Tidy.print(b)))
        assertFalse(Tidy.alike(Tidy.print(a), Tidy.print(c)))
        val shots = listOf(0L to a, 5_000L to b, 9_000L to c, 900_000L to c)
        assertEquals(listOf(listOf(0L, 5_000L)), Tidy.similar(shots, { it.first }, { Tidy.print(it.second) }).map { g -> g.map { it.first } })
    }

    @Test fun `reads a code`() {
        val code = Mat()
        QRCodeEncoder.create().encode("https://example.com/a?b=1", code)
        val large = Mat()
        Imgproc.resize(code, large, Size(300.0, 300.0), 0.0, 0.0, Imgproc.INTER_NEAREST)
        val frame = Mat()
        Core.copyMakeBorder(large, frame, 200, 220, 250, 170, Core.BORDER_CONSTANT, org.opencv.core.Scalar(255.0))
        Imgproc.cvtColor(frame, frame, Imgproc.COLOR_GRAY2RGB)
        assertEquals("https://example.com/a?b=1", CodeReader().read(frame.soft(1.0)))
        assertNull(CodeReader().read(ImagingTest.sample("coffee")))
    }

    @Test fun `puts photos side by side`() {
        for (way in Collage.entries) for (n in 1..6) {
            val places = way.places(n)
            assertEquals("$way $n", n, places.size)
            assertEquals("$way $n covers the sheet", 1f, places.sumOf { it.area.toDouble() }.toFloat(), .001f)
        }
        val sheet = Collage.GRID.compose(listOf("coffee", "chelsea", "astronaut").map(ImagingTest::sample), 900, 1200, .02f)
        assertEquals(255.0, sheet.get(0, 0)[0], 0.0)
        assertEquals(255.0, sheet.get(600, 450)[0], 0.0)
        assertEquals(Size(900.0, 1200.0), sheet.size())
    }
}
