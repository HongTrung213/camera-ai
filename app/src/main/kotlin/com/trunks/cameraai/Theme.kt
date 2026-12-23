package com.trunks.cameraai

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** A black camera body with a white and amber display. */
private val Colors = darkColorScheme(
    primary = Color(0xFFFFA733), onPrimary = Color(0xFF241500),
    primaryContainer = Color(0xFF4A3212), onPrimaryContainer = Color(0xFFFFE0B5),
    secondaryContainer = Color(0xFF4A3212), onSecondaryContainer = Color(0xFFFFE0B5),
    background = Color(0xFF0B0B0C), onBackground = Color(0xFFF1F1F2),
    surface = Color(0xFF0B0B0C), onSurface = Color(0xFFF1F1F2),
    surfaceContainerLow = Color(0xFF161719),
    surfaceVariant = Color(0xFF26282B), onSurfaceVariant = Color(0xFFB4B7BC),
    outline = Color(0xFF6C6F75),
)

@Composable
fun CameraAiTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, content = content)
