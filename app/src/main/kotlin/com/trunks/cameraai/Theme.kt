package com.trunks.cameraai

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Black, so that nothing shines beside the photo. Amber marks what is chosen or switched on and leads the eye; white is
 * for the one button that finishes a task.
 */
private val Colors = darkColorScheme(
    primary = Color(0xFFFFB547), onPrimary = Color(0xFF1F1300),
    primaryContainer = Color(0xFF33260F), onPrimaryContainer = Color(0xFFFFDCA6),
    secondaryContainer = Color(0xFF33260F), onSecondaryContainer = Color(0xFFFFDCA6),
    background = Color.Black, onBackground = Color(0xFFFAFAFA),
    surface = Color.Black, onSurface = Color(0xFFFAFAFA),
    surfaceContainerLow = Color(0xFF111113), surfaceContainer = Color(0xFF18181B), surfaceContainerHigh = Color(0xFF1C1C1F), surfaceContainerHighest = Color(0xFF27272A),
    surfaceVariant = Color(0xFF1F1F23), onSurfaceVariant = Color(0xFFA9A9B2),
    outline = Color(0xFF74747E), outlineVariant = Color(0xFF2E2E33),
    error = Color(0xFFFF8A80), onError = Color.Black,
)

/** Behind words on the picture. Even on white they keep a contrast of more than 4.5. */
internal val Shade = Color(0xB8000000)
/** Behind whole panels on the picture. */
internal val Panel = Color(0xF0101012)
/** A chosen part of a dark bar. */
internal val Raised = Color(0xFF2C2C31)
/** Green, as cameras show that focus or level is right. */
internal val Confirm = Color(0xFF6FDC8C)

internal val SMALL = RoundedCornerShape(8.dp)
internal val MEDIUM = RoundedCornerShape(14.dp)
internal val LARGE = RoundedCornerShape(20.dp)

/** Drawn for Vietnamese, so that stacked accents stay clear at small sizes. */
internal val Letters = FontFamily(
    Font(R.font.be_vietnam_pro_regular), Font(R.font.be_vietnam_pro_medium, FontWeight.Medium),
    Font(R.font.be_vietnam_pro_semibold, FontWeight.SemiBold), Font(R.font.be_vietnam_pro_bold, FontWeight.Bold),
)

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = Letters, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val Type = Typography(
    headlineSmall = type(24, 32, FontWeight.SemiBold), titleLarge = type(20, 28, FontWeight.SemiBold), titleMedium = type(16, 24, FontWeight.SemiBold), titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24), bodyMedium = type(14, 21), bodySmall = type(13, 18),
    labelLarge = type(14, 20, FontWeight.SemiBold), labelMedium = type(12, 16, FontWeight.Medium), labelSmall = type(12, 16, FontWeight.Medium),
)

@Composable
fun CameraAiTheme(content: @Composable () -> Unit) = MaterialTheme(Colors, Shapes(extraSmall = SMALL, small = SMALL, medium = MEDIUM, large = LARGE, extraLarge = RoundedCornerShape(28.dp)), Type, content)
