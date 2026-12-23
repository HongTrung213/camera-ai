package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import org.opencv.core.Mat

/** The pen lines of a signature. Across it is 1 wide, and heights are measured in that same width. */
data class Signature(val lines: List<List<Offset>>) {
    val height = lines.flatten().maxOf { it.y }

    fun encode() = lines.joinToString(";") { line -> line.joinToString(" ") { "%.4f,%.4f".format(Locale.ROOT, it.x, it.y) } }

    companion object {
        fun decode(text: String): Signature? = runCatching {
            Signature(text.split(';').map { line -> line.split(' ').map { p -> p.split(',').let { (x, y) -> Offset(x.toFloat(), y.toFloat()) } } })
        }.getOrNull()

        /** Cuts away the empty paper around the lines, or gives null when hardly anything was drawn. */
        fun of(lines: List<List<Offset>>): Signature? {
            val all = lines.flatten()
            if (all.size < 5) return null
            val left = all.minOf { it.x }
            val top = all.minOf { it.y }
            // A tall narrow one gets empty sides rather than becoming huge.
            val high = all.maxOf { it.y } - top
            val wide = all.maxOf { it.x } - left
            val width = maxOf(wide, high)
            if (width <= 0f) return null
            val side = (width - wide) / 2
            return Signature(lines.filter { it.isNotEmpty() }.map { line -> line.map { Offset((it.x - left + side) / width, (it.y - top) / width) } })
        }
    }
}

/** Where a signature stands on a page: its middle and its width, as parts of the page's sides. */
data class Placed(val x: Float = .72f, val y: Float = .85f, val size: Float = .32f, val blue: Boolean = true) {
    fun moved(dx: Float, dy: Float, zoom: Float) = copy(x = (x + dx).coerceIn(0f, 1f), y = (y + dy).coerceIn(0f, 1f), size = (size * zoom).coerceIn(SMALLEST, 1f))

    /** The same place after the page was turned a quarter clockwise. */
    fun turned() = copy(x = 1 - y, y = x)

    companion object { const val SMALLEST = .08f }
}

private const val BLUE = 0xFF1B3A8F.toInt()
private const val BLACK = 0xFF15161A.toInt()

/** Draws the lines with the upper left corner at [x], [y] and [width] pixels wide. */
private fun Canvas.sign(lines: List<List<Offset>>, x: Float, y: Float, width: Float, pen: Float, color: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = pen; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    for (line in lines) {
        val p = line.map { Offset(x + it.x * width, y + it.y * width) }
        val path = Path().apply { moveTo(p[0].x, p[0].y) }
        // Curves through the middles, because a finger is reported only at intervals.
        for (i in 1 until p.lastIndex) path.quadTo(p[i].x, p[i].y, (p[i].x + p[i + 1].x) / 2, (p[i].y + p[i + 1].y) / 2)
        path.lineTo(p.last().x, p.last().y)
        drawPath(path, paint)
    }
}

/** Signs a page of [w] by [h] pixels. */
fun Canvas.sign(signature: Signature, at: Placed, w: Float, h: Float) {
    val width = at.size * w
    sign(signature.lines, at.x * w - width / 2, at.y * h - signature.height * width / 2, width, width * .014f, if (at.blue) BLUE else BLACK)
}

/** A signed copy of the page. */
fun Mat.withSignature(signature: Signature, at: Placed): Mat {
    val bitmap = toBitmap()
    Canvas(bitmap).sign(signature, at, bitmap.width.toFloat(), bitmap.height.toFloat())
    return bitmap.toRgbMat().also { bitmap.recycle() }
}

/** White paper to sign on with a finger. */
@Composable
fun SignaturePad(start: List<List<Offset>> = emptyList(), onDone: (Signature) -> Unit, onClose: () -> Unit) {
    var lines by remember { mutableStateOf(start) }
    val made = remember(lines) { Signature.of(lines) }
    val name = stringResource(R.string.sign_pad)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.sign_title), style = MaterialTheme.typography.titleMedium)
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(12.dp)).background(Color.White).clipToBounds().semantics { contentDescription = name }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        lines = lines + listOf(listOf(down.position / size.width.toFloat()))
                        while (true) {
                            val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                            if (!finger.pressed) break
                            finger.consume()
                            // Fast movements bring several points at once.
                            val more = finger.historical.map { it.position } + finger.position
                            lines = lines.dropLast(1) + listOf(lines.last() + more.map { it / size.width.toFloat() })
                        }
                    }
                },
        ) {
            val base = size.height * .74f
            drawLine(Color(0xFFC9CCD2), Offset(size.width * .08f, base), Offset(size.width * .92f, base), 1.dp.toPx())
            drawIntoCanvas { it.nativeCanvas.sign(lines, 0f, 0f, size.width, size.width * .01f, BLUE) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ lines = emptyList() }, enabled = lines.isNotEmpty()) { Text(stringResource(R.string.sign_clear)) }
            Spacer(Modifier.weight(1f))
            TextButton(onClose) { Text(stringResource(R.string.close)) }
            Button({ made?.let(onDone) }, enabled = made != null) { Text(stringResource(R.string.scan_done_corners)) }
        }
    }
}

@Composable
fun SignatureDialog(onDone: (Signature) -> Unit, onClose: () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) { Box(Modifier.padding(12.dp)) { SignaturePad(onDone = onDone, onClose = onClose) } }

/** The page with the signature on it, which follows one finger and grows with two. */
@Composable
fun SignaturePlacer(page: Bitmap?, signature: Signature, at: Placed, onChange: (Placed) -> Unit) {
    if (page == null) { CircularProgressIndicator(); return }
    val now by rememberUpdatedState(at)
    val change by rememberUpdatedState(onChange)
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.padding(16.dp).aspectRatio(page.width / page.height.toFloat())) {
        Image(page.asImageBitmap(), null, Modifier.fillMaxSize())
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> change(now.moved(pan.x / size.width, pan.y / size.height, zoom)) } },
        ) {
            drawIntoCanvas { it.nativeCanvas.sign(signature, at, size.width, size.height) }
            val wide = at.size * size.width
            val high = signature.height * wide
            val gap = 8.dp.toPx()
            drawRoundRect(
                accent, Offset(at.x * size.width - wide / 2 - gap, at.y * size.height - high / 2 - gap), androidx.compose.ui.geometry.Size(wide + gap * 2, high + gap * 2),
                androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), androidx.compose.ui.graphics.drawscope.Stroke(1.5f.dp.toPx()),
            )
        }
    }
}

class SignActions(val change: (Placed) -> Unit = {}, val again: () -> Unit = {}, val remove: () -> Unit = {}, val done: () -> Unit = {})

/** Size and ink of the signature that is being placed. */
@Composable
fun SignaturePanel(at: Placed, actions: SignActions) = Column(Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 16.dp), Arrangement.spacedBy(4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val name = stringResource(R.string.sign_size)
        Text(name)
        Slider(at.size, { actions.change(at.copy(size = it)) }, Modifier.weight(1f).semantics { contentDescription = name }, valueRange = Placed.SMALLEST..1f)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Ink(R.string.ink_blue, at.blue) { actions.change(at.copy(blue = true)) }
        Ink(R.string.ink_black, !at.blue) { actions.change(at.copy(blue = false)) }
        Spacer(Modifier.weight(1f))
        TextButton(actions.again) { Text(stringResource(R.string.sign_again)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(actions.remove, Modifier.weight(1f)) { Text(stringResource(R.string.sign_remove)) }
        Button(actions.done, Modifier.weight(1f)) { Text(stringResource(R.string.scan_done_corners)) }
    }
}

@Composable
private fun Ink(@StringRes name: Int, on: Boolean, onClick: () -> Unit) = FilterChip(on, onClick, { Text(stringResource(name)) })
