package com.trunks.cameraai

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** Green, as cameras show that focus or level is right. */
internal val Confirm = Color(0xFF6FDC8C)

private val DIAL_RADIUS = 420.dp
private const val DIAL_STEP = 11f

/**
 * The bottom of the camera: a mode dial whose rim turns behind the shutter button. The name under the mark is chosen;
 * tap another name or turn the dial. Tapping the chosen name lists all of them.
 *
 * @param glass lets the picture behind show through
 */
@Composable
fun ModeDial(mode: CameraMode, onMode: (CameraMode) -> Unit, modifier: Modifier = Modifier, glass: Boolean = false, onAll: () -> Unit = {}, controls: @Composable () -> Unit) {
    val modes = CameraMode.entries
    val turn = remember { Animatable(mode.ordinal.toFloat()) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val pickMode by rememberUpdatedState(onMode)
    val radius = with(LocalDensity.current) { DIAL_RADIUS.toPx() }
    val spacing = radius * Math.toRadians(DIAL_STEP.toDouble()).toFloat()
    val accent = MaterialTheme.colorScheme.primary
    LaunchedEffect(mode) { turn.animateTo(mode.ordinal.toFloat(), spring(stiffness = 500f)) }
    val drag = rememberDraggableState { dx ->
        val before = turn.value.roundToInt()
        val next = (turn.value - dx / spacing).coerceIn(-.3f, modes.lastIndex + .3f)
        if (next.roundToInt() != before) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scope.launch { turn.snapTo(next) }
    }
    Box(
        modifier.fillMaxWidth().height(150.dp).clipToBounds().draggable(drag, Orientation.Horizontal, onDragStopped = {
            val chosen = modes[turn.value.roundToInt().coerceIn(0, modes.lastIndex)]
            pickMode(chosen)
            turn.animateTo(chosen.ordinal.toFloat(), spring(stiffness = 500f))
        }),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val top = 10.dp.toPx()
            val middle = Offset(size.width / 2, top + radius)
            drawCircle(Brush.verticalGradient(listOf(Color(0xFF34363A), Color(0xFF1B1C1E), Color(0xFF0B0B0C)).map { if (glass) it.copy(alpha = .55f) else it }, top, size.height), radius, middle)
            // The milled edge turns with the names.
            val reach = Math.toDegrees(size.width / 2.0 / radius).toFloat() + 2
            val fine = DIAL_STEP / 12
            var a = -reach - ((turn.value * DIAL_STEP) % fine)
            while (a < reach) {
                val r = Math.toRadians(a.toDouble())
                val dir = Offset(sin(r).toFloat(), -cos(r).toFloat())
                drawLine(Color(0xFF6A6D72), middle + dir * radius, middle + dir * (radius - 6.dp.toPx()), 1.3f.dp.toPx())
                a += fine
            }
            val x = size.width / 2
            drawPath(Path().apply { moveTo(x - 6.dp.toPx(), 1.dp.toPx()); lineTo(x + 6.dp.toPx(), 1.dp.toPx()); lineTo(x, 9.dp.toPx()); close() }, accent)
        }
        modes.forEach { m ->
            val on = m == mode
            Text(
                stringResource(m.label),
                Modifier.align(Alignment.TopCenter).padding(top = 18.dp).graphicsLayer {
                    val a = (m.ordinal - turn.value) * DIAL_STEP
                    val r = Math.toRadians(a.toDouble())
                    translationX = radius * sin(r).toFloat()
                    translationY = radius * (1 - cos(r)).toFloat()
                    rotationZ = a
                    alpha = 1 - (abs(a) / 45).coerceAtMost(.7f)
                }.clip(RoundedCornerShape(8.dp)).selectable(on, role = Role.Tab) { if (on) onAll() else onMode(m) }.padding(8.dp, 8.dp),
                color = if (on) accent else MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
            )
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { controls() }
    }
}

/** A round metal button in a dark ring. */
@Composable
fun ShutterButton(busy: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.take_photo)
    Box(
        Modifier.size(80.dp).background(Color(0xFF08080A), CircleShape).border(3.dp, Brush.verticalGradient(listOf(Color(0xFFE4E6EA), Color(0xFF6B6E74))), CircleShape)
            .padding(8.dp).clip(CircleShape).background(Brush.verticalGradient(if (busy) listOf(Color(0xFF6E7074), Color(0xFF4A4C50)) else listOf(Color.White, Color(0xFFC3C6CC))))
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    )
}

/** A key with what it does written below its name. */
@Composable
fun BodyKey(name: String, about: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) = Column(
    Modifier.size(58.dp, 48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color(0xFF26282B))
        .selectable(on, enabled, Role.Checkbox, onClick = onClick),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    val tone = if (!enabled) MaterialTheme.colorScheme.outline else if (on) MaterialTheme.colorScheme.primary else Color.White
    Text(name, color = tone, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    Text(about, color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else tone, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
}

/** One field of the camera's display: a small name above its value. Tapping it changes the value. */
@Composable
fun Tile(name: String, value: String, lit: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, dim: Boolean = false, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(2.dp, 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(
        value, color = if (!enabled) MaterialTheme.colorScheme.outline else if (lit) MaterialTheme.colorScheme.primary else if (dim) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
        fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
    )
}

/** The switches at the top, for every mode except manual. What is switched on is lit. */
@Composable
fun TopTiles(ui: CameraUi, actions: CameraActions, menu: Boolean, shapes: Boolean, onShapes: () -> Unit, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        TopKey(stringResource(R.string.fn_flash), state(ui.flash), ui.flash, actions.flash) { Icon(painterResource(if (ui.flash) R.drawable.ic_flash else R.drawable.ic_flash_off), null, Modifier.size(23.dp), it) }
        val timer = if (ui.timer == 0) state(false) else stringResource(R.string.timer_on, ui.timer)
        TopKey(stringResource(R.string.timer_off), timer, ui.timer > 0, actions.timer) { tone ->
            Icon(painterResource(R.drawable.ic_timer), null, Modifier.size(23.dp), tone)
            if (ui.timer > 0) Text(timer, color = tone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!ui.mode.isScan) TopKey(stringResource(R.string.fn_shape), ui.settings.shape.label, shapes, onShapes) { tone ->
            Text(ui.settings.shape.label, Modifier.border(1.6.dp, tone, RoundedCornerShape(6.dp)).padding(7.dp, 2.dp), tone, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
        }
        TopKey(stringResource(R.string.menu), stringResource(if (menu) R.string.menu_close else R.string.fn_open), menu, onMenu) { Icon(painterResource(R.drawable.ic_tune), null, Modifier.size(23.dp), it) }
    }
}

@Composable
private fun TopKey(name: String, value: String, lit: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) = Row(
    Modifier.height(48.dp).widthIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = name; stateDescription = value }.padding(horizontal = 6.dp),
    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) { content(if (lit) MaterialTheme.colorScheme.primary else Color.White) }

/** All shapes at once, each drawn as it will be. */
@Composable
fun ShapePanel(ui: CameraUi, screen: Float, onPick: (Shape) -> Unit) = Row(
    Modifier.fillMaxWidth().background(Color(0xF0101113), RoundedCornerShape(12.dp)).horizontalScroll(rememberScrollState()).padding(6.dp),
) {
    Shape.entries.forEach { shape ->
        val on = shape == ui.settings.shape
        val tone = if (on) MaterialTheme.colorScheme.primary else Color.White
        Column(Modifier.width(54.dp).clip(RoundedCornerShape(8.dp)).selectable(on, role = Role.RadioButton) { onPick(shape) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(34.dp)) {
                val tall = size.height.coerceAtMost(size.width * .72f * shape.on(screen))
                val box = Size(tall / shape.on(screen), tall)
                drawRoundRect(tone, Offset((size.width - box.width) / 2, (size.height - box.height) / 2), box, CornerRadius(2.dp.toPx()), if (on) Fill else Stroke(1.5f.dp.toPx()))
            }
            Text(shape.label, Modifier.padding(top = 4.dp), tone, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/** A key with a picture for the bottom of the camera. */
@Composable
fun IconKey(@DrawableRes icon: Int, about: String, on: Boolean, onClick: () -> Unit) = Column(
    Modifier.size(58.dp, 52.dp).clip(RoundedCornerShape(12.dp)).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color(0xCC26282B)).selectable(on, role = Role.Button, onClick = onClick),
    Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    val tone = if (on) MaterialTheme.colorScheme.primary else Color.White
    Icon(painterResource(icon), null, Modifier.size(22.dp), tone)
    Text(about, color = tone, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
}

@Composable
private fun state(on: Boolean) = stringResource(if (on) R.string.on else R.string.off)

@Composable
private fun FlashTile(ui: CameraUi, actions: CameraActions, modifier: Modifier) = Tile(stringResource(R.string.fn_flash), state(ui.flash), ui.flash, modifier, dim = !ui.flash, onClick = actions.flash)

@Composable
private fun TimerTile(ui: CameraUi, actions: CameraActions, modifier: Modifier) =
    Tile(stringResource(R.string.timer_off), if (ui.timer == 0) state(false) else stringResource(R.string.timer_on, ui.timer), ui.timer > 0, modifier, dim = ui.timer == 0, onClick = actions.timer)

@Composable
private fun ShapeTile(ui: CameraUi, open: Boolean, modifier: Modifier, onClick: () -> Unit) = Tile(stringResource(R.string.fn_shape), ui.settings.shape.label, open || ui.settings.shape != Shape.FOUR_THREE, modifier, onClick = onClick)

@Composable
fun MenuTile(open: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Tile(stringResource(R.string.menu), stringResource(if (open) R.string.menu_close else R.string.fn_open), open, modifier, onClick = onClick)

/** All switches at once, as on a camera's function menu. */
@Composable
fun MenuPanel(ui: CameraUi, actions: CameraActions, info: Boolean, onInfo: () -> Unit, onShapes: () -> Unit, onFrame: () -> Unit, onMore: () -> Unit) {
    val s = ui.settings
    @Composable
    fun Switch(@StringRes name: Int, on: Boolean, modifier: Modifier, next: Settings) = Tile(stringResource(name), state(on), on, modifier, dim = !on) { actions.settings(next) }
    Column(Modifier.fillMaxWidth().background(Color(0xF0101113), RoundedCornerShape(12.dp)).padding(6.dp)) {
        val pro = ui.mode == CameraMode.MANUAL
        val raw = pro && s.raw && ui.rawAble != false
        // The other modes have these at the top already.
        if (pro) Row {
            val each = Modifier.weight(1f)
            FlashTile(ui, actions, each)
            TimerTile(ui, actions, each)
            ShapeTile(ui, false, each, onShapes)
            Tile(stringResource(R.string.fn_file), if (raw) "RAW+J" else "JPEG", raw, each, enabled = pro && ui.rawAble != false) { actions.settings(s.copy(raw = !s.raw)) }
        }
        Row {
            val each = Modifier.weight(1f)
            Switch(R.string.fn_grid, s.grid, each, s.copy(grid = !s.grid))
            if (pro) Switch(R.string.fn_histogram, s.proHistogram, each, s.copy(proHistogram = !s.proHistogram)) else Switch(R.string.fn_histogram, s.histogram, each, s.copy(histogram = !s.histogram))
            Switch(R.string.fn_peaks, s.peaks, each, s.copy(peaks = !s.peaks))
            Switch(R.string.fn_coach, s.coach, each, s.copy(coach = !s.coach))
        }
        Row {
            val each = Modifier.weight(1f)
            Tile(stringResource(R.string.frame), state(s.frame), s.frame, each, dim = !s.frame, onClick = onFrame)
            Switch(R.string.fn_stamp, s.stamp, each, s.copy(stamp = !s.stamp))
            Tile(stringResource(R.string.fn_view), stringResource(if (info) R.string.fn_view_full else R.string.fn_view_clean), !info, each, onClick = onInfo)
            Tile(stringResource(R.string.fn_gallery), stringResource(R.string.fn_open), false, each, onClick = actions.pick)
        }
        Text(
            stringResource(R.string.menu_more), Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onMore).padding(10.dp),
            MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
        )
    }
}
