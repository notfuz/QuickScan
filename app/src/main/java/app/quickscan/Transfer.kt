package app.quickscan

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** [fingerprint] is the SHA-256 of the PC's certificate. Blank means an older PC app that only speaks plain HTTP. */
data class Pc(val host: String, val port: Int, val token: String, val name: String, val fingerprint: String = "")
data class Remote(val id: String, val name: String, val size: Long)

fun fingerprintOf(cert: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }

/**
 * Trusts one certificate only: the one whose fingerprint was pinned when the PC was paired (from the pairing QR
 * code, or checked by eye). Nothing else is accepted, whoever signed it, so someone else on the Wi-Fi cannot
 * pose as the PC. The usual host name check is skipped because the pin already identifies the server.
 */
private class PinnedTrust(private val pin: String) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        throw CertificateException("client certificates are not used")
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("no certificate")
        if (!MessageDigest.isEqual(fingerprintOf(leaf).toByteArray(), pin.lowercase().toByteArray())) {
            throw CertificateException("This is not the computer you paired with")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/** Talks to QuickScan for Desktop over the local network. Every call blocks, so use it off the main thread. */
object Net {
    private val factories = HashMap<String, SSLSocketFactory>()

    private fun factoryFor(pin: String): SSLSocketFactory = synchronized(factories) {
        factories.getOrPut(pin) {
            SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(PinnedTrust(pin)), null) }.socketFactory
        }
    }

    /**
     * Connects to a PC over TLS without trusting it yet and returns its certificate fingerprint, or null when it
     * does not speak TLS (an older PC app). Used when pairing by hand, so the person can compare the fingerprint
     * with the one on the PC's screen before anything secret is sent.
     */
    fun probe(host: String, port: Int): String? = runCatching {
        var seen: String? = null
        val look = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) { seen = fingerprintOf(chain[0]) }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(look), null) }
        (ctx.socketFactory.createSocket() as SSLSocket).use { s ->
            s.connect(InetSocketAddress(host, port), 4000)
            s.soTimeout = 4000
            s.startHandshake()
        }
        seen
    }.getOrNull()

    private fun open(host: String, port: Int, path: String, method: String, token: String?, fingerprint: String = ""): HttpURLConnection {
        val secure = fingerprint.isNotBlank()
        val c = URL((if (secure) "https" else "http") + "://$host:$port$path").openConnection() as HttpURLConnection
        if (c is HttpsURLConnection) {
            c.sslSocketFactory = factoryFor(fingerprint)
            c.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        c.requestMethod = method
        c.connectTimeout = 4000
        c.readTimeout = 20000
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        return c
    }

    private fun HttpURLConnection.body(): String {
        val stream = if (responseCode in 200..299) inputStream else errorStream
        return stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    }

    private fun HttpURLConnection.checked(): String {
        val text = body()
        if (responseCode !in 200..299) {
            val reason = runCatching { JSONObject(text).getString("error") }.getOrDefault("error $responseCode")
            error(reason)
        }
        return text
    }

    fun pair(host: String, port: Int, code: String, device: String, fingerprint: String = ""): Pc {
        val c = open(host, port, "/api/pair", "POST", null, fingerprint)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(JSONObject().put("code", code).put("device", device).toString().toByteArray()) }
            val hello = JSONObject(c.checked())
            return Pc(host, port, hello.getString("token"), hello.optString("name", host), fingerprint)
        } finally {
            c.disconnect()
        }
    }

    fun ping(pc: Pc): Boolean {
        val c = open(pc.host, pc.port, "/api/ping", "GET", pc.token, pc.fingerprint)
        return try { c.responseCode == 200 } finally { c.disconnect() }
    }

    /** Tells the PC how many scans are waiting and returns its answer: "on", "off" or "ask". */
    fun syncStatus(pc: Pc, pending: Int): String {
        val c = open(pc.host, pc.port, "/api/sync", "POST", pc.token, pc.fingerprint)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(JSONObject().put("pending", pending).toString().toByteArray()) }
            return JSONObject(c.checked()).optString("mode", "ask")
        } finally {
            c.disconnect()
        }
    }

    fun upload(pc: Pc, name: String, input: InputStream, sync: Boolean = false) {
        val c = open(pc.host, pc.port, "/api/upload?name=" + java.net.URLEncoder.encode(name, "UTF-8") + if (sync) "&sync=1" else "", "POST", pc.token, pc.fingerprint)
        try {
            c.doOutput = true
            c.setChunkedStreamingMode(64 * 1024)
            c.readTimeout = 120000
            c.outputStream.use { out -> input.use { it.copyTo(out) } }
            c.checked()
        } finally {
            c.disconnect()
        }
    }

    fun outbox(pc: Pc): List<Remote> {
        val c = open(pc.host, pc.port, "/api/outbox", "GET", pc.token, pc.fingerprint)
        try {
            val files = JSONObject(c.checked()).getJSONArray("files")
            return List(files.length()) { i -> files.getJSONObject(i).let { Remote(it.getString("id"), it.getString("name"), it.optLong("size")) } }
        } finally {
            c.disconnect()
        }
    }

    fun download(pc: Pc, id: String, target: File) {
        val c = open(pc.host, pc.port, "/api/file/$id", "GET", pc.token, pc.fingerprint)
        try {
            if (c.responseCode != 200) error("download failed (${c.responseCode})")
            c.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        } finally {
            c.disconnect()
        }
    }

    fun ack(pc: Pc, id: String) {
        val c = open(pc.host, pc.port, "/api/ack/$id", "POST", pc.token, pc.fingerprint)
        try { c.checked() } finally { c.disconnect() }
    }
}

/** The paired computer, plus a short activity log for the Computer screen. */
class PcSession(private val context: Context) {
    private val prefs = context.getSharedPreferences("pc", Context.MODE_PRIVATE)
    private var polling = false
    val receivedDir = File(context.filesDir, "received").apply { mkdirs() }
    var pc by mutableStateOf(load())
        private set
    var online by mutableStateOf<Boolean?>(null)
        private set
    val log = mutableStateListOf<String>()
    private var syncing = false
    var syncInfo by mutableStateOf("")
        private set

    private fun load(): Pc? {
        val host = prefs.getString("host", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        // A pairing made before catch-up existed only syncs scans made from now on.
        if (!prefs.contains("pairedAt")) prefs.edit().putLong("pairedAt", System.currentTimeMillis()).apply()
        return Pc(host, prefs.getInt("port", 47653), token, prefs.getString("name", host).orEmpty(), prefs.getString("fp", "").orEmpty())
    }

    fun note(message: String) {
        log.add(0, message)
        while (log.size > 30) log.removeAt(log.lastIndex)
    }

    fun unpair() {
        prefs.edit().clear().apply()
        pc = null
        online = null
        note("Disconnected")
    }

    suspend fun pair(host: String, port: Int, code: String, fingerprint: String = ""): String = withContext(Dispatchers.IO) {
        val found = Net.pair(host, port, code.trim(), Build.MODEL ?: "Android phone", fingerprint)
        prefs.edit().putLong("pairedAt", System.currentTimeMillis()).putStringSet("synced", emptySet()).putString("host", found.host).putInt("port", found.port).putString("token", found.token).putString("name", found.name).putString("fp", found.fingerprint).apply()
        pc = found
        online = true
        note("Connected to ${found.name}")
        found.name
    }

    suspend fun refresh() {
        val p = pc ?: return
        online = withContext(Dispatchers.IO) { runCatching { Net.ping(p) }.getOrDefault(false) }
    }

    suspend fun send(uris: List<Uri>) {
        for (uri in uris) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "file"
            sendStream(name) { context.contentResolver.openInputStream(uri) ?: error("Cannot read $name") }
        }
    }

    /** Sends whole documents as PDFs. Returns a one-line result for a toast. */
    suspend fun sendScans(scans: List<Scan>): String {
        if (scans.isEmpty()) return "Nothing selected"
        var failed = 0
        for (scan in scans) {
            val before = log.firstOrNull()
            sendFile(scan.pdf, scan.name + ".pdf")
            if (log.firstOrNull()?.startsWith("Could not") == true && log.firstOrNull() != before) failed++
            else markSynced(listOf(scan.dir.name))
        }
        return if (failed == 0) "Sent ${scans.size} to ${pc?.name ?: "PC"}" else "$failed of ${scans.size} could not be sent"
    }

    private fun markSynced(ids: Collection<String>) {
        val done = prefs.getStringSet("synced", emptySet()).orEmpty().toMutableSet()
        done.addAll(ids)
        prefs.edit().putStringSet("synced", done).apply()
    }

    /**
     * Catch-up: tells the PC how many scans made since pairing it has not received yet.
     * The PC decides (it may ask its user first); when it answers "on" the scans are sent.
     */
    suspend fun sync(scans: List<Scan>): Int = withContext(Dispatchers.IO) {
        val p = pc ?: return@withContext 0
        if (syncing) return@withContext 0
        val done = prefs.getStringSet("synced", emptySet()).orEmpty()
        val since = prefs.getLong("pairedAt", Long.MAX_VALUE)
        val pending = scans.filter { it.created >= since && it.folder != "From PC" && it.dir.name !in done && it.pdf.exists() }
        if (pending.isEmpty()) {
            syncInfo = ""
            return@withContext 0
        }
        syncing = true
        var sent = 0
        try {
            val mode = Net.syncStatus(p, pending.size)
            syncInfo = when (mode) {
                "on" -> "Sending ${pending.size} new ${if (pending.size == 1) "scan" else "scans"}..."
                "off" -> "${pending.size} new ${if (pending.size == 1) "scan is" else "scans are"} not on your PC. Automatic transfer is turned off in QuickScan for Desktop settings."
                else -> "${pending.size} new ${if (pending.size == 1) "scan is" else "scans are"} waiting. Your PC will ask whether to transfer them."
            }
            if (mode == "on") {
                for (scan in pending) {
                    Net.upload(p, scan.name + ".pdf", scan.pdf.inputStream(), sync = true)
                    markSynced(listOf(scan.dir.name))
                    sent++
                }
            }
            online = true
            if (sent == pending.size) syncInfo = ""
        } catch (e: Exception) {
            online = false
        } finally {
            syncing = false
        }
        if (sent > 0) note("Sent $sent new ${if (sent == 1) "scan" else "scans"} to ${p.name}")
        sent
    }

    suspend fun sendFile(file: File, name: String) = sendStream(name) { file.inputStream() }

    private suspend fun sendStream(name: String, open: () -> InputStream) {
        val p = pc ?: return
        try {
            withContext(Dispatchers.IO) { Net.upload(p, name, open()) }
            online = true
            note("Sent $name")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            online = false
            note("Could not send $name: ${e.message}")
        }
    }

    /** Fetches whatever the computer has queued. PDFs and pictures go into the library. Returns how many arrived. */
    suspend fun poll(store: ScanStore): Int = withContext(Dispatchers.IO) {
        val p = pc ?: return@withContext 0
        if (polling) return@withContext 0
        polling = true
        var got = 0
        try {
            for (item in Net.outbox(p)) {
                val temp = File(context.cacheDir, "recv-${System.nanoTime()}")
                try {
                    Net.download(p, item.id, temp)
                    val lower = item.name.lowercase()
                    val base = item.name.substringBeforeLast('.')
                    when {
                        lower.endsWith(".pdf") -> store.importPdf(temp, base, "From PC")
                        lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") ->
                            store.label(store.save(listOf(temp)), base, "From PC")
                        else -> temp.copyTo(uniqueFile(receivedDir, item.name))
                    }
                    Net.ack(p, item.id)
                    got++
                    note("Received ${item.name}")
                } finally {
                    temp.delete()
                }
            }
            online = true
        } catch (e: Exception) {
            online = false
        } finally {
            polling = false
        }
        got
    }

    private fun uniqueFile(dir: File, name: String): File {
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._()-]"), "_").ifBlank { "file" }
        val ext = safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val base = safe.removeSuffix(ext)
        var file = File(dir, safe)
        var n = 1
        while (file.exists()) file = File(dir, "$base ($n)$ext").also { n++ }
        return file
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferScreen(
    activity: ComponentActivity,
    session: PcSession,
    scans: List<Scan>,
    onBack: () -> Unit,
    onScanCode: () -> Unit,
    onPairManual: (String, Int, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pc = session.pc
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var confirmUnpair by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var received by remember { mutableStateOf(session.receivedDir.listFiles().orEmpty().sortedByDescending { it.lastModified() }) }
    BackHandler(onBack = onBack)
    LaunchedEffect(pc) { session.refresh() }
    LaunchedEffect(session.log.size) { received = session.receivedDir.listFiles().orEmpty().sortedByDescending { it.lastModified() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { session.send(uris) }
    }

    fun open(file: File, share: Boolean) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        val intent = if (share) Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        intent.clipData = ClipData.newRawUri(file.name, uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivity(if (share) Intent.createChooser(intent, "Share") else intent)
        } catch (e: Exception) {
            Toast.makeText(activity, "No app can open this file", Toast.LENGTH_SHORT).show()
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            AppHeader("Computer", onBack)
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (pc == null) {
                    item {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Connect to your PC", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("Install QuickScan for Desktop, open its Transfer page and choose Show pairing code. Both devices need to be on the same Wi-Fi. Scanning the code is the safest way: it also locks the connection to your computer.")
                                GradientButton("Scan pairing code", onScanCode, Modifier.fillMaxWidth())
                            }
                        }
                    }
                    item {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Or enter it by hand", fontWeight = FontWeight.Bold)
                                OutlinedTextField(address, { address = it }, label = { Text("PC address, e.g. 192.168.1.20") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("6 digit code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                FilledTonalButton({
                                    val parts = address.trim().split(":")
                                    val port = parts.getOrNull(1)?.toIntOrNull() ?: 47653
                                    onPairManual(parts[0], port, code)
                                }, enabled = address.isNotBlank() && code.length == 6) { Text("Connect") }
                            }
                        }
                    }
                } else {
                    item {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(pc.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when (session.online) {
                                        true -> "Connected · ${pc.host}"
                                        false -> "Not reachable. Check that the PC is on, QuickScan is open and you are on the same Wi-Fi."
                                        null -> "Checking..."
                                    }
                                )
                                Text(
                                    if (pc.fingerprint.isNotBlank()) "Encrypted, and locked to this computer."
                                    else "Not encrypted. Update QuickScan on your PC and this phone, then disconnect and pair again.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                GradientButton("Send a scan", { picked = emptySet(); choosing = true }, Modifier.fillMaxWidth())
                                OutlinedButton({ picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text("Send other files") }
                                if (session.syncInfo.isNotEmpty()) Text(session.syncInfo, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                Text("Files you send from the PC arrive while this app is open. PDFs and pictures go into your library under From PC.", style = MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton({ scope.launch { session.refresh() } }) { Text("Check connection") }
                                    TextButton({ confirmUnpair = true }) { Text("Disconnect") }
                                }
                            }
                        }
                    }
                }
                if (session.log.isNotEmpty()) {
                    item { Text("Activity", fontWeight = FontWeight.Bold) }
                    items(session.log.take(8)) { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                if (received.isNotEmpty()) {
                    item { Text("Other files from the PC", fontWeight = FontWeight.Bold) }
                    items(received, key = { it.name }) { file ->
                        ListItem(
                            headlineContent = { Text(file.name, maxLines = 1) },
                            trailingContent = {
                                Row {
                                    TextButton({ open(file, false) }) { Text("Open") }
                                    TextButton({ open(file, true) }) { Text("Share") }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (choosing) {
        ModalBottomSheet(onDismissRequest = { choosing = false }) {
            Text("Choose scans to send", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            if (scans.isEmpty()) Text("No scans yet. Scan a document first.", Modifier.padding(16.dp))
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(scans, key = { it.dir.name }) { scan ->
                    val on = scan.dir.name in picked
                    ListItem(
                        headlineContent = { Text(scan.name, maxLines = 1) },
                        supportingContent = { Text(dateText(scan.created)) },
                        leadingContent = { Checkbox(on, null) },
                        modifier = Modifier.clickable { picked = if (on) picked - scan.dir.name else picked + scan.dir.name },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ picked = if (picked.size == scans.size) emptySet() else scans.map { it.dir.name }.toSet() }) { Text("All") }
                Spacer(Modifier.weight(1f))
                GradientButton(
                    if (picked.isEmpty()) "Send" else "Send ${picked.size}",
                    {
                        val list = scans.filter { it.dir.name in picked }
                        choosing = false
                        scope.launch { Toast.makeText(activity, session.sendScans(list), Toast.LENGTH_SHORT).show() }
                    },
                    enabled = picked.isNotEmpty(),
                )
            }
        }
    }
    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Disconnect from ${pc?.name}?") },
            text = { Text("You can pair again any time from the PC.") },
            confirmButton = { TextButton({ confirmUnpair = false; session.unpair() }) { Text("Disconnect") } },
            dismissButton = { TextButton({ confirmUnpair = false }) { Text("Cancel") } },
        )
    }
}
