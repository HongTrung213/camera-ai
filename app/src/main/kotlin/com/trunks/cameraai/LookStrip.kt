package com.trunks.cameraai

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.ColorCube
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.cropTo
import kotlin.math.roundToInt
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Every look on a small picture of what is being photographed or edited. Keeps its colour tables, so later calls are quick. */
class LookThumbs {
    private val cubes = HashMap<Look, ColorCube>()

    fun make(picture: Mat): Map<Look, Bitmap> {
        val square = cropTo(picture, 1f)
        val small = Mat().also { Imgproc.resize(square, it, Size(SIDE, SIDE), 0.0, 0.0, Imgproc.INTER_AREA) }
        square.release()
        return Look.entries.associateWith { look ->
            val tile = small.clone()
            if (look != Look.NONE) cubes.getOrPut(look) { look.cube() }.apply(tile)
            bitmap(tile).also { tile.release() }
        }.also { small.release() }
    }

    private fun bitmap(tile: Mat): Bitmap {
        val rgb = ByteArray(tile.rows() * tile.cols() * 3).also { tile.get(0, 0, it) }
        fun v(i: Int) = rgb[i].toInt() and 0xff
        return Bitmap.createBitmap(IntArray(rgb.size / 3) { android.graphics.Color.rgb(v(it * 3), v(it * 3 + 1), v(it * 3 + 2)) }, tile.cols(), tile.rows(), Bitmap.Config.ARGB_8888)
    }

    private companion object { const val SIDE = 120.0 }
}

/** @param suggested gets a small star; @param small for a lower strip; @param strength is written on the chosen look, which opens it when tapped again */
@Composable
fun LookStrip(thumbs: Map<Look, Bitmap>, selected: Look, suggested: Look?, enabled: Boolean = true, strength: Float? = null, small: Boolean = false, onPick: (Look) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(selected) { state.animateScrollToItem((selected.ordinal - 2).coerceAtLeast(0)) }
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(Look.entries) { look ->
            val on = look == selected
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (look.ordinal > 0 && look.group != Look.entries[look.ordinal - 1].group) {
                    Box(Modifier.padding(start = 2.dp, end = 10.dp).size(1.dp, 40.dp).background(MaterialTheme.colorScheme.outline))
                }
                Column(
                    Modifier.width(70.dp).clip(MEDIUM).selectable(on, enabled, Role.Tab) { onPick(look) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shape = MEDIUM
                    Box(
                        Modifier.size(56.dp, if (small) 42.dp else 56.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                            .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
                    ) {
                        thumbs[look]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        if (on && look != Look.NONE && strength != null) Text(
                            "${(strength * 100).roundToInt()}%", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Shade).padding(vertical = 1.dp),
                            MaterialTheme.colorScheme.primary, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        )
                        if (look == suggested && !on) Icon(painterResource(R.drawable.ic_ai), null, Modifier.align(Alignment.TopEnd).padding(4.dp).background(Shade, SMALL).padding(2.dp).size(16.dp), MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        stringResource(look.label), Modifier.padding(top = 3.dp), pick(on), fontSize = 12.sp, lineHeight = 16.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun StrengthRow(strength: Float, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Float) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.strength), style = MaterialTheme.typography.bodyMedium)
        FineSlider(strength, onChange, Modifier.weight(1f).padding(horizontal = 10.dp), enabled)
        Text("${(strength * 100).roundToInt()}%", Modifier.width(44.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
    }
}
