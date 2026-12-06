package app.quickscan

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Scrollable page viewer. Double tap toggles zoom. */
@Composable
fun PdfViewer(pdf: File, modifier: Modifier = Modifier) {
    val count by produceState(0, pdf) { value = withContext(Dispatchers.IO) { runCatching { pageCount(pdf) }.getOrDefault(0) } }
    var zoomed by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoomed = !zoomed }) }
    ) {
        val width = maxWidth * (if (zoomed) 2f else 1f)
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(width).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items((0 until count).toList()) { index ->
                    val page by produceState<Bitmap?>(null, pdf, index) {
                        value = withContext(Dispatchers.IO) { runCatching { renderPage(pdf, index, 1600) }.getOrNull() }
                    }
                    val bitmap = page
                    if (bitmap == null) {
                        Box(Modifier.fillMaxWidth().height(400.dp), Alignment.Center) { CircularProgressIndicator() }
                    } else {
                        Image(bitmap.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    }
                }
            }
        }
    }
}
