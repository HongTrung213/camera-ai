package com.trunks.cameraai

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFFC5E07A), onPrimary = Color(0xFF1B2208),
    primaryContainer = Color(0xFF38431F), onPrimaryContainer = Color(0xFFE3F3B4),
    secondaryContainer = Color(0xFF38431F), onSecondaryContainer = Color(0xFFE3F3B4),
    background = Color(0xFF10120E), onBackground = Color(0xFFECEEE6),
    surface = Color(0xFF10120E), onSurface = Color(0xFFECEEE6),
    surfaceVariant = Color(0xFF272B22), onSurfaceVariant = Color(0xFFBFC4B5),
    outline = Color(0xFF6E7464),
)

@Composable
fun CameraAiTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, content = content)
