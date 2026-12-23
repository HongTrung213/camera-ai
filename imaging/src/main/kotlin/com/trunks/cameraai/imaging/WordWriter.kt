package com.trunks.cameraai.imaging

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/** Writes text that was read from pages as a Word document that can be edited. */
object WordWriter {
    /** Width between the margins of an A4 page, in twentieths of a point like every length in the file. */
    private const val WIDTH = 9638
    /** Of ordinary text, in half points. */
    private const val SIZE = 26

    private class Paragraph(val first: TextLine) {
        val text = StringBuilder(first.text)
        var last = first
        val isRow get() = first.cells.size > 1
    }

    fun write(pages: List<List<TextLine>>, target: OutputStream) {
        val zip = ZipOutputStream(target)
        fun put(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        put("[Content_Types].xml", TYPES)
        put("_rels/.rels", LINKS)
        put("word/_rels/document.xml.rels", DOCUMENT_LINKS)
        put("word/styles.xml", STYLES)
        put("word/document.xml", document(pages.filter { it.isNotEmpty() }))
        zip.finish()
        target.flush()
    }

    private fun document(pages: List<List<TextLine>>) = buildString {
        append(HEAD).append("<w:document $SPACE><w:body>")
        if (pages.isEmpty()) append("<w:p/>")
        pages.forEachIndexed { i, page -> page(page, i > 0) }
        append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"709\" w:footer=\"709\" w:gutter=\"0\"/></w:sectPr>")
        append("</w:body></w:document>")
    }

    private fun StringBuilder.page(lines: List<TextLine>, newPage: Boolean) {
        val left = lines.minOf { it.left }
        val width = (lines.maxOf { it.right } - left).coerceAtLeast(.01f)
        val usual = lines.map { it.height }.sorted()[lines.size / 2].coerceAtLeast(1e-4f)
        paragraphs(lines, left, width).forEachIndexed { i, p ->
            val line = p.first
            val size = line.height / usual
            val heading = size > 1.25f
            val centred = !p.isRow && p.last === line && line.left - left > width * .08f && abs((line.left + line.right) / 2 - left - width / 2) < width * .05f
            append("<w:p><w:pPr>")
            if (newPage && i == 0) append("<w:pageBreakBefore/>")
            if (p.isRow) {
                append("<w:tabs>")
                line.cells.drop(1).map { ((it.left - left) / width * WIDTH).roundToInt() }.distinct().forEach { append("<w:tab w:val=\"left\" w:pos=\"$it\"/>") }
                append("</w:tabs>")
            }
            if (centred) append("<w:jc w:val=\"center\"/>")
            append("</w:pPr>")
            val look = if (heading) (SIZE * size.coerceAtMost(2.2f)).roundToInt().let { "<w:rPr><w:b/><w:sz w:val=\"$it\"/><w:szCs w:val=\"$it\"/></w:rPr>" } else ""
            val runs = if (p.isRow) line.cells.map { it.text } else listOf(p.text.toString())
            runs.forEachIndexed { n, text -> append("<w:r>$look").append(if (n > 0) "<w:tab/>" else "").append("<w:t xml:space=\"preserve\">").append(escape(text)).append("</w:t></w:r>") }
            append("</w:p>")
        }
    }

    /** Joins the lines that were broken only because the paper ended there. */
    private fun paragraphs(lines: List<TextLine>, left: Float, width: Float): List<Paragraph> {
        val done = ArrayList<Paragraph>()
        for (line in lines) {
            val open = done.lastOrNull()
            val goesOn = open != null && !open.isRow && line.cells.size == 1 && open.last.right > left + width * .88f &&
                line.left < left + width * .04f && line.height / open.last.height in .75f..1.33f &&
                line.top - open.last.top < maxOf(line.height, open.last.height) * 2.4f && !ITEM.containsMatchIn(line.text)
            if (goesOn) { open.text.append(' ').append(line.text); open.last = line } else done += Paragraph(line)
        }
        return done
    }

    /** The start of a list item, also when its number was misread as capitals. */
    private val ITEM = Regex("^([-–•*+]|[\\dA-ZÓÔ]{1,3}\\s?[.)]|[a-zđ]\\)|(Điều|Chương|Mục|ĐIỀU|CHƯƠNG|MỤC)\\s)")

    private fun escape(text: String) = buildString {
        for (c in text) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c < ' ' || c.isSurrogate() || c >= '\uFFFE' -> append(' ')
            else -> append(c)
        }
    }

    private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    private const val SPACE = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
    private const val WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml"
    private const val TYPES = "$HEAD<Types xmlns=\"$PACKAGE/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"$WORD.document.main+xml\"/>" +
        "<Override PartName=\"/word/styles.xml\" ContentType=\"$WORD.styles+xml\"/></Types>"
    private const val LINKS = "$HEAD<Relationships xmlns=\"$PACKAGE/relationships\"><Relationship Id=\"rId1\" Type=\"$OFFICE/officeDocument\" Target=\"word/document.xml\"/></Relationships>"
    private const val DOCUMENT_LINKS = "$HEAD<Relationships xmlns=\"$PACKAGE/relationships\"><Relationship Id=\"rId1\" Type=\"$OFFICE/styles\" Target=\"styles.xml\"/></Relationships>"
    private const val STYLES = "$HEAD<w:styles $SPACE><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:eastAsia=\"Times New Roman\" w:cs=\"Times New Roman\"/>" +
        "<w:sz w:val=\"$SIZE\"/><w:szCs w:val=\"$SIZE\"/><w:lang w:val=\"vi-VN\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"80\" w:line=\"264\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
        "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style></w:styles>"
}
