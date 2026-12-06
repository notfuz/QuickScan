package app.quickscan

import android.os.Bundle
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.List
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
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { QuickScanTheme { App(this) } }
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
    var folder by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }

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

    if (scanning) {
        ScanFlow(activity, onCancel = { scanning = false }, onDone = { finishScan(it) })
        return
    }
    if (saving) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val current = scans.firstOrNull { it.dir == selected?.dir }
    val folders = scans.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()

    /** Rewrites a saved scan, then refreshes its text if the pages themselves changed. */
    fun applyPages(scan: Scan, pages: List<File>, reread: Boolean) {
        editing = false
        signing = false
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.rebuild(scan, pages) }
                saving = false
                reload()
                if (reread) {
                    withContext(Dispatchers.IO) { store.recognise(scan.dir, pages.map { Uri.fromFile(it) }) }
                    reload()
                }
                withContext(Dispatchers.IO) { pages.forEach { it.delete() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failedDrafts = emptyList()
                failure = "Failed while updating the scan.\n${e.javaClass.simpleName}: ${e.message}"
            } finally {
                saving = false
            }
        }
    }

    if (current != null && editing) {
        PageEditor(
            activity = activity,
            scan = current,
            others = scans.filter { it.dir != current.dir },
            onCancel = { editing = false },
            onSave = { applyPages(current, it, reread = true) },
        )
        return
    }
    if (current != null && signing) {
        SignScreen(current, onCancel = { signing = false }, onSave = { applyPages(current, it, reread = false) })
        return
    }
    if (current != null) {
        Detail(
            scan = current,
            folders = folders,
            onBack = { selected = null },
            onExport = { send(current, it) },
            onEditPages = { editing = true },
            onSign = { signing = true },
            onMove = { scope.launch { withContext(Dispatchers.IO) { store.move(current, it) }; reload() } },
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

    val activeFolder = folder?.takeIf { it in folders }
    Home(
        scans = scans.filter {
            (activeFolder == null || it.folder == activeFolder) &&
                (it.name.contains(query, ignoreCase = true) || it.text.contains(query, ignoreCase = true))
        },
        total = scans.size,
        folders = folders,
        folder = activeFolder,
        query = query,
        onQuery = { query = it },
        onFolder = { folder = it },
        onOpen = { selected = it },
        onScan = { scanning = true },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Detail(
    scan: Scan,
    folders: List<String>,
    onBack: () -> Unit,
    onExport: (Format) -> Unit,
    onEditPages: () -> Unit,
    onSign: () -> Unit,
    onMove: (String) -> Unit,
    onRename: (String) -> Unit,
    onSaveText: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var text by remember(scan.dir, scan.text) { mutableStateOf(scan.text) }
    val clipboard = LocalClipboardManager.current
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            AppHeader(scan.name, onBack) {
                IconButton({ renaming = true }) { Icon(Icons.Default.Edit, "Rename") }
                IconButton({ exporting = true }) { Icon(Icons.Default.Share, "Export") }
                IconButton({ deleting = true }) { Icon(Icons.Default.Delete, "Delete") }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(top = 8.dp)) {
            TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                listOf("Pages", "Text (OCR)").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(onClick = onEditPages, label = { Text("Edit pages") }, leadingIcon = { Icon(Icons.Default.List, null, Modifier.size(18.dp)) })
                AssistChip(onClick = onSign, label = { Text("Sign") }, leadingIcon = { Icon(Icons.Default.Create, null, Modifier.size(18.dp)) })
                AssistChip(onClick = { moving = true }, label = { Text(scan.folder.ifBlank { "Add to folder" }) }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) })
            }
            if (tab == 0) {
                key(scan.stamp) { PdfViewer(scan.pdf) }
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
    if (moving) {
        var name by remember { mutableStateOf(scan.folder) }
        AlertDialog(
            onDismissRequest = { moving = false },
            title = { Text("Folder") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("New or existing name") }, singleLine = true)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        folders.forEach { FilterChip(name == it, { name = it }, { Text(it) }) }
                    }
                }
            },
            confirmButton = { TextButton({ moving = false; onMove(name) }) { Text("Move") } },
            dismissButton = { TextButton({ moving = false; onMove("") }) { Text("No folder") } },
        )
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
