package com.trunks.cameraai

import android.app.Application
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.lazy.grid.LazyGridState
import com.trunks.cameraai.imaging.Collage
import com.trunks.cameraai.imaging.PhotoFacts
import com.trunks.cameraai.imaging.SceneJudge
import com.trunks.cameraai.imaging.SceneTag
import com.trunks.cameraai.imaging.Tidy
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One picture file. [time] is when it was taken, in milliseconds. */
data class Photo(val id: Long, val uri: Uri, val name: String, val time: Long, val changed: Long, val width: Int, val height: Int, val bytes: Long, val trashed: Boolean = false) {
    /** The part of the name that all versions of one photo share. */
    val stamp: String? get() = STAMP.find(name)?.groupValues?.get(1)
    val kind: PhotoKind get() = if (name.endsWith(".dng")) PhotoKind.RAW else ENDING.find(name)?.groupValues?.get(1).orEmpty().let { end -> PhotoKind.entries.firstOrNull { end in it.endings } } ?: PhotoKind.PHOTO

    private companion object {
        val STAMP = Regex("""^(?:\.trashed-\d+-)?IMG_(\d{8}_\d{6}_\d{3})""")
        // The system adds a number in brackets when there is such a name already.
        val ENDING = Regex("""^(?:\.trashed-\d+-)?IMG_\d{8}_\d{6}_\d{3}([a-z_]*)""")
    }
}

/** The versions of a photo, the one to show for all of them first. */
enum class PhotoKind(val endings: Set<String> = emptySet()) {
    EDIT(setOf(AppModel.EDIT)), COLLAGE(setOf(AppModel.COLLAGE)), PHOTO(setOf("")), PORTRAIT(setOf(AppModel.PORTRAIT)), NIGHT(setOf(AppModel.NIGHT)), HDR(setOf(AppModel.HDR)), LONG(setOf(AppModel.LONG)),
    SHARP(setOf(AppModel.SHARP)), CLEAN(setOf("", AppModel.PORTRAIT, AppModel.NIGHT, AppModel.HDR, AppModel.LONG).map { it + AppModel.CLEAN }.toSet()), ORIGINAL(setOf(AppModel.ORIGINAL)), RAW,
}

/** One press of the shutter with everything that was made of it. [photos] starts with the one to show. */
data class Shot(val photos: List<Photo>) {
    val cover get() = photos.first()
    val time get() = photos.minOf { it.time }
    /** Stays the same when a version is added or deleted. */
    val key: String get() = cover.stamp ?: "id${cover.id}"
    val bytes get() = photos.sumOf { it.bytes }
}

/** Puts the versions of each photo together, the newest photo first. */
fun shots(photos: List<Photo>): List<Shot> {
    val groups = photos.groupBy { it.stamp ?: "id${it.id}" }.values.map { it.toMutableList() }.toMutableList()
    // Before 0.18 each version had a name of its own, but the originals still have the same second as the photo.
    val main = groups.filter { g -> g.any { it.kind < PhotoKind.SHARP && it.kind != PhotoKind.EDIT && it.kind != PhotoKind.COLLAGE } }.groupBy { it.first().time / 1000 }
    val lone = groups.filter { g -> g.size == 1 && g[0].kind in setOf(PhotoKind.SHARP, PhotoKind.CLEAN, PhotoKind.ORIGINAL) }
    for (group in lone) {
        val owner = main[group[0].time / 1000]?.singleOrNull() ?: continue
        owner += group
        groups.remove(group)
    }
    return groups.map { g -> Shot(g.sortedWith(compareBy({ it.kind.ordinal }, { -it.changed }, { -it.id }))) }.sortedWith(compareByDescending<Shot> { it.time }.thenByDescending { it.cover.id })
}

/** Lower case and without accents, so that "do an" finds "Đồ ăn". */
fun plain(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.replace('đ', 'd')

/** Whether every word of [query] starts a word of [text]. */
fun matches(query: String, text: String): Boolean {
    val words = plain(text).split(BREAK)
    return plain(query).split(BREAK).filter { it.isNotEmpty() }.all { part -> words.any { it.startsWith(part) } }
}
private val BREAK = Regex("""[^a-z0-9]+""")

/** Finds and deletes the app's photos. Android lets an app see and delete its own ones without any permission. All of it blocks. */
class LibraryStore(private val resolver: ContentResolver) {
    fun all(): List<Photo> {
        val columns = arrayOf(MediaColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.DATE_TAKEN, MediaColumns.DATE_ADDED, MediaColumns.DATE_MODIFIED, MediaColumns.WIDTH, MediaColumns.HEIGHT, MediaColumns.SIZE) +
            if (hasTrash) arrayOf(MediaColumns.IS_TRASHED) else emptyArray()
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.RELATIVE_PATH} LIKE ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("${Media.PHOTO_FOLDER}%"))
            if (hasTrash) putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        val found = ArrayList<Photo>()
        resolver.query(FOLDER, columns, query, null)?.use { c ->
            while (c.moveToNext()) {
                val added = c.getLong(3) * 1000
                found += Photo(
                    c.getLong(0), ContentUris.withAppendedId(FOLDER, c.getLong(0)), c.getString(1).orEmpty(), c.getLong(2).takeIf { it > 0 } ?: added, c.getLong(4),
                    c.getInt(5), c.getInt(6), c.getLong(7), hasTrash && c.getInt(8) == 1,
                )
            }
        }
        return found
    }

    /** Moves photos to the bin of the phone, where Android keeps them for 30 days, or back. Returns how many were moved. */
    fun trash(photos: List<Photo>, away: Boolean): Int = photos.count { attempt { resolver.update(it.uri, ContentValues().apply { put(MediaColumns.IS_TRASHED, if (away) 1 else 0) }, null, null) } }

    fun delete(photos: List<Photo>): Int = photos.count { attempt { resolver.delete(it.uri, null, null) } }

    /** One file that can not be changed does not stop the others. */
    private fun attempt(work: () -> Int) = try { work() > 0 } catch (e: Exception) { Log.w(AppModel.TAG, "change photo", e); false }

    companion object {
        private val FOLDER = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        /** Android 10 has no bin. */
        val hasTrash get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    }
}

/** What the app has found out about each photo, and which ones the user likes. Kept in the app's own storage. */
class PhotoNotes(context: Context, name: String? = "photos.db") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE facts (id INTEGER PRIMARY KEY, changed INTEGER NOT NULL, tags TEXT NOT NULL, sharp REAL NOT NULL, print INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE liked (shot TEXT PRIMARY KEY)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    /** The facts by photo, with the time of the file they were read from. */
    fun facts(): Map<Long, Pair<Long, PhotoFacts>> = readableDatabase.rawQuery("SELECT id, changed, tags, sharp, print FROM facts", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getLong(0), c.getLong(1) to PhotoFacts(c.getString(2).split(' ').mapNotNull { t -> SceneTag.entries.find { it.name == t } }, c.getFloat(3), c.getLong(4))) }
    }

    fun note(photo: Photo, facts: PhotoFacts) {
        writableDatabase.insertWithOnConflict("facts", null, ContentValues().apply {
            put("id", photo.id); put("changed", photo.changed); put("tags", facts.tags.joinToString(" ") { it.name }); put("sharp", facts.sharpness); put("print", facts.print)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun forget(ids: Collection<Long>) = ids.forEach { writableDatabase.delete("facts", "id = ?", arrayOf("$it")) }

    fun liked(): Set<String> = readableDatabase.rawQuery("SELECT shot FROM liked", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    fun like(shot: String, on: Boolean) {
        if (on) writableDatabase.insertWithOnConflict("liked", null, ContentValues().apply { put("shot", shot) }, SQLiteDatabase.CONFLICT_IGNORE)
        else writableDatabase.delete("liked", "shot = ?", arrayOf(shot))
    }
}

/** Gives the screens their pictures. */
interface Pictures {
    suspend fun small(photo: Photo): Bitmap?
    suspend fun large(photo: Photo): Bitmap?
}

data class LibraryState(
    val loaded: Boolean = false, val shots: List<Shot> = emptyList(), val bin: List<Shot> = emptyList(), val facts: Map<Long, PhotoFacts> = emptyMap(), val liked: Set<String> = emptySet(),
    /** How many photos are still to be looked at. */
    val left: Int = 0,
)

/** The photos taken with the app, and what is known about them. */
class Library(private val context: Application, private val app: AppModel, private val scope: CoroutineScope) : Pictures {
    private val store = LibraryStore(context.contentResolver)
    private val notes by lazy { PhotoNotes(context) }
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    /** Where the grid was left. */
    val place = LazyGridState()
    private var loading: Job? = null
    private var reading: Job? = null

    /** Reads the list again. */
    fun refresh() {
        loading?.cancel()
        loading = scope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    val all = store.all()
                    val changed = all.associate { it.id to it.changed }
                    val known = notes.facts()
                    notes.forget(known.keys - changed.keys)
                    _state.value.copy(
                        loaded = true, shots = shots(all.filter { !it.trashed }), bin = shots(all.filter { it.trashed }),
                        facts = known.filter { (id, note) -> changed[id] == note.first }.mapValues { it.value.second }, liked = notes.liked(),
                    )
                }
                _state.value = next
                // The key on the camera shows the last photo, also after the app was closed.
                val last = app.lastShot.value
                if (last?.progress == null && (last == null || next.shots.none { s -> s.photos.any { it.uri == last.uri } })) app.showLast(next.shots.firstOrNull()?.let { LastShot(it.cover.uri, small(it.cover)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "list photos", e)
                _state.update { it.copy(loaded = true) }
            }
        }
    }

    /** Looks at the photos it does not know yet, the newest first. It goes on until [rest] is called. */
    fun study() {
        if (reading?.isActive == true) return
        reading = scope.launch(Dispatchers.Default) {
            val failed = HashSet<Long>()
            while (isActive) {
                val now = _state.value
                val open = now.shots.map { it.cover }.filter { it.id !in now.facts && it.id !in failed }
                _state.update { it.copy(left = open.size) }
                val next = open.firstOrNull() ?: break
                try {
                    val facts = look(next)
                    notes.note(next, facts)
                    _state.update { it.copy(facts = it.facts + (next.id to facts)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(AppModel.TAG, "look at ${next.name}", e)
                    failed += next.id
                }
            }
        }
    }

    /** Leaves the processor to the camera. */
    fun rest() { reading?.cancel(); reading = null; _state.update { it.copy(left = 0) } }

    private fun look(photo: Photo): PhotoFacts {
        val picture = app.media.load(photo.uri, 1024)
        try {
            return PhotoFacts(SceneJudge.tags(app.engine.scenes.match(app.engine.read(picture)), app.engine.detect(picture)), Tidy.sharpness(picture), Tidy.print(picture))
        } finally {
            picture.release()
        }
    }

    fun stampOf(uri: Uri): String? = _state.value.shots.firstNotNullOfOrNull { s -> s.photos.find { it.uri == uri } }?.stamp

    fun like(shots: List<Shot>, on: Boolean) {
        _state.update { it.copy(liked = if (on) it.liked + shots.map { s -> s.key } else it.liked - shots.map { s -> s.key }.toSet()) }
        scope.launch(Dispatchers.IO) { shots.forEach { notes.like(it.key, on) } }
    }

    /** Puts photos in the bin, or deletes them on phones without one. */
    fun remove(photos: List<Photo>, done: (Int) -> Unit = {}) = change(done, photos.size) { if (LibraryStore.hasTrash) store.trash(photos, true) else store.delete(photos) }
    fun restore(photos: List<Photo>, done: (Int) -> Unit = {}) = change(done, photos.size) { store.trash(photos, false) }
    fun erase(photos: List<Photo>, done: (Int) -> Unit = {}) = change(done, photos.size) { store.delete(photos) }

    private fun change(done: (Int) -> Unit, wanted: Int, work: () -> Int) {
        scope.launch {
            val moved = withContext(Dispatchers.IO) { work() }
            if (moved < wanted) app.message.value = Message(R.string.library_failed)
            refresh()
            loading?.join()
            if (moved > 0) done(moved)
        }
    }

    /** Puts photos together on one sheet and saves it. */
    suspend fun join(photos: List<Photo>, way: Collage, ratio: Float, gap: Float): Uri = withContext(Dispatchers.Default) {
        val pictures = photos.map { app.media.load(it.uri, 2400) }
        try {
            val sheet = way.compose(pictures, SHEET, (SHEET * ratio).toInt(), gap)
            try { app.media.savePhoto(sheet, AppModel.COLLAGE) } finally { sheet.release() }
        } finally {
            pictures.forEach { it.release() }
        }
    }

    private val thumbs = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    override suspend fun small(photo: Photo): Bitmap? {
        val key = "${photo.id}:${photo.changed}"
        thumbs[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(photo.uri, Size(384, 384), null) }.recoverCatching { decode(photo.uri, 384) }.getOrNull()?.also { thumbs.put(key, it) }
        }
    }

    override suspend fun large(photo: Photo): Bitmap? = withContext(Dispatchers.IO) { runCatching { decode(photo.uri, 2800) }.onFailure { Log.w(AppModel.TAG, "open ${photo.name}", it) }.getOrNull() }

    private fun decode(uri: Uri, side: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        val scale = side.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }

    private companion object { const val SHEET = 2400 }
}

/** The day a photo was taken, for headings and for searching. */
fun day(time: Long): String = SimpleDateFormat("EEEE, d MMMM yyyy", VIETNAMESE).format(time).replaceFirstChar { it.uppercase(VIETNAMESE) }
internal val VIETNAMESE: Locale = Locale.forLanguageTag("vi")
