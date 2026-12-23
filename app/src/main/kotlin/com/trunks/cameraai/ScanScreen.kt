package com.trunks.cameraai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.IdCard
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.ScanStyle
import com.trunks.cameraai.imaging.TextLine
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.core.Core
import org.opencv.core.Mat

data class ScanUi(
    val index: Int, val count: Int, val style: ScanStyle, val adjusting: Boolean = false, val saving: Boolean = false, val reading: Boolean = false,
    val mark: String = "", val signing: Placed? = null, val signed: Boolean = false, val text: String? = null, val message: String? = null,
)

class ScanActions(
    val back: () -> Unit = {}, val adjust: () -> Unit = {}, val style: (ScanStyle) -> Unit = {}, val add: () -> Unit = {},
    val delete: () -> Unit = {}, val rotate: () -> Unit = {}, val read: () -> Unit = {}, val mark: (String) -> Unit = {}, val photos: () -> Unit = {},
    val copyText: (String) -> Unit = {}, val shareText: (String) -> Unit = {}, val closeText: () -> Unit = {}, val pdf: () -> Unit = {}, val images: () -> Unit = {}, val word: () -> Unit = {}, val share: () -> Unit = {},
    val sign: () -> Unit = {}, val signing: SignActions = SignActions(),
)

private fun render(app: AppModel, page: ScanPage, longSide: Int): Mat {
    val photo = app.media.load(page.file, longSide)
    val flat = DocumentScanner.flatten(photo, page.quad)
    photo.release()
    if (page.turns % 4 != 0) Core.rotate(flat, flat, page.turns % 4 - 1) // OpenCV numbers its turns from 0
    val clear = DocumentScanner.enhance(flat, page.style).also { flat.release() }
    val signature = app.signature.value
    if (page.sign == null || signature == null) return clear
    return clear.withSignature(signature, page.sign).also { clear.release() }
}

/** What gets saved: one picture per page, with both sides of a card together on one sheet. */
private fun sheets(app: AppModel, pages: List<ScanPage>): Sequence<Mat> = sequence {
    var i = 0
    while (i < pages.size) {
        val page = render(app, pages[i], Media.MAX_SIDE)
        val sheet = if (pages[i].card) {
            val back = pages.getOrNull(i + 1)?.takeIf { it.card }?.let { i++; render(app, it, Media.MAX_SIDE) }
            IdCard.sheet(listOfNotNull(page, back)).also { page.release(); back?.release() }
        } else page
        yield(sheet.withMark(app.mark.value).also { sheet.release() })
        i++
    }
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
    val signature by app.signature.collectAsStateWithLifecycle()
    /** The signature while it is being moved. */
    var signing by remember { mutableStateOf<Placed?>(null) }
    var writing by remember { mutableStateOf(false) }
    val back = { if (adjusting != null) adjusting = null else if (signing != null) signing = null else app.leaveScan() }
    BackHandler(onBack = back)

    val context = LocalContext.current
    val mark by app.mark.collectAsStateWithLifecycle()
    var reading by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf<String?>(null) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { it.forEach(app::importPage) }

    /** Reads all pages. Grey reads best, whatever style they are shown in, and a signature would only confuse. */
    fun read(use: suspend (List<List<TextLine>>) -> Unit) {
        if (reading) return
        reading = true
        scope.launch {
            try {
                use(app.engine.readText(pages.asSequence().map { render(app, it.copy(style = ScanStyle.GRAY, sign = null), Media.MAX_SIDE) }))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "read text", e)
                app.message.value = Message(R.string.text_failed)
            } finally {
                reading = false
            }
        }
    }

    fun word() = read { found ->
        if (found.all { it.isEmpty() }) app.message.value = Message(R.string.text_none)
        else try {
            withContext(Dispatchers.IO) { app.media.saveWord(found) }
            app.message.value = Message(R.string.saved_to, Media.PAPER_FOLDER)
        } catch (e: IOException) {
            Log.e(AppModel.TAG, "save word", e)
            app.message.value = Message(R.string.save_failed)
        }
    }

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

    fun pdf() = app.media.savePdf(sheets(app, pages).map { m -> m.toJpegPage().also { m.release() } }.toList())

    ScanContent(
        ScanUi(pager.currentPage, pages.size, page.style, adjusting != null, saving, reading, mark, signing, page.sign != null, text, message?.let { stringResource(it.text, *it.args) }),
        ScanActions(
            back = back,
            adjust = {
                val edited = adjusting
                if (edited == null) adjusting = page.quad else { app.changePage(page.copy(quad = edited)); adjusting = null }
            },
            style = { app.changePage(page.copy(style = it)) },
            add = { app.open(Screen.Camera) },
            delete = { app.deletePage(page) },
            rotate = { app.changePage(page.copy(turns = (page.turns + 1) % 4, sign = page.sign?.turned())) },
            read = { read { found -> text = found.filter { it.isNotEmpty() }.joinToString("\n\n") { page -> page.joinToString("\n") { it.text } } } },
            word = ::word,
            mark = { app.mark.value = it },
            photos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            copyText = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, it))
                app.message.value = Message(R.string.copied)
                text = null
            },
            shareText = { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it), null)) },
            closeText = { text = null },
            pdf = { save { pdf(); app.scanSaved = true; app.message.value = Message(R.string.saved_to, Media.PAPER_FOLDER) } },
            images = {
                save {
                    sheets(app, pages).forEach { m -> app.media.savePhoto(m, "_scan"); m.release() }
                    app.scanSaved = true
                    app.message.value = Message(R.string.saved_to, Media.PHOTO_FOLDER)
                }
            },
            sign = { if (signature == null) writing = true else signing = page.sign ?: Placed() },
            signing = SignActions(
                change = { signing = it },
                again = { writing = true },
                remove = { app.changePage(page.copy(sign = null)); signing = null },
                done = { app.changePage(page.copy(sign = signing)); signing = null },
            ),
            share = { save { app.media.share(pdf(), "application/pdf") } },
        ),
    ) {
        val quad = adjusting
        if (quad != null) {
            val photo by produceState<Bitmap?>(null, page.file) {
                value = withContext(Dispatchers.Default) { app.media.load(page.file, Media.PREVIEW_SIDE).let { m -> m.toBitmap().also { m.release() } } }
            }
            CornerEditor(photo, quad) { adjusting = it }
        } else if (signing != null && signature != null) {
            val clear = page.copy(sign = null)
            val picture by produceState<Bitmap?>(null, clear) {
                value = withContext(Dispatchers.Default) { render(app, clear, Media.PREVIEW_SIDE).let { m -> m.toBitmap().also { m.release() } } }
            }
            SignaturePlacer(picture, signature!!, signing!!) { signing = it }
        } else {
            HorizontalPager(pager, key = { pages[it].id }) { i ->
                val shown = pages[i]
                // Every signed page changes with the signature.
                val picture by produceState<Bitmap?>(null, shown, signature.takeIf { shown.sign != null }) {
                    value = withContext(Dispatchers.Default) { render(app, shown, Media.PREVIEW_SIDE).let { m -> m.toBitmap().also { m.release() } } }
                }
                Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), Alignment.Center) {
                    picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } ?: CircularProgressIndicator()
                }
            }
        }
    }
    if (writing) SignatureDialog({ app.keepSignature(it); writing = false; signing = signing ?: page.sign ?: Placed() }) { writing = false }
}

@Composable
fun ScanContent(ui: ScanUi, actions: ScanActions, picture: @Composable () -> Unit) {
    val idle = !ui.saving && !ui.reading
    var marking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(actions.back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(stringResource(R.string.scan_title, ui.index + 1, ui.count), Modifier.weight(1f))
            if (!ui.adjusting && ui.signing == null) {
                TextButton(actions.delete, enabled = idle) { Text(stringResource(R.string.delete_page)) }
                IconButton(actions.share, enabled = idle) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { picture() }
        Text(
            ui.message ?: if (ui.adjusting) stringResource(R.string.scan_adjust) else if (ui.signing != null) stringResource(R.string.sign_move) else if (ui.reading) stringResource(R.string.reading_text) else "",
            Modifier.fillMaxWidth().padding(8.dp), MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
        )
        if (ui.adjusting) {
            Button(actions.adjust, Modifier.fillMaxWidth().padding(16.dp)) { Text(stringResource(R.string.scan_done_corners)) }
            return@Column
        }
        if (ui.signing != null) { SignaturePanel(ui.signing, actions.signing); return@Column }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            ScanStyle.entries.forEach { s -> FilterChip(s == ui.style, { actions.style(s) }, { Text(stringResource(s.label)) }, enabled = idle) }
        }
        Column(Modifier.fillMaxWidth().padding(8.dp, 2.dp)) {
            @Composable
            fun Line(content: @Composable RowScope.(Modifier) -> Unit) = Row { content(Modifier.weight(1f)) }
            Line { each ->
                Tool(R.drawable.ic_corners, R.string.scan_corners, idle, each, actions.adjust)
                Tool(R.drawable.ic_rotate, R.string.rotate_page, idle, each, actions.rotate)
                Tool(R.drawable.ic_sign, R.string.sign, idle, each, actions.sign, on = ui.signed)
                Tool(R.drawable.ic_mark, R.string.mark, idle, each, { marking = true }, on = ui.mark.isNotBlank())
            }
            Line { each ->
                Tool(R.drawable.ic_text, R.string.read_text, idle, each, actions.read)
                Tool(R.drawable.ic_word, R.string.save_word, idle, each, actions.word)
                Tool(R.drawable.ic_image, R.string.save_images, idle, each, actions.images)
                Tool(R.drawable.ic_photos, R.string.add_from_photos, idle, each, actions.photos)
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 16.dp), Arrangement.spacedBy(8.dp)) {
            OutlinedButton(actions.add, Modifier.weight(1f), enabled = idle) { Text(stringResource(R.string.add_page), maxLines = 1) }
            Button(actions.pdf, Modifier.weight(1f), enabled = idle) { Text(stringResource(if (ui.saving) R.string.saving else R.string.save_pdf), maxLines = 1) }
        }
    }
    if (marking) MarkDialog(ui.mark, { actions.mark(it); marking = false }) { marking = false }
    ui.text?.let { TextDialog(it, actions) }
}

@Composable
private fun Tool(@DrawableRes icon: Int, @StringRes name: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit, on: Boolean = false) = Column(
    modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
    Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
) {
    val tone = if (!enabled) MaterialTheme.colorScheme.outline else if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Icon(painterResource(icon), null, tint = tone)
    Text(stringResource(name), color = tone, style = MaterialTheme.typography.bodySmall, maxLines = 1)
}

@Composable
private fun MarkDialog(now: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(now) }
    AlertDialog(
        onClose, { TextButton({ onSave(text.trim()) }) { Text(stringResource(R.string.scan_done_corners)) } },
        title = { Text(stringResource(R.string.mark)) },
        text = {
            Column {
                Text(stringResource(R.string.mark_why), Modifier.padding(bottom = 12.dp))
                OutlinedTextField(text, { text = it.take(80) }, label = { Text(stringResource(R.string.mark_text)) }, singleLine = true)
            }
        },
    )
}

@Composable
fun TextDialog(text: String, actions: ScanActions) = AlertDialog(
    actions.closeText,
    { if (text.isNotEmpty()) TextButton({ actions.copyText(text) }) { Text(stringResource(R.string.copy)) } },
    dismissButton = {
        if (text.isNotEmpty()) TextButton({ actions.shareText(text) }) { Text(stringResource(R.string.share)) }
        TextButton(actions.closeText) { Text(stringResource(R.string.close)) }
    },
    title = { Text(stringResource(R.string.text_title)) },
    text = { SelectionContainer(Modifier.verticalScroll(rememberScrollState())) { Text(text.ifEmpty { stringResource(R.string.text_none) }) } },
)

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
