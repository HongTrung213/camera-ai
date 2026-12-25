package com.trunks.cameraai

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.Bokeh
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.PortraitSettings
import kotlinx.coroutines.delay

data class EditorUi(
    val original: Bitmap? = null, val shown: Bitmap? = null, val params: ColorParams = ColorParams(), val look: Look = Look.NONE,
    val found: List<Detection> = emptyList(), val blurred: Set<Detection> = emptySet(), val selected: Detection? = null,
    val progress: Float? = null, val saving: Boolean = false, val canUndo: Boolean = false, val message: String? = null,
    val portrait: PortraitSettings? = null, val working: Boolean = false, val strength: Float = 1f, val thumbs: Map<Look, Bitmap> = emptyMap(),
    val versions: List<Version> = emptyList(), val version: Version? = null,
)

class EditorActions(
    val back: () -> Unit = {}, val save: () -> Unit = {}, val share: () -> Unit = {}, val change: (ColorParams) -> Unit = {},
    val auto: () -> Unit = {}, val look: (Look) -> Unit = {}, val select: (Detection?) -> Unit = {}, val sharpen: (Detection?) -> Unit = {},
    val stop: () -> Unit = {}, val undo: () -> Unit = {},
    val blur: (PortraitSettings?) -> Unit = {}, val startBlur: () -> Unit = {}, val focusOn: (Float, Float) -> Unit = { _, _ -> }, val strength: (Float) -> Unit = {},
    val propose: () -> Unit = {}, val version: (Version) -> Unit = {},
)

@Composable
fun EditorRoute(app: AppModel, uri: Uri) {
    val scope = rememberCoroutineScope()
    val editor = remember(uri) { EditorModel(app, uri, scope) }
    DisposableEffect(editor) { onDispose { editor.release() } }
    val message by app.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { if (message != null) { delay(3500); app.message.value = null } }
    val back = { app.open(Screen.Camera) }
    BackHandler(onBack = back)
    LaunchedEffect(editor.failed) { if (editor.failed) { app.message.value = Message(R.string.open_failed); back() } }

    EditorContent(
        EditorUi(
            editor.original, editor.shown, editor.params, editor.look, editor.found, editor.blurred, editor.selected,
            editor.progress, editor.saving, editor.canUndo, message?.let { stringResource(it.text, *it.args) },
            editor.portrait, editor.working, editor.strength, editor.thumbs, editor.versions, editor.version,
        ),
        EditorActions(
            back, { editor.save() }, { editor.save { app.media.share(it, "image/jpeg") } }, editor::change, editor::auto, editor::style,
            { editor.selected = it }, editor::sharpen, editor::stopSharpening, editor::undo,
            editor::blur, editor::startBlur, editor::focusOn, editor::strengthen, editor::propose, editor::choose,
        ),
    )
}

@Composable
fun EditorContent(ui: EditorUi, actions: EditorActions, startTab: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    LaunchedEffect(tab, ui.shown != null) { if (tab == 0 && ui.shown != null) actions.propose() }
    val idle = ui.shown != null && ui.progress == null && !ui.saving && !ui.working
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(actions.back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Box(Modifier.weight(1f))
            if (ui.canUndo) IconButton(actions.undo, enabled = idle) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo)) }
            IconButton(actions.share, enabled = idle) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
            Button(actions.save, Modifier.padding(start = 4.dp, end = 8.dp), enabled = idle) { Text(stringResource(if (ui.saving) R.string.saving else R.string.save)) }
        }
        Photo(ui, picking = tab == 4, focusing = tab == 3 && ui.portrait != null, actions, Modifier.weight(1f).fillMaxWidth())
        Text(
            ui.message ?: stringResource(R.string.hold_to_compare), Modifier.fillMaxWidth().padding(8.dp),
            color = if (ui.message != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
        PrimaryTabRow(tab) {
            listOf(R.string.tab_ai, R.string.tab_color, R.string.tab_adjust, R.string.tab_blur, R.string.tab_sharpen).forEachIndexed { i, name ->
                // The text slot of a tab has side margins that cut the longest name on a phone.
                Tab(tab == i, { tab = i }, Modifier.height(48.dp), unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                    Text(stringResource(name), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                }
            }
        }
        // As low as the controls allow, because the photo matters most.
        Box(Modifier.fillMaxWidth().height(168.dp)) {
            when (tab) {
                0 -> VersionPanel(ui, idle, actions)
                1 -> ColorPanel(ui, idle, actions)
                2 -> AdjustPanel(ui, idle, actions)
                3 -> BlurPanel(ui, idle, actions)
                else -> SharpenPanel(ui, idle, actions)
            }
        }
    }
}

@Composable
private fun Photo(ui: EditorUi, picking: Boolean, focusing: Boolean, actions: EditorActions, modifier: Modifier) {
    var comparing by remember { mutableStateOf(false) }
    val picture = (if (comparing) ui.original else ui.shown)
    Box(modifier, Alignment.Center) {
        if (picture == null) { CircularProgressIndicator(); return@Box }
        // Where things are is known for the whole photo, of which only a part may be shown.
        val part = ui.version?.crop ?: WHOLE
        fun x(v: Float) = part.left + v * part.width
        fun y(v: Float) = part.top + v * part.height
        val ratio = picture.width / picture.height.toFloat()
        Box(
            Modifier.aspectRatio(ratio).pointerInput(ui.found, picking, focusing, part) {
                detectTapGestures(
                    onLongPress = { comparing = true },
                    onPress = { tryAwaitRelease(); comparing = false },
                    onTap = { p ->
                        // Where boxes overlap, the smallest one is what the finger is aimed at.
                        if (focusing) actions.focusOn(x(p.x / size.width), y(p.y / size.height))
                        if (picking) actions.select(ui.found.filter { it.box.contains(x(p.x / size.width), y(p.y / size.height)) }.minByOrNull { it.box.area })
                    },
                )
            },
        ) {
            Image(picture.asImageBitmap(), null, Modifier.fillMaxSize())
            if (picking && !comparing) {
                val accent = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize().clipToBounds()) {
                    for (d in ui.found) {
                        val on = d == ui.selected
                        drawRoundRect(
                            if (on) accent else Color(0x99FFFFFF), Offset((d.box.left - part.left) / part.width * size.width, (d.box.top - part.top) / part.height * size.height),
                            Size(d.box.width / part.width * size.width, d.box.height / part.height * size.height), CornerRadius(10.dp.toPx()), Stroke((if (on) 3 else 1).dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}

private val WHOLE = com.trunks.cameraai.imaging.Box(0f, 0f, 1f, 1f)

/** The photo as it is, and what the assistant would make of it, side by side. */
@Composable
private fun VersionPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    if (ui.versions.isEmpty()) { Text(stringResource(R.string.version_making), color = MaterialTheme.colorScheme.onSurfaceVariant); return@Box }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        ui.versions.forEachIndexed { i, v ->
            val on = if (ui.version == null) i == 0 else v === ui.version
            val shape = RoundedCornerShape(12.dp)
            Column(Modifier.clip(shape).selectable(on, enabled, Role.RadioButton) { actions.version(v) }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Image(
                    v.picture.asImageBitmap(), null, Modifier.size(92.dp, 112.dp).clip(shape).then(if (on) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
                    contentScale = ContentScale.Crop,
                )
                Text(stringResource(v.name), color = pick(on), fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ColorPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) = Column(Modifier.fillMaxSize().padding(vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
    LookStrip(ui.thumbs, ui.look, null, enabled, onPick = actions.look)
    if (ui.look != Look.NONE) StrengthRow(ui.strength, Modifier.padding(horizontal = 16.dp), enabled, actions.strength)
}

private enum class Adjustment(@param:StringRes val label: Int, val of: (ColorParams) -> Float, val set: ColorParams.(Float) -> ColorParams) {
    EXPOSURE(R.string.exposure, { it.exposure }, { copy(exposure = it) }),
    CONTRAST(R.string.contrast, { it.contrast }, { copy(contrast = it) }),
    HIGHLIGHTS(R.string.highlights, { it.highlights }, { copy(highlights = it) }),
    SHADOWS(R.string.shadows, { it.shadows }, { copy(shadows = it) }),
    SATURATION(R.string.saturation, { it.saturation }, { copy(saturation = it) }),
    WARMTH(R.string.warmth, { it.warmth }, { copy(warmth = it) }),
}

/** Pick what to change, then change it with the one slider. */
@Composable
private fun AdjustPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) {
    var now by rememberSaveable { mutableStateOf(Adjustment.EXPOSURE) }
    val p = ui.params
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
            Adjustment.entries.forEach { a ->
                val value = a.of(p)
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(if (a == now) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                        .selectable(a == now, enabled, Role.Tab) { now = a }.padding(12.dp, 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("%+d".format((value * 100).toInt()).replace("+0", "0"), color = if (value != 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(a.label), color = if (a == now) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // Settle on exactly zero near the middle, which is hard to hit with a finger.
        Slider(now.of(p), { v -> actions.change(now.set(p, if (v in -0.04f..0.04f) 0f else v)) }, Modifier.padding(horizontal = 20.dp), enabled, valueRange = -1f..1f)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween) {
            TextButton({ actions.change(ColorParams()); actions.look(Look.NONE) }, enabled = enabled && !(p.isNeutral && ui.look == Look.NONE)) { Text(stringResource(R.string.reset)) }
            TextButton(actions.auto, enabled = enabled) { Text(stringResource(R.string.auto_adjust)) }
        }
    }
}

@Composable
private fun BlurPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) {
    Column(Modifier.fillMaxSize().padding(20.dp, 10.dp), Arrangement.spacedBy(4.dp)) {
        val p = ui.portrait
        if (p == null) {
            Text(stringResource(R.string.blur_why), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(actions.startBlur, Modifier.fillMaxWidth(), enabled = enabled) { Text(stringResource(if (ui.working) R.string.blurring else R.string.blur_start)) }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.blur_focus), Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            TextButton({ actions.blur(null) }, enabled = enabled) { Text(stringResource(R.string.blur_off)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            APERTURES.forEach { f -> FilterChip(f == p.aperture, { actions.blur(p.copy(aperture = f)) }, { Text("f/$f") }, enabled = enabled) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Bokeh.entries.forEach { b -> FilterChip(b == p.bokeh, { actions.blur(p.copy(bokeh = b)) }, { Text(stringResource(b.label)) }, enabled = enabled) }
        }
    }
}

@Composable
private fun SharpenPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) {
    Column(Modifier.fillMaxSize().padding(20.dp, 12.dp), Arrangement.spacedBy(6.dp)) {
        if (ui.progress != null) {
            Text(stringResource(R.string.sharpening, (ui.progress * 100).toInt()))
            LinearProgressIndicator({ ui.progress }, Modifier.fillMaxWidth())
            TextButton(actions.stop) { Text(stringResource(R.string.cancel)) }
            return@Column
        }
        Text(stringResource(if (ui.found.isEmpty()) R.string.sharpen_none else R.string.sharpen_pick), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (ui.found.isNotEmpty()) {
            Button({ actions.sharpen(ui.selected) }, Modifier.fillMaxWidth(), enabled = enabled && ui.selected != null) {
                val mark = if (ui.selected in ui.blurred) " (${stringResource(R.string.blurry)})" else ""
                Text(stringResource(R.string.sharpen_object) + mark)
            }
        }
        OutlinedButton({ actions.sharpen(null) }, Modifier.fillMaxWidth(), enabled = enabled) { Text(stringResource(R.string.sharpen_all)) }
    }
}
