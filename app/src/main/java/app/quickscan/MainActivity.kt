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
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A typed-in pairing waiting for the person's confirmation. A blank fingerprint means the PC cannot encrypt. */
class PairCheck(val host: String, val port: Int, val code: String, val fingerprint: String)

open class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val activity = this@MainActivity
            var look by remember { mutableStateOf(LookStore.load(activity)) }
            // 0 = closed, 1 = first-run picker (no cancel), 2 = opened from More (can cancel)
            var picker by remember { mutableIntStateOf(if (LookStore.chosen(activity)) 0 else 1) }
            val updates = remember { UpdateState(activity.applicationContext) }
            // Looks for a newer GitHub release once per launch (at most every 12 hours). Offline or errors are silent.
            LaunchedEffect(Unit) { updates.check(false) }
            QuickScanTheme(look) {
                CompositionLocalProvider(LocalOpenThemes provides { picker = 2 }, LocalUpdates provides updates) {
                    Box(Modifier.fillMaxSize()) {
                        App(activity)
                        if (picker != 0) {
                            ThemePicker(look, cancellable = picker == 2, onUse = {
                                look = it
                                LookStore.save(activity, it)
                                picker = 0
                            }, onCancel = { picker = 0 })
                        }
                    }
                }
            }
        }
    }

    // Switch the launcher icon to match the chosen look once the app is out of sight.
    override fun onStop() {
        super.onStop()
        LookStore.syncIcon(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderDialog(initial: String, folders: List<String>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Folder") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("New or existing name") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    folders.forEach { FilterChip(name == it, { name = it }, { Text(it) }) }
                }
            }
        },
        confirmButton = { TextButton({ onPick(name) }) { Text("Move") } },
        dismissButton = { TextButton({ onPick("") }) { Text("No folder") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(activity: ComponentActivity) {
    val context = LocalContext.current
    val store = remember { ScanStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("camera", android.content.Context.MODE_PRIVATE) }
    var scans by remember { mutableStateOf(emptyList<Scan>()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Scan?>(null) }
    var folder by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(NavTab.HOME) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var editing by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanStart by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var startTab by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<ToolId?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var failedDrafts by remember { mutableStateOf(emptyList<Draft>()) }
    var failedPost by remember { mutableStateOf(Post.NONE) }
    val session = remember { PcSession(context.applicationContext) }
    var transfer by remember { mutableStateOf(false) }
    var pendingPair by remember { mutableStateOf<String?>(null) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    suspend fun reload() { scans = withContext(Dispatchers.IO) { store.list() } }
    LaunchedEffect(Unit) { reload() }
    val latestScans by rememberUpdatedState(scans)
    LaunchedEffect(session.pc) {
        while (session.pc != null) {
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                if (session.poll(store) > 0) reload()
                session.sync(latestScans)
            }
            delay(5000)
        }
    }

    fun send(targets: List<Scan>, format: Format) {
        if ((format == Format.TXT || format == Format.DOCX) && targets.any { it.text.isBlank() }) {
            toast("No text found yet")
            return
        }
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) { targets.flatMap { export(context, it, format) } }
                context.startActivity(shareIntent(context, files, format))
            } catch (e: Exception) {
                toast("Export failed: ${e.message}")
            }
        }
    }

    fun finishScan(drafts: List<Draft>, post: Post) {
        scanning = false
        scanStart = null
        saving = true
        scope.launch {
            var step = "preparing the pages"
            var saved = false
            try {
                val pages = withContext(Dispatchers.IO) { renderDrafts(context, drafts) }
                step = "creating the PDF"
                val dir = withContext(Dispatchers.IO) { store.save(pages) }
                saved = true
                reload()
                if (post != Post.TEXT && post != Post.WORD) saving = false
                if (post == Post.SIGN) {
                    selected = scans.firstOrNull { it.dir == dir }
                    signing = selected != null
                }
                step = "reading the text (the PDF is saved)"
                withContext(Dispatchers.IO) {
                    store.recognise(dir, pages.map { Uri.fromFile(it) })
                    drafts.forEach { it.file.delete() }
                    pages.forEach { it.delete() }
                }
                reload()
                val scan = scans.firstOrNull { it.dir == dir }
                saving = false
                if (scan != null) {
                    when (post) {
                        Post.TEXT -> { startTab = 1; selected = scan }
                        Post.WORD -> send(listOf(scan), Format.DOCX)
                        else -> {}
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failedDrafts = if (saved) emptyList() else drafts
                failedPost = post
                failure = "Failed while $step.\n${e.javaClass.simpleName}: ${e.message}"
            } finally {
                saving = false
            }
        }
    }

    fun startCamera(mode: Mode?, start: String? = null) {
        if (mode != null) prefs.edit().putString("mode", mode.name).apply()
        scanStart = start
        scanning = true
    }

    fun runDocTool(tool: ToolId, scan: Scan) {
        when (tool) {
            ToolId.TO_WORD -> send(listOf(scan), Format.DOCX)
            ToolId.TO_JPG -> send(listOf(scan), Format.JPG)
            ToolId.TO_PNG -> send(listOf(scan), Format.PNG)
            ToolId.TO_TXT -> send(listOf(scan), Format.TXT)
            ToolId.TO_PDF -> send(listOf(scan), Format.PDF)
            ToolId.EDIT_PAGES, ToolId.MERGE -> { selected = scan; editing = true }
            ToolId.SIGN -> { selected = scan; signing = true }
            else -> {}
        }
    }

    fun onTool(tool: ToolId) {
        when (tool) {
            ToolId.SMART -> startCamera(Mode.SINGLE)
            ToolId.BATCH -> startCamera(Mode.BATCH)
            ToolId.ID -> startCamera(Mode.ID)
            ToolId.TEXT -> startCamera(Mode.TEXT)
            ToolId.TIMESTAMP -> startCamera(Mode.TIMESTAMP)
            ToolId.CODE -> startCamera(Mode.CODE)
            ToolId.SCAN_WORD -> startCamera(Mode.WORD)
            ToolId.IMPORT_IMAGES -> startCamera(null, "images")
            ToolId.IMPORT_FILES -> startCamera(null, "files")
            ToolId.FOLDERS -> tab = NavTab.FILES
            ToolId.SEARCH -> tab = NavTab.HOME
            ToolId.PC -> transfer = true
            else -> picking = tool
        }
    }

    // Set while a typed-in pairing waits for the person to compare the PC's fingerprint (or accept no encryption).
    var pairCheck by remember { mutableStateOf<PairCheck?>(null) }

    /** [fingerprint] is blank only for a PC running an older QuickScan that cannot encrypt. */
    fun pairWith(host: String, port: Int, code: String, fingerprint: String = "") {
        scope.launch {
            try {
                toast("Connected to " + session.pair(host, port, code, fingerprint))
                transfer = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("Pairing failed: ${e.message}")
            }
        }
    }

    val folders = scans.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
    val chosenScans = scans.filter { it.dir.name in chosen }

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
                        TextButton({ failure = null; finishScan(failedDrafts, failedPost) }) { Text("Try again") }
                    }
                    TextButton({ failure = null; failedDrafts = emptyList() }) { Text("Close") }
                }
            },
        )
    }
    picking?.let { tool ->
        ModalBottomSheet(onDismissRequest = { picking = null }) {
            Text("${tool.label}: choose a document", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            if (scans.isEmpty()) Text("No documents yet.", Modifier.padding(16.dp))
            LazyColumn {
                items(scans, key = { it.dir.name }) { scan ->
                    ListItem(
                        headlineContent = { Text(scan.name) },
                        supportingContent = { Text(dateText(scan.created)) },
                        modifier = Modifier.clickable { picking = null; runDocTool(tool, scan) },
                    )
                }
            }
        }
    }
    pendingPair?.let { link ->
        val uri = Uri.parse(link)
        val host = uri.getQueryParameter("h").orEmpty()
        val port = uri.getQueryParameter("p")?.toIntOrNull()
        val code = uri.getQueryParameter("c").orEmpty()
        val name = uri.getQueryParameter("n") ?: host
        val pin = uri.getQueryParameter("f").orEmpty().lowercase()
        val valid = port != null && code.length == 6 && Regex("[A-Za-z0-9.-]{1,100}").matches(host) &&
            (pin.isEmpty() || Regex("[a-f0-9]{64}").matches(pin))
        AlertDialog(
            onDismissRequest = { pendingPair = null },
            title = { Text(if (valid) "Connect to $name?" else "Not a QuickScan code") },
            text = {
                Text(
                    when {
                        !valid -> "That code could not be used."
                        pin.isNotEmpty() -> "Only connect if you started pairing on your own computer. Address: $host. The connection will be encrypted and locked to that computer."
                        else -> "Only connect if you started pairing on your own computer. Address: $host. That computer runs an older QuickScan that cannot encrypt, so anyone on this Wi-Fi could read what you send. Update QuickScan on the PC to fix that."
                    },
                )
            },
            confirmButton = {
                TextButton({ pendingPair = null; if (valid) pairWith(host, port!!, code, pin) }) { Text(if (valid) "Connect" else "OK") }
            },
            dismissButton = if (valid) ({ TextButton({ pendingPair = null }) { Text("Cancel") } }) else null,
        )
    }
    pairCheck?.let { check ->
        val shown = check.fingerprint.take(16).uppercase().chunked(4).joinToString("-")
        AlertDialog(
            onDismissRequest = { pairCheck = null },
            title = { Text(if (check.fingerprint.isNotEmpty()) "Check the fingerprint" else "Not encrypted") },
            text = {
                Text(
                    if (check.fingerprint.isNotEmpty()) "Your PC should show this same fingerprint under its pairing code:\n\n$shown\n\nOnly connect if they match exactly."
                    else "This computer could not set up an encrypted connection. It probably runs an older QuickScan. You can still connect, but anyone on this Wi-Fi could read what you send. Update QuickScan on the PC to fix that.",
                )
            },
            confirmButton = {
                TextButton({
                    pairCheck = null
                    pairWith(check.host, check.port, check.code, check.fingerprint)
                }) { Text(if (check.fingerprint.isNotEmpty()) "They match" else "Connect anyway") }
            },
            dismissButton = { TextButton({ pairCheck = null }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${chosen.size} selected?") },
            confirmButton = {
                TextButton({
                    deleting = false
                    scope.launch {
                        withContext(Dispatchers.IO) { chosenScans.forEach { store.delete(it) } }
                        chosen = emptySet()
                        reload()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
    }
    if (moving) {
        FolderDialog("", folders, onPick = { name ->
            moving = false
            scope.launch {
                withContext(Dispatchers.IO) { chosenScans.forEach { store.move(it, name) } }
                chosen = emptySet()
                reload()
            }
        }, onDismiss = { moving = false })
    }

    if (scanning) {
        ScanFlow(
            activity,
            onCancel = { scanning = false; scanStart = null },
            onDone = { drafts, post -> finishScan(drafts, post) },
            start = scanStart,
            onPair = { link -> scanning = false; scanStart = null; pendingPair = link },
        )
        return
    }
    if (saving) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    if (transfer) {
        TransferScreen(
            activity, session, scans,
            onBack = { transfer = false },
            onScanCode = { startCamera(Mode.CODE) },
            onPairManual = { host, port, code ->
                scope.launch {
                    val seen = withContext(Dispatchers.IO) { Net.probe(host, port) }
                    pairCheck = PairCheck(host, port, code, seen.orEmpty())
                }
            },
        )
        return
    }
    val current = scans.firstOrNull { it.dir == selected?.dir }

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
            startTab = startTab,
            onBack = { selected = null; startTab = 0 },
            onExport = { send(listOf(current), it) },
            onEditPages = { editing = true },
            onSign = { signing = true },
            canSend = session.pc != null,
            onSendPc = { scope.launch { toast(session.sendScans(listOf(current))) } },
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
                    startTab = 0
                    reload()
                }
            },
        )
        return
    }

    Main(
        scans = scans,
        tab = tab,
        onTab = { tab = it },
        query = query,
        onQuery = { query = it },
        folder = folder?.takeIf { it in folders },
        folders = folders,
        onFolder = { folder = it },
        chosen = chosen,
        onToggle = { s -> chosen = if (s.dir.name in chosen) chosen - s.dir.name else chosen + s.dir.name },
        onChooseAll = { chosen = scans.map { it.dir.name }.toSet() },
        onClearChosen = { chosen = emptySet() },
        onOpen = { selected = it },
        onShare = { send(listOf(it), Format.PDF) },
        onShareChosen = { send(chosenScans, Format.PDF) },
        canSend = session.pc != null,
        onSendChosen = {
            val picked = chosenScans
            chosen = emptySet()
            scope.launch { toast(session.sendScans(picked)) }
        },
        onMoveChosen = { moving = true },
        onDeleteChosen = { deleting = true },
        onTool = { onTool(it) },
        onNewScan = { startCamera(null) },
        computer = session.pc?.let { "Connected to " + it.name } ?: "Not connected. Pair with QuickScan for Desktop.",
        onComputer = { transfer = true },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Detail(
    scan: Scan,
    folders: List<String>,
    startTab: Int,
    onBack: () -> Unit,
    onExport: (Format) -> Unit,
    onEditPages: () -> Unit,
    onSign: () -> Unit,
    canSend: Boolean,
    onSendPc: () -> Unit,
    onMove: (String) -> Unit,
    onRename: (String) -> Unit,
    onSaveText: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var tab by remember(scan.dir) { mutableIntStateOf(startTab) }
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
                if (canSend) AssistChip(onClick = onSendPc, label = { Text("Send to PC") }, leadingIcon = { GlyphIcon(Glyph.MONITOR, size = 18.dp) })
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
        FolderDialog(scan.folder, folders, onPick = { moving = false; onMove(it) }, onDismiss = { moving = false })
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
