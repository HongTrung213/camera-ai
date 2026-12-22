package com.trunks.cameraai.imaging

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale

/** A page picture: an RGB JPEG and its size in pixels. */
class JpegPage(val jpeg: ByteArray, val width: Int, val height: Int)

/** Writes one picture per A4 page. The JPEG data goes in unchanged, which keeps the file small. */
object PdfWriter {
    private const val A4_SHORT = 595.0
    private const val A4_LONG = 842.0

    fun write(pages: List<JpegPage>, target: OutputStream) {
        require(pages.isNotEmpty()) { "a PDF needs at least one page" }
        val offsets = ArrayList<Int>()
        var position = 0
        fun put(bytes: ByteArray) { target.write(bytes); position += bytes.size }
        fun put(text: String) = put(text.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: () -> Unit) { offsets += position; put("${offsets.size} 0 obj\n"); body(); put("\nendobj\n") }

        put("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
        obj { put("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { put("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }}] >>") }
        pages.forEachIndexed { i, page ->
            val wide = page.width > page.height
            val w = if (wide) A4_LONG else A4_SHORT
            val h = if (wide) A4_SHORT else A4_LONG
            val scale = minOf(w / page.width, h / page.height)
            val iw = page.width * scale
            val ih = page.height * scale
            val first = 3 + i * 3
            obj {
                put("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(w)} ${n(h)}] /Contents ${first + 1} 0 R " +
                    "/Resources << /XObject << /Im0 ${first + 2} 0 R >> >> >>")
            }
            val draw = ByteArrayOutputStream().apply {
                write("q ${n(iw)} 0 0 ${n(ih)} ${n((w - iw) / 2)} ${n((h - ih) / 2)} cm /Im0 Do Q".toByteArray())
            }.toByteArray()
            obj { put("<< /Length ${draw.size} >>\nstream\n"); put(draw); put("\nendstream") }
            obj {
                put("<< /Type /XObject /Subtype /Image /Width ${page.width} /Height ${page.height} /ColorSpace /DeviceRGB " +
                    "/BitsPerComponent 8 /Filter /DCTDecode /Length ${page.jpeg.size} >>\nstream\n")
                put(page.jpeg)
                put("\nendstream")
            }
        }
        val xref = position
        put("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { put(String.format(Locale.ROOT, "%010d 00000 n \n", it)) }
        put("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        target.flush()
    }

    private fun n(v: Double) = String.format(Locale.ROOT, "%.2f", v)
}
