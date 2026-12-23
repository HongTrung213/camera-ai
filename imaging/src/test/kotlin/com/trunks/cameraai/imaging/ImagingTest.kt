package com.trunks.cameraai.imaging

import nu.pattern.OpenCV
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.abs

class ImagingTest {
    companion object {
        private val out = File(System.getProperty("out"))

        @BeforeClass @JvmStatic
        fun load() { OpenCV.loadLocally(); out.mkdirs() }

        fun sample(name: String): Mat {
            val bgr = Imgcodecs.imread("${System.getProperty("samples")}/$name.jpg")
            check(!bgr.empty()) { "missing sample $name" }
            return Mat().also { Imgproc.cvtColor(bgr, it, Imgproc.COLOR_BGR2RGB) }
        }

        fun save(name: String, rgb: Mat) {
            val bgr = Mat()
            Imgproc.cvtColor(rgb, bgr, Imgproc.COLOR_RGB2BGR)
            Imgcodecs.imwrite(File(out, "$name.jpg").path, bgr)
        }

        fun detector() = ObjectDetector(File(System.getProperty("models"), "yolox_nano.onnx").readBytes())
    }

    @Test fun `finds the person, the cup and the cat`() = detector().use { d ->
        val person = d.detect(sample("astronaut")).also { println("astronaut $it") }
        assertTrue(person.any { it.isPerson && it.box.area > 0.3f })
        val cup = d.detect(sample("coffee")).also { println("coffee $it") }
        assertTrue(cup.any { it.classId == 41 })
        val cat = d.detect(sample("chelsea")).also { println("chelsea $it") }
        assertTrue(cat.any { it.classId == 15 })
    }

    @Test fun `finds the page corners`() {
        val quad = DocumentScanner.findPage(sample("receipt"))
        assertNotNull(quad)
        val expected = listOf(260f to 300f, 1190f to 220f, 1330f to 1650f, 170f to 1720f)
        quad!!.corners.zip(expected).forEach { (c, e) ->
            assertEquals(e.first / 1500, c.x, 0.012f)
            assertEquals(e.second / 2000, c.y, 0.012f)
        }
    }

    @Test fun `photos without a page give no page`() {
        assertNull(DocumentScanner.findPage(Mat(800, 600, CvType.CV_8UC3, Scalar(90.0, 90.0, 90.0))))
        println("astronaut page: ${DocumentScanner.findPage(sample("astronaut"))}")
    }

    @Test fun `scan styles whiten shaded paper and keep the ink`() {
        val photo = sample("receipt")
        val page = DocumentScanner.flatten(photo, DocumentScanner.findPage(photo)!!)
        for (style in ScanStyle.entries) {
            val done = DocumentScanner.enhance(page, style)
            save("scan_$style", done)
            assertEquals(page.size(), done.size())
            if (style == ScanStyle.ORIGINAL) continue
            // Blank bottom corners: one lit, one in shadow.
            for (x in listOf(0.05, 0.85)) {
                val r = Box(x.toFloat(), .93f, x.toFloat() + .1f, .97f).toRect(done.cols(), done.rows())
                assertTrue("$style paper at $x is ${meanLuma(done.submat(r))}", meanLuma(done.submat(r)) > 240)
            }
            val text = Box(.09f, .15f, .6f, .85f).toRect(done.cols(), done.rows())
            assertTrue("$style lost the text", meanLuma(done.submat(text)) < 247)
        }
    }

    @Test fun `tone curve always rises`() {
        val values = listOf(-1f, -.5f, 0f, .5f, 1f)
        for (e in values) for (c in values) for (h in values) for (s in values) {
            val p = ColorParams(exposure = e, contrast = c, highlights = h, shadows = s)
            var last = -1.0
            for (i in 0..255) {
                val v = ColorAdjuster.tone(i / 255.0, p)
                assertTrue("$p falls at $i", v >= last - 1e-9)
                last = v
            }
        }
    }

    @Test fun `neutral settings change nothing and auto fixes a dark blue photo`() {
        val photo = sample("coffee")
        assertEquals(0.0, Core.norm(photo, ColorAdjuster.apply(photo, ColorParams()), Core.NORM_INF), 0.0)
        val bad = Mat()
        Core.multiply(photo, Scalar(.3, .36, .48), bad)
        val p = ColorAdjuster.auto(bad)
        val fixed = ColorAdjuster.apply(bad, p)
        println("auto for dark blue: $p, luma ${meanLuma(bad)} -> ${meanLuma(fixed)}")
        save("color_bad", bad); save("color_auto", fixed)
        assertTrue(meanLuma(fixed) > meanLuma(bad) * 1.4)
        val before = Core.mean(bad).`val`
        val after = Core.mean(fixed).`val`
        assertTrue(after[2] / after[0] < before[2] / before[0])
    }

    @Test fun `blur lowers the sharpness score below the threshold`() {
        for (name in listOf("astronaut", "coffee", "chelsea")) {
            val sharp = sample(name)
            val blurred = Mat()
            Imgproc.GaussianBlur(sharp, blurred, Size(0.0, 0.0), 2.5)
            println("$name sharpness ${Sharpness.measure(sharp)} blurred ${Sharpness.measure(blurred)}")
            assertTrue(Sharpness.measure(sharp) > Sharpness.BLURRY)
            assertTrue(Sharpness.measure(blurred) < Sharpness.BLURRY)
        }
    }

    @Test fun `tiling is seamless and only touches the chosen area`() {
        val photo = sample("astronaut")
        val same = Sharpener({ it.clone() }, 128).sharpen(photo)!!
        assertTrue(Core.norm(photo, same, Core.NORM_INF) <= 1)

        val brighter = TileModel { t -> Mat().also { Core.add(t, Scalar.all(40.0), it) } }
        val part = Sharpener(brighter, 128).sharpen(photo, Box(.4f, .4f, .6f, .6f))!!
        val diff = Mat().also { Core.absdiff(photo, part, it) }
        assertEquals(0.0, Core.norm(diff.submat(0, 150, 0, 512), Core.NORM_INF), 0.0)
        assertTrue(meanLuma(diff.submat(246, 266, 246, 266)) > 30)
    }

    @Test fun `sharpening can be stopped`() {
        assertNull(Sharpener({ it.clone() }, 128).sharpen(sample("astronaut")) { false })
    }

    @Test fun `writes a two page pdf`() {
        val jpeg = File(System.getProperty("samples"), "receipt.jpg").readBytes()
        File(out, "scan.pdf").outputStream().use {
            PdfWriter.write(listOf(JpegPage(jpeg, 1500, 2000), JpegPage(jpeg, 1500, 2000)), it)
        }
    }

    @Test fun `network undoes camera shake`() {
        val sharp = Mat().also { Imgproc.resize(sample("astronaut"), it, Size(960.0, 960.0)) }
        val kernel = Mat.zeros(29, 29, CvType.CV_32F)
        Imgproc.line(kernel, Point(4.0, 7.0), Point(24.0, 21.0), Scalar(1.0), 1)
        Core.divide(kernel, Core.sumElems(kernel), kernel)
        val shaken = Mat().also { Imgproc.filter2D(sharp, it, -1, kernel) }
        val face = Box(.3f, .02f, .6f, .5f)
        DeblurModel(File(System.getProperty("models"), "deblur.onnx").path).use { model ->
            val start = System.nanoTime()
            val fixed = Sharpener(model, model.tileSize).sharpen(shaken, face)!!
            println("deblur ${(System.nanoTime() - start) / 1_000_000} ms, sharpness ${Sharpness.measure(shaken, face)} -> ${Sharpness.measure(fixed, face)}, " +
                "psnr ${psnr(sharp, shaken, face)} -> ${psnr(sharp, fixed, face)}")
            save("deblur_before", shaken); save("deblur_after", fixed)
            assertTrue(Sharpness.measure(fixed, face) > Sharpness.measure(shaken, face) * 1.3)
        }
    }

    private fun psnr(a: Mat, b: Mat, area: Box) = area.toRect(a.cols(), a.rows()).let { Core.PSNR(a.submat(it), b.submat(it)) }

    @Test fun `looks keep the size and differ from each other`() {
        val photo = sample("coffee")
        val all = Look.entries.map { look -> look.apply(photo).also { assertEquals(photo.size(), it.size()) } }
        val sheet = Mat()
        Core.hconcat(all.map { m -> Mat().also { Imgproc.resize(m, it, Size(300.0, 200.0)) } }, sheet)
        save("looks", sheet)
        for (i in all.indices) for (j in 0 until i) assertTrue("${Look.entries[i]} ${Look.entries[j]}", Core.norm(all[i], all[j], Core.NORM_L1) / all[i].total() > 5)
        val mono = all[Look.MONO.ordinal]
        val planes = ArrayList<Mat>().also { Core.split(mono, it) }
        assertTrue(Core.norm(planes[0], planes[2], Core.NORM_INF) <= 2)
    }

    @Test fun `crops to a shape in either orientation`() {
        val tall = Mat(4000, 3000, CvType.CV_8UC3)
        assertEquals(Size(3000.0, 3000.0), cropTo(tall, 1f).size())
        assertEquals(Size(2250.0, 4000.0), cropTo(tall, 16 / 9f).size())
        assertEquals(Size(4000.0, 2666.0), cropTo(Mat(3000, 4000, CvType.CV_8UC3), 1.5f).size())
    }

    @Test fun `focus peaks mark the sharp side only`() {
        val photo = sample("coffee")
        val soft = photo.submat(0, photo.rows(), 0, 300)
        Imgproc.GaussianBlur(soft, soft, Size(0.0, 0.0), 4.0)
        val alpha = Mat().also { Core.extractChannel(Assist.focusPeaks(photo), it, 3) }
        assertTrue(Core.countNonZero(alpha.submat(0, alpha.rows(), 0, 280)) * 20 < Core.countNonZero(alpha.submat(0, alpha.rows(), 320, alpha.cols())))
        assertEquals(1f, Assist.histogram(photo).max(), 0f)
    }

    @Test fun `card sheet holds both sides`() {
        val sheet = IdCard.sheet(listOf(sample("coffee"), sample("chelsea")))
        save("id_sheet", sheet)
        assertEquals(Size(2480.0, 3507.0), sheet.size())
    }

    @Test fun `reads vietnamese from a scanned photo`() {
        val photo = sample("receipt")
        val page = DocumentScanner.enhance(DocumentScanner.flatten(photo, DocumentScanner.findPage(photo)!!), ScanStyle.GRAY)
        val text = TextReader(File(System.getProperty("models"), "tessdata")).use { it.read(page) }
        println(text.lines().take(12).joinToString("\n"))
        val good = text.lines().count { "Cà phê sữa đá, số lượng" in it && "thành tiền" in it }
        println("lines read right: $good of 22")
        assertTrue(good >= 20)
        assertTrue("HÓA ĐƠN BÁN HÀNG" in text)
    }
}
