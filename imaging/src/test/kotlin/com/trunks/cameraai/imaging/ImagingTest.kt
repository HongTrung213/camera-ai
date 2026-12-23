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
        Core.vconcat(all.map { m -> Mat().also { Imgproc.resize(m, it, Size(600.0, 400.0)) } }.let { it + List((6 - it.size % 6) % 6) { _ -> Mat.zeros(400, 600, CvType.CV_8UC3) } }.chunked(6).map { r -> Mat().also { Core.hconcat(r, it) } }, sheet)
        save("looks", sheet)
        for (i in all.indices) for (j in 0 until i) assertTrue("${Look.entries[i]} ${Look.entries[j]}", Core.norm(all[i], all[j], Core.NORM_L1) / all[i].total() > 2)
        val mono = all[Look.MONO.ordinal]
        val planes = ArrayList<Mat>().also { Core.split(mono, it) }
        assertTrue(Core.norm(planes[0], planes[2], Core.NORM_INF) <= 2)
        // No strength means no change, and half of it lies in between.
        fun change(strength: Float) = Core.norm(Look.GOLD_FILM.preview(photo, strength), photo, Core.NORM_L1) / photo.total()
        assertEquals(0.0, change(0f), 0.0)
        assertTrue(change(.5f) in change(1f) * .4..change(1f) * .6)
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
        val lines = TextReader(File(System.getProperty("models"), "tessdata")).use { it.read(page) }
        File(out, "scan.docx").outputStream().use { WordWriter.write(listOf(lines, lines), it) }
        val text = lines.joinToString("\n") { it.text }
        println(text.lines().take(12).joinToString("\n"))
        val good = text.lines().count { "Cà phê sữa đá, số lượng" in it && "thành tiền" in it }
        println("lines read right: $good of 22")
        assertTrue(good >= 20)
        assertTrue("HÓA ĐƠN BÁN HÀNG" in text)
    }

    @Test fun `background blurs and the subject stays sharp`() {
        val photo = Mat().also { Imgproc.resize(sample("astronaut"), it, Size(1500.0, 1500.0), 0.0, 0.0, Imgproc.INTER_CUBIC) }
        DepthModel(File(System.getProperty("models"), "depth.onnx").path).use { model ->
            val start = System.nanoTime()
            val depth = model.measure(photo)
            val found = detector().use { it.detect(photo) }
            val focus = Portrait.autoFocus(depth, found)
            println("depth ${(System.nanoTime() - start) / 1_000_000} ms, focus $focus")
            val face = Box(.36f, .13f, .5f, .32f)
            val rocket = Box(.72f, .15f, .86f, .5f)
            for (b in Bokeh.entries) {
                val t = System.nanoTime()
                val out = Portrait.render(photo, depth, PortraitSettings(1.8f, focus, b))
                println("$b ${(System.nanoTime() - t) / 1_000_000} ms, face ${difference(photo, out, face)}, rocket ${difference(photo, out, rocket)}")
                save("portrait_$b", out)
                if (b != Bokeh.SOFT) assertTrue("$b face", difference(photo, out, face) < 1.5)
                assertTrue("$b corner", difference(photo, out, Box(.9f, 0f, 1f, .08f)) < 25)
                assertTrue("$b rocket", difference(photo, out, rocket) > 5)
            }
            val nearFocus = Portrait.nearnessAt(depth, .78f, .88f)
            assertTrue("the helmet is nearest", nearFocus > focus + .2f)
        }
    }

    private fun difference(a: Mat, b: Mat, area: Box) = area.toRect(a.cols(), a.rows()).let { Core.norm(a.submat(it), b.submat(it), Core.NORM_L1) / (it.area() * 3) }

    @Test fun `night photos join with less noise and no ghosts`() {
        val bright = Mat().also { Imgproc.resize(sample("coffee"), it, Size(1500.0, 1000.0), 0.0, 0.0, Imgproc.INTER_CUBIC) }
        val dark = Mat().also { Core.multiply(bright, Scalar.all(.16), it) }
        fun shot(i: Int, clean: Boolean = false): Mat {
            val scene = dark.clone()
            // Something bright that moves from shot to shot.
            Imgproc.circle(scene, Point(150.0 + i * 60, 880.0), 25, Scalar(120.0, 120.0, 120.0), -1)
            if (clean) return scene
            val move = Imgproc.getRotationMatrix2D(Point(750.0, 500.0), .25 * (i % 3 - 1) * if (i == 0) 0 else 1, 1.0)
            move.put(0, 2, move.get(0, 2)[0] + i * 3.0); move.put(1, 2, move.get(1, 2)[0] - i * 2.0)
            if (i > 0) Imgproc.warpAffine(scene, scene, move, scene.size(), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
            val noise = Mat(scene.size(), CvType.CV_16SC3).also { Core.randn(it, 0.0, 9.0) }
            Core.add(scene, noise, scene, Mat(), CvType.CV_8U)
            return scene
        }
        val truth = shot(0, clean = true)
        val first = shot(0)
        NightStacker(first).use { stack ->
            for (i in 1..7) assertTrue("shot $i", stack.add(shot(i)))
            val merged = stack.merge()
            val still = Box(.3f, .05f, .9f, .7f)
            println("night psnr one ${psnr(truth, first, still)} joined ${psnr(truth, merged, still)}")
            assertTrue(psnr(truth, merged, still) > psnr(truth, first, still) + 5)
            // Where the bright spot was in later shots there must be no trace of it.
            assertTrue(difference(truth, merged, Box(.26f, .85f, .4f, .91f)) < 6)
            assertEquals(false, stack.add(Mat(first.size(), CvType.CV_8UC3).also { Core.randu(it, 0.0, 60.0) }))
            val done = stack.finish()
            save("night_one", ColorAdjuster.apply(first, ColorParams(exposure = 1f))); save("night_joined", done)
            assertTrue(meanLuma(done) > meanLuma(first) * 1.7)
        }
    }

    @Test fun `colour guide knows the scene`() {
        detector().use { d ->
            fun advice(p: Mat) = ColorGuide.advise(p, d.detect(p))
            assertEquals(SceneKind.PERSON, advice(sample("astronaut")).kind)
            assertEquals(SceneKind.FOOD, advice(sample("coffee")).kind)
            assertEquals(SceneKind.PET, advice(sample("chelsea")).kind)
            val dim = Mat().also { sample("chelsea").convertTo(it, -1, .55) }
            assertTrue(ColorTip.BRIGHTER in advice(dim).tips)
            // What the assistant makes of a good photo and of a dim one, to look at.
            for ((name, photo) in listOf("astronaut", "coffee", "chelsea").map { it to sample(it) } + ("dim" to dim)) {
                val a = advice(photo).also { println("$name $it ${it.tips}") }
                save("ai_$name", Mat().also { Core.hconcat(listOf(photo, a.look.apply(photo, ColorGuide.STRENGTH, a.first)), it) })
            }
        }
        val green = Mat(300, 300, CvType.CV_8UC3, Scalar(70.0, 130.0, 50.0))
        assertEquals(SceneKind.LEAVES, ColorGuide.kind(green, emptyList()))
        green.rowRange(0, 160).setTo(Scalar(110.0, 160.0, 220.0))
        assertEquals(SceneKind.SKY, ColorGuide.kind(green, emptyList()))
    }

    private fun nudged(photo: Mat, i: Int): Mat = Mat().also {
        val move = Imgproc.getRotationMatrix2D(Point(photo.cols() / 2.0, photo.rows() / 2.0), .15 * (i % 3 - 1), 1.0)
        move.put(0, 2, move.get(0, 2)[0] + i % 4 * 2.0); move.put(1, 2, move.get(1, 2)[0] - i % 3 * 2.0)
        Imgproc.warpAffine(photo, it, move, photo.size(), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
    }

    @Test fun `bracketed photos keep both bright and dark parts`() {
        // A scene with far more light on the right than on the left, seen by a camera that clips.
        val scene = Mat().also { Imgproc.resize(sample("coffee"), it, Size(1200.0, 800.0), 0.0, 0.0, Imgproc.INTER_CUBIC); it.convertTo(it, CvType.CV_32FC3, 1 / 255.0) }
        Core.pow(scene, 2.2, scene)
        val ramp = Mat(1, 1200, CvType.CV_32FC3).apply { put(0, 0, FloatArray(3600) { Math.pow(2.0, (it / 3 / 1200.0 - .5) * 8).toFloat() }) }
        Core.multiply(scene, Mat().also { Core.repeat(ramp, 800, 1, it) }, scene)
        fun shot(stops: Int, i: Int): Mat {
            val m = Mat()
            Core.multiply(scene, Scalar.all(Math.pow(2.0, stops.toDouble())), m)
            Core.min(m, Scalar.all(1.0), m)
            Core.pow(m, 1 / 2.2, m)
            m.convertTo(m, CvType.CV_8UC3, 255.0)
            Imgproc.circle(m, Point(500.0 + i * 90, 700.0), 30, Scalar(60.0, 160.0, 90.0), -1)
            return nudged(m, i)
        }
        val normal = shot(0, 0)
        val merged = HdrMerger.merge(normal, listOf(shot(-2, 1), shot(2, 2)))
        save("hdr_one", normal); save("hdr_joined", merged)
        fun detail(m: Mat, b: Box) = Sharpness.measure(m, b)
        val dark = Box(.03f, .1f, .3f, .9f)
        val bright = Box(.75f, .1f, .97f, .9f)
        println("hdr dark ${detail(normal, dark)} -> ${detail(merged, dark)}, bright ${detail(normal, bright)} -> ${detail(merged, bright)}")
        assertTrue(meanLuma(merged.submat(dark.toRect(1200, 800))) > meanLuma(normal.submat(dark.toRect(1200, 800))) * 1.3)
        assertTrue(meanLuma(merged.submat(bright.toRect(1200, 800))) < meanLuma(normal.submat(bright.toRect(1200, 800))) * .93)
    }

    @Test fun `long exposure smooths movement or draws light trails`() {
        val still = Mat().also { Imgproc.resize(sample("coffee"), it, Size(1200.0, 800.0), 0.0, 0.0, Imgproc.INTER_CUBIC); Core.multiply(it, Scalar.all(.4), it) }
        fun shot(i: Int): Mat {
            val m = still.clone()
            Imgproc.circle(m, Point(100.0 + i * 40, 720.0), 26, Scalar(250.0, 240.0, 200.0), -1)
            val noise = Mat(m.size(), CvType.CV_16SC3).also { Core.randn(it, 0.0, 5.0) }
            Core.add(m, noise, m, Mat(), CvType.CV_8U)
            return if (i == 0) m else nudged(m, i)
        }
        fun join(trails: Boolean) = LongExposure(shot(0), trails).use { l -> for (i in 1..15) assertTrue(l.add(shot(i))); l.finish() }
        val smooth = join(false)
        val lines = join(true)
        save("long_smooth", smooth); save("long_trails", lines)
        val path = Box(.12f, .89f, .55f, .91f).toRect(1200, 800)
        assertTrue(meanLuma(lines.submat(path)) > 180)
        assertTrue(meanLuma(smooth.submat(path)) < 110)
        // Everything that stood still is unchanged.
        val quiet = Box(.3f, .05f, .9f, .7f)
        assertTrue(psnr(still, smooth, quiet) > 34)
        assertTrue(psnr(still, lines, quiet) > 30)
    }

    @Test fun `burst puts the crispest photo first`() {
        val sharp = sample("chelsea")
        val photos = listOf(5.0, 0.0, 2.0).map { s -> if (s == 0.0) sharp else Mat().also { Imgproc.GaussianBlur(sharp, it, Size(0.0, 0.0), s) } }
        detector().use { d -> assertEquals(listOf(1, 2, 0), Burst.rank(photos, photos.map(d::detect))) }
    }

    @Test fun `a tilted photo becomes level`() {
        val level = Mat().also { Imgproc.resize(sample("coffee"), it, Size(1200.0, 800.0)) }
        // A camera turned clockwise sees the world turned the other way.
        val seen = Mat()
        Imgproc.warpAffine(level, seen, Imgproc.getRotationMatrix2D(Point(600.0, 400.0), 5.0, 1.0), level.size(), Imgproc.INTER_CUBIC, Core.BORDER_CONSTANT, Scalar(255.0, 0.0, 255.0))
        val done = straighten(seen, 5f)
        val x = (1200 - done.cols()) / 2; val y = (800 - done.rows()) / 2
        assertEquals(1.5, done.cols() / done.rows().toDouble(), .01)
        val wanted = level.submat(y, y + done.rows(), x, x + done.cols()).clone()
        assertTrue(psnr(wanted, done, Box(0f, 0f, 1f, 1f)) > 28)
    }

    @Test fun `assistant joins photos only when the light asks for it`() {
        val photo = sample("coffee")
        assertEquals(ShotPlan.ONE, ShotPlanner.plan(photo, SceneKind.FOOD))
        assertEquals(ShotPlan.NIGHT, ShotPlanner.plan(Mat().also { photo.convertTo(it, -1, .3) }, SceneKind.OTHER))
        val window = photo.clone()
        window.colRange(0, window.cols() / 3).setTo(Scalar(8.0, 8.0, 10.0))
        window.colRange(window.cols() * 3 / 4, window.cols()).setTo(Scalar.all(255.0))
        assertEquals(ShotPlan.HDR, ShotPlanner.plan(window, SceneKind.OTHER))
        assertEquals(ShotPlan.ONE, ShotPlanner.plan(window, SceneKind.PET))
    }
}
