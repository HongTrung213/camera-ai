package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.Coaching
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.Better
import com.trunks.cameraai.imaging.Direction
import com.trunks.cameraai.imaging.Stage
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.Idea
import com.trunks.cameraai.imaging.IdeaCoach
import com.trunks.cameraai.imaging.Ideas
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Place
import com.trunks.cameraai.imaging.PortraitSettings
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.Say
import com.trunks.cameraai.imaging.ScanStyle
import com.trunks.cameraai.imaging.SceneKind
import com.trunks.cameraai.imaging.SkillCoach
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.Standpoint
import com.trunks.cameraai.imaging.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders each screen to build/screens, on a common phone size and on a small one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "vi-w393dp-h851dp-xhdpi", application = android.app.Application::class)
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private fun sample(name: String): Bitmap = BitmapFactory.decodeFile("${System.getProperty("samples")}/$name.jpg")
    private val page = Quad(Corner(.17f, .15f), Corner(.79f, .11f), Corner(.89f, .82f), Corner(.11f, .86f))
    private val cup = Detection(Box(.27f, .04f, .70f, .74f), 41, .9f)

    private fun show(name: String, content: @Composable () -> Unit) {
        rule.setContent { CameraAiTheme { Surface(Modifier.fillMaxSize(), content = content) } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/$name.png", RoborazziOptions())
    }

    @Composable private fun Scene(name: String) = Image(sample(name).asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)

    @Test fun camera_level_and_good() {
        show("camera_good") {
            CameraContent(
                CameraUi(hint = Hint.GOOD, subject = Box(.12f, .03f, .85f, .98f), tilt = .4f, lastShot = LastShot(android.net.Uri.EMPTY, sample("coffee"), .4f)),
                CameraActions(),
            ) { Scene("astronaut") }
        }
        rule.onNodeWithText("Khung đẹp, chụp thôi").assertIsDisplayed()
    }

    @Test fun camera_tilted() {
        var shots = 0
        show("camera_tilted") {
            CameraContent(CameraUi(hint = Hint.ROTATE_COUNTERCLOCKWISE, tilt = 7f, subject = Box(.3f, .1f, .8f, .7f), message = "Đã lưu thêm bản làm nét"), CameraActions(shoot = { shots++ })) { Scene("coffee") }
        }
        rule.onNodeWithText("Xoay máy sang trái một chút").assertIsDisplayed()
        rule.onNodeWithContentDescription("Chụp").performClick()
        assertEquals(1, shots)
    }

    @Test fun camera_document() = show("camera_document") {
        CameraContent(CameraUi(mode = CameraMode.DOCUMENT, page = page, pageCount = 2), CameraActions()) { Scene("receipt") }
    }

    private val able = Abilities(listOf(50, 100, 200, 400, 800, 1600), listOf(1_000_000L, 8_000_000L, 16_666_666L), true, -6..6, 1 / 3f, WhiteBalance.entries)
    private val stops = listOf(15, 23, 35, 50, 75, 90, 120)
    private val zoom = com.trunks.cameraai.imaging.ZoomScale.of(listOf(com.trunks.cameraai.imaging.Lens("0", 23f, listOf(12f, 23f, 75f), .52f, 30f)))

    @Test fun camera_manual() {
        var set = Manual()
        show("camera_manual") {
            CameraContent(
                CameraUi(
                    mode = CameraMode.MANUAL, settings = Settings(frame = true, shape = Shape.THREE_TWO, look = Look.TRUE_TONE), stops = stops, zoom = zoom, mm = 35f,
                    manual = Manual(iso = 200), abilities = able, reading = Reading(200, 8_000_000L, 1.8f), histogram = FloatArray(64) { kotlin.math.abs(kotlin.math.sin(it / 9f)) },
                ),
                CameraActions(manual = { set = it }), startDial = Dial.ISO,
            ) { Scene("coffee") }
        }
        rule.onNodeWithText("Auto").performClick()
        assertEquals(null, set.iso)
    }

    private fun thumbs(name: String): Map<Look, Bitmap> {
        nu.pattern.OpenCV.loadLocally()
        val photo = org.opencv.imgcodecs.Imgcodecs.imread("${System.getProperty("samples")}/$name.jpg")
        org.opencv.imgproc.Imgproc.cvtColor(photo, photo, org.opencv.imgproc.Imgproc.COLOR_BGR2RGB)
        return LookThumbs().make(photo)
    }

    private fun way(to: Box) = Direction(Stage.GUIDING, Hint.PAN_RIGHT, to, listOf(to, to, to), 0, 1, 1 / to.width, false)

    private val poses by lazy { com.trunks.cameraai.imaging.PoseShape.parse(java.io.File("src/main/assets/poses.txt").readText()).associateBy { it.id } }
    private val pictures by lazy { poses.keys.associateWith { BitmapFactory.decodeFile("src/main/assets/poses/$it.webp") } }
    private fun coach(pose: String, flipped: Boolean = false) = Ideas.ALL.first { it.pose == pose }.let { IdeaCoach(it, poses.getValue(it.pose), flipped) }
    private fun ai(place: Place? = null) = CameraUi(mode = CameraMode.AI, stops = stops, zoom = zoom, mm = 23f, hint = Hint.SEARCHING, place = place, pictures = pictures, thumbs = thumbs("coffee"), color = ColorAdvice(SceneKind.FOOD, ColorParams(exposure = .2f), Look.WARM_FILM))

    @Test fun ai_offers_poses() {
        var picked: Idea? = null
        show("ai_poses") { CameraContent(ai(Place.CAFE), CameraActions(idea = { picked = it })) { Scene("coffee") } }
        rule.onNodeWithText("Chống cằm").performClick()
        assertEquals("chin", picked?.pose)
    }

    @Test fun ai_switches() {
        var now = Settings()
        show("ai_off") { CameraContent(ai(Place.CAFE).copy(settings = Settings(aiPoses = false)), CameraActions(settings = { now = it })) { Scene("coffee") } }
        rule.onNodeWithText("Đang tắt gợi ý dáng. Gạt công tắc cạnh chữ Dáng để bật.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Gợi ý dáng").assertIsOff().performClick()
        assertTrue(now.aiPoses)
        rule.onNodeWithContentDescription("Gợi ý góc").assertIsOn().performClick()
        assertTrue(!now.aiAngles)
    }

    @Test fun ai_leads_to_a_pose() {
        show("ai_lower") { CameraContent(ai(Place.STREET).copy(idea = coach("walk"), people = 1, coaching = Coaching(emptyMap(), Say.LOWER, 0f, Standpoint(.93f, 1.8f), .4f)), CameraActions()) { Scene("astronaut") } }
        rule.onNodeWithText("Hạ máy xuống ngang hông").assertIsDisplayed()
    }

    @Test fun ai_proposes_a_pose() {
        var next = 0
        val order = Ideas.suggest(Place.WALL, 1, false).let { all -> all.filter { it.pose == "wall" } + all.filter { it.pose != "wall" } }
        show("ai_offer") {
            CameraContent(ai(Place.WALL).copy(idea = coach("wall"), offered = true, order = order, people = 1, coaching = Coaching(emptyMap(), Say.STEP_BACK, 1f, Standpoint(.93f, 1.8f), .4f)), CameraActions(nextPose = { next++ }), startTab = AiTab.ANGLES) { Scene("astronaut") }
        }
        rule.onNodeWithText("Bức tường, hợp dáng: Dựa tường").assertIsDisplayed()
        rule.onNodeWithText("Dáng khác").performClick()
        assertEquals(1, next)
    }

    @Test fun ai_three() = show("ai_three") { CameraContent(ai(Place.HOME).copy(idea = coach("three"), offered = true, people = 3), CameraActions()) { Scene("coffee") } }
    @Test fun ai_selfie_pair() = show("ai_selfie2") { CameraContent(ai(Place.SEA).copy(idea = coach("selfie2"), offered = true, people = 2, front = true), CameraActions()) { Scene("coffee") } }

    @Test fun ai_asks_for_a_lens() {
        var used = 0
        show("ai_lens") { CameraContent(ai(Place.CAFE).copy(idea = coach("table", true), people = 1, coaching = Coaching(emptyMap(), Say.USE_LENS, 47f, Standpoint(.9f, 1.8f), .8f)), CameraActions(focal = { used = it })) { Scene("coffee") } }
        rule.onNodeWithText("Chạm để dùng 50 mm").performClick()
        assertEquals(50, used)
    }

    @Test fun ai_pair_is_ready() {
        show("ai_pair") { CameraContent(ai(Place.SEA).copy(idea = coach("hold2"), people = 2, settings = Settings(shape = Shape.FULL), coaching = Coaching(emptyMap(), Say.READY)), CameraActions()) { Scene("coffee") } }
        rule.onNodeWithText("Góc đẹp rồi, bấm chụp").assertIsDisplayed()
    }

    @Test fun ai_sideways() = show("ai_sideways") { CameraContent(ai(Place.GRASS).copy(idea = coach("walk"), turns = 1), CameraActions()) { Scene("coffee") } }

    /** Framings as the app would find them in the picture of the coffee. */
    private val framings = listOf(Box(.1f, 0f, .86f, .76f) to Better.CENTRED, Box(.24f, .02f, .92f, .7f) to Better.THIRD, Box(.2f, .1f, .74f, .64f) to Better.CLOSER)
    /** From the upright part of the photo that the screen shows. */
    private fun frames(name: String) = sample(name).let { Bitmap.createBitmap(it, (it.width - it.height * 3 / 4) / 2, 0, it.height * 3 / 4, it.height) }.let { whole ->
        framings.map { (box, why) -> FramePick(Bitmap.createBitmap(whole, (box.left * whole.width).toInt(), (box.top * whole.height).toInt(), (box.width * whole.width).toInt(), (box.height * whole.height).toInt()), why) }
    }

    @Test fun ai_shows_framings_first() {
        var picked: Int? = null
        val direction = Direction(Stage.CHOOSING, Hint.SEARCHING, null, framings.map { it.first }, -1, 1, reasons = framings.map { it.second })
        show("ai_frames") { CameraContent(ai(Place.CAFE).copy(direction = direction, frames = frames("coffee")), CameraActions(frame = { picked = it })) { Scene("coffee") } }
        rule.onNodeWithText("Chạm một khung nhỏ bên dưới để thử").assertIsDisplayed()
        rule.onNodeWithText("Vào giữa").performClick()
        assertEquals(0, picked)
    }

    @Test fun ai_leads_to_a_framing() {
        val box = Box(.3f, .22f, .98f, .9f)
        show("ai_way") { CameraContent(ai(Place.CAFE).copy(hint = Hint.PAN_RIGHT, direction = way(box).copy(chosen = 1), frames = frames("coffee")), CameraActions()) { Scene("coffee") } }
        rule.onNodeWithText("Đưa chấm cam vào vòng tròn").assertIsDisplayed()
    }

    @Test fun ai_pose_steps_aside_for_the_angle() {
        val box = Box(.3f, .22f, .98f, .9f)
        show("ai_both") { CameraContent(ai(Place.STREET).copy(idea = coach("walk"), people = 1, coaching = Coaching(emptyMap(), Say.LOWER, 0f, Standpoint(.93f, 1.8f), .4f), hint = Hint.PAN_RIGHT, direction = way(box), frames = frames("astronaut")), CameraActions(), startTab = AiTab.ANGLES) { Scene("astronaut") } }
        rule.onNodeWithText("Đưa chấm cam vào vòng tròn").assertIsDisplayed()
        rule.onNodeWithText("Dáng khác").assertDoesNotExist()
    }

    @Test fun ai_view() {
        var used = 0
        show("ai_view") { CameraContent(ai(Place.MOUNTAIN).copy(direction = way(Box(.1f, -.15f, 1f, .75f)), frames = frames("coffee")), CameraActions(focal = { used = it }), startTab = AiTab.ANGLES) { Scene("coffee") } }
        rule.onNodeWithText("Đồi núi: Thêm vật ở gần").assertIsDisplayed()
        rule.onNodeWithText("Góc khác").performClick()
        rule.onNodeWithText("Đồi núi: Xếp lớp cảnh xa").assertIsDisplayed()
        rule.onNodeWithText("75 mm").performClick()
        assertEquals(75, used)
        rule.onNodeWithText("Đồi núi: Xếp lớp cảnh xa").performClick()
        rule.onNodeWithText("Góc khác").assertDoesNotExist()
    }

    @Test fun ai_view_is_not_for_people() {
        show("ai_view_off") { CameraContent(ai(Place.SEA).copy(people = 1), CameraActions(), startTab = AiTab.ANGLES) { Scene("coffee") } }
        rule.onNodeWithText("Góc khác").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "vi-w360dp-h640dp-xhdpi") fun small_view() = show("small_view") { CameraContent(ai(Place.SUNSET).copy(mm = 75f), CameraActions(), startTab = AiTab.ANGLES) { Scene("coffee") } }

    @Test fun ai_framing_is_reached() {
        show("ai_reached") { CameraContent(ai(Place.CAFE).copy(hint = Hint.GOOD, tilt = 0f, direction = Direction(Stage.READY, Hint.GOOD, arrived = true)), CameraActions(), startTab = AiTab.ANGLES) { Scene("coffee") } }
        rule.onNodeWithText("Đúng khung rồi, bấm chụp").assertIsDisplayed()
    }

    @Test fun ai_colors_wait_for_a_tap() {
        var taken: ColorAdvice? = null
        show("ai_colors") { CameraContent(ai(Place.CAFE), CameraActions(takeColor = { taken = it }), startTab = AiTab.COLORS) { Scene("coffee") } }
        rule.onNodeWithText("Rực rỡ").performClick()
        assertEquals(Look.VIVID, taken?.look)
    }

    @Test fun ai_does_nothing_by_itself() = Settings().let { assertTrue(!it.aiAuto && !it.aiFrame && !it.aiShutter) }

    @Test @Config(qualifiers = "vi-w360dp-h640dp-xhdpi") fun small_ai() = show("small_ai") { CameraContent(ai(Place.TEMPLE).copy(idea = coach("steps"), coaching = Coaching(emptyMap(), Say.COPY_POSE)), CameraActions()) { Scene("astronaut") } }

    @Test fun ai_options() {
        show("ai_options") { AiOptions(Settings(), null, {}) {} }
        rule.onNodeWithText("Tự chụp").assertIsDisplayed()
    }

    @Test fun editor_versions() {
        var chosen: Version? = null
        val whole = sample("astronaut")
        val cut = Bitmap.createBitmap(whole, 0, 0, whole.width * 3 / 4, whole.height * 3 / 4)
        val versions = listOf(Version(R.string.version_original, whole, null, ColorParams(), Look.NONE), Version(R.string.version_color, thumbs("astronaut").getValue(Look.PORTRAIT_FILM), null, ColorParams(), Look.PORTRAIT_FILM), Version(R.string.version_cut, cut, Box(0f, 0f, .75f, .75f), ColorParams(), Look.NONE))
        show("editor_ai") { EditorContent(EditorUi(whole, cut, versions = versions, version = versions[2]), EditorActions(version = { chosen = it })) }
        rule.onNodeWithText("Đổi màu").performClick()
        assertEquals(versions[1], chosen)
    }

    @Test fun camera_looks() {
        val made = thumbs("coffee")
        show("camera_looks") { CameraContent(CameraUi(stops = stops, zoom = zoom, mm = 23f, settings = Settings(look = Look.WARM_FILM, strength = .7f), thumbs = made, suggested = Look.VIVID), CameraActions()) { Scene("coffee") } }
        rule.onNodeWithText("Phim ấm").performClick()
        rule.onAllNodesWithText("70%").onFirst().assertIsDisplayed() // on the look and beside the slider
        rule.onRoot().captureRoboImage("build/screens/camera_looks.png", RoborazziOptions())
    }

    private val byHand = CameraUi(
        mode = CameraMode.MANUAL, settings = Settings(raw = true), rawAble = true, stops = stops, zoom = zoom, mm = 35f, manual = Manual(iso = 200, shutterNs = 8_000_000L), abilities = able,
        reading = Reading(200, 8_000_000L, 1.8f), meter = -.8f, tilt = 0f, histogram = FloatArray(64) { kotlin.math.abs(kotlin.math.sin(it / 9f)) },
    )

    @Test fun manual_programs() {
        var set = byHand.manual
        show("manual_m") { CameraContent(byHand, CameraActions(manual = { set = it }), startDial = Dial.SHUTTER) { Scene("astronaut") } }
        rule.onNodeWithText("S").performClick()
        assertEquals(Manual(shutterNs = 8_000_000L), set)
    }

    @Test fun mode_dial_turns() {
        var mode = CameraMode.PHOTO
        show("camera_focus") {
            CameraContent(CameraUi(stops = stops, zoom = zoom, mm = 23f, reading = Reading(100, 8_000_000L, 1.8f), focusSpot = androidx.compose.ui.geometry.Offset(.4f, .4f), quickEv = 1f), CameraActions(mode = { mode = it })) { Scene("coffee") }
        }
        rule.onNodeWithText("Đêm").performClick()
        assertEquals(CameraMode.NIGHT, mode)
        // One name further to the left is one step of the dial.
        rule.onNodeWithText("Ảnh").performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(-20f, 0f)) }; up() }
        rule.waitForIdle()
        assertEquals(CameraMode.PORTRAIT, mode)
    }

    @Test fun wheel_turns() {
        var set = byHand.manual
        rule.setContent { CameraAiTheme { CameraContent(byHand, CameraActions(manual = { set = it }), startDial = Dial.ISO) { } } }
        rule.onNodeWithContentDescription("ISO").performTouchInput { swipeLeft() }
        assertTrue("$set", set.iso!! > 200)
    }

    @Test fun manual_fn() {
        var s = Settings()
        show("manual_fn") { CameraContent(byHand, CameraActions(settings = { s = it }), startFn = true) { Scene("astronaut") } }
        rule.onNodeWithText("Tỉ lệ").performClick()
        rule.onNodeWithText("1:1").performClick()
        assertEquals(Shape.SQUARE, s.shape)
    }

    @Test fun manual_look() {
        val made = thumbs("astronaut")
        show("manual_look") { CameraContent(byHand.copy(thumbs = made, settings = Settings(look = Look.CINEMA_DAY)), CameraActions(), startDial = Dial.LOOK) { Scene("astronaut") } }
    }

    @Test fun camera_target() = show("camera_target") {
        CameraContent(CameraUi(hint = Hint.PAN_RIGHT, direction = way(Box(.26f, .16f, .98f, .88f)), stops = stops, zoom = zoom, mm = 23f, suggested = Look.WARM_FILM, tilt = 0f), CameraActions()) { Scene("coffee") }
    }

    @Test fun camera_card() = show("camera_card") {
        CameraContent(CameraUi(mode = CameraMode.CARD, page = page, cardSide = 1, pageCount = 1), CameraActions()) { Scene("receipt") }
    }

    @Test fun more_settings() = show("more_settings") { MoreSettings(Settings(), {}) {} }

    private fun drawOnChip(w: Int, h: Int, paint: android.graphics.Paint): Bitmap {
        val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 1)
        val node = android.graphics.RenderNode("look").apply { setPosition(0, 0, w, h); beginRecording().drawPaint(paint); endRecording() }
        android.graphics.HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node); createRenderRequest().setWaitForPresent(true).syncAndDraw() }
        val plane = reader.acquireNextImage().planes[0]
        val out = Bitmap.createBitmap(plane.rowStride / 4, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(plane.buffer) }
        return Bitmap.createBitmap(out, 0, 0, w, h)
    }

    /** The preview shader and the photo code are written twice; this keeps them alike. */
    @Test fun preview_shader_matches_the_photo() {
        nu.pattern.OpenCV.loadLocally()
        val photo = sample("coffee").copy(Bitmap.Config.ARGB_8888, false)
        val grade = Grade(Look.GOLD_FILM, .8f, ColorParams(exposure = .2f, warmth = -.1f))
        val shader = lookShader(grade, photo.width, photo.height)
        shader.setInputShader("content", android.graphics.BitmapShader(photo, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP))
        val drawn = drawOnChip(photo.width, photo.height, android.graphics.Paint().apply { this.shader = shader })
        fun rgb(b: Bitmap) = org.opencv.core.Mat(b.height, b.width, org.opencv.core.CvType.CV_8UC3).apply {
            val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            put(0, 0, ByteArray(px.size * 3) { i -> (px[i / 3] shr (16 - 8 * (i % 3))).toByte() })
        }
        val expected = grade.look.preview(rgb(photo), grade.strength, grade.first)
        val difference = org.opencv.core.Core.norm(expected, rgb(drawn), org.opencv.core.Core.NORM_L1) / (expected.total() * 3)
        println("shader difference: $difference levels")
        assertTrue("differs by $difference", difference < 2)
    }

    private val facts = listOf(FramePart.FOCAL to "35mm", FramePart.APERTURE to "f/1.8", FramePart.SHUTTER to "1/125s", FramePart.ISO to "ISO200")

    private fun keep(name: String, picture: Bitmap) {
        java.io.File("build/screens").mkdirs()
        java.io.File("build/screens/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun photo_frame() {
        val photo = sample("coffee")
        for (style in FrameStyle.entries) {
            val framed = PhotoFinisher.frame(photo, FrameDesign("Xiaomi 13", "Một sáng ở Đà Lạt", style = style), facts, "23.12.2026  08:30")
            keep("frame_${style.name.lowercase()}", framed)
            assertEquals(style != FrameStyle.ON_PHOTO, framed.height > photo.height)
            assertEquals(style == FrameStyle.BORDER, framed.width > photo.width)
        }
        val tall = Bitmap.createBitmap(photo, 100, 0, 300, 400)
        keep("frame_long", PhotoFinisher.frame(tall, FrameDesign("Xiaomi 13 của một người có tên rất dài", "Lời nhắn dài đến mức không thể nào nằm vừa trong khung ảnh này"), facts, "23.12.2026  08:30"))
        keep("frame_few", PhotoFinisher.frame(tall, FrameDesign("Xiaomi 13", "", setOf(FramePart.FOCAL)), facts, "23.12.2026  08:30"))
        keep("frame_words", PhotoFinisher.frame(tall, FrameDesign("Xiaomi 13", "Chỉ có chữ", emptySet()), facts, "23.12.2026  08:30"))
    }

    @Test fun frame_editor() {
        var s = Settings(frame = true, design = FrameDesign("Xiaomi 13", "Một sáng ở Đà Lạt"))
        show("frame_editor") { FrameEditor(s, 35) { s = it } }
        rule.onNodeWithText("ISO").performClick()
        assertTrue(FramePart.ISO !in s.design.parts)
        rule.onNodeWithText("Đen").performClick()
        assertEquals(FrameStyle.BLACK, s.design.style)
    }

    @Test fun manual_kelvin() {
        var set = Manual(kelvin = 4300)
        val able = able.copy(kelvins = com.trunks.cameraai.imaging.WhiteLight.STEPS, balances = WhiteBalance.entries)
        show("manual_kelvin") { CameraContent(CameraUi(mode = CameraMode.MANUAL, stops = stops, zoom = zoom, mm = 23f, abilities = able, manual = set), CameraActions(manual = { set = it }), startDial = Dial.BALANCE) { Scene("coffee") } }
        rule.onNodeWithText("4300K").assertIsDisplayed()
        rule.onNodeWithText("Nắng").performClick()
        assertEquals(Manual(balance = WhiteBalance.SUN), set)
    }

    /** Something like a hand-written name, on a pad that is 1 wide. */
    private val ink = listOf(
        (0..40).map { i -> val t = i / 40f; androidx.compose.ui.geometry.Offset(.2f + .5f * t, .3f + .09f * kotlin.math.sin(t * 22f) * (1.2f - t)) },
        (0..12).map { i -> androidx.compose.ui.geometry.Offset(.16f + .06f * i / 12f, .42f - .3f * i / 12f) },
        (0..12).map { i -> androidx.compose.ui.geometry.Offset(.15f + .6f * i / 12f, .44f - .04f * i / 12f) },
    )

    @Test fun sign_pad() {
        var made: Signature? = null
        show("sign_pad") { SignaturePad(ink, { made = it }) {} }
        rule.onNodeWithText("Xóa nét").performClick()
        rule.onNodeWithText("Xong").performClick()
        assertEquals(null, made)
        rule.onNodeWithContentDescription("Ô ký tên").performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(20f, 8f)) }; up() }
        rule.onNodeWithText("Xong").performClick()
        val sign = made!!
        assertEquals(1f, sign.lines.flatten().maxOf { it.x }, .01f)
        assertEquals(.4f, sign.height, .02f)
        assertEquals(sign.lines[0].size, Signature.decode(sign.encode())!!.lines[0].size)
    }

    @Test fun scan_sign() {
        var at by androidx.compose.runtime.mutableStateOf(Placed())
        val sign = Signature.of(ink)!!
        val paper = sample("receipt")
        show("scan_sign") { ScanContent(ScanUi(0, 1, ScanStyle.COLOR, signing = at), ScanActions()) { SignaturePlacer(paper, sign, at) { at = it } } }
        rule.onRoot().performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(-12f, -20f)) }; up() }
        rule.waitForIdle()
        assertTrue(at.x < .72f && at.y < .85f && at.size == .32f)
        // A quarter turn moves the lower right corner to the lower left.
        assertEquals(.15f, Placed().turned().x, 1e-4f)
        assertEquals(.72f, Placed().turned().y, 1e-4f)
    }

    @Test @Config(sdk = [35], qualifiers = "vi-w360dp-h640dp-xhdpi", application = android.app.Application::class)
    fun small_manual() {
        show("small_manual") { CameraContent(CameraUi(mode = CameraMode.MANUAL, stops = stops, zoom = zoom, mm = 23f, abilities = able), CameraActions(), startDial = Dial.FOCUS) { Scene("coffee") } }
        rule.onNodeWithContentDescription("Chụp").assertIsDisplayed()
    }

    @Test fun camera_portrait() {
        var s = Settings()
        show("camera_portrait") { CameraContent(CameraUi(mode = CameraMode.PORTRAIT, stops = stops, zoom = zoom, mm = 50f, hint = Hint.GOOD, subject = Box(.12f, .03f, .85f, .98f), task = "Đang xóa phông…"), CameraActions(settings = { s = it })) { Scene("astronaut") } }
        rule.onNodeWithText("f/1.4").performClick()
        assertEquals(1.4f, s.aperture)
    }

    @Test fun camera_night() = show("camera_night") {
        CameraContent(CameraUi(mode = CameraMode.NIGHT, stops = stops, zoom = zoom, mm = 23f, burst = 3, burstOf = 8, busy = true, settings = Settings(look = Look.CINEMA_NIGHT)), CameraActions()) { Scene("coffee") }
    }

    @Test fun editor_blur() = show("editor_blur") {
        EditorContent(EditorUi(sample("astronaut"), sample("astronaut"), portrait = PortraitSettings()), EditorActions(), startTab = 3)
    }

    @Test fun date_stamp() {
        val photo = sample("coffee").copy(Bitmap.Config.ARGB_8888, true)
        PhotoFinisher.stamp(photo, "26 12 23")
        java.io.File("build/screens").mkdirs()
        java.io.File("build/screens/stamp.png").outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(!photo.sameAs(sample("coffee")))
    }

    @Test fun permission() = show("permission") { PermissionScreen(false, {}, {}) }

    @Test fun editor_color() {
        var look: Look? = null
        val photo = sample("coffee")
        val made = thumbs("coffee")
        show("editor_color") { EditorContent(EditorUi(photo, photo, ColorParams(exposure = .3f, warmth = -.2f), Look.TRUE_TONE, thumbs = made), EditorActions(look = { look = it }), startTab = 1) }
        rule.onNodeWithText("Rực rỡ").performClick()
        assertEquals(Look.VIVID, look)
    }

    @Test fun editor_sharpen() {
        val photo = sample("coffee")
        show("editor_sharpen") { EditorContent(EditorUi(photo, photo, found = listOf(cup), blurred = setOf(cup), selected = cup, canUndo = true), EditorActions(), startTab = 4) }
        rule.onNodeWithText("Làm nét vật này (mờ)").assertIsDisplayed()
    }

    @Test fun scan_review() = show("scan_review") {
        ScanContent(ScanUi(0, 2, ScanStyle.COLOR), ScanActions()) { Image(sample("receipt").asImageBitmap(), null, Modifier.fillMaxSize()) }
    }

    @Test fun scan_corners() = show("scan_corners") {
        ScanContent(ScanUi(0, 1, ScanStyle.COLOR, adjusting = true), ScanActions()) { CornerEditor(sample("receipt"), page) {} }
    }

    @Test @Config(sdk = [35], qualifiers = "vi-w360dp-h640dp-xhdpi", application = android.app.Application::class)
    fun small_camera() {
        show("small_camera") { CameraContent(CameraUi(hint = Hint.PAN_LEFT), CameraActions()) { Scene("astronaut") } }
        rule.onNodeWithContentDescription("Chụp").assertIsDisplayed()
    }

    @Test @Config(sdk = [35], qualifiers = "vi-w360dp-h640dp-xhdpi", application = android.app.Application::class)
    fun small_scan() = show("small_scan") {
        ScanContent(ScanUi(0, 2, ScanStyle.GRAY), ScanActions()) { Image(sample("receipt").asImageBitmap(), null, Modifier.fillMaxSize()) }
    }

    private fun using(id: SkillId, angle: Int = 0) = ActiveSkill(id, angle, CameraMode.PHOTO, Settings())
    private fun lesson(active: ActiveSkill, box: Box?, pitch: Float) =
        SkillCoach.teach(active.way.goal, com.trunks.cameraai.imaging.Scene(listOfNotNull(box?.let { Detection(it, 41, .9f) }), 1f, 120.0, 0f, pitch))

    @Test fun skill_food() {
        val active = using(SkillId.FOOD)
        val cup = Box(.05f, .1f, .8f, .75f)
        var picked = -1
        var look: Look? = null
        show("skill_food") {
            CameraContent(
                CameraUi(settings = Settings().with(active.skill, active.way), skill = active, lesson = lesson(active, cup, -12f), hint = Hint.POINT_LOWER, subject = cup, tilt = 1f, stops = stops, zoom = zoom, mm = 50f, thumbs = thumbs("coffee")),
                CameraActions(skill = { _, i -> picked = i }, settings = { look = it.look }),
            ) { Scene("coffee") }
        }
        rule.onNodeWithText("Nâng máy lên cao, chúc xuống thêm").assertIsDisplayed()
        rule.onNodeWithText("Thẳng từ trên").performClick()
        assertEquals(1, picked)
        rule.onNodeWithText("Tự nhiên").performClick()
        assertEquals(Look.NONE, look)
    }

    @Test fun skill_good_portrait() {
        val active = using(SkillId.PORTRAIT)
        val person = Box(.17f, .1f, .85f, .98f)
        show("skill_portrait") {
            CameraContent(
                CameraUi(
                    mode = CameraMode.PORTRAIT, settings = Settings().with(active.skill, active.way), skill = active, hint = Hint.GOOD, subject = person, tilt = 0f, stops = stops, zoom = zoom, mm = 75f, thumbs = thumbs("astronaut"),
                    lesson = SkillCoach.teach(active.way.goal, com.trunks.cameraai.imaging.Scene(listOf(Detection(person, 0, .9f)), 0f, 120.0, 0f, 0f)),
                ), CameraActions(),
            ) { Scene("astronaut") }
        }
        rule.onNodeWithText("Đúng góc rồi, chụp thôi").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "vi-w360dp-h640dp-xhdpi") fun small_skill_trails() {
        val active = using(SkillId.NIGHT_CITY, 1)
        show("small_skill") {
            CameraContent(CameraUi(mode = CameraMode.LONG, settings = Settings().with(active.skill, active.way), skill = active, lesson = lesson(active, null, 0f), hint = Hint.GOOD, tilt = 0f, stops = stops, zoom = zoom, mm = 23f), CameraActions()) { Scene("coffee") }
        }
    }

    @Test fun skill_list() {
        var picked: SkillId? = null
        show("skill_list") { SkillList(null, SkillId.FOOD, { picked = it }) {} }
        rule.onNodeWithText("Thú cưng").performClick()
        assertEquals(SkillId.PET, picked)
    }

    @Test fun skill_steps() {
        var ended = false
        show("skill_steps") { SkillList(using(SkillId.WATER), null, {}) { ended = true } }
        rule.onNodeWithText("Tắt kỹ năng").performClick()
        assertTrue(ended)
    }

    private fun shaped(shape: Shape) = CameraUi(settings = Settings(shape = shape), stops = stops, zoom = zoom, mm = 23f, thumbs = thumbs("coffee"), hint = Hint.GOOD, subject = Box(.3f, .1f, .7f, .6f), tilt = 0f)
    @Test fun shape_full() = show("shape_full") { CameraContent(shaped(Shape.FULL), CameraActions()) { Scene("coffee") } }
    @Test fun shape_wide() = show("shape_16_9") { CameraContent(shaped(Shape.SIXTEEN_NINE), CameraActions()) { Scene("coffee") } }
    @Test @Config(qualifiers = "vi-w360dp-h640dp-xhdpi") fun shape_small() = show("shape_small") { CameraContent(shaped(Shape.FULL), CameraActions()) { Scene("coffee") } }

    @Test fun shape_choice() {
        var shape = Shape.FOUR_THREE
        rule.setContent { CameraAiTheme { Surface(Modifier.fillMaxSize()) { CameraContent(shaped(Shape.SQUARE), CameraActions(settings = { shape = it.shape })) { Scene("coffee") } } } }
        rule.onNodeWithContentDescription("Tỉ lệ").performClick()
        rule.onRoot().captureRoboImage("build/screens/shape_choice.png", RoborazziOptions())
        rule.onNodeWithText("Full").performClick()
        assertEquals(Shape.FULL, shape)
    }

    /** Everything that can be touched is large enough for a finger. */
    private fun touchable() = rule.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().forEach { n ->
        val dp = n.layoutInfo.density.density
        val name = n.config.toString()
        assertTrue("${n.size.height / dp} high: $name", n.size.height / dp >= 47.5f)
        assertTrue("${n.size.width / dp} wide: $name", n.size.width / dp >= 43.5f)
    }

    @Test fun touch_camera() { show("touch_camera") { CameraContent(shaped(Shape.FOUR_THREE), CameraActions()) { Scene("coffee") } }; touchable() }
    @Test fun touch_menu() { show("touch_menu") { CameraContent(shaped(Shape.FOUR_THREE), CameraActions(), startFn = true) { Scene("coffee") } }; touchable() }
    @Test fun touch_manual() { show("touch_manual") { CameraContent(byHand, CameraActions(), startFn = true) { Scene("coffee") } }; touchable() }
    @Test fun touch_ai() { show("touch_ai") { CameraContent(shaped(Shape.FOUR_THREE).copy(mode = CameraMode.AI), CameraActions()) { Scene("coffee") } }; touchable() }
    @Test fun touch_skill() {
        val active = using(SkillId.WATER)
        show("touch_skill") { CameraContent(CameraUi(mode = CameraMode.LONG, settings = Settings().with(active.skill, active.way), skill = active, lesson = lesson(active, null, 0f), stops = stops, zoom = zoom, mm = 23f), CameraActions()) { Scene("coffee") } }
        touchable()
    }
    @Test fun touch_modes() { show("touch_modes") { ModeList(CameraMode.PHOTO) {} }; touchable() }

    /** The user can set larger letters for the whole phone. */
    @Test fun large_letters() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        show("large_camera") { CameraContent(byHand, CameraActions(), startFn = true) { Scene("coffee") } }
        rule.onNodeWithContentDescription("Chụp").assertIsDisplayed()
        rule.onNodeWithText("Gợi ý góc").assertIsDisplayed()
    }

    @Test fun large_letters_photo() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        show("large_photo") { CameraContent(shaped(Shape.FOUR_THREE), CameraActions()) { Scene("coffee") } }
        rule.onNodeWithText("Chân dung").assertIsDisplayed()
    }

    @Test fun mode_list() {
        var mode = CameraMode.PHOTO
        show("mode_list") { ModeList(CameraMode.PHOTO) { mode = it } }
        rule.onNodeWithText("Phơi lâu").performClick()
        assertEquals(CameraMode.LONG, mode)
    }

    @Test fun editor_adjust() {
        var p = ColorParams()
        show("editor_adjust") { EditorContent(EditorUi(sample("coffee"), sample("coffee"), ColorParams(exposure = .3f), Look.TRUE_TONE), EditorActions(change = { p = it }), startTab = 2) }
        rule.onNodeWithText("Ảnh gốc").performClick()
        assertTrue(p.isNeutral)
    }

    @Test fun mode_long() = show("mode_long") { CameraContent(CameraUi(mode = CameraMode.LONG, stops = stops, zoom = zoom, mm = 23f, burst = 5, burstOf = 16, busy = true, thumbs = thumbs("coffee")), CameraActions()) { Scene("coffee") } }

    @Test fun mode_hdr() = show("mode_hdr") { CameraContent(CameraUi(mode = CameraMode.HDR, stops = stops, zoom = zoom, mm = 23f, thumbs = thumbs("coffee"), hint = Hint.GOOD), CameraActions()) { Scene("coffee") } }

    @Test fun zoom_ring() = show("zoom_ring") { CameraContent(CameraUi(stops = stops, zoom = zoom, mm = 23f, thumbs = thumbs("coffee")), CameraActions(), startZoom = true) { Scene("coffee") } }
    @Test fun zoom_ring_between() = show("zoom_ring_mid") { CameraContent(CameraUi(stops = stops, zoom = zoom, mm = 60f, thumbs = thumbs("coffee")), CameraActions(), startZoom = true) { Scene("coffee") } }

    @Test fun zoom_by_tap_and_slide() {
        val asked = ArrayList<Pair<Float, Boolean>>()
        var mm by androidx.compose.runtime.mutableFloatStateOf(23f)
        rule.setContent { CameraAiTheme { CameraContent(CameraUi(stops = stops, zoom = zoom, mm = mm), CameraActions(zoom = { to, done -> mm = to; asked += to to done })) { Scene("coffee") } } }
        rule.onNodeWithText("3.2").performClick()
        assertEquals(75f to true, asked.last())
        rule.onNodeWithContentDescription("Thu phóng").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue(asked.last().second)
        assertTrue(asked.last().first > 75f)
    }
}
