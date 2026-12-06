package app.quickscan

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App(this) } }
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

    val scanner = remember {
        GmsDocumentScanning.getClient(
            GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setResultFormats(
                    GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                    GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                )
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val data = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
        val pdf = data?.pdf?.uri ?: return@rememberLauncherForActivityResult
        val pages = data.pages.orEmpty().map { it.imageUri }
        scope.launch {
            try {
                val dir = withContext(Dispatchers.IO) { store.save(pdf) }
                reload()
                withContext(Dispatchers.IO) { store.recognise(dir, pages) }
                reload()
            } catch (e: Exception) {
                toast("Problem: ${e.message}")
            }
        }
    }

    fun startScan() {
        scanner.getStartScanIntent(activity)
            .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("Scanner unavailable: ${it.message}") }
    }

    fun open(scan: Scan, share: Boolean) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", scan.pdf)
        val intent = if (share) {
            Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
        } else {
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
        }
        intent.clipData = ClipData.newRawUri(scan.name, uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(if (share) Intent.createChooser(intent, "Share PDF") else intent)
        } catch (e: Exception) {
            toast("No app can open this PDF")
        }
    }

    val shown = scans.filter {
        it.name.contains(query, ignoreCase = true) || it.text.contains(query, ignoreCase = true)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("QuickScan") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { startScan() }) { Text("Scan") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search names and text") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (shown.isEmpty()) {
                Text(
                    if (scans.isEmpty()) "No scans yet. Tap Scan." else "No matches.",
                    Modifier.padding(16.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                items(shown, key = { it.dir.name }) { scan ->
                    ListItem(
                        headlineContent = { Text(scan.name) },
                        supportingContent = {
                            Text(scan.text.replace('\n', ' ').take(80))
                        },
                        modifier = Modifier.clickable { selected = scan },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    selected?.let { scan ->
        var name by remember(scan.dir) { mutableStateOf(scan.name) }
        var confirmDelete by remember(scan.dir) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(Modifier.padding(16.dp).fillMaxWidth()) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { store.rename(scan, name) }
                        selected = null
                        reload()
                    }
                }) { Text("Save name") }
                TextButton(onClick = { open(scan, share = false) }) { Text("Open PDF") }
                TextButton(onClick = { open(scan, share = true) }) { Text("Share PDF") }
                TextButton(onClick = {
                    if (scan.text.isBlank()) {
                        toast("No text found yet")
                    } else {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(scan.name, scan.text))
                        toast("Text copied")
                    }
                }) { Text("Copy text") }
                TextButton(onClick = {
                    if (!confirmDelete) {
                        confirmDelete = true
                    } else {
                        scope.launch {
                            withContext(Dispatchers.IO) { store.delete(scan) }
                            selected = null
                            reload()
                        }
                    }
                }) { Text(if (confirmDelete) "Tap again to delete" else "Delete") }
            }
        }
    }
}
