package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.ScanStyle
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
        rule.onNodeWithText("Góc đẹp, chụp thôi").assertIsDisplayed()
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

    @Test fun permission() = show("permission") { PermissionScreen(false, {}, {}) }

    @Test fun editor_color() {
        var params: ColorParams? = null
        val photo = sample("coffee")
        show("editor_color") { EditorContent(EditorUi(photo, photo, ColorParams(exposure = .3f, warmth = -.2f)), EditorActions(change = { params = it })) }
        rule.onNodeWithText("Ấm").performClick()
        assertTrue(params!!.warmth > 0)
    }

    @Test fun editor_sharpen() {
        val photo = sample("coffee")
        show("editor_sharpen") { EditorContent(EditorUi(photo, photo, found = listOf(cup), blurred = setOf(cup), selected = cup, canUndo = true), EditorActions(), startTab = 1) }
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
}
