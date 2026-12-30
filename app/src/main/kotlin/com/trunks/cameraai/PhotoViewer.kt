package com.trunks.cameraai

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val PhotoKind.label: Int
    @StringRes get() = when (this) {
        PhotoKind.EDIT -> R.string.version_edit
        PhotoKind.COLLAGE -> R.string.version_collage
        PhotoKind.PHOTO -> R.string.version_photo
        PhotoKind.PORTRAIT -> R.string.version_portrait
        PhotoKind.NIGHT -> R.string.mode_night
        PhotoKind.HDR -> R.string.mode_hdr
        PhotoKind.LONG -> R.string.mode_long
        PhotoKind.SHARP -> R.string.version_sharp
        PhotoKind.CLEAN -> R.string.version_clean
        PhotoKind.ORIGINAL -> R.string.kind_original
        PhotoKind.RAW -> R.string.version_raw
    }

/** One photo as large as the screen. Sliding goes to the next, two fingers or two taps enlarge it, and one tap hides the buttons. */
@Composable
internal fun Viewer(
    shots: List<Shot>, open: String, onMove: (String) -> Unit, state: LibraryState, pictures: Pictures, actions: LibraryActions, fromGrid: Boolean, busy: Boolean,
    onBack: () -> Unit, onGrid: () -> Unit, onRemove: (List<Photo>) -> Unit, onRestore: (List<Photo>) -> Unit,
) {
    val pager = rememberPagerState(shots.indexOfFirst { it.key == open }.coerceAtLeast(0)) { shots.size }
    val list by rememberUpdatedState(shots)
    LaunchedEffect(pager) { snapshotFlow { list.getOrNull(pager.currentPage)?.key }.collect { if (it != null) onMove(it) } }
    val shot = shots.getOrNull(pager.currentPage) ?: return
    var bars by remember { mutableStateOf(true) }
    var version by remember(shot.key) { mutableStateOf<Long?>(null) }
    val photo = shot.photos.find { it.id == version } ?: shot.cover
    var asking by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val liked = shot.key in state.liked

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { shots.getOrNull(it)?.key ?: it }, pageSpacing = 16.dp) { i ->
            val here = shots.getOrNull(i) ?: return@HorizontalPager
            ZoomPhoto(if (here.key == shot.key) photo else here.cover, pictures, i == pager.settledPage) { bars = !bars }
        }
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (bars) {
            Column(Modifier.align(Alignment.TopCenter).background(Shade)) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.safeDrawing))
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconKey(R.drawable.ic_back, R.string.back, onBack)
                    Column(Modifier.weight(1f)) {
                        Text(SimpleDateFormat("HH:mm, d/M/yyyy", VIETNAMESE).format(shot.time), maxLines = 1, style = MaterialTheme.typography.titleSmall)
                        val tags = state.tags(shot).map { stringResource(it.label) }
                        if (tags.isNotEmpty()) Text(tags.joinToString(", "), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!fromGrid) IconKey(R.drawable.ic_photos, R.string.view_all, onGrid)
                    if (!photo.trashed) IconKey(R.drawable.ic_dots, R.string.library_more, { more = true })
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Shade)) {
                if (shot.photos.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp, 4.dp, 12.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
                    shot.photos.forEach { p ->
                        // The same kind can be there more than once, after several edits.
                        val same = shot.photos.filter { it.kind == p.kind }
                        val name = stringResource(p.kind.label)
                        Pill(p.id == photo.id, { version = p.id }, if (same.size == 1) name else stringResource(R.string.version_number, name, same.size - same.indexOf(p)))
                    }
                }
                Compact { Row(Modifier.fillMaxWidth().padding(8.dp, 4.dp)) {
                    val each = Modifier.weight(1f)
                    val plain = photo.kind != PhotoKind.RAW
                    if (photo.trashed) {
                        Tool(R.drawable.ic_undo, R.string.restore, true, each, { onRestore(shot.photos) })
                        Tool(R.drawable.ic_trash, R.string.delete_forever, true, each, { onRemove(shot.photos) })
                    } else {
                        Tool(R.drawable.ic_share, R.string.share, true, each, { actions.share(listOf(photo)) })
                        Tool(R.drawable.ic_tune, R.string.edit_photo, plain, each, { actions.edit(photo, fromGrid) })
                        Tool(if (liked) R.drawable.ic_heart_on else R.drawable.ic_heart, if (liked) R.string.unlike else R.string.like, true, each, { actions.like(listOf(shot), !liked) }, liked)
                        Tool(R.drawable.ic_text, R.string.read_photo, plain && !busy, each, { actions.read(photo) })
                        Tool(R.drawable.ic_trash, R.string.delete, true, each, { if (shot.photos.size > 1) asking = true else onRemove(shot.photos) })
                    }
                } }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
            }
        }
    }
    if (asking) AlertDialog(
        { asking = false },
        {
            Column(horizontalAlignment = Alignment.End) {
                TextButton({ asking = false; onRemove(shot.photos) }) { Text(stringResource(R.string.delete_all_versions, shot.photos.size), color = MaterialTheme.colorScheme.error) }
                TextButton({ asking = false; onRemove(listOf(photo)) }) { Text(stringResource(R.string.delete_this_version)) }
                TextButton({ asking = false }) { Text(stringResource(R.string.keep_it)) }
            }
        },
        title = { Text(stringResource(R.string.delete_title)) }, text = { Text(stringResource(R.string.delete_versions, shot.photos.size)) },
    )
    if (more) MoreSheet(photo, state.tags(shot).map { stringResource(it.label) }, actions) { more = false }
}

@Composable
private fun ZoomPhoto(photo: Photo, pictures: Pictures, settled: Boolean, onTap: () -> Unit) {
    val small by produceState<Bitmap?>(null, photo.id, photo.changed) { value = null; value = pictures.small(photo) }
    // null while it loads, and then the picture or null in the box if it can not be read
    val large by produceState<Array<Bitmap?>?>(null, photo.id, photo.changed) { value = null; value = arrayOf(pictures.large(photo)) }
    var scale by remember(photo.id) { mutableFloatStateOf(1f) }
    var shift by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var room by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(settled) { if (!settled) { scale = 1f; shift = Offset.Zero } }
    val picture = large?.get(0) ?: small
    val shape by rememberUpdatedState(picture?.let { it.width / it.height.toFloat() } ?: 1f)
    val tap by rememberUpdatedState(onTap)

    /** Enlarges around [at] and moves by [pan], but not past the edges of the picture. Returns whether anything changed. */
    fun move(zoom: Float, pan: Offset, at: Offset): Boolean {
        val next = (scale * zoom).coerceIn(1f, MOST)
        val w = minOf(room.width.toFloat(), room.height * shape)
        val from = at - Offset(room.width / 2f, room.height / 2f)
        val wanted = from - (from - shift) * (next / scale) + pan
        val x = ((w * next - room.width) / 2).coerceAtLeast(0f)
        val y = ((w / shape * next - room.height) / 2).coerceAtLeast(0f)
        val to = Offset(wanted.x.coerceIn(-x, x), wanted.y.coerceIn(-y, y))
        val changed = next != scale || to != shift
        scale = next
        shift = to
        return changed
    }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { room = it }
            .pointerInput(photo.id) { detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; shift = Offset.Zero } else move(2.5f, Offset.Zero, it) }) { tap() } }
            .pointerInput(photo.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val two = event.changes.count { it.pressed } > 1
                        // At the edge of an enlarged picture a further slide goes to the next one.
                        if ((two || scale > 1f) && event.changes.any { it.positionChanged() }) {
                            val moved = move(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: Offset.Zero)
                            if (moved || two) event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        Alignment.Center,
    ) {
        if (picture != null) Image(
            picture.asImageBitmap(), stringResource(photo.kind.label),
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }, contentScale = ContentScale.Fit,
        ) else if (large != null) Text(stringResource(R.string.library_unreadable), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else CircularProgressIndicator()
    }
}

private const val MOST = 8f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreSheet(photo: Photo, tags: List<String>, actions: LibraryActions, onClose: () -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    val context = LocalContext.current
    val taken by produceState("", photo.id) { value = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(photo.uri)?.use { exposure(ExifInterface(it)) } }.getOrNull().orEmpty() } }
    MoreAboutPhoto(photo, tags, taken, Formatter.formatShortFileSize(context, photo.bytes), { onClose(); actions.scan(photo) }) { onClose(); actions.wallpaper(photo) }
}

/** Such as "f/1.8  1/120 s  ISO 50  23 mm". */
internal fun exposure(exif: ExifInterface): String = listOfNotNull(
    exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { "f/%.1f".format(Locale.ROOT, it) },
    exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { if (it < .5) "1/${(1 / it).roundToInt()} s" else "%.1f s".format(Locale.ROOT, it) },
    exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 }?.let { "ISO $it" },
    exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0).takeIf { it > 0 }?.let { "$it mm" },
).joinToString("   ")

@Composable
fun MoreAboutPhoto(photo: Photo, tags: List<String>, exposure: String, size: String, onScan: () -> Unit, onWallpaper: () -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp)) {
    if (photo.kind != PhotoKind.RAW) Group {
        Line(R.drawable.ic_document, R.string.photo_scan, onScan)
        Line(R.drawable.ic_wallpaper, R.string.photo_wallpaper, onWallpaper)
    }
    Heading(R.string.photo_details)
    Group {
        Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
            Text(photo.name, style = MaterialTheme.typography.bodyMedium)
            Text(listOfNotNull("${photo.width} × ${photo.height}".takeIf { photo.width > 0 }, size).joinToString("   "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (exposure.isNotEmpty()) Text(exposure, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (tags.isNotEmpty()) Text("${stringResource(R.string.photo_tags)}: ${tags.joinToString(", ")}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Line(icon: Int, @StringRes name: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(icon), null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(name))
}
