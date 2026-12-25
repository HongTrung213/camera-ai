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

/** Leads to a better framing with two marks and nothing else: the dot has to come into the ring. */
internal fun DrawScope.wayTo(target: Box, inside: Rect, centred: Boolean, accent: Color) = clipRect(inside.left, inside.top, inside.right, inside.bottom) {
    val ring = 22.dp.toPx()
    val middle = inside.center
    val edge = 18.dp.toPx()
    val aim = rect(target).center
    val dot = Offset(aim.x.coerceIn(inside.left + edge, inside.right - edge), aim.y.coerceIn(inside.top + edge, inside.bottom - edge))
    val gap = dot - middle
    if (gap.getDistance() > ring + 12.dp.toPx()) {
        val way = gap / gap.getDistance()
        for ((color, width) in listOf(Color(0x66000000) to 5.dp, Color(0xCCFFFFFF) to 2.dp)) drawLine(color, middle + way * ring, dot - way * 12.dp.toPx(), width.toPx(), StrokeCap.Round)
    }
    for ((color, width) in listOf(Color(0x66000000) to 6.dp, (if (centred) Confirm else Color.White) to 3.dp)) drawCircle(color, ring, middle, style = Stroke(width.toPx()))
    drawCircle(Color(0x80000000), 14.dp.toPx(), dot)
    drawCircle(if (centred) Confirm else accent, 12.dp.toPx(), dot)
}
