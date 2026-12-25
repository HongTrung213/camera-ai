package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Finds what stands out in a picture, whatever it is, with the small U2-Net. Not thread safe. */
class SubjectFinder(model: ByteArray, threads: Int = 2) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val input = session.inputNames.first()
    private val output = session.outputNames.first()

    /** @return the box around the one thing that stands out of an 8-bit RGB picture, or null when nothing clearly does */
    fun find(rgb: Mat): Box? {
        val small = Mat()
        Imgproc.resize(rgb, small, Size(SIDE.toDouble(), SIDE.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        check(small.type() == CvType.CV_8UC3)
        val bytes = ByteArray(SIDE * SIDE * 3)
        small.get(0, 0, bytes)
        small.release()
        val brightest = bytes.maxOf { it.toInt() and 0xff }.coerceAtLeast(1).toFloat()
        val data = FloatArray(bytes.size)
        for (c in 0..2) for (i in 0 until SIDE * SIDE) data[c * SIDE * SIDE + i] = ((bytes[i * 3 + c].toInt() and 0xff) / brightest - MEAN[c]) / SPREAD[c]
        val seen = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { tensor ->
            session.run(mapOf(input to tensor), setOf(output)).use { result ->
                (result[0] as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
            }
        }
        return if (seen.max() < SURE) null else outline(seen)
    }

    private fun outline(seen: FloatArray): Box? {
        val mask = Mat(SIDE, SIDE, CvType.CV_8U)
        mask.put(0, 0, ByteArray(seen.size) { if (seen[it] > .5f) 1 else 0 })
        val labels = Mat()
        val stats = Mat()
        val centres = Mat()
        val count = Imgproc.connectedComponentsWithStats(mask, labels, stats, centres)
        // Left, top, width, height and area of each piece; the first is the background.
        val pieces = (1 until count).map { n -> IntArray(5).also { stats.get(n, 0, it) } }
        listOf(mask, labels, stats, centres).forEach { it.release() }
        val largest = pieces.maxOfOrNull { it[4] } ?: return null
        val kept = pieces.filter { it[4] > largest / 4 }
        val area = kept.sumOf { it[4] } / (SIDE * SIDE).toFloat()
        val box = Box(
            kept.minOf { it[0] } / SIDE.toFloat(), kept.minOf { it[1] } / SIDE.toFloat(),
            kept.maxOf { it[0] + it[2] } / SIDE.toFloat(), kept.maxOf { it[1] + it[3] } / SIDE.toFloat(),
        )
        // Pieces all over the picture, or a stripe from side to side, are the view and not a thing in it.
        val scattered = area / box.area < .28f || kept.size > 3
        val across = box.left < .02f && box.right > .98f
        return box.takeIf { area in .006f..0.6f && !scattered && !across }
    }

    override fun close() = session.close()

    private companion object {
        const val SIDE = 320
        const val SURE = .95f
        val MEAN = floatArrayOf(.485f, .456f, .406f)
        val SPREAD = floatArrayOf(.229f, .224f, .225f)
    }
}

/**
 * What a picture without a subject is made of.
 *
 * @param horizon where sky or a wall meets the ground, from the top of the picture, or null when there is no clear line
 * @param detail how much there is to see in each cell of a square grid, row by row; all together 1
 * @param mirror the upright line to both sides of which the picture is the same, from the left, or null
 * @param meeting where lines from both sides run together in the distance, or null
 * @param sky how much more there is to see above the horizon than below it, from -1 to 1
 */
class Lay(
    val horizon: Float?, private val detail: FloatArray? = null,
    val mirror: Float? = null, val meeting: Spot? = null, val sky: Float = 0f,
) {
    /** How much of what there is to see lies in a part of the picture, compared with its size. */
    fun fullness(part: Box): Float {
        detail ?: return 1f
        var sum = 0f
        for (y in 0 until CELLS) for (x in 0 until CELLS) if (part.contains((x + .5f) / CELLS, (y + .5f) / CELLS)) sum += detail[y * CELLS + x]
        return sum / part.area
    }

    companion object {
        fun of(rgb: Mat): Lay {
            val small = Mat()
            Imgproc.resize(rgb, small, Size(SIDE.toDouble(), SIDE.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            Imgproc.cvtColor(small, small, Imgproc.COLOR_RGB2Lab)
            val lab = ByteArray(SIDE * SIDE * 3)
            small.get(0, 0, lab)
            small.release()
            fun at(x: Int, y: Int, c: Int) = lab[(y * SIDE + x) * 3 + c].toInt() and 0xff

            // How much the colour changes from above to below, in the weaker part of the columns: a line has to go right across.
            val change = FloatArray(SIDE)
            for (y in BAND until SIDE - BAND) {
                val columns = FloatArray(SIDE) { x ->
                    (0..2).sumOf { c -> abs((1..BAND).sumOf { at(x, y - it, c) - at(x, y + it - 1, c) }) }.toFloat() / BAND
                }
                columns.sort()
                change[y] = columns[SIDE / 4]
            }
            val best = change.indices.maxBy { change[it] }

            val detail = FloatArray(CELLS * CELLS) { .5f }
            for (y in 0 until SIDE - 1) for (x in 0 until SIDE - 1) {
                detail[y * CELLS / SIDE * CELLS + x * CELLS / SIDE] += (abs(at(x, y, 0) - at(x + 1, y, 0)) + abs(at(x, y, 0) - at(x, y + 1, 0))).toFloat()
            }
            val all = detail.sum()
            for (i in detail.indices) detail[i] /= all
            val horizon = (best / SIDE.toFloat()).takeIf { change[best] >= CLEAR && best in SIDE / 8..SIDE * 7 / 8 }

            return Lay(horizon, detail, mirror(FloatArray(SIDE * SIDE) { at(it % SIDE, it / SIDE, 0).toFloat() }), meeting(rgb), horizon?.let { interest(::at, 0, best) - interest(::at, best, SIDE) } ?: 0f)
        }

        /** The line to both sides of which the picture is the same. */
        private fun mirror(light: FloatArray): Float? {
            val all = Mat(SIDE, SIDE, CvType.CV_32F)
            all.put(0, 0, light)
            val soft = Mat()
            Imgproc.GaussianBlur(all, soft, Size(), 6.0)
            // Only shapes count, not where it is lighter.
            Core.subtract(all, soft, all)
            Imgproc.GaussianBlur(all, all, Size(), .8)
            val shapes = FloatArray(SIDE * SIDE)
            all.get(0, 0, shapes)
            listOf(all, soft).forEach { it.release() }
            val (axis, best) = (SIDE * 3 / 10..SIDE * 7 / 10).map { it to alike(shapes, it) }.maxBy { it.second }
            return (axis / SIDE.toFloat()).takeIf { best > MIRRORED }
        }

        /** How far the left of [axis] is the same as the right, up to 1. */
        private fun alike(shapes: FloatArray, axis: Int): Float {
            val reach = min(axis, SIDE - axis)
            var product = 0f; var first = 0f; var second = 0f
            for (y in 0 until SIDE) {
                fun left(i: Int) = shapes[y * SIDE + axis - 1 - i]
                fun right(i: Int) = shapes[y * SIDE + axis + i]
                // Without what is the same all along the row, or any horizon would be a mirror image of itself.
                var mean = 0f
                for (i in 0 until reach) mean += (left(i) + right(i)) / (2 * reach)
                for (i in 0 until reach) { val a = left(i) - mean; val b = right(i) - mean; product += a * b; first += a * a; second += b * b }
            }
            return if (min(first, second) < reach * SIDE * 100f) 0f else product / sqrt(first * second)
        }

        /** How colourful and how rich in contrast some rows are, from 0 to 1. */
        private fun interest(at: (Int, Int, Int) -> Int, from: Int, to: Int): Float {
            var colour = 0f; var sum = 0f; var squares = 0f
            val n = (to - from) * SIDE
            for (y in from until to) for (x in 0 until SIDE) {
                colour += hypot(at(x, y, 1) - 128f, at(x, y, 2) - 128f)
                val l = at(x, y, 0).toFloat()
                sum += l; squares += l * l
            }
            val spread = sqrt(max(0f, squares / n - (sum / n) * (sum / n)))
            return (colour / n / 80 + spread / 100).coerceAtMost(1f)
        }

        /** Where roads, rails or rows of houses run to. */
        private fun meeting(rgb: Mat): Spot? {
            val scale = 320.0 / max(rgb.cols(), rgb.rows())
            val gray = Mat()
            Imgproc.resize(rgb, gray, Size(), scale, scale, Imgproc.INTER_AREA)
            Imgproc.cvtColor(gray, gray, Imgproc.COLOR_RGB2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            val edges = Mat()
            Imgproc.Canny(gray, edges, 40.0, 110.0)
            val lines = Mat()
            Imgproc.HoughLinesP(edges, lines, 1.0, Math.PI / 180, 28, 30.0, 5.0)
            val w = gray.cols()
            val h = gray.rows()
            val all = (0 until lines.rows()).map { n -> IntArray(4).also { lines.get(n, 0, it) } }
            listOf(gray, edges, lines).forEach { it.release() }
            // Upright and level ones run nowhere.
            val slanted = all.map { Line(it[0].toFloat(), it[1].toFloat(), it[2].toFloat(), it[3].toFloat()) }.filter { it.steepness in .17f..5.7f }.sortedByDescending { it.length }.take(60)
            val total = slanted.sumOf { it.length.toDouble() }.toFloat()
            if (slanted.size < 5) return null
            var best: Spot? = null
            var most = 0f
            for (i in slanted.indices) for (j in 0 until i) {
                val at = slanted[i].crossing(slanted[j]) ?: continue
                if (at.x < w * .15f || at.x > w * .85f || at.y < h * .15f || at.y > h * .8f) continue
                val towards = slanted.filter { it.misses(at) < 4f && it.awayFrom(at) > it.length * .1f }
                // The edges of a way come from below on both sides, so that the picture really has depth.
                val left = towards.filter { it.middleX < at.x && it.middleY > at.y }.sumOf { it.length.toDouble() }.toFloat()
                val right = towards.filter { it.middleX > at.x && it.middleY > at.y }.sumOf { it.length.toDouble() }.toFloat()
                val length = towards.sumOf { it.length.toDouble() }.toFloat()
                if (towards.size >= 5 && min(left, right) >= h * .22f && length > most) { most = length; best = Spot(at.x / w, at.y / h) }
            }
            return best.takeIf { most > max(total * .5f, 380f) }
        }

        private class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
            val length = hypot(x2 - x1, y2 - y1)
            val middleX = (x1 + x2) / 2
            val middleY = (y1 + y2) / 2
            val steepness = abs(y2 - y1) / max(.01f, abs(x2 - x1))
            fun misses(p: Spot) = abs((x2 - x1) * (y1 - p.y) - (x1 - p.x) * (y2 - y1)) / length
            /** From the nearer end. */
            fun awayFrom(p: Spot) = min(hypot(x1 - p.x, y1 - p.y), hypot(x2 - p.x, y2 - p.y))
            fun crossing(o: Line): Spot? {
                val d = (x1 - x2) * (o.y1 - o.y2) - (y1 - y2) * (o.x1 - o.x2)
                // Nearly the same direction.
                if (abs(d) < length * o.length * .2f) return null
                val a = x1 * y2 - y1 * x2
                val b = o.x1 * o.y2 - o.y1 * o.x2
                return Spot((a * (o.x1 - o.x2) - (x1 - x2) * b) / d, (a * (o.y1 - o.y2) - (y1 - y2) * b) / d)
            }
        }

        private const val MIRRORED = .56f

        private const val SIDE = 64
        private const val BAND = 4
        private const val CLEAR = 22f
        private const val CELLS = 16
    }
}

/** A framing worth showing, and the one idea behind it. */
data class Shot(val box: Box, val why: Better, val gain: Float)

/**
 * Thinks of ways to take the photo as a photographer would: the subject in the middle, on a third, or filling the
 * picture; for a view the horizon low or high. Each idea is worked out for the scene in several versions, the network
 * judges those, and only the best version of each idea is offered, so that the choices really differ.
 */
class Scout(found: List<Detection>, standout: Box?, private val lay: Lay) {
    private val things: List<Detection>
    private val main: Detection?
    /** Everything the photo is about. */
    internal val subject: Box?

    init {
        val seen = CompositionCoach.pickSubject(found)
        val hidden = standout?.let { Detection(it, SOMETHING, 1f) }
        // People matter even when something else is more striking. Of other things the more striking one is meant.
        main = when {
            seen == null -> hidden
            hidden == null || seen.isPerson -> seen
            hidden.box.area > seen.box.area * 3 || shared(seen.box, hidden.box) < .5f -> if (seen.score > .6f && seen.box.area > hidden.box.area) seen else hidden
            else -> seen.copy(box = union(seen.box, hidden.box))
        }
        val group = found.filter { main != null && it !== seen && !it.isBackdrop && it.box.area > main.box.area * .3f }
        things = listOfNotNull(main) + group
        subject = main?.let { m -> group.filter { it.isPerson && m.isPerson }.fold(m.box) { all, one -> union(all, one.box) } }
    }

    /** The picture as it is, followed by everything the network should judge. */
    val parts: List<Box>
    private val ideas: List<Better?>

    init {
        val all = ArrayList<Pair<Better?, Box>>()
        all += null to Framer.WHOLE
        if (subject != null) aroundSubject(subject, all) else ofView(all)
        ideas = all.map { it.first }
        parts = all.map { it.second }
    }

    private fun aroundSubject(s: Box, all: MutableList<Pair<Better?, Box>>) {
        val before = max(s.width, s.height)
        val single = things.count { it.isPerson } == 1 && main!!.isPerson
        for (size in SIZES) {
            val wide = s.width / size
            val high = s.height / size
            val extent = max(wide, high)
            for (x in ACROSS) for (y in UPRIGHT) {
                val box = place(s.centerX - x * size, s.centerY - y * size, size) ?: continue
                if (!roomy(s, box)) continue
                val aside = abs(x - .5f) > .1f
                if (x == .5f && extent < .72f && abs(s.centerX - .5f) > .06f) all += Better.CENTRED to box
                if (aside && wide < .5f && extent < .75f && abs(s.centerX - x) > .05f) all += Better.THIRD to box
                if (extent >= min(.68f, before / .62f) && (x == .5f || wide < .5f)) all += Better.CLOSER to box
            }
            // Of somebody near, only the upper half: from the hips or the chest.
            if (single && s.height > .45f) for (part in listOf(.45f, .58f)) for (x in ACROSS) {
                val bottom = s.top + s.height * part
                val box = place(s.centerX - x * size, bottom - size, size) ?: continue
                val head = (s.top - box.top) / size
                if (head in .06f..0.2f && s.left >= box.left && s.right <= box.right) all += Better.CLOSER to box
            }
        }
    }

    private fun ofView(all: MutableList<Pair<Better?, Box>>) {
        // A scene with a middle keeps it there.
        val axis = lay.mirror ?: lay.meeting?.x
        val horizon = lay.horizon
        for (size in SIZES.filter { it >= .7f }) for (i in 0..4) {
            val left = (1 - size) * i / 4
            if (horizon != null) for ((goal, why) in listOf(1 / 3f to Better.LESS_SKY, 2 / 3f to Better.LESS_GROUND)) {
                if (abs(horizon - goal) > .07f) place(left, horizon - goal * size, size)?.let { all += why to it }
            }
            for (j in 0..4) {
                // Not into the empty sky.
                val box = Box(left, (1 - size) * j / 4, left + size, (1 - size) * j / 4 + size)
                if (lay.fullness(box) > 1f && (axis == null || abs((axis - box.left) / box.width - .5f) < .04f)) all += Better.SIMPLER to box
            }
        }
    }

    /** A part that lies in the picture. A little too far is put right. */
    private fun place(left: Float, top: Float, size: Float): Box? {
        if (left < -SLACK || top < -SLACK || left + size > 1 + SLACK || top + size > 1 + SLACK) return null
        val x = left.coerceIn(0f, 1 - size)
        val y = top.coerceIn(0f, 1 - size)
        return Box(x, y, x + size, y + size)
    }

    /** Whether all of the subject is inside with some air around it. Where the picture already cuts it, no more is lost. */
    private fun roomy(s: Box, part: Box): Boolean {
        val air = part.width * AIR
        fun side(inside: Float, cut: Boolean, toEdge: Float) = if (cut) toEdge < .005f else inside >= air
        return side(s.left - part.left, s.left < EDGE, part.left) && side(part.right - s.right, s.right > 1 - EDGE, 1 - part.right) &&
            side(s.top - part.top, s.top < EDGE, part.top) && side(part.bottom - s.bottom, s.bottom > 1 - EDGE, 1 - part.bottom)
    }

    /** @param marks the network's mark for each of [parts] */
    fun choose(marks: FloatArray): List<Shot> {
        val whole = subject?.let { main!!.copy(box = it) }
        fun total(i: Int) = marks[i] + Framer.rules(parts[i], whole, things.filter { it !== main } + listOfNotNull(whole)) + (1 - parts[i].width) * Framer.CLOSER_BONUS
        val now = total(0)
        val best = parts.indices.drop(1).filter { parts[it].iou(Framer.WHOLE) < .85f }.groupBy { ideas[it] }.mapNotNull { (why, those) ->
            those.maxByOrNull(::total)?.let { Shot(parts[it], why!!, total(it) - now) }
        }
        // The camera is rather turned than taken closer, as a view should stay wide.
        val views = ofScene(best)
        val least = if (subject != null) -.1f else if (lay.horizon != null) 0f else .25f
        val kept = ArrayList<Shot>()
        for (shot in (views + best.filter { b -> views.none { it.why == b.why } }).sortedByDescending { it.gain }) if (shot.gain > (if (shot.why == Better.SIMPLER) .25f else least) && kept.none { it.box.iou(shot.box) > .72f }) kept += shot
        return kept.take(3).ifEmpty { turned() }
    }

    /** What the scene itself asks for: its middle in the middle, its lines running there, its horizon on a third. */
    private fun ofScene(cuts: List<Shot>): List<Shot> {
        // Whoever photographs somebody or something near does not care about the walls behind.
        if (subject != null && (things.any { it.isPerson } || subject.area > .3f)) return emptyList()
        val shots = ArrayList<Shot>()
        fun turn(dx: Float, dy: Float, why: Better, gain: Float) { if (max(abs(dx), abs(dy)) in .05f..0.3f) shots += Shot(Box(dx, dy, 1 + dx, 1 + dy), why, gain) }
        val meeting = lay.meeting
        val mirror = lay.mirror
        if (mirror != null) turn(mirror - .5f, 0f, Better.SYMMETRY, .6f)
        else if (meeting != null && abs(meeting.x - .5f) < .25f) turn(meeting.x - .5f, 0f, Better.LINES, .5f)
        val horizon = lay.horizon ?: return shots
        if (subject == null) for ((goal, why) in listOf(1 / 3f to Better.LESS_SKY, 2 / 3f to Better.LESS_GROUND)) {
            val gain = cuts.find { it.why == why }?.gain ?: continue
            turn(0f, horizon - goal, why, gain + if ((why == Better.LESS_GROUND) == (lay.sky > 0)) .2f else -.1f)
        }
        return shots
    }

    /**
     * Ways to turn the camera when the subject stands so far aside or so low that no part of the picture would do. What
     * will come into the picture is not known, so the network has no say in this.
     */
    private fun turned(): List<Shot> {
        val s = subject ?: return emptyList()
        if (s.width > .8f || s.height > .85f) return emptyList()
        val dy = when {
            // Cut above or below is often meant.
            s.top < EDGE || s.bottom > 1 - EDGE -> 0f
            s.centerY < .3f -> s.centerY - .4f
            s.centerY > .7f -> s.centerY - .6f
            else -> 0f
        }
        val thirds = if (s.width < .45f) listOf(1 / 3f, 2 / 3f) else emptyList()
        // On a third already.
        if (dy == 0f && (thirds + .5f).any { abs(s.centerX - it) < .07f }) return emptyList()
        val aside = thirds.minByOrNull { abs(s.centerX - it) }?.let { Better.THIRD to it }
        val others = things.filter { it !== main }
        return listOfNotNull(aside, Better.CENTRED to .5f).mapNotNull { (why, x) ->
            val dx = s.centerX - x
            val box = Box(dx, dy, 1 + dx, 1 + dy)
            Shot(box, why, 0f).takeIf { max(abs(dx), abs(dy)) in .09f..0.36f && others.none { o -> shared(o.box, box) < .75f } }
        }
    }

    private fun union(a: Box, b: Box) = Box(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
    private fun shared(a: Box, b: Box) = max(0f, min(a.right, b.right) - max(a.left, b.left)) * max(0f, min(a.bottom, b.bottom) - max(a.top, b.top)) / a.area

    private companion object {
        /** Class of a thing the detector has no name for. */
        const val SOMETHING = -1
        const val AIR = .05f
        const val EDGE = .02f
        const val SLACK = .03f
        val SIZES = List(12) { .5f + it * .04f }
        val ACROSS = listOf(1 / 3f, .5f, 2 / 3f)
        val UPRIGHT = listOf(.36f, .42f, .48f, .54f, .6f)
    }
}
