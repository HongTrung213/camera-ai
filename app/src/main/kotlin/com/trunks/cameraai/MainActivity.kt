package com.trunks.cameraai

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencv.android.OpenCVLoader

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    private fun isShutterKey(code: Int) = (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && model.screen.value == Screen.Camera

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!isShutterKey(code)) return super.onKeyDown(code, event)
        if (event.repeatCount == 0) model.shutterKey.tryEmit(Unit)
        return true
    }

    override fun onKeyUp(code: Int, event: KeyEvent) = isShutterKey(code) || super.onKeyUp(code, event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(OpenCVLoader.initLocal()) { "OpenCV is missing for this processor" }
        enableEdgeToEdge()
        setContent {
            CameraAiTheme {
                Surface(Modifier.fillMaxSize()) {
                    when (val screen = model.screen.collectAsStateWithLifecycle().value) {
                        Screen.Camera -> CameraRoute(model)
                        is Screen.Edit -> EditorRoute(model, screen.uri, screen.from)
                        is Screen.Library -> LibraryRoute(model, screen)
                        Screen.Scan -> ScanRoute(model)
                    }
                }
            }
        }
    }
}
