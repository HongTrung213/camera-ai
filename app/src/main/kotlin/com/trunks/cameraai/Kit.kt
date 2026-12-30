package com.trunks.cameraai

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** For small controls of a fixed size: large letters of the phone grow them a little, but do not cut them off. */
@Composable
fun Compact(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.1f)), content)
}

/** The one button on a screen that finishes what the user came for. */
@Composable
fun MainButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) = Button(
    onClick, modifier.heightIn(min = 48.dp), enabled, CircleShape,
    ButtonDefaults.buttonColors(Color(0xFFFAFAFA), Color(0xFF111113), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.outline),
) { content() }

/** For what can be done as well. */
@Composable
fun QuietButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) = Button(
    onClick, modifier.heightIn(min = 48.dp), enabled, CircleShape,
    ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.outline),
) { content() }

/** A picture that can be pressed, as wide and as high as a finger needs. */
@Composable
fun IconKey(@DrawableRes icon: Int, @StringRes name: Int, onClick: () -> Unit) = IconButton(onClick, Modifier.size(48.dp)) { Icon(painterResource(icon), stringResource(name)) }

/** One of several, or one that can be on or off. It is as high as a finger needs, though it looks lower. */
@Composable
fun Pill(on: Boolean, onClick: () -> Unit, text: String, enabled: Boolean = true) = Box(
    Modifier.height(48.dp).clip(CircleShape).selectable(on, enabled, Role.RadioButton, onClick = onClick), Alignment.Center,
) {
    Box(Modifier.heightIn(min = 38.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant).padding(16.dp, 8.dp), Alignment.Center) {
        Text(
            text, color = if (!enabled) MaterialTheme.colorScheme.outline else if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
        )
    }
}

/** A thin line with a round handle. Where values go both ways, the line grows from zero. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FineSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, valueRange: ClosedFloatingPointRange<Float> = 0f..1f) {
    val full = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val state = remember(valueRange) { SliderState(value, 0, valueRange) }.also { it.value = value }
    Slider(
        state, onChange, modifier, enabled,
        thumb = { Box(Modifier.size(24.dp).background(if (enabled) Color(0xFFFAFAFA) else full, CircleShape)) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                fun x(v: Float) = (v - valueRange.start) / (valueRange.endInclusive - valueRange.start) * size.width
                val zero = x(0f.coerceIn(valueRange))
                drawLine(empty, Offset(0f, center.y), Offset(size.width, center.y), 4.dp.toPx(), StrokeCap.Round)
                if (valueRange.start < 0) drawCircle(full, 4.dp.toPx(), Offset(zero, center.y))
                drawLine(full, Offset(zero, center.y), Offset(x(value), center.y), 4.dp.toPx(), StrokeCap.Round)
            }
        },
    )
}

/** Things that belong together, on a ground of their own. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(LARGE).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp, 6.dp), content = content)

@Composable
fun Heading(@StringRes text: Int, modifier: Modifier = Modifier) = Text(stringResource(text), modifier.padding(top = 12.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)

/** A picture and a name for one part of a screen; the chosen one is lit. */
@Composable
fun SectionKey(@DrawableRes icon: Int, @StringRes name: Int, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(
    modifier.height(64.dp).clip(MEDIUM).selectable(on, role = Role.Tab, onClick = onClick), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Row(Modifier.size(52.dp, 30.dp).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, CircleShape), Arrangement.Center, Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), pick(on))
    }
    Text(stringResource(name), color = pick(on), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false)
}
