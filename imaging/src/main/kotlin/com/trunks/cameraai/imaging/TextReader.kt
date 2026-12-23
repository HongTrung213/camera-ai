package com.trunks.cameraai.imaging

import org.bytedeco.javacpp.BytePointer
import org.bytedeco.tesseract.TessBaseAPI
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File

/** Words that stand together. [left] is a part of the page's width. */
class TextCell(val text: String, val left: Float)

/** One line of a page, in several cells when wide gaps divide it. All lengths are parts of the page's width. */
class TextLine(val cells: List<TextCell>, val right: Float, val top: Float, val height: Float) {
    val left get() = cells.first().left
    val text get() = cells.joinToString(" ") { it.text }
}

/** Reads printed Vietnamese and other Latin text with Tesseract. Not thread safe. */
class TextReader(dataFolder: File) : AutoCloseable {
    private val api = TessBaseAPI()

    init {
        check(api.Init(dataFolder.path, "vie") == 0) { "could not load the text data" }
        api.SetPageSegMode(3) // find the blocks of text by itself
    }

    fun read(page: Mat): List<TextLine> {
        val gray = Mat()
        Imgproc.cvtColor(page, gray, Imgproc.COLOR_RGB2GRAY)
        // Small letters read badly; a full page needs roughly 2500 pixels on its long side.
        val scale = 2500.0 / maxOf(gray.cols(), gray.rows())
        if (scale > 1.1) Imgproc.resize(gray, gray, Size(), minOf(scale, 3.0), minOf(scale, 3.0), Imgproc.INTER_CUBIC)
        val bytes = ByteArray(gray.cols() * gray.rows()).also { gray.get(0, 0, it) }
        val pixels = BytePointer(*bytes)
        try {
            api.SetImage(pixels, gray.cols(), gray.rows(), 1, gray.cols())
            val table = api.GetTSVText(0) ?: return emptyList()
            return joinLines(table.use { it.getString(Charsets.UTF_8) }, gray.cols())
        } finally {
            api.Clear()
            pixels.close()
            gray.release()
        }
    }

    override fun close() {
        api.End()
        api.close()
    }

    private class Word(val text: String, val left: Int, val top: Int, val width: Int, val height: Int) { val middle get() = top + height / 2; val right get() = left + width }

    internal companion object {
        /**
         * Tesseract reads list numbers and prices as columns of their own. Putting words back together by their
         * height on the page keeps each row of a bill on one line.
         */
        fun joinLines(table: String, pageWidth: Int): List<TextLine> {
            val pieces = table.lines().mapNotNull { row ->
                val f = row.split('\t', limit = 12)
                if (f.size < 12 || f[0] != "5" || f[11].isBlank() || f[10].toFloat() < 25) return@mapNotNull null
                "${f[2]}/${f[3]}/${f[4]}" to Word(f[11].trim(), f[6].toInt(), f[7].toInt(), f[8].toInt(), f[9].toInt())
            }.groupBy({ it.first }, { it.second }).values

            class Row(val words: MutableList<Word>) {
                val middle = words.map { it.middle }.average()
                val height = words.maxOf { it.height }
            }
            val rows = ArrayList<Row>()
            for (piece in pieces.map { Row(it.toMutableList()) }.sortedBy { it.middle }) {
                val home = rows.lastOrNull { kotlin.math.abs(it.middle - piece.middle) < minOf(it.height, piece.height) * 0.5 }
                if (home != null) home.words += piece.words else rows += piece
            }
            val w = pageWidth.toFloat()
            return rows.map { row ->
                val words = row.words.sortedBy { it.left }
                val height = words.map { it.height }.sorted()[words.size / 2]
                val cells = ArrayList<MutableList<Word>>()
                for (word in words) {
                    val before = cells.lastOrNull()?.last()
                    if (before != null && word.left - before.right < height * 2.5f) cells.last() += word else cells += mutableListOf(word)
                }
                TextLine(
                    // The letter O directly in front of a digit is a zero.
                    cells.map { cell -> TextCell(cell.joinToString(" ") { it.text }.replace(Regex("\\b[OÓ](?=\\d)"), "0"), cell.first().left / w) },
                    words.maxOf { it.right } / w, words.minOf { it.top } / w, height / w,
                )
            }
        }
    }
}
