package com.trunks.cameraai

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
)

class EditorActions(
    val back: () -> Unit = {}, val save: () -> Unit = {}, val share: () -> Unit = {}, val change: (ColorParams) -> Unit = {},
    val auto: () -> Unit = {}, val look: (Look) -> Unit = {}, val select: (Detection?) -> Unit = {}, val sharpen: (Detection?) -> Unit = {},
    val stop: () -> Unit = {}, val undo: () -> Unit = {},
    val blur: (PortraitSettings?) -> Unit = {}, val startBlur: () -> Unit = {}, val focusOn: (Float, Float) -> Unit = { _, _ -> }, val strength: (Float) -> Unit = {},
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
            editor.portrait, editor.working, editor.strength, editor.thumbs,
        ),
        EditorActions(
            back, { editor.save() }, { editor.save { app.media.share(it, "image/jpeg") } }, editor::change, editor::auto, editor::style,
            { editor.selected = it }, editor::sharpen, editor::stopSharpening, editor::undo,
            editor::blur, editor::startBlur, editor::focusOn, editor::strengthen,
        ),
    )
}

@Composable
fun EditorContent(ui: EditorUi, actions: EditorActions, startTab: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    val idle = ui.shown != null && ui.progress == null && !ui.saving && !ui.working
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(actions.back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Box(Modifier.weight(1f))
            if (ui.canUndo) IconButton(actions.undo, enabled = idle) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo)) }
            IconButton(actions.share, enabled = idle) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
            Button(actions.save, Modifier.padding(start = 4.dp, end = 8.dp), enabled = idle) { Text(stringResource(if (ui.saving) R.string.saving else R.string.save)) }
        }
        Photo(ui, picking = tab == 2, focusing = tab == 1 && ui.portrait != null, actions, Modifier.weight(1f).fillMaxWidth())
        Text(
            ui.message ?: stringResource(R.string.hold_to_compare), Modifier.fillMaxWidth().padding(8.dp),
            color = if (ui.message != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
        PrimaryTabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.tab_color)) })
            Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.tab_blur)) })
            Tab(tab == 2, { tab = 2 }, text = { Text(stringResource(R.string.tab_sharpen)) })
        }
        Box(Modifier.fillMaxWidth().height(264.dp)) {
            when (tab) {
                0 -> ColorPanel(ui, idle, actions)
                1 -> BlurPanel(ui, idle, actions)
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
        val ratio = picture.width / picture.height.toFloat()
        Box(
            Modifier.aspectRatio(ratio).pointerInput(ui.found, picking, focusing) {
                detectTapGestures(
                    onLongPress = { comparing = true },
                    onPress = { tryAwaitRelease(); comparing = false },
                    onTap = { p ->
                        // Where boxes overlap, the smallest one is what the finger is aimed at.
                        if (focusing) actions.focusOn(p.x / size.width, p.y / size.height)
                        if (picking) actions.select(ui.found.filter { it.box.contains(p.x / size.width, p.y / size.height) }.minByOrNull { it.box.area })
                    },
                )
            },
        ) {
            Image(picture.asImageBitmap(), null, Modifier.fillMaxSize())
            if (picking && !comparing) {
                val accent = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize()) {
                    for (d in ui.found) {
                        val on = d == ui.selected
                        drawRoundRect(
                            if (on) accent else Color(0x99FFFFFF), Offset(d.box.left * size.width, d.box.top * size.height),
                            Size(d.box.width * size.width, d.box.height * size.height), CornerRadius(10.dp.toPx()), Stroke((if (on) 3 else 1).dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) {
    val p = ui.params
    val look = ui.look
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        LookStrip(ui.thumbs, look, null, enabled, actions.look)
        Column(Modifier.padding(horizontal = 16.dp)) { Settings(p, look, ui.strength, enabled, actions) }
    }
}

@Composable
private fun Settings(p: ColorParams, look: Look, strength: Float, enabled: Boolean, actions: EditorActions) {
    Column {
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button(actions.auto, enabled = enabled) { Text(stringResource(R.string.auto)) }
            FilterChip(p.isNeutral && look == Look.NONE, { actions.change(ColorParams()); actions.look(Look.NONE) }, { Text(stringResource(R.string.reset)) }, enabled = enabled)
        }
        if (look != Look.NONE) StrengthRow(strength, enabled = enabled, onChange = actions.strength)
        Setting(R.string.exposure, p.exposure, enabled) { actions.change(p.copy(exposure = it)) }
        Setting(R.string.contrast, p.contrast, enabled) { actions.change(p.copy(contrast = it)) }
        Setting(R.string.highlights, p.highlights, enabled) { actions.change(p.copy(highlights = it)) }
        Setting(R.string.shadows, p.shadows, enabled) { actions.change(p.copy(shadows = it)) }
        Setting(R.string.saturation, p.saturation, enabled) { actions.change(p.copy(saturation = it)) }
        Setting(R.string.warmth, p.warmth, enabled) { actions.change(p.copy(warmth = it)) }
    }
}

@Composable
private fun Setting(@StringRes label: Int, value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.width(104.dp), style = MaterialTheme.typography.bodyMedium)
        // Settle on exactly zero near the middle, which is hard to hit with a finger.
        Slider(value, { onChange(if (it in -0.04f..0.04f) 0f else it) }, Modifier.weight(1f), enabled, valueRange = -1f..1f)
        Text("%+d".format((value * 100).toInt()).replace("+0", "0"), Modifier.width(44.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BlurPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) {
    Column(Modifier.fillMaxSize().padding(20.dp, 14.dp), Arrangement.spacedBy(10.dp)) {
        val p = ui.portrait
        if (p == null) {
            Text(stringResource(R.string.blur_why), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(actions.startBlur, Modifier.fillMaxWidth(), enabled = enabled) { Text(stringResource(if (ui.working) R.string.blurring else R.string.blur_start)) }
            return@Column
        }
        Text(stringResource(R.string.blur_focus), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            APERTURES.forEach { f -> FilterChip(f == p.aperture, { actions.blur(p.copy(aperture = f)) }, { Text("f/$f") }, enabled = enabled) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Bokeh.entries.forEach { b -> FilterChip(b == p.bokeh, { actions.blur(p.copy(bokeh = b)) }, { Text(stringResource(b.label)) }, enabled = enabled) }
        }
        TextButton({ actions.blur(null) }, enabled = enabled) { Text(stringResource(R.string.blur_off)) }
    }
}

@Composable
private fun SharpenPanel(ui: EditorUi, enabled: Boolean, actions: EditorActions) {
    Column(Modifier.fillMaxSize().padding(20.dp), Arrangement.spacedBy(14.dp)) {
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
