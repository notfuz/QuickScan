package app.quickscan

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

enum class NavTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    FILES("Files", Icons.Default.List),
    TOOLS("Tools", Icons.Default.Build),
    MORE("More", Icons.Default.Settings),
}

enum class ToolId(val label: String, val glyph: Glyph) {
    SMART("Smart Scan", Glyph.CAMERA), BATCH("Batch Scan", Glyph.BATCH), ID("ID Cards", Glyph.ID),
    TEXT("Extract Text", Glyph.TEXT), TIMESTAMP("Timestamp", Glyph.CLOCK), CODE("Scan Code", Glyph.QR),
    IMPORT_IMAGES("Import Images", Glyph.IMAGE), IMPORT_FILES("Import Files", Glyph.FOLDER),
    SCAN_WORD("Scan to Word", Glyph.WORD), TO_WORD("Doc to Word", Glyph.WORD), TO_JPG("Doc to JPG", Glyph.PICTURE_DOC),
    TO_PNG("Doc to PNG", Glyph.PICTURE_DOC), TO_TXT("Doc to Text", Glyph.TEXT_DOC), TO_PDF("Share PDF", Glyph.PDF_DOC),
    EDIT_PAGES("Edit Pages", Glyph.PENCIL), MERGE("Merge", Glyph.MERGE), SIGN("Sign", Glyph.SIGN),
    FOLDERS("Folders", Glyph.FOLDER), SEARCH("Search Text", Glyph.SEARCH), PC("Computer", Glyph.MONITOR),
}

private val toolSections = listOf(
    "Scan" to listOf(ToolId.SMART, ToolId.BATCH, ToolId.ID, ToolId.TEXT, ToolId.TIMESTAMP, ToolId.CODE),
    "Import" to listOf(ToolId.IMPORT_IMAGES, ToolId.IMPORT_FILES),
    "Convert" to listOf(ToolId.SCAN_WORD, ToolId.TO_WORD, ToolId.TO_JPG, ToolId.TO_PNG, ToolId.TO_TXT, ToolId.TO_PDF),
    "Edit" to listOf(ToolId.EDIT_PAGES, ToolId.MERGE, ToolId.SIGN),
    "Utilities" to listOf(ToolId.PC, ToolId.FOLDERS, ToolId.SEARCH),
)

fun dateText(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

@Composable
private fun Header(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().headerLook().statusBarsPadding().padding(20.dp),
        content = content,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Tile(glyph: Glyph, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).clip(LocalQs.current.tileShape).background(MaterialTheme.colorScheme.secondaryContainer), Alignment.Center) {
            GlyphIcon(glyph, size = 26.dp, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(label, Modifier.padding(top = 6.dp), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocRow(scan: Scan, selecting: Boolean, checked: Boolean, onClick: () -> Unit, onLong: () -> Unit, onShare: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, scan.dir, scan.stamp) {
        value = withContext(Dispatchers.IO) { runCatching { renderPage(scan.pdf, 0, 240) }.getOrNull() }
    }
    ElevatedCard(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong),
        colors = if (checked) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        else CardDefaults.elevatedCardColors(),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp, 74.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop) }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(scan.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dateText(scan.created), style = MaterialTheme.typography.bodySmall)
                if (scan.folder.isNotBlank()) {
                    Text(scan.folder, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (selecting) {
                Checkbox(checked, null)
            } else {
                IconButton(onShare) { Icon(Icons.Default.Share, "Share") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Main(
    scans: List<Scan>,
    tab: NavTab,
    onTab: (NavTab) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    folder: String?,
    folders: List<String>,
    onFolder: (String?) -> Unit,
    chosen: Set<String>,
    onToggle: (Scan) -> Unit,
    onChooseAll: () -> Unit,
    onClearChosen: () -> Unit,
    onOpen: (Scan) -> Unit,
    onShare: (Scan) -> Unit,
    onShareChosen: () -> Unit,
    canSend: Boolean,
    onSendChosen: () -> Unit,
    onMoveChosen: () -> Unit,
    onDeleteChosen: () -> Unit,
    onTool: (ToolId) -> Unit,
    onNewScan: () -> Unit,
    computer: String,
    onComputer: () -> Unit,
) {
    val selecting = chosen.isNotEmpty()
    BackHandler(selecting) { onClearChosen() }

    @Composable
    fun row(s: Scan) = DocRow(
        s, selecting, s.dir.name in chosen,
        onClick = { if (selecting) onToggle(s) else onOpen(s) },
        onLong = { onToggle(s) },
        onShare = { onShare(s) },
    )

    Scaffold(
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            if (!selecting && (tab == NavTab.HOME || tab == NavTab.FILES)) {
                val qs = LocalQs.current
                Row(
                    Modifier.clip(qs.buttonShape).background(qs.buttonBrush)
                        .then(if (qs.flat) Modifier.border(2.dp, qs.colors.onSurface, qs.buttonShape) else Modifier)
                        .clickable(onClick = onNewScan)
                        .padding(horizontal = 32.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Add, null, tint = qs.onButton)
                    Text("  New scan", color = qs.onButton, fontWeight = FontWeight.Bold, fontFamily = qs.titleFont)
                }
            }
        },
        bottomBar = {
            if (!selecting) {
                NavigationBar {
                    NavTab.entries.forEach {
                        NavigationBarItem(tab == it, { onTab(it) }, { Icon(it.icon, null) }, label = { Text(it.label) })
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(bottom = padding.calculateBottomPadding()).fillMaxSize()) {
            if (selecting) {
                AppHeader("${chosen.size} selected", onClearChosen) {
                    IconButton(onChooseAll) { GlyphIcon(Glyph.GRID, tint = Color.White) }
                    if (canSend) IconButton(onSendChosen) { GlyphIcon(Glyph.MONITOR, tint = Color.White) }
                    IconButton(onShareChosen) { Icon(Icons.Default.Share, "Share") }
                    IconButton(onMoveChosen) { GlyphIcon(Glyph.FOLDER, tint = Color.White) }
                    IconButton(onDeleteChosen) { Icon(Icons.Default.Delete, "Delete") }
                }
            }
            val list = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 110.dp)
            when (tab) {
                NavTab.HOME -> {
                    if (!selecting) {
                        Header {
                            Text("QuickScan", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                            Text(if (scans.size == 1) "1 document" else "${scans.size} documents", color = Color.White.copy(alpha = 0.8f))
                            Spacer(Modifier.height(16.dp))
                            TextField(
                                value = query,
                                onValueChange = onQuery,
                                placeholder = { Text("Search names and text") },
                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                shape = RoundedCornerShape(28.dp),
                                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    val results = scans.filter { it.name.contains(query, true) || it.text.contains(query, true) }
                    val updates = LocalUpdates.current
                    LazyColumn(contentPadding = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (query.isNotBlank()) {
                            item { SectionTitle("Results (${results.size})") }
                            items(results, key = { it.dir.name }) { row(it) }
                        } else {
                            if (updates?.banner != null) item { UpdateBanner() }
                            item {
                                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                                    Tile(Glyph.CAMERA, "Smart Scan") { onTool(ToolId.SMART) }
                                    Tile(Glyph.TOOLS, "PDF Tools") { onTab(NavTab.TOOLS) }
                                    Tile(Glyph.IMAGE, "Import Images") { onTool(ToolId.IMPORT_IMAGES) }
                                    Tile(Glyph.FOLDER, "Import Files") { onTool(ToolId.IMPORT_FILES) }
                                    Tile(Glyph.ID, "ID Cards") { onTool(ToolId.ID) }
                                    Tile(Glyph.TEXT, "Extract Text") { onTool(ToolId.TEXT) }
                                    Tile(Glyph.GRID, "All") { onTab(NavTab.TOOLS) }
                                }
                            }
                            if (scans.isEmpty()) item { Text("Your documents will appear here.\nTap New scan to start.", Modifier.padding(24.dp)) }
                            if (scans.isNotEmpty()) item { SectionTitle("Recents") }
                            items(scans.take(3), key = { it.dir.name }) { row(it) }
                            if (scans.size > 3) item { SectionTitle("All documents") }
                            items(scans.drop(3), key = { it.dir.name }) { row(it) }
                        }
                    }
                }
                NavTab.FILES -> {
                    if (!selecting) Header {
                        Text("Files", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                        Text(if (folders.isEmpty()) "No folders yet" else "${folders.size} folders", color = Color.White.copy(alpha = 0.8f))
                    }
                    if (folders.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                            FilterChip(folder == null, { onFolder(null) }, { Text("All") })
                            folders.forEach { FilterChip(folder == it, { onFolder(it) }, { Text(it) }) }
                        }
                    }
                    val shown = scans.filter { folder == null || it.folder == folder }
                    LazyColumn(contentPadding = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (shown.isEmpty()) item { Text("Nothing here yet.", Modifier.padding(24.dp)) }
                        items(shown, key = { it.dir.name }) { row(it) }
                    }
                }
                NavTab.TOOLS -> {
                    Header {
                        Text("Tools", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                        Text("Scan, import, convert and edit", color = Color.White.copy(alpha = 0.8f))
                    }
                    LazyColumn(contentPadding = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        toolSections.forEach { (title, tools) ->
                            item { SectionTitle(title) }
                            item {
                                Column {
                                    tools.chunked(4).forEach { line ->
                                        Row(Modifier.fillMaxWidth()) {
                                            line.forEach { t -> Tile(t.glyph, t.label, Modifier.weight(1f)) { onTool(t) } }
                                            repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                NavTab.MORE -> MoreTab(scans, computer, onComputer)
            }
        }
    }
}

@Composable
private fun MoreTab(scans: List<Scan>, computer: String, onComputer: () -> Unit) {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    val megabytes = scans.sumOf { it.pdf.length() } / 1_048_576.0
    Header {
        Text("More", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
        Text("Settings and about", color = Color.White.copy(alpha = 0.8f))
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("QuickScan $version", fontWeight = FontWeight.Bold)
                Text("No ads, no accounts. Your scans stay on this phone.")
                Text("${scans.size} documents · %.1f MB".format(megabytes), style = MaterialTheme.typography.bodySmall)
            }
        }
        ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onComputer)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.MONITOR, size = 28.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("Computer", fontWeight = FontWeight.Bold)
                    Text(computer, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        val updates = LocalUpdates.current
        if (updates != null) {
            val scope = rememberCoroutineScope()
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Updates", fontWeight = FontWeight.Bold)
                    Text(
                        updates.latest?.let { "QuickScan ${it.version} is available. You have ${updates.current}." } ?: "You have QuickScan ${updates.current}.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({
                            scope.launch {
                                val message = when (updates.check(true)) {
                                    CheckResult.AVAILABLE -> "A newer version is available"
                                    CheckResult.UP_TO_DATE -> "You have the latest version"
                                    CheckResult.FAILED -> "Could not reach GitHub. Try again later."
                                    CheckResult.SKIPPED -> null
                                }
                                if (message != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                        }, enabled = !updates.checking) { Text(if (updates.checking) "Checking..." else "Check now") }
                        if (updates.latest != null) GradientButton("View release", { updates.open(context) }, compact = true)
                    }
                    Row(Modifier.fillMaxWidth().clickable { updates.setAutomatic(!updates.auto) }, verticalAlignment = Alignment.CenterVertically) {
                        Text("Check automatically", Modifier.weight(1f))
                        Switch(updates.auto, { updates.setAutomatic(it) })
                    }
                    Text(
                        "Only asks GitHub for the latest release number. Nothing is downloaded or installed for you.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        val openThemes = LocalOpenThemes.current
        ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = openThemes)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.PICTURE_DOC, size = 28.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("Theme", fontWeight = FontWeight.Bold)
                    Text(LocalQs.current.look.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OutlinedButton({
            File(context.filesDir, "signature.png").delete()
            Toast.makeText(context, "Saved signature removed", Toast.LENGTH_SHORT).show()
        }, Modifier.fillMaxWidth()) { Text("Remove saved signature") }
        OutlinedButton({
            context.getSharedPreferences("camera", 0).edit().clear().apply()
            Toast.makeText(context, "Camera settings reset", Toast.LENGTH_SHORT).show()
        }, Modifier.fillMaxWidth()) { Text("Reset camera settings") }
    }
}
