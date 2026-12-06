package app.quickscan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Turns drawn strokes into a tightly cropped, transparent image. */
private fun signatureBitmap(strokes: List<List<Offset>>): Bitmap {
    val all = strokes.flatten()
    val pad = 12f
    val left = all.minOf { it.x } - pad
    val top = all.minOf { it.y } - pad
    val width = (all.maxOf { it.x } + pad - left).roundToInt().coerceAtLeast(1)
    val height = (all.maxOf { it.y } + pad - top).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(15, 20, 90)
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    strokes.forEach { stroke ->
        val path = Path()
        path.moveTo(stroke.first().x - left, stroke.first().y - top)
        stroke.forEach { path.lineTo(it.x - left, it.y - top) }
        canvas.drawPath(path, paint)
    }
    return bitmap
}

/** Draw a signature once, then drag it onto a page. */
@Composable
fun SignScreen(scan: Scan, onCancel: () -> Unit, onSave: (List<File>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember { File(context.filesDir, "signature.png") }
    var signature by remember { mutableStateOf(if (saved.exists()) BitmapFactory.decodeFile(saved.path) else null) }
    var pages by remember { mutableStateOf(emptyList<File>()) }
    var index by remember { mutableIntStateOf(0) }
    var position by remember { mutableStateOf(Offset(0.5f, 0.75f)) }
    var scale by remember { mutableFloatStateOf(0.35f) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onCancel)
    LaunchedEffect(Unit) {
        try {
            pages = withContext(Dispatchers.IO) { splitPages(context, scan) }
        } catch (e: Exception) {
            error = e.message
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(16.dp)) {
            val stamp = signature
            if (stamp == null) {
                var strokes by remember { mutableStateOf(emptyList<List<Offset>>()) }
                Text("Draw your signature", style = MaterialTheme.typography.titleLarge)
                Canvas(
                    Modifier.fillMaxWidth().height(260.dp).padding(vertical = 12.dp).background(Color.White)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { strokes = strokes + listOf(listOf(it)) },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val p = Offset(
                                        change.position.x.coerceIn(0f, size.width.toFloat()),
                                        change.position.y.coerceIn(0f, size.height.toFloat()),
                                    )
                                    strokes = strokes.dropLast(1) + listOf(strokes.last() + p)
                                },
                            )
                        }
                ) {
                    strokes.forEach { stroke ->
                        for (i in 1 until stroke.size) drawLine(Color(0xFF0F145A), stroke[i - 1], stroke[i], 7f)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onCancel) { Text("Cancel") }
                    TextButton({ strokes = emptyList() }) { Text("Clear") }
                    Button({
                        val bitmap = signatureBitmap(strokes)
                        saved.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        signature = bitmap
                    }, enabled = strokes.isNotEmpty()) { Text("Use signature") }
                }
                return@Column
            }

            val file = pages.getOrNull(index)
            val page = remember(file) {
                file?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 2 }) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ index-- }, enabled = index > 0 && !busy) { Text("Previous") }
                Text("Drag to place · page ${index + 1}")
                TextButton({ index++ }, enabled = index < pages.lastIndex && !busy) { Text("Next") }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                if (page == null) {
                    error?.let { Text("Could not load pages: $it") } ?: CircularProgressIndicator()
                } else {
                    var box by remember { mutableStateOf(IntSize(1, 1)) }
                    Box(
                        Modifier.aspectRatio(page.width.toFloat() / page.height)
                            .onSizeChanged { box = it }
                            .pointerInput(Unit) {
                                detectDragGestures { change, amount ->
                                    change.consume()
                                    position = Offset(
                                        (position.x + amount.x / size.width).coerceIn(0f, 1f),
                                        (position.y + amount.y / size.height).coerceIn(0f, 1f),
                                    )
                                }
                            }
                    ) {
                        Image(page.asImageBitmap(), null, Modifier.fillMaxSize())
                        val width = box.width * scale
                        val height = width * stamp.height / stamp.width
                        val density = LocalDensity.current
                        Image(
                            stamp.asImageBitmap(),
                            "Signature",
                            Modifier.offset {
                                IntOffset(
                                    (position.x * box.width - width / 2).roundToInt(),
                                    (position.y * box.height - height / 2).roundToInt(),
                                )
                            }.size(with(density) { width.toDp() }, with(density) { height.toDp() }),
                        )
                    }
                }
            }
            Text("Size")
            Slider(scale, { scale = it }, valueRange = 0.15f..0.8f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onCancel) { Text("Cancel") }
                TextButton({ saved.delete(); signature = null }) { Text("Redraw") }
                Button({
                    val target = file ?: return@Button
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val base = BitmapFactory.decodeFile(target.path, BitmapFactory.Options().apply { inMutable = true })
                                    ?: error("Cannot read page")
                                val width = base.width * scale
                                val height = width * stamp.height / stamp.width
                                val x = position.x * base.width - width / 2
                                val y = position.y * base.height - height / 2
                                android.graphics.Canvas(base).drawBitmap(
                                    stamp, null, RectF(x, y, x + width, y + height), Paint(Paint.FILTER_BITMAP_FLAG)
                                )
                                target.outputStream().use { base.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                                base.recycle()
                            }
                            onSave(pages)
                        } catch (e: Exception) {
                            error = e.message
                            busy = false
                        }
                    }
                }, enabled = page != null && !busy) { Text("Sign and save") }
            }
        }
    }
}
