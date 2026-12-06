package app.quickscan

import android.os.Bundle
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = if (dark) darkColorScheme(primary = Color(0xFF4FDDB8), secondaryContainer = Color(0xFF17483D))
            else lightColorScheme(primary = Color(0xFF0B6B63), primaryContainer = Color(0xFFBDF0E1), secondaryContainer = Color(0xFFD5EFE8))
            MaterialTheme(colorScheme = colors) { App(this) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(activity: ComponentActivity) {
    val context = LocalContext.current
    val store = remember { ScanStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var scans by remember { mutableStateOf(emptyList<Scan>()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Scan?>(null) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    suspend fun reload() { scans = withContext(Dispatchers.IO) { store.list() } }
    LaunchedEffect(Unit) { reload() }

    var scanning by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    var failure by remember { mutableStateOf<String?>(null) }
    var failedDrafts by remember { mutableStateOf(emptyList<Draft>()) }

    fun finishScan(drafts: List<Draft>) {
        scanning = false
        saving = true
        scope.launch {
            var step = "preparing the pages"
            var saved = false
            try {
                val pages = withContext(Dispatchers.IO) { renderDrafts(context, drafts) }
                step = "creating the PDF"
                val dir = withContext(Dispatchers.IO) { store.save(pages) }
                saved = true
                saving = false
                reload()
                step = "reading the text (the PDF is saved)"
                withContext(Dispatchers.IO) {
                    store.recognise(dir, pages.map { Uri.fromFile(it) })
                    drafts.forEach { it.file.delete() }
                    pages.forEach { it.delete() }
                }
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failedDrafts = if (saved) emptyList() else drafts
                failure = "Failed while $step.\n${e.javaClass.simpleName}: ${e.message}"
            } finally {
                saving = false
            }
        }
    }

    failure?.let { message ->
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Scan problem") },
            text = { Text(message) },
            confirmButton = {
                Row {
                    TextButton({ clipboard.setText(AnnotatedString(message)) }) { Text("Copy error") }
                    if (failedDrafts.isNotEmpty()) {
                        TextButton({ failure = null; finishScan(failedDrafts) }) { Text("Try again") }
                    }
                    TextButton({ failure = null; failedDrafts = emptyList() }) { Text("Close") }
                }
            },
        )
    }

    fun send(scan: Scan, format: Format) {
        if ((format == Format.TXT || format == Format.DOCX) && scan.text.isBlank()) {
            toast("No text found yet")
            return
        }
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) { export(context, scan, format) }
                context.startActivity(shareIntent(context, files, format))
            } catch (e: Exception) {
                toast("Export failed: ${e.message}")
            }
        }
    }

    val shown = scans.filter {
        it.name.contains(query, ignoreCase = true) || it.text.contains(query, ignoreCase = true)
    }

    if (scanning) {
        ScanFlow(activity, onCancel = { scanning = false }, onDone = { finishScan(it) })
        return
    }
    if (saving) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val current = scans.firstOrNull { it.dir == selected?.dir }
    if (current != null) {
        Detail(
            scan = current,
            onBack = { selected = null },
            onExport = { send(current, it) },
            onRename = { scope.launch { withContext(Dispatchers.IO) { store.rename(current, it) }; reload() } },
            onSaveText = {
                scope.launch {
                    withContext(Dispatchers.IO) { store.saveText(current, it) }
                    reload()
                    toast("Text saved")
                }
            },
            onDelete = {
                scope.launch {
                    withContext(Dispatchers.IO) { store.delete(current) }
                    selected = null
                    reload()
                }
            },
        )
        return
    }

    Scaffold(
        topBar = { LargeTopAppBar(title = { Text("QuickScan", fontWeight = FontWeight.Bold) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { scanning = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Scan") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search names and text") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                shape = RoundedCornerShape(28.dp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (shown.isEmpty()) {
                Text(
                    if (scans.isEmpty()) "No scans yet. Tap Scan." else "No matches.",
                    Modifier.padding(24.dp),
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.dir.name }) { scan ->
                    ElevatedCard(onClick = { selected = scan }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val thumb by produceState<Bitmap?>(null, scan.dir) {
                                value = withContext(Dispatchers.IO) { runCatching { renderPage(scan.pdf, 0, 180) }.getOrNull() }
                            }
                            Box(Modifier.size(56.dp, 72.dp)) {
                                thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            }
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(scan.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(scan.text.replace('\n', ' '), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Detail(
    scan: Scan,
    onBack: () -> Unit,
    onExport: (Format) -> Unit,
    onRename: (String) -> Unit,
    onSaveText: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var text by remember(scan.dir, scan.text) { mutableStateOf(scan.text) }
    val clipboard = LocalClipboardManager.current
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(scan.name, maxLines = 1) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton({ renaming = true }) { Icon(Icons.Default.Edit, "Rename") }
                    IconButton({ exporting = true }) { Icon(Icons.Default.Share, "Export") }
                    IconButton({ deleting = true }) { Icon(Icons.Default.Delete, "Delete") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                listOf("Pages", "Text (OCR)").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            if (tab == 0) {
                PdfViewer(scan.pdf)
            } else {
                Row(Modifier.padding(horizontal = 16.dp)) {
                    TextButton({ clipboard.setText(AnnotatedString(text)) }) { Text("Copy all") }
                    TextButton({ onSaveText(text) }) { Text("Save edits") }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("No text found yet") },
                    modifier = Modifier.fillMaxSize().padding(16.dp).imePadding(),
                )
            }
        }
    }

    if (exporting) {
        ModalBottomSheet(onDismissRequest = { exporting = false }) {
            Text("Export as", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            Format.entries.forEach { format ->
                ListItem(
                    headlineContent = { Text(format.label) },
                    modifier = Modifier.clickable { exporting = false; onExport(format) },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(scan.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ renaming = false; onRename(name) }) { Text("Save") } },
            dismissButton = { TextButton({ renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this scan?") },
            confirmButton = { TextButton({ deleting = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
    }
}
