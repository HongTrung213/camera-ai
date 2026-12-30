package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.trunks.cameraai.imaging.Collage

@Composable
private fun PageTop(@StringRes title: Int, @StringRes why: Int, onBack: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconKey(R.drawable.ic_back, R.string.back, onBack)
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
    }
    Text(stringResource(why), Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** Shows blurred photos and near copies. Only what the user marks is deleted. */
@Composable
internal fun TidyPage(state: LibraryState, pictures: Pictures, onBack: () -> Unit, onRemove: (List<Photo>) -> Unit) {
    val soft = remember(state.shots, state.facts) { blurred(state) }
    val groups = remember(state.shots, state.facts) { similar(state) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val picked = (soft + groups.flatten()).distinctBy { it.key }.filter { it.key in chosen }
    fun turn(key: String) { chosen = if (key in chosen) chosen - key else chosen + key }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        PageTop(R.string.tidy, R.string.tidy_why, onBack)
        if (soft.isEmpty() && groups.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Text(stringResource(R.string.tidy_clean), style = MaterialTheme.typography.titleMedium) }
        else LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            fun part(id: String, @StringRes title: Int, @StringRes action: Int, all: List<Shot>, others: List<Shot>, best: Shot?) {
                item("$id title", { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton({ chosen = chosen + others.map { it.key } - setOfNotNull(best?.key) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(action)) }
                    }
                }
                items(all, { "$id ${it.key}" }) { s -> Tile(s, pictures, s.key in state.liked, s.key in chosen, note = if (s == best) stringResource(R.string.tidy_best) else null) { turn(s.key) } }
            }
            if (soft.isNotEmpty()) part("soft", R.string.tidy_blurred, R.string.tidy_choose_all, soft, soft, null)
            groups.forEach { g -> part(g.first().key, R.string.tidy_similar, R.string.tidy_keep_best, g, g.drop(1), g.first()) }
        }
        MainButton({ chosen = emptySet(); onRemove(picked.flatMap { it.photos }) }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), enabled = picked.isNotEmpty()) { Text(stringResource(R.string.delete_count, picked.size)) }
    }
}

private val RATIOS = listOf("1:1" to 1f, "4:5" to 5 / 4f, "3:4" to 4 / 3f, "9:16" to 16 / 9f, "4:3" to 3 / 4f, "16:9" to 9 / 16f)
private const val GAP = .025f

@Composable
internal fun CollagePage(photos: List<Photo>, pictures: Pictures, busy: Boolean, onBack: () -> Unit, onSave: (List<Photo>, Collage, Float, Float) -> Unit) {
    // The first one taken comes first.
    var order by remember { mutableStateOf(photos.reversed()) }
    var way by remember { mutableStateOf(Collage.GRID) }
    var ratio by remember { mutableStateOf(RATIOS[1]) }
    var gap by remember { mutableStateOf(true) }
    var held by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        PageTop(R.string.collage, R.string.collage_why, onBack)
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp, 4.dp), Alignment.Center) {
            BoxWithConstraints(Modifier.aspectRatio(1 / ratio.second, matchHeightConstraintsFirst = ratio.second > 1).background(Color.White)) {
                val half = minOf(maxWidth, maxHeight) * (if (gap) GAP / 2 else 0f)
                way.places(order.size).forEachIndexed { i, place ->
                    val w = maxWidth - half * 2
                    val h = maxHeight - half * 2
                    val picture by produceState<android.graphics.Bitmap?>(null, order[i].id) { value = pictures.small(order[i]) }
                    Box(
                        Modifier.offset(half + w * place.left, half + h * place.top).size(w * place.width, h * place.height).padding(half)
                            .background(MaterialTheme.colorScheme.surfaceVariant).then(if (held == i) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
                            .clickable(role = Role.Button) {
                                val other = held
                                held = when (other) { null -> i; i -> null; else -> { order = order.toMutableList().also { it[i] = order[other]; it[other] = order[i] }; null } }
                            },
                    ) {
                        // The same part that Collage.compose keeps.
                        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (held == i) 3.dp else 0.dp), BiasAlignment(0f, -.2f), ContentScale.Crop) }
                    }
                }
            }
        }
        val row = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        Row(row, Arrangement.spacedBy(8.dp)) { Collage.entries.forEach { w -> Pill(w == way, { way = w }, stringResource(w.label)) } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { RATIOS.forEach { r -> Pill(r == ratio, { ratio = r }, r.first) } }
        Column(Modifier.padding(horizontal = 16.dp)) { Toggle(R.string.collage_gap, null, gap) { gap = it } }
        MainButton({ onSave(order, way, ratio.second, if (gap) GAP else 0f) }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), enabled = !busy) { Text(stringResource(if (busy) R.string.saving else R.string.save)) }
    }
}

private val Collage.label: Int
    @StringRes get() = when (this) {
        Collage.GRID -> R.string.collage_grid
        Collage.ROWS -> R.string.collage_rows
        Collage.COLUMNS -> R.string.collage_columns
        Collage.LARGE_FIRST -> R.string.collage_large
    }
