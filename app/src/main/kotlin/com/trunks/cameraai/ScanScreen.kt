package com.trunks.cameraai

import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.ScanStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.core.Mat

data class ScanUi(
    val index: Int, val count: Int, val style: ScanStyle, val adjusting: Boolean = false, val saving: Boolean = false, val message: String? = null,
)

class ScanActions(
    val back: () -> Unit = {}, val adjust: () -> Unit = {}, val style: (ScanStyle) -> Unit = {}, val add: () -> Unit = {},
    val delete: () -> Unit = {}, val pdf: () -> Unit = {}, val images: () -> Unit = {}, val share: () -> Unit = {},
)

private fun render(app: AppModel, page: ScanPage, longSide: Int): Mat {
    val photo = app.media.load(page.file, longSide)
    val flat = DocumentScanner.flatten(photo, page.quad)
    photo.release()
    return DocumentScanner.enhance(flat, page.style).also { flat.release() }
}

@Composable
fun ScanRoute(app: AppModel) {
    val pages by app.pages.collectAsStateWithLifecycle()
    if (pages.isEmpty()) return
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(pages.lastIndex) { pages.size }
    val page = pages[pager.currentPage.coerceIn(pages.indices)]
    var adjusting by remember { mutableStateOf<Quad?>(null) }
    var saving by remember { mutableStateOf(false) }
    val message by app.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { if (message != null) { kotlinx.coroutines.delay(3500); app.message.value = null } }

    // Going back keeps the pages, so another one can be added.
    val back = { if (adjusting != null) adjusting = null else app.leaveScan() }
    BackHandler(onBack = back)

    fun save(work: () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.Default) { work() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "save scan", e)
                app.message.value = Message(R.string.save_failed)
            } finally {
                saving = false
            }
        }
    }

    fun pdf() = app.media.savePdf(pages.map { p -> render(app, p, Media.MAX_SIDE).let { m -> m.toJpegPage().also { m.release() } } })

    ScanContent(
        ScanUi(pager.currentPage, pages.size, page.style, adjusting != null, saving, message?.let { stringResource(it.text, *it.args) }),
        ScanActions(
            back = back,
            adjust = {
                val edited = adjusting
                if (edited == null) adjusting = page.quad else { app.changePage(page.copy(quad = edited)); adjusting = null }
            },
            style = { app.changePage(page.copy(style = it)) },
            add = { app.open(Screen.Camera) },
            delete = { app.deletePage(page) },
            pdf = { save { pdf(); app.scanSaved = true; app.message.value = Message(R.string.saved_to, Media.PDF_FOLDER) } },
            images = {
                save {
                    pages.forEach { p -> render(app, p, Media.MAX_SIDE).let { m -> app.media.savePhoto(m, "_scan"); m.release() } }
                    app.scanSaved = true
                    app.message.value = Message(R.string.saved_to, Media.PHOTO_FOLDER)
                }
            },
            share = { save { app.media.share(pdf(), "application/pdf") } },
        ),
    ) {
        val quad = adjusting
        if (quad != null) {
            val photo by produceState<Bitmap?>(null, page.file) {
                value = withContext(Dispatchers.Default) { app.media.load(page.file, Media.PREVIEW_SIDE).let { m -> m.toBitmap().also { m.release() } } }
            }
            CornerEditor(photo, quad) { adjusting = it }
        } else {
            HorizontalPager(pager, key = { pages[it].id }) { i ->
                val shown = pages[i]
                val picture by produceState<Bitmap?>(null, shown) {
                    value = withContext(Dispatchers.Default) { render(app, shown, Media.PREVIEW_SIDE).let { m -> m.toBitmap().also { m.release() } } }
                }
                Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), Alignment.Center) {
                    picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } ?: CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
fun ScanContent(ui: ScanUi, actions: ScanActions, picture: @Composable () -> Unit) {
    val idle = !ui.saving
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(actions.back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(stringResource(R.string.scan_title, ui.index + 1, ui.count), Modifier.weight(1f))
            if (!ui.adjusting) {
                TextButton(actions.delete, enabled = idle) { Text(stringResource(R.string.delete_page)) }
                IconButton(actions.share, enabled = idle) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { picture() }
        Text(
            ui.message ?: if (ui.adjusting) stringResource(R.string.scan_adjust) else "",
            Modifier.fillMaxWidth().padding(8.dp), MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
        )
        if (ui.adjusting) {
            Button(actions.adjust, Modifier.fillMaxWidth().padding(16.dp)) { Text(stringResource(R.string.scan_done_corners)) }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            ScanStyle.entries.forEach { s -> FilterChip(s == ui.style, { actions.style(s) }, { Text(stringResource(s.label)) }, enabled = idle) }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
            OutlinedButton(actions.adjust, Modifier.weight(1f), enabled = idle) { Text(stringResource(R.string.scan_corners)) }
            OutlinedButton(actions.add, Modifier.weight(1f), enabled = idle) { Text(stringResource(R.string.add_page)) }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 16.dp), Arrangement.spacedBy(8.dp)) {
            OutlinedButton(actions.images, Modifier.weight(1f), enabled = idle) { Text(stringResource(R.string.save_images)) }
            Button(actions.pdf, Modifier.weight(1f), enabled = idle) { Text(stringResource(if (ui.saving) R.string.saving else R.string.save_pdf)) }
        }
    }
}

private val ScanStyle.label: Int
    @StringRes get() = when (this) {
        ScanStyle.ORIGINAL -> R.string.style_original
        ScanStyle.COLOR -> R.string.style_color
        ScanStyle.GRAY -> R.string.style_gray
        ScanStyle.BLACK_WHITE -> R.string.style_bw
    }

@Composable
fun CornerEditor(photo: Bitmap?, quad: Quad, onChange: (Quad) -> Unit) {
    if (photo == null) { CircularProgressIndicator(); return }
    val now by rememberUpdatedState(quad)
    var held by remember { mutableStateOf<Int?>(null) }
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.padding(24.dp).aspectRatio(photo.width / photo.height.toFloat())) {
        Image(photo.asImageBitmap(), null, Modifier.fillMaxSize())
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { at -> held = now.corners.indices.minBy { i -> now.corners[i].let { (Offset(it.x * size.width, it.y * size.height) - at).getDistanceSquared() } } },
                    onDragEnd = { held = null }, onDragCancel = { held = null },
                ) { change, by ->
                    change.consume()
                    val i = held ?: return@detectDragGestures
                    onChange(Quad.of(now.corners.mapIndexed { n, c ->
                        if (n != i) c else Corner((c.x + by.x / size.width).coerceIn(0f, 1f), (c.y + by.y / size.height).coerceIn(0f, 1f))
                    }))
                }
            },
        ) {
            val points = quad.corners.map { Offset(it.x * size.width, it.y * size.height) }
            drawPath(Path().apply { moveTo(points[0].x, points[0].y); points.drop(1).forEach { lineTo(it.x, it.y) }; close() }, accent, style = Stroke(2.dp.toPx()))
            points.forEachIndexed { i, p ->
                drawCircle(Color(0x8010120E), (if (i == held) 20 else 14).dp.toPx(), p)
                drawCircle(accent, (if (i == held) 20 else 14).dp.toPx(), p, style = Stroke(2.5.dp.toPx()))
            }
        }
    }
}
