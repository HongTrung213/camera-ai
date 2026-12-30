package com.trunks.cameraai

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trunks.cameraai.imaging.Collage
import com.trunks.cameraai.imaging.SceneTag
import com.trunks.cameraai.imaging.Tidy
import java.text.SimpleDateFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which photos the grid shows. */
data class Shelf(val part: Part = Part.ALL, val tag: SceneTag? = null) { enum class Part { ALL, LIKED, BIN } }

class LibraryActions(
    val back: () -> Unit = {}, val pick: () -> Unit = {},
    /** The second value says whether the way back leads through the grid. */
    val edit: (Photo, Boolean) -> Unit = { _, _ -> }, val share: (List<Photo>) -> Unit = {},
    val like: (List<Shot>, Boolean) -> Unit = { _, _ -> }, val remove: (List<Photo>, (Int) -> Unit) -> Unit = { _, _ -> },
    val restore: (List<Photo>, (Int) -> Unit) -> Unit = { _, _ -> }, val erase: (List<Photo>, (Int) -> Unit) -> Unit = { _, _ -> },
    val read: (Photo) -> Unit = {}, val scan: (Photo) -> Unit = {}, val wallpaper: (Photo) -> Unit = {},
    val collage: (List<Photo>, Collage, Float, Float, () -> Unit) -> Unit = { _, _, _, _, _ -> },
)

/** What is open when the screen appears. */
class LibraryStart(
    val photo: android.net.Uri? = null, val grid: Boolean = true, val shelf: Shelf = Shelf(), val query: String? = null, val chosen: Set<String> = emptySet(),
    val tidy: Boolean = false, val collage: Boolean = false,
)

@Composable
fun LibraryRoute(app: AppModel, screen: Screen.Library) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by app.library.state.collectAsStateWithLifecycle()
    val last by app.lastShot.collectAsStateWithLifecycle()
    val message by app.message.collectAsStateWithLifecycle()
    var words by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { app.open(Screen.Edit(it, Screen.Library())) } }
    // Sharpening may still add a version.
    LaunchedEffect(last?.uri, last?.progress == null) { app.library.refresh() }
    LaunchedEffect(state.shots) { if (state.loaded) app.library.study() }
    DisposableEffect(Unit) { onDispose { app.library.rest() } }
    LaunchedEffect(message) { if (message != null) { delay(3500); app.message.value = null } }

    /** One longer piece of work at a time. */
    fun work(onError: Int, what: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.e(AppModel.TAG, "library", e)
                app.message.value = Message(onError)
            } finally { busy = false }
        }
    }

    LibraryContent(
        state, app.library, LibraryActions(
            back = { app.open(Screen.Camera) },
            pick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            edit = { photo, grid -> app.open(Screen.Edit(photo.uri, Screen.Library(photo.uri, grid))) },
            share = { photos -> app.media.share(photos.map { it.uri }, if (photos.any { it.kind == PhotoKind.RAW }) "image/*" else "image/jpeg") },
            like = app.library::like, remove = app.library::remove, restore = app.library::restore, erase = app.library::erase,
            read = { photo ->
                work(R.string.text_failed) {
                    val found = withContext(Dispatchers.Default) { app.media.load(photo.uri).let { m -> try { app.engine.readText(sequenceOf(m)) } finally { m.release() } } }
                    words = found.flatten().joinToString("\n") { it.text }
                }
            },
            scan = { app.importPage(it.uri) },
            wallpaper = { photo ->
                val set = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(photo.uri, "image/jpeg").putExtra("mimeType", "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                (context as Activity).startActivity(Intent.createChooser(set, null))
            },
            collage = { photos, way, ratio, gap, done ->
                work(R.string.save_failed) {
                    app.library.join(photos, way, ratio, gap)
                    app.library.refresh()
                    app.message.value = Message(R.string.saved_to, Media.PHOTO_FOLDER)
                    done()
                }
            },
        ),
        app.library.place, message?.let { stringResource(it.text, *it.args) }, LibraryStart(screen.open, screen.grid), busy, LibraryStore.hasTrash,
    )
    words?.let {
        TextDialog(it, ScanActions(copyText = { t -> context.copy(t); words = null }, shareText = { t ->
            words = null
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null))
        }, closeText = { words = null }), R.string.photo_text_title)
    }
}

internal fun Context.copy(text: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))

/** Opens the address in a code, or says that nothing can. */
internal fun Context.openAddress(text: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(text))); true
} catch (_: ActivityNotFoundException) { false }

@Composable
fun LibraryContent(
    state: LibraryState, pictures: Pictures, actions: LibraryActions, place: LazyGridState = remember { LazyGridState() }, message: String? = null,
    start: LibraryStart = LibraryStart(), busy: Boolean = false, hasBin: Boolean = true,
) {
    val context = LocalContext.current
    var shelf by remember { mutableStateOf(start.shelf) }
    var query by remember { mutableStateOf(start.query) }
    var choosing by remember { mutableStateOf(start.chosen.isNotEmpty()) }
    var chosen by remember { mutableStateOf(start.chosen) }
    var tidy by remember { mutableStateOf(start.tidy) }
    var collage by remember { mutableStateOf(start.collage) }
    /** The photo that was asked for from outside, until the list with it has arrived. */
    var wanted by remember { mutableStateOf(start.photo) }
    var open by remember { mutableStateOf(start.photo?.let { uri -> state.shots.find { s -> s.photos.any { it.uri == uri } } }?.key) }
    var grid by remember { mutableStateOf(start.grid) }
    /** What was deleted last, to take it back. */
    var gone by remember { mutableStateOf<List<Photo>?>(null) }
    var erasing by remember { mutableStateOf<List<Photo>?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.shots, wanted) {
        val uri = wanted ?: return@LaunchedEffect
        val found = state.shots.find { s -> s.photos.any { it.uri == uri } }
        if (found != null) { open = found.key; wanted = null } else { delay(4000); wanted = null; grid = true }
    }
    LaunchedEffect(gone) { if (gone != null) { delay(6000); gone = null } }
    LaunchedEffect(said) { if (said != null) { delay(3500); said = null } }

    val shown = remember(state.shots, state.bin, state.facts, state.liked, shelf, query) {
        val all = when (shelf.part) {
            Shelf.Part.ALL -> state.shots
            Shelf.Part.LIKED -> state.shots.filter { it.key in state.liked }
            Shelf.Part.BIN -> state.bin
        }.filter { shelf.tag == null || shelf.tag in state.tags(it) }
        query?.trim()?.takeIf { it.isNotEmpty() }?.let { q -> all.filter { matches(q, searchText(context, it, state.tags(it), it.key in state.liked)) } } ?: all
    }
    val picked = shown.filter { it.key in chosen }
    val stop = { choosing = false; chosen = emptySet(); collage = false }

    fun remove(photos: List<Photo>) {
        // Without a bin there is no way back, so ask first.
        if (!hasBin || photos.any { it.trashed }) erasing = photos
        else actions.remove(photos) { gone = photos }
        if (choosing) stop()
    }
    fun restore(photos: List<Photo>) { actions.restore(photos) { said = context.getString(R.string.restored) }; if (choosing) stop() }

    /** Where the open photo is, so that the next one takes its place when it is deleted. */
    var at by remember { mutableIntStateOf(0) }
    val viewing = open?.let { key -> key.takeIf { shown.any { it.key == key } } ?: shown.getOrNull(at.coerceAtMost(shown.lastIndex))?.key }
    LaunchedEffect(shown, viewing) {
        if (viewing != null) { open = viewing; at = shown.indexOfFirst { it.key == viewing } }
        // The last photo of the shelf was deleted.
        else if (open != null && wanted == null) { open = null; grid = true }
    }
    val leave = {
        when {
            tidy -> tidy = false
            collage -> collage = false
            viewing != null -> if (grid) open = null else actions.back()
            choosing -> stop()
            query != null -> query = null
            shelf != Shelf() -> shelf = Shelf()
            else -> actions.back()
        }
    }
    BackHandler(onBack = leave)

    Box(Modifier.fillMaxSize()) {
        when {
            wanted != null && viewing == null -> Text(stringResource(R.string.library_loading), Modifier.align(Alignment.Center), MaterialTheme.colorScheme.onSurfaceVariant)
            tidy -> TidyPage(state, pictures, leave) { remove(it) }
            collage && picked.size in COLLAGE -> CollagePage(picked.map { it.cover }, pictures, busy, leave) { photos, way, ratio, gap -> actions.collage(photos, way, ratio, gap) { stop(); shelf = Shelf(); query = null } }
            viewing != null -> Viewer(shown, viewing, { open = it }, state, pictures, actions, grid, busy, leave, { grid = true; open = null }, ::remove, ::restore)
            else -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (choosing) {
                        IconKey(R.drawable.ic_close, R.string.close, stop)
                        Text(stringResource(R.string.library_chosen, picked.size), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton({ chosen = shown.map { it.key }.toSet() }, Modifier.height(48.dp)) { Text(stringResource(R.string.tidy_choose_all)) }
                    } else {
                        IconKey(R.drawable.ic_back, R.string.back, leave)
                        if (query != null) SearchField(query!!, Modifier.weight(1f)) { query = it }
                        else {
                            Text(stringResource(R.string.library_title), Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleLarge)
                            IconKey(R.drawable.ic_search, R.string.library_search, { query = "" })
                            IconKey(R.drawable.ic_check, R.string.library_choose, { choosing = true })
                            IconKey(R.drawable.ic_photos, R.string.library_other, actions.pick)
                        }
                    }
                }
                Shelves(state, shelf, hasBin) { shelf = it }
                if (state.left > 0) Text(stringResource(R.string.library_studying, state.left), Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (shown.isEmpty()) { if (state.loaded) Nothing(state, shelf, query) }
                    else Grid(shown, state, pictures, place, choosing, chosen, shelf, query.isNullOrBlank(), { tidy = true }, { choosing = true; chosen = chosen + it }) { key ->
                        if (!choosing) { grid = true; open = key } else chosen = if (key in chosen) chosen - key else chosen + key
                    }
                }
                if (choosing) Compact { Row(Modifier.fillMaxWidth().padding(8.dp, 4.dp)) {
                    val some = picked.isNotEmpty()
                    val each = Modifier.weight(1f)
                    val all = picked.flatMap { it.photos }
                    if (shelf.part == Shelf.Part.BIN) {
                        Tool(R.drawable.ic_undo, R.string.restore, some, each, { restore(all) })
                        Tool(R.drawable.ic_trash, R.string.delete_forever, some, each, { remove(all) })
                    } else {
                        val loved = some && picked.all { it.key in state.liked }
                        Tool(R.drawable.ic_share, R.string.share, some, each, { actions.share(picked.map { it.cover }) })
                        Tool(if (loved) R.drawable.ic_heart_on else R.drawable.ic_heart, if (loved) R.string.unlike else R.string.like, some, each, { actions.like(picked, !loved) }, loved)
                        Tool(R.drawable.ic_collage, R.string.collage, some, each, { if (picked.size in COLLAGE) collage = true else said = context.getString(R.string.collage_limit) })
                        Tool(R.drawable.ic_trash, R.string.delete, some, each, { remove(all) })
                    }
                } }
            }
        }
        val deleted = gone
        // Above the buttons at the bottom.
        val notes = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp, 0.dp, 16.dp, 96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
        if (deleted != null) Row(notes.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.binned), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium)
            TextButton({ gone = null; restore(deleted) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.take_back)) }
        } else (said ?: message)?.let { Text(it, notes.padding(18.dp, 12.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium) }
    }
    erasing?.let { photos ->
        AlertDialog(
            { erasing = null }, { TextButton({ erasing = null; actions.erase(photos) { said = context.getString(R.string.erased) } }) { Text(stringResource(R.string.delete_forever), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ erasing = null }) { Text(stringResource(R.string.keep_it)) } },
            title = { Text(stringResource(R.string.delete_forever_title)) }, text = { Text(stringResource(R.string.delete_forever_why)) },
        )
    }
}

internal fun LibraryState.tags(shot: Shot): List<SceneTag> = facts[shot.cover.id]?.tags.orEmpty()
private val COLLAGE = 2..6

@Composable
private fun SearchField(query: String, modifier: Modifier, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        query, onChange, modifier.padding(end = 8.dp).focusRequester(focus), placeholder = { Text(stringResource(R.string.library_search_hint), maxLines = 1) }, singleLine = true, shape = CircleShape,
        trailingIcon = { if (query.isNotEmpty()) IconKey(R.drawable.ic_close, R.string.close, { onChange("") }) },
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
    )
}

@Composable
private fun Shelves(state: LibraryState, now: Shelf, hasBin: Boolean, onPick: (Shelf) -> Unit) {
    // Only what there is, the most frequent first.
    val tags = remember(state.shots, state.facts) { state.shots.flatMap { state.tags(it) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value } }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
        Pill(now == Shelf(), { onPick(Shelf()) }, stringResource(R.string.library_all))
        Pill(now.part == Shelf.Part.LIKED, { onPick(Shelf(Shelf.Part.LIKED)) }, stringResource(R.string.library_liked))
        tags.forEach { (tag, n) -> Pill(now.tag == tag, { onPick(if (now.tag == tag) Shelf() else Shelf(tag = tag)) }, "${stringResource(tag.label)} $n") }
        if (hasBin) Pill(now.part == Shelf.Part.BIN, { onPick(Shelf(Shelf.Part.BIN)) }, stringResource(R.string.library_bin))
    }
}

@Composable
private fun Nothing(state: LibraryState, shelf: Shelf, query: String?) = Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    val none = state.shots.isEmpty() && shelf.part != Shelf.Part.BIN
    Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), Alignment.Center) {
        Icon(painterResource(if (shelf.part == Shelf.Part.BIN) R.drawable.ic_trash else if (query.isNullOrBlank()) R.drawable.ic_photos else R.drawable.ic_search), null, Modifier.size(32.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        if (none) stringResource(R.string.library_empty) else if (!query.isNullOrBlank()) stringResource(R.string.library_not_found, query.trim()) else stringResource(R.string.library_none),
        Modifier.padding(top = 20.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
    )
    if (none) Text(stringResource(R.string.library_empty_why), Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Grid(
    shown: List<Shot>, state: LibraryState, pictures: Pictures, place: LazyGridState, choosing: Boolean, chosen: Set<String>, shelf: Shelf, offer: Boolean,
    onTidy: () -> Unit, onHold: (String) -> Unit, onTap: (String) -> Unit,
) {
    val context = LocalContext.current
    val days = remember(shown) { shown.groupBy { SimpleDateFormat("yyyyMMdd", VIETNAMESE).format(it.time) }.values.toList() }
    val messy = remember(state.shots, state.facts) { blurred(state).isNotEmpty() || similar(state).isNotEmpty() }
    LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.fillMaxSize(), place, PaddingValues(4.dp, 0.dp, 4.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (shelf.part == Shelf.Part.BIN) item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.library_bin_why), Modifier.padding(12.dp, 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        if (offer && messy && shelf == Shelf() && !choosing) item("tidy", { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.padding(12.dp, 4.dp).clip(LARGE).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = onTidy).padding(16.dp, 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_tidy), null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.tidy), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.tidy_found), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Icon(painterResource(R.drawable.ic_next), null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (group in days) {
            item("day${group.first().key}", { GridItemSpan(maxLineSpan) }) { Text(heading(context, group.first().time), Modifier.padding(12.dp, 14.dp, 12.dp, 6.dp), style = MaterialTheme.typography.titleSmall) }
            items(group, { it.key }) { shot -> Tile(shot, pictures, shot.key in state.liked, if (choosing) shot.key in chosen else null, { onHold(shot.key) }) { onTap(shot.key) } }
        }
    }
}

private fun heading(context: Context, time: Long): String {
    val now = System.currentTimeMillis()
    return when (day(time)) { day(now) -> context.getString(R.string.library_today); day(now - 86_400_000) -> context.getString(R.string.library_yesterday); else -> day(time) }
}

@Composable
internal fun Thumb(photo: Photo, pictures: Pictures, modifier: Modifier = Modifier) {
    val picture by produceState<Bitmap?>(null, photo.id, photo.changed) { value = pictures.small(photo) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) { picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Tile(shot: Shot, pictures: Pictures, liked: Boolean, chosen: Boolean?, onHold: () -> Unit = {}, note: String? = null, onTap: () -> Unit) {
    val name = stringResource(R.string.library_photo, SimpleDateFormat("HH:mm, d/M/yyyy", VIETNAMESE).format(shot.time))
    Box(Modifier.aspectRatio(1f).clip(SMALL).semantics { contentDescription = name; if (chosen != null) selected = chosen }.combinedClickable(role = Role.Button, onLongClick = onHold, onClick = onTap)) {
        Thumb(shot.cover, pictures, Modifier.fillMaxSize())
        if (chosen == true) Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        if (chosen != null) Mark(chosen, Modifier.align(Alignment.TopEnd).padding(6.dp))
        if (liked) Icon(painterResource(R.drawable.ic_heart_on), null, Modifier.align(Alignment.BottomStart).padding(6.dp).size(18.dp), Color.White)
        (note ?: if (shot.photos.size > 1) stringResource(R.string.versions_count, shot.photos.size) else null)?.let {
            Text(it, Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Shade, CircleShape).padding(7.dp, 2.dp), Color.White, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun Mark(on: Boolean, modifier: Modifier) = Box(modifier.size(24.dp).background(if (on) MaterialTheme.colorScheme.primary else Shade, CircleShape), Alignment.Center) {
    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(24.dp), if (on) MaterialTheme.colorScheme.onPrimary else Color.White)
}

/** Photos that seem blurred. Long exposures are meant to be. */
internal fun blurred(state: LibraryState): List<Shot> = state.shots.filter { s -> s.cover.kind != PhotoKind.LONG && s.cover.kind != PhotoKind.COLLAGE && state.facts[s.cover.id]?.let { it.sharpness < Tidy.BLURRED } == true }

/** Groups of photos of the same thing, the sharpest of each first. */
internal fun similar(state: LibraryState): List<List<Shot>> {
    val known = state.shots.filter { it.cover.id in state.facts && it.cover.kind != PhotoKind.COLLAGE }.sortedBy { it.time }
    return Tidy.similar(known, { it.time }, { state.facts.getValue(it.cover.id).print }).map { g -> g.sortedByDescending { state.facts.getValue(it.cover.id).sharpness } }.reversed()
}
