package com.trunks.cameraai

import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(OpenCVLoader.initLocal()) { "OpenCV is missing for this processor" }
        enableEdgeToEdge()
        setContent {
            CameraAiTheme {
                Surface(Modifier.fillMaxSize()) {
                    when (val screen = model.screen.collectAsStateWithLifecycle().value) {
                        Screen.Camera -> CameraRoute(model)
                        is Screen.Edit -> EditorRoute(model, screen.uri)
                        Screen.Scan -> ScanRoute(model)
                    }
                }
            }
        }
    }
}
