package com.trunks.cameraai

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.trunks.cameraai.imaging.Box

internal fun DrawScope.rect(box: Box) = Rect(box.left * size.width, box.top * size.height, box.right * size.width, box.bottom * size.height)

/** The four corners of a frame. */
internal fun DrawScope.corners(area: Rect, color: Color, longest: Float) {
    val arm = minOf(longest, area.width / 3, area.height / 3)
    // The dark line below keeps them visible on bright pictures.
    for ((tone, width) in listOf(Color(0x66000000) to 5.dp, color to 3.dp)) {
        for ((x, dx) in listOf(area.left to arm, area.right to -arm)) for ((y, dy) in listOf(area.top to arm, area.bottom to -arm)) {
            drawLine(tone, Offset(x, y), Offset(x + dx, y), width.toPx(), StrokeCap.Round)
            drawLine(tone, Offset(x, y), Offset(x, y + dy), width.toPx(), StrokeCap.Round)
        }
    }
}

/**
 * Leads to a better framing: it is shown as a bright window in the picture, with a dot in its middle to bring into the
 * ring in the middle of the screen.
 */
internal fun DrawScope.wayTo(target: Box, inside: Rect, centred: Boolean, accent: Color) = clipRect(inside.left, inside.top, inside.right, inside.bottom) {
    val window = rect(target)
    val round = CornerRadius(10.dp.toPx())
    drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(inside); addRoundRect(RoundRect(window, round)) }, Color(0x66000000))
    corners(window, if (centred) Confirm else accent, 28.dp.toPx())
    val ring = 19.dp.toPx()
    val middle = inside.center
    val edge = 16.dp.toPx()
    val dot = Offset(window.center.x.coerceIn(inside.left + edge, inside.right - edge), window.center.y.coerceIn(inside.top + edge, inside.bottom - edge))
    val gap = dot - middle
    if (gap.getDistance() > ring) {
        val from = middle + gap / gap.getDistance() * ring
        for ((color, width) in listOf(Color(0x66000000) to 5.dp, Color(0xCCFFFFFF) to 2.dp)) drawLine(color, from, dot, width.toPx(), StrokeCap.Round)
    }
    for ((color, width) in listOf(Color(0x66000000) to 5.dp, (if (centred) Confirm else Color.White) to 2.5.dp)) drawCircle(color, ring, middle, style = Stroke(width.toPx()))
    drawCircle(Color(0x80000000), 10.dp.toPx(), dot)
    drawCircle(if (centred) Confirm else accent, 8.dp.toPx(), dot)
}
