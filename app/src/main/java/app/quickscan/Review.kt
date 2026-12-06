package app.quickscan

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Adjust each page: drag corners, pick a filter, rotate or remove. */
@Composable
fun Review(drafts: List<Draft>, onChange: (List<Draft>) -> Unit, onAdd: () -> Unit, onSave: () -> Unit) {
    var index by remember { mutableIntStateOf(drafts.lastIndex) }
    val i = index.coerceIn(0, drafts.lastIndex)
    val draft = drafts[i]
    fun update(next: Draft) = onChange(drafts.toMutableList().also { it[i] = next })

    val preview by produceState<Pair<Draft, Bitmap>?>(null, draft.file, draft.filter) {
        value = withContext(Dispatchers.IO) {
            runCatching { draft to applyFilter(loadPhoto(draft.file, 1200), draft.filter) }.getOrNull()
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ index = i - 1 }, enabled = i > 0) { Text("Previous") }
                Text("Page ${i + 1} of ${drafts.size}")
                TextButton({ index = i + 1 }, enabled = i < drafts.lastIndex) { Text("Next") }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
                val shown = preview?.takeIf { it.first.file == draft.file }?.second
                if (shown == null) {
                    CircularProgressIndicator()
                } else {
                    Box(Modifier.aspectRatio(shown.width.toFloat() / shown.height)) {
                        Image(shown.asImageBitmap(), null, Modifier.fillMaxSize())
                        CornerEditor(draft.file.path, draft.corners) { update(draft.copy(corners = it)) }
                    }
                }
            }
            Text("Drag the corners to crop. Rotation is applied on save (${draft.turns * 90}°).")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Filter.entries.forEach { filter ->
                    FilterChip(draft.filter == filter, { update(draft.copy(filter = filter)) }, { Text(filter.label) })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                AssistChip({ update(draft.copy(turns = (draft.turns + 1) % 4)) }, { Text("Rotate") }, leadingIcon = { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)) })
                AssistChip({ update(draft.copy(corners = fullPage)) }, { Text("No crop") }, leadingIcon = { Icon(Icons.Default.Close, null, Modifier.size(18.dp)) })
                AssistChip({
                    draft.file.delete()
                    onChange(drafts.filterIndexed { n, _ -> n != i })
                }, { Text("Remove") }, leadingIcon = { Icon(Icons.Default.Delete, null, Modifier.size(18.dp)) })
                AssistChip(onAdd, { Text("Add page") }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) })
            }
            GradientButton("Done", onSave, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CornerEditor(key: String, corners: List<Float>, onChange: (List<Float>) -> Unit) {
    val current by rememberUpdatedState(corners)
    val change by rememberUpdatedState(onChange)
    Canvas(
        Modifier.fillMaxSize().pointerInput(key) {
            var active = 0
            var points = current
            detectDragGestures(
                onDragStart = { start ->
                    points = current
                    active = (0..3).minBy {
                        (Offset(points[it * 2] * size.width, points[it * 2 + 1] * size.height) - start).getDistance()
                    }
                },
                onDrag = { event, amount ->
                    event.consume()
                    points = points.toMutableList().also {
                        it[active * 2] = (it[active * 2] + amount.x / size.width).coerceIn(0f, 1f)
                        it[active * 2 + 1] = (it[active * 2 + 1] + amount.y / size.height).coerceIn(0f, 1f)
                    }
                    change(points)
                },
            )
        }
    ) {
        val p = List(4) { Offset(corners[it * 2] * size.width, corners[it * 2 + 1] * size.height) }
        for (n in 0..3) drawLine(Color(0xFF2BD4A8), p[n], p[(n + 1) % 4], 5f)
        p.forEach { drawCircle(Color(0xFF2BD4A8), 22f, it) }
    }
}
