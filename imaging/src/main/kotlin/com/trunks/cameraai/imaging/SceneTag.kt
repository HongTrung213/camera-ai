package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvException
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.QRCodeDetector

/** What a photo shows. Those up to [WATERFALL] are in the order of the rows of scenes.bin; the detector finds the last two. */
enum class SceneTag {
    ANIMAL, ART, BIRD, BOAT, BRIDGE, BUILDING, CAFE, CAR, CAT, DOG, DRINK, FIELD, FIREWORKS, FLOWER, FOG, FOOD, FOREST, INDOOR, INSECT, LAKE, MOTORBIKE,
    MOUNTAIN, NIGHT, PAPER, PLANE, PLANT, PLAYGROUND, POOL, SEA, SHOP, SKY, SNOW, SPORT, STAGE, STAIRS, STREET, SUNSET, TEMPLE, THING, TRAIN, WATERFALL,
    PERSON, GROUP;

    companion object {
        /** How many the network tells apart. Its last row, after these, stands for none of them. */
        const val LEARNT = 41
    }
}

/** Tells the [SceneTag]s apart by the numbers of a [PictureReader]. Made by tools/train_scenes.py. */
class SceneWords(bytes: ByteArray) {
    private val rows = floats(bytes)

    /** How likely each learnt tag is, and at the end how likely it is something else. */
    fun match(seen: FloatArray): FloatArray {
        val wide = seen.size + 1
        return shares(FloatArray(SceneTag.LEARNT + 1) { t -> var sum = rows[t * wide + seen.size]; for (i in seen.indices) sum += seen[i] * rows[t * wide + i]; sum })
    }
}

/** Joins what the two networks see into a few words about a picture. */
object SceneJudge {
    /** From here on nine out of ten names were right on photos the network had not seen. */
    const val SURE = .5f
    private const val ALSO = .3f

    /** The tags of a picture, the surest first. */
    fun tags(near: FloatArray, found: List<Detection>): List<SceneTag> {
        val people = found.filter { it.isPerson && it.score > .5f && it.box.height > .2f }.let { all -> val most = all.maxOfOrNull { it.box.area } ?: 0f; all.filter { it.box.area > most * .3f } }
        val sum = LinkedHashMap<SceneTag, Float>()
        if (people.isNotEmpty()) sum[if (people.size > 1) SceneTag.GROUP else SceneTag.PERSON] = .6f + people.maxOf { it.box.area }
        for (i in 0 until SceneTag.LEARNT) if (near[i] >= ALSO) sum[SceneTag.entries[i]] = near[i]
        // A thing seen by both networks is surer; one seen by the detector alone has to be large.
        for (thing in found) {
            val tag = named(thing.classId) ?: continue
            val share = near[tag.ordinal]
            if (share >= ALSO || share > .08f && thing.score > .5f || thing.score > .6f && thing.box.area > .08f) sum[tag] = maxOf(sum[tag] ?: 0f, share, thing.score * .9f)
        }
        // One kind of animal is enough.
        if (SceneTag.DOG in sum || SceneTag.CAT in sum) sum -= SceneTag.ANIMAL
        return sum.entries.sortedByDescending { it.value }.map { it.key }.take(4)
    }

    /** The tag that fits one of the detector's names. */
    private fun named(classId: Int): SceneTag? = when (classId) {
        1, 3 -> SceneTag.MOTORBIKE
        2, 5, 7 -> SceneTag.CAR
        4 -> SceneTag.PLANE
        6 -> SceneTag.TRAIN
        8 -> SceneTag.BOAT
        14 -> SceneTag.BIRD
        15 -> SceneTag.CAT
        16 -> SceneTag.DOG
        in 17..23 -> SceneTag.ANIMAL
        in 46..55 -> SceneTag.FOOD
        else -> null
    }
}

/** Names the scene in front of the camera without changing its mind at every frame. */
class SceneMemory {
    private var sum: FloatArray? = null
    var tag: SceneTag? = null
        private set

    fun next(near: FloatArray, found: List<Detection>): SceneTag? {
        val now = sum?.let { old -> FloatArray(near.size) { old[it] * .5f + near[it] * .5f } } ?: near
        sum = now
        val first = SceneJudge.tags(now, found).firstOrNull()
        val sure = first != null && (first.ordinal >= SceneTag.LEARNT || now[first.ordinal] >= SceneJudge.SURE)
        if (sure) tag = first
        // What was seen a moment ago is kept until it is clearly gone.
        else if (tag.let { it == null || it.ordinal >= SceneTag.LEARNT || now[it.ordinal] < .2f }) tag = null
        return tag
    }
}

/** What finding and tidying photos needs to know about each of them. */
class PhotoFacts(val tags: List<SceneTag>, val sharpness: Float, val print: Long)

/** Finds photos that are blurred and photos that are nearly the same. */
object Tidy {
    /** Below this even the sharpest part of a photo is blurred. */
    const val BLURRED = 12f

    /** How sharp the sharpest part is, so that a blurred background does not count against a photo. */
    fun sharpness(rgb: Mat): Float {
        val small = shrink(rgb, 1024)
        val calm = Mat()
        // Grain is not detail.
        Imgproc.GaussianBlur(small, calm, Size(3.0, 3.0), 0.0)
        small.release()
        var best = 0f
        var any = false
        val mean = MatOfDouble()
        val spread = MatOfDouble()
        for (y in 0 until PARTS) for (x in 0 until PARTS) {
            val box = Box(x / PARTS.toFloat(), y / PARTS.toFloat(), (x + 1) / PARTS.toFloat(), (y + 1) / PARTS.toFloat())
            val part = calm.submat(box.toRect(calm.cols(), calm.rows()))
            Core.meanStdDev(part, mean, spread)
            // Sky and walls have nothing that could be sharp.
            if (spread.get(1, 0)[0] > 10) { any = true; best = maxOf(best, Sharpness.measure(part).toFloat()) }
            part.release()
        }
        calm.release(); mean.release(); spread.release()
        return if (any) best else Float.MAX_VALUE
    }

    /** 64 bits that change little when the picture does: whether each spot is brighter than the one to its right. */
    fun print(rgb: Mat): Long {
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        Imgproc.resize(gray, gray, Size(9.0, 8.0), 0.0, 0.0, Imgproc.INTER_AREA)
        val px = ByteArray(72)
        gray.get(0, 0, px)
        gray.release()
        var bits = 0L
        for (y in 0 until 8) for (x in 0 until 8) if ((px[y * 9 + x].toInt() and 0xff) > (px[y * 9 + x + 1].toInt() and 0xff)) bits = bits or (1L shl (y * 8 + x))
        return bits
    }

    fun alike(a: Long, b: Long) = java.lang.Long.bitCount(a xor b) <= 9

    /**
     * Groups of photos taken shortly after one another that show nearly the same.
     *
     * @param all in the order in which they were taken
     */
    fun <T> similar(all: List<T>, time: (T) -> Long, print: (T) -> Long): List<List<T>> {
        val groups = ArrayList<MutableList<T>>()
        for (one in all) {
            val last = groups.lastOrNull()
            if (last != null && time(one) - time(last.last()) in 0..WHILE && alike(print(one), print(last.last()))) last += one else groups += mutableListOf(one)
        }
        return groups.filter { it.size > 1 }
    }

    private const val PARTS = 4
    /** Milliseconds between two tries at the same photo. */
    private const val WHILE = 120_000L
}

/** Reads QR codes. */
class CodeReader {
    private val detector = QRCodeDetector()

    /** What the code in the picture says, or null. */
    fun read(rgb: Mat): String? {
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val text = try { detector.detectAndDecode(gray) } catch (_: CvException) { "" } // some shapes that are no codes upset it
        gray.release()
        return text.takeIf { it.isNotBlank() }
    }
}

/** Ways to put several photos on one sheet. */
enum class Collage { GRID, ROWS, COLUMNS, LARGE_FIRST;

    /** Where each of [n] photos goes, relative to the sheet. */
    fun places(n: Int): List<Box> = when (this) {
        ROWS -> List(n) { Box(0f, it / n.toFloat(), 1f, (it + 1) / n.toFloat()) }
        COLUMNS -> List(n) { Box(it / n.toFloat(), 0f, (it + 1) / n.toFloat(), 1f) }
        LARGE_FIRST -> if (n < 2) GRID.places(n) else listOf(Box(0f, 0f, 1f, BIG)) + List(n - 1) { Box(it / (n - 1f), BIG, (it + 1) / (n - 1f), 1f) }
        GRID -> {
            val across = if (n <= 1) 1 else if (n <= 4) 2 else 3
            val down = (n + across - 1) / across
            List(n) { i ->
                val row = i / across
                // A last row that is not full is spread over the whole width.
                val here = if (row == down - 1) n - row * across else across
                Box((i % across) / here.toFloat(), row / down.toFloat(), (i % across + 1) / here.toFloat(), (row + 1) / down.toFloat())
            }
        }
    }

    /**
     * Puts [photos] on a sheet, each cut to its place around the middle.
     *
     * @param gap white space between and around them, relative to the shorter side
     */
    fun compose(photos: List<Mat>, width: Int, height: Int, gap: Float): Mat {
        val sheet = Mat(height, width, CvType.CV_8UC3, Scalar(255.0, 255.0, 255.0))
        val half = gap * minOf(width, height) / 2
        for ((photo, place) in photos.zip(places(photos.size))) {
            val left = (half + place.left * (width - 2 * half) + half).toInt()
            val top = (half + place.top * (height - 2 * half) + half).toInt()
            val right = (half + place.right * (width - 2 * half) - half).toInt().coerceIn(left + 1, width)
            val bottom = (half + place.bottom * (height - 2 * half) - half).toInt().coerceIn(top + 1, height)
            val w = right - left
            val h = bottom - top
            val scale = maxOf(w / photo.cols().toDouble(), h / photo.rows().toDouble())
            val cutW = (w / scale).toInt().coerceIn(1, photo.cols())
            val cutH = (h / scale).toInt().coerceIn(1, photo.rows())
            // Heads are more often in the upper part of what would be cut away.
            val cut = photo.submat(Rect((photo.cols() - cutW) / 2, (photo.rows() - cutH) * 2 / 5, cutW, cutH))
            val slot = sheet.submat(top, bottom, left, right)
            Imgproc.resize(cut, slot, slot.size(), 0.0, 0.0, if (scale < 1) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
            cut.release(); slot.release()
        }
        return sheet
    }

    private companion object { const val BIG = .62f }
}
