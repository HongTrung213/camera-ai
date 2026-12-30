package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.trunks.cameraai.imaging.Collage
import com.trunks.cameraai.imaging.PhotoFacts
import com.trunks.cameraai.imaging.SceneTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "vi-w393dp-h851dp-xhdpi", application = android.app.Application::class)
class LibraryScreensTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("coffee", "chelsea", "astronaut", "receipt")
    private val samples by lazy { names.associateWith { BitmapFactory.decodeFile("${System.getProperty("samples")}/$it.jpg") } }
    private val pictures = object : Pictures {
        override suspend fun small(photo: Photo): Bitmap? = samples[names[(photo.id / 10 % 4).toInt()]]
        override suspend fun large(photo: Photo) = small(photo)
    }

    /** Noon of 28 December 2026 in the time zone of the test. */
    private val noon = java.util.GregorianCalendar(2026, 11, 28, 12, 0, 0).timeInMillis
    private fun stamp(time: Long) = java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.ROOT).format(time)
    private fun photo(id: Long, ending: String = "", time: Long = noon - id * 3_600_000, type: String = "jpg", trashed: Boolean = false, named: Long = time) =
        Photo(id, Uri.parse("content://media/external/images/media/$id"), "IMG_${stamp(named)}$ending.$type", time, time / 1000, 3000, 4000, 4_200_000, trashed)

    private val some = listOf(photo(1), photo(2, "_goc", noon - 3_600_000)) + (1L..14L).map { photo(it * 10) }
    private val tags = listOf(listOf(SceneTag.DRINK, SceneTag.FOOD), listOf(SceneTag.CAT), listOf(SceneTag.PERSON), listOf(SceneTag.PAPER))
    private val state = LibraryState(
        true, shots(some), shots(listOf(photo(200, trashed = true))), some.associate { it.id to PhotoFacts(tags[(it.id / 10 % 4).toInt()], if (it.id == 40L) 5f else 30f, it.id * 0x7F4A7C15F39CC0L) },
        setOf(shots(some)[1].key),
    )

    private fun show(name: String, content: @Composable () -> Unit) {
        rule.setContent { CameraAiTheme { Surface(Modifier.fillMaxSize(), content = content) } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/$name.png", RoborazziOptions())
    }

    private fun touchable() = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { n ->
        val dp = n.layoutInfo.density.density
        assertTrue("${n.size.width / dp} x ${n.size.height / dp}: ${n.config}", n.size.height / dp >= 47.5f && n.size.width / dp >= 43.5f)
    }

    @Test fun versions_of_a_photo_belong_together() {
        val a = photo(1, "_goc", named = noon, time = noon)
        val b = photo(2, "", named = noon, time = noon)
        val c = photo(3, "_edit", named = noon, time = noon + 90_000).let { it.copy(name = it.name.replace(".jpg", " (1).jpg")) }
        val raw = photo(4, type = "dng", named = noon, time = noon)
        val clean = photo(5, "_chandung_sach", named = noon, time = noon)
        val other = photo(6, "_dem", time = noon - 60_000)
        val all = shots(listOf(a, b, c, raw, other, clean))
        assertEquals(listOf(listOf(3L, 2L, 5L, 1L, 4L), listOf(6L)), all.map { s -> s.photos.map { it.id } })
        assertEquals(PhotoKind.EDIT, all[0].cover.kind)
        assertEquals(noon, all[0].time)
        assertEquals(PhotoKind.NIGHT, all[1].cover.kind)
    }

    @Test fun older_versions_are_found_by_the_second() {
        val a = photo(1, "_goc", named = noon + 10, time = noon + 10)
        val b = photo(2, "", named = noon + 400, time = noon + 400)
        assertEquals(1, shots(listOf(a, b)).size)
        // Two photos in the same second: nobody knows whose original it is.
        assertEquals(3, shots(listOf(a, b, photo(3, "", named = noon + 700, time = noon + 700))).size)
        // The user's own edits from before stay on their own.
        assertEquals(2, shots(listOf(b, photo(4, "_edit", time = noon + 500))).size)
        // A file with another name does no harm.
        assertEquals(PhotoKind.PHOTO, photo(9).copy(name = "abc.jpg").kind)
        assertNull(photo(9).copy(name = "abc.jpg").stamp)
    }

    @Test fun finds_words_without_accents() {
        assertTrue(matches("do uong", "Món ăn Đồ uống"))
        assertTrue(matches("BIỂN", "Biển bãi biển"))
        assertTrue(matches("bien 12", "Biển Thứ Hai, 28 tháng 12 2026"))
        assertFalse(matches("iển", "Biển"))
        assertFalse(matches("bien 11", "Biển Thứ Hai, 28 tháng 12 2026"))
    }

    @Test fun remembers_facts() {
        val notes = PhotoNotes(RuntimeEnvironment.getApplication(), null)
        notes.note(photo(1), PhotoFacts(listOf(SceneTag.CAT, SceneTag.INDOOR), 21.5f, -7))
        notes.note(photo(2), PhotoFacts(emptyList(), 3f, 9))
        notes.forget(listOf(2))
        val (changed, facts) = notes.facts().getValue(1)
        assertEquals(1, notes.facts().size)
        assertEquals(photo(1).changed, changed)
        assertEquals(listOf(SceneTag.CAT, SceneTag.INDOOR), facts.tags)
        assertEquals(-7L, facts.print)
        notes.like("a", true); notes.like("b", true); notes.like("a", false)
        assertEquals(setOf("b"), notes.liked())
    }

    @Test fun grid() {
        show("library") { LibraryContent(state, pictures, LibraryActions()) }
        touchable()
        rule.onNodeWithText("Mèo 4").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Ảnh chụp", substring = true).fetchSemanticsNodes().let { assertEquals(4, it.size) }
    }

    @Test fun search() {
        show("library_search_empty") { LibraryContent(state, pictures, LibraryActions(), start = LibraryStart(query = "")) }
        rule.onNodeWithText("Thử gõ", substring = true).performTextInput("meo")
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/library_search.png", RoborazziOptions())
        assertEquals(4, rule.onAllNodesWithContentDescription("Ảnh chụp", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun search_finds_nothing() = show("library_none") { LibraryContent(state, pictures, LibraryActions(), start = LibraryStart(query = "voi")) }
    @Test fun empty() = show("library_empty") { LibraryContent(LibraryState(true), pictures, LibraryActions()) }

    @Test fun chooses_several() {
        var removed = 0
        show("library_grid") { LibraryContent(state, pictures, LibraryActions(remove = { all, done -> removed = all.size; done(all.size) })) }
        rule.onAllNodesWithContentDescription("Ảnh chụp", substring = true).onFirst().performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("Đã chọn 1").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Ảnh chụp", substring = true)[2].performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/library_choose.png", RoborazziOptions())
        touchable()
        rule.onNodeWithText("Xóa").performClick()
        rule.waitForIdle()
        // The first one has two versions.
        assertEquals(3, removed)
        rule.onNodeWithText("Hoàn tác").assertIsDisplayed()
        rule.onRoot().captureRoboImage("build/screens/library_undo.png", RoborazziOptions())
    }

    @Test fun views_and_swipes() {
        var edited: Pair<Long, Boolean>? = null
        show("viewer") { LibraryContent(state, pictures, LibraryActions(edit = { p, grid -> edited = p.id to grid }), start = LibraryStart(state.shots[0].cover.uri, false)) }
        touchable()
        rule.onNodeWithText("Bản gốc").performClick()
        rule.onNodeWithText("Chỉnh").performClick()
        assertEquals(2L to false, edited)
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithText("Chỉnh").performClick()
        assertEquals(state.shots[1].cover.id to false, edited)
        rule.onRoot().captureRoboImage("build/screens/viewer_next.png", RoborazziOptions())
    }

    @Test fun deletes_one_version_or_all() {
        var gone = emptyList<Long>()
        var now by mutableStateOf(state)
        show("viewer_delete") {
            LibraryContent(now, pictures, LibraryActions(remove = { all, done ->
                gone = all.map { it.id }
                now = now.copy(shots = shots(now.shots.flatMap { it.photos } - all.toSet()))
                done(all.size)
            }), start = LibraryStart(state.shots[0].cover.uri))
        }
        rule.onNodeWithText("Xóa").performClick()
        rule.onNodeWithText("Chỉ xóa bản này").performClick()
        rule.waitForIdle()
        assertEquals(listOf(1L), gone)
        // The other version is now the photo, and there is nothing left to ask.
        rule.onNodeWithText("Xóa").performClick()
        rule.waitForIdle()
        assertEquals(listOf(2L), gone)
        rule.onNodeWithText("Hoàn tác").assertIsDisplayed()
        rule.onNodeWithText("Chỉnh").assertIsDisplayed()
        rule.onRoot().captureRoboImage("build/screens/viewer_deleted.png", RoborazziOptions())
    }

    @Test fun asks_where_there_is_no_bin() {
        var erased = 0
        show("viewer_nobin") { LibraryContent(state, pictures, LibraryActions(erase = { all, _ -> erased = all.size }), start = LibraryStart(state.shots[1].cover.uri), hasBin = false) }
        rule.onNodeWithText("Xóa").performClick()
        rule.waitForIdle()
        assertEquals(0, erased)
        rule.onNodeWithText("Xóa hẳn").performClick()
        assertEquals(1, erased)
    }

    @Test fun bin() {
        var back = 0
        show("library_bin") { LibraryContent(state, pictures, LibraryActions(restore = { all, _ -> back = all.size }), start = LibraryStart(shelf = Shelf(Shelf.Part.BIN))) }
        rule.onAllNodesWithContentDescription("Ảnh chụp", substring = true).onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Khôi phục").performClick()
        assertEquals(1, back)
    }

    @Test fun tidy() {
        val near = listOf(photo(300, time = noon), photo(310, time = noon - 5_000))
        val more = LibraryState(true, shots(some + near), facts = state.facts + (300L to PhotoFacts(tags[1], 25f, 0)) + (310L to PhotoFacts(tags[1], 40f, 1)))
        var removed = emptyList<Long>()
        show("tidy") { LibraryContent(more, pictures, LibraryActions(remove = { all, _ -> removed = all.map { it.id } }), start = LibraryStart(tidy = true)) }
        rule.onNodeWithText("Nét nhất").assertIsDisplayed()
        rule.onNodeWithText("Giữ ảnh nét nhất").performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/tidy_chosen.png", RoborazziOptions())
        touchable()
        rule.onNodeWithText("Xóa 1 ảnh").performClick()
        assertEquals(listOf(300L), removed)
    }

    @Test fun collage() {
        var made: Pair<List<Photo>, Collage>? = null
        val keys = state.shots.take(4).map { it.key }.toSet()
        show("collage") { LibraryContent(state, pictures, LibraryActions(collage = { p, way, _, _, _ -> made = p to way }), start = LibraryStart(chosen = keys, collage = true)) }
        rule.onNodeWithText("Một ảnh lớn").performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/collage_large.png", RoborazziOptions())
        rule.onNodeWithText("Lưu").performClick()
        assertEquals(Collage.LARGE_FIRST, made?.second)
        assertEquals(4, made?.first?.size)
    }

    @Test fun details() = show("details") { MoreAboutPhoto(photo(1), listOf("Đồ uống", "Món ăn"), "f/1.8   1/120 s   ISO 50   23 mm", "4,2 MB", {}) {} }

    private fun camera() = CameraUi(mode = CameraMode.PHOTO, stops = listOf(15, 23, 75), zoom = com.trunks.cameraai.imaging.ZoomScale.of(listOf(com.trunks.cameraai.imaging.Lens("0", 23f, listOf(12f, 23f, 75f), .52f, 30f))), mm = 23f)

    @Composable private fun Coffee() = androidx.compose.foundation.Image(samples.getValue("coffee").asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)

    @Test fun camera_names_the_scene() {
        var used: Any? = null
        show("scene_food") { CameraContent(camera().copy(scene = SceneTag.FOOD), CameraActions(skill = { id, _ -> used = id })) { Coffee() } }
        rule.onNodeWithText("Món ăn · Dùng kỹ năng món ăn").performClick()
        assertEquals(com.trunks.cameraai.imaging.SkillId.FOOD, used)
        touchable()
    }

    @Test fun camera_offers_a_mode() {
        var used: CameraMode? = null
        show("scene_paper") { CameraContent(camera().copy(scene = SceneTag.PAPER), CameraActions(mode = { used = it })) { Coffee() } }
        rule.onNodeWithText("Giấy tờ · Chuyển sang", substring = true).performClick()
        assertEquals(CameraMode.DOCUMENT, used)
    }

    @Test fun camera_says_nothing_when_switched_off() {
        show("scene_off") { CameraContent(camera().copy(scene = SceneTag.FOOD, code = "https://example.com", settings = Settings(scenes = false, codes = false)), CameraActions()) { Coffee() } }
        assertEquals(0, rule.onAllNodesWithText("kỹ năng món", substring = true).fetchSemanticsNodes().size + rule.onAllNodesWithText("Mã QR", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun camera_reads_a_code() {
        var opened: String? = null
        show("code") { CameraContent(camera().copy(code = "https://example.com/menu"), CameraActions(openCode = { opened = it })) { Coffee() } }
        rule.onNodeWithText("Mã QR: example.com/menu").performClick()
        rule.waitForIdle()
        assertNull(opened)
        rule.onNodeWithText("https://example.com/menu").assertIsDisplayed()
        rule.onNodeWithText("Mở").performClick()
        assertEquals("https://example.com/menu", opened)
        assertFalse(canOpen("intent://x#Intent;end"))
    }

    @Test fun every_scene_has_a_name() = SceneTag.entries.forEach { assertTrue(RuntimeEnvironment.getApplication().getString(it.label).isNotBlank()) }

    @Test @Config(qualifiers = "vi-w320dp-h568dp-xhdpi") fun small_screen() {
        RuntimeEnvironment.setFontScale(1.3f)
        show("small_viewer") { LibraryContent(state, pictures, LibraryActions(), start = LibraryStart(state.shots[0].cover.uri)) }
        rule.onNodeWithText("Đọc chữ").assertIsDisplayed()
    }
    @Test @Config(qualifiers = "vi-w320dp-h568dp-xhdpi") fun small_collage() = show("small_collage") { LibraryContent(state, pictures, LibraryActions(), start = LibraryStart(chosen = state.shots.take(3).map { it.key }.toSet(), collage = true)) }
}
