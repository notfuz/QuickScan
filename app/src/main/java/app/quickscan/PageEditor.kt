package app.quickscan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Renders every page of a scan to an image file that can be rearranged. */
fun splitPages(context: Context, scan: Scan): List<File> =
    (0 until pageCount(scan.pdf)).map { i ->
        File(context.cacheDir, "edit-${System.nanoTime()}-$i.jpg").also { file ->
            val bitmap = renderPage(scan.pdf, i, 1654)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bitmap.recycle()
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageEditor(
    activity: ComponentActivity,
    scan: Scan,
    others: List<Scan>,
    onCancel: () -> Unit,
    onSave: (List<File>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pages by remember { mutableStateOf(emptyList<File>()) }
    var busy by remember { mutableStateOf(true) }
    var adding by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load(block: () -> List<File>) {
        busy = true
        scope.launch {
            try {
                val added = withContext(Dispatchers.IO) { block() }
                pages = pages + added
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { load { splitPages(activity, scan) } }

    if (adding) {
        ScanFlow(activity, onCancel = { adding = false }, onDone = { drafts, _ ->
            adding = false
            load { renderDrafts(activity, drafts).also { drafts.forEach { d -> d.file.delete() } } }
        }, modes = listOf(Mode.SINGLE, Mode.BATCH, Mode.ID), persist = false)
        return
    }
    BackHandler(onBack = onCancel)

    fun swap(a: Int, b: Int) {
        pages = pages.toMutableList().also { it[a] = pages[b]; it[b] = pages[a] }
    }

    Scaffold(
        topBar = {
            AppHeader("Edit pages", onCancel) {
                TextButton(
                    { onSave(pages) },
                    enabled = !busy && error == null && pages.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.4f)
                    ),
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ adding = true }, enabled = !busy) { Text("Add pages") }
                OutlinedButton({ merging = true }, enabled = !busy && others.isNotEmpty()) { Text("Merge a scan") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            error?.let { Text("Could not load pages: $it. Go back and try again.") }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                itemsIndexed(pages, key = { _, file -> file.path }) { i, file ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val thumb = remember(file) {
                                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })
                            }
                            thumb?.let { Image(it.asImageBitmap(), null, Modifier.size(64.dp, 90.dp)) }
                            Text("Page ${i + 1}", Modifier.weight(1f).padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
                            Row {
                                IconButton({ swap(i, i - 1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Move up") }
                                IconButton({ swap(i, i + 1) }, enabled = i < pages.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, "Move down") }
                                IconButton({ pages = pages - file }, enabled = pages.size > 1) { Icon(Icons.Default.Delete, "Remove") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (merging) {
        ModalBottomSheet(onDismissRequest = { merging = false }) {
            Text("Add all pages from", Modifier.padding(16.dp))
            LazyColumn {
                itemsIndexed(others) { _, other ->
                    ListItem(
                        headlineContent = { Text(other.name) },
                        modifier = Modifier.clickable { merging = false; load { splitPages(activity, other) } },
                    )
                }
            }
        }
    }
}
