package com.trunks.cameraai.imaging

/**
 * The outline of a person. Everything is measured in body heights: x to the right, y up from the ground.
 *
 * @param edges closed outlines; those of people who touch are all with the first of them
 * @param lines open lines inside them, such as an arm in front of the body
 */
class Figure(val dx: Float, val joints: Map<Joint, Spot>, val edges: List<List<Spot>>, val lines: List<List<Spot>>)

/**
 * A pose to copy.
 *
 * @param props things around the people, such as a table or steps
 * @param height of a standing person in an upright 3:4 picture, as a part of the picture's height
 * @param ground how far down the picture the ground is
 */
class PoseShape(val id: String, val height: Float, val ground: Float, val figures: List<Figure>, val props: List<List<Spot>>) {
    /**
     * Where the pose belongs in a picture.
     *
     * @param aspect width of the picture over its height
     */
    fun place(aspect: Float, flipped: Boolean = false): Placing {
        val xs = figures.flatMap { f -> f.edges.flatten().map { it.x + f.dx } }
        // In a narrow picture everybody still has to fit in, unless parts are meant to be cut off.
        val room = if (height > 1) 1.15f else .92f
        val h = minOf(height, room * aspect / (xs.max() - xs.min()))
        val top = figures.flatMap { it.joints.values }.maxOf { it.y } + .07f
        // Smaller, it keeps its head where it was when it is a close picture, and else its feet.
        val base = if (height > 1) ground - top * (height - h) else ground
        // The lowest part of a long picture lies behind the controls, where nobody would see the feet.
        val ground = if (aspect < .6f && height <= 1) maxOf(base - .13f, .2f + (top - .07f) * h) else base
        return Placing(h, ground, if (aspect > 1) .62f else .5f, aspect, flipped)
    }

    companion object {
        /** Reads poses.txt, which tools/trace_poses.py writes. */
        fun parse(text: String): List<PoseShape> {
            val poses = ArrayList<PoseShape>()
            fun spots(words: List<String>) = words.map { w -> w.split(',').let { Spot(it[0].toFloat(), it[1].toFloat()) } }
            var head = emptyList<String>()
            var figures = ArrayList<Figure>()
            var props = ArrayList<List<Spot>>()
            var edges = ArrayList<List<Spot>>()
            var lines = ArrayList<List<Spot>>()
            fun finish() { if (head.isNotEmpty()) poses += PoseShape(head[0], head[1].toFloat(), head[2].toFloat(), figures, props) }
            var dx = 0f
            for (line in text.lineSequence()) {
                val words = line.trim().split(' ')
                val rest = words.drop(1)
                when (words[0]) {
                    "pose" -> { finish(); head = rest; figures = ArrayList(); props = ArrayList() }
                    "figure" -> dx = rest[0].toFloat()
                    "joints" -> {
                        edges = ArrayList(); lines = ArrayList();
                        figures += Figure(dx, spots(rest).mapIndexed { i, s -> Joint.entries[i] to s }.toMap(), edges, lines)
                    }
                    "edge" -> edges += spots(rest)
                    "line" -> lines += spots(rest)
                    "prop" -> props += spots(rest)
                }
            }
            finish()
            return poses
        }
    }
}

/** Turns body heights into places in a picture, 0..1 on both axes. */
class Placing(val height: Float, val ground: Float, private val middle: Float, private val aspect: Float, private val flipped: Boolean) {
    fun at(spot: Spot, dx: Float = 0f) = Spot(middle + (spot.x + dx) * (if (flipped) -1 else 1) * height / aspect, ground - spot.y * height)

    /** The joints of [figure] as they should be seen. */
    fun body(figure: Figure) = Body(figure.joints.map { (joint, spot) -> (if (flipped) joint.other else joint) to at(spot, figure.dx) }.toMap())
}

/** The same joint on the other side. */
internal val Joint.other get() = if (this == Joint.HEAD) this else Joint.entries[ordinal xor 1]
