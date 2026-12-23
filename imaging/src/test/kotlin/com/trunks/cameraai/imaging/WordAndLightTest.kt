package com.trunks.cameraai.imaging

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class WordAndLightTest {
    private fun line(text: String, left: Float = .1f, right: Float = .9f, top: Float, height: Float = .02f) = TextLine(listOf(TextCell(text, left)), right, top, height)

    /** Every part must be sound XML. Gives back the main one. */
    private fun write(vararg pages: List<TextLine>): Element {
        val bytes = ByteArrayOutputStream().also { WordWriter.write(pages.toList(), it) }.toByteArray()
        val parts = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(zip.readBytes())).documentElement }
        }
        assertEquals(5, parts.size)
        return parts.getValue("word/document.xml")
    }

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { found -> List(found.length) { found.item(it) as Element } }

    @Test fun `lines broken by the paper become one paragraph`() {
        val p = write(
            listOf(
                line("THÔNG BÁO", .4f, .6f, .1f, .032f),
                line("Trường tổ chức buổi họp & mời", top = .2f), line("phụ huynh <đến> dự đông", top = .23f), line("đủ.", right = .2f, top = .26f),
                line("1. Thời gian: 8 giờ sáng thứ bảy", top = .29f), line("2. Địa điểm: hội trường A", top = .32f),
            ),
        ).all("w:p")
        assertEquals(listOf("THÔNG BÁO", "Trường tổ chức buổi họp & mời phụ huynh <đến> dự đông đủ.", "1. Thời gian: 8 giờ sáng thứ bảy", "2. Địa điểm: hội trường A"), p.map { it.textContent })
        assertEquals("center", p[0].all("w:jc").single().getAttribute("w:val"))
        assertEquals(1, p[0].all("w:b").size)
        assertTrue(p.drop(1).all { it.all("w:b").isEmpty() && it.all("w:jc").isEmpty() })
    }

    @Test fun `columns keep their places and each page starts on a new one`() {
        val row = TextLine(listOf(TextCell("Cà phê", .1f), TextCell("2", .5f), TextCell("50.000", .8f)), .9f, .1f, .02f)
        val body = write(listOf(row), emptyList(), listOf(row))
        assertEquals(listOf("4819", "8433"), body.all("w:p")[0].all("w:tab").map { it.getAttribute("w:pos") }.filter { it.isNotEmpty() })
        assertEquals(1, body.all("w:pageBreakBefore").size)
        assertEquals(1, write().all("w:p").size)
    }

    // Values like those that phones report for their sensors.
    private val measured = listOf(
        SensorColors(2856.0, doubleArrayOf(.7034, -.0804, -.1014, -.4420, 1.2564, .2058, -.0851, .1994, .5758), doubleArrayOf(.7868, .0092, .1683, .2291, .8615, -.0906, .0027, -.4752, 1.2976)),
        SensorColors(6504.0, doubleArrayOf(.6722, -.0635, -.0963, -.4287, 1.2460, .2028, -.0908, .2162, .5668), doubleArrayOf(.7637, .0805, .1201, .2649, .9179, -.1828, .0137, -.2456, 1.0570)),
    )

    @Test fun `white of each light has its known colour`() {
        fun xy(k: Double) = WhiteLight.white(k).let { it[0] / it.sum() to it[1] / it.sum() }
        for ((k, x, y) in listOf(Triple(2856.0, .4476, .4074), Triple(5503.0, .3324, .3474), Triple(6504.0, .3127, .3290))) {
            assertEquals(x, xy(k).first, .002)
            assertEquals(y, xy(k).second, .002)
        }
    }

    @Test fun `a higher number makes the picture warmer without jumps`() {
        val all = WhiteLight.STEPS.map { WhiteLight.balance(it, measured) }
        for ((a, b) in all.zipWithNext()) {
            val now = a.red / a.blue
            val next = b.red / b.blue
            assertTrue(next > now && next < now * 1.12f)
        }
        assertTrue(all.all { minOf(it.red, it.green, it.blue) >= 1f && maxOf(it.red, it.blue) < 8f })
    }

    @Test fun `white paper comes out white under its own light`() {
        for (k in listOf(2500, 4000, 5500, 8000)) {
            val b = WhiteLight.balance(k, measured)
            for (row in 0..2) assertEquals(1.0, (0..2).sumOf { b.toSrgb[row * 3 + it] }, .01)
        }
    }
}
