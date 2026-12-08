package app.quickscan

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class Release(val version: String, val url: String)

enum class CheckResult { AVAILABLE, UP_TO_DATE, FAILED, SKIPPED }

/**
 * Finds out whether a newer QuickScan has been published on GitHub. It only reads the latest release number
 * from the official Releases API. It never downloads or installs anything, and being offline or hitting a
 * GitHub error just means no notice. The last answer is remembered so a notice survives going offline.
 */
class UpdateState(context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val current: String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    /** The newest release if it is newer than this app, whether or not the notice was dismissed. */
    var latest by mutableStateOf<Release?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var auto by mutableStateOf(prefs.getBoolean("auto", true))
        private set
    private var dismissed by mutableStateOf(prefs.getString("dismissed", null))

    /** The release to announce on the home screen: newer than this app and not dismissed. */
    val banner: Release? get() = latest?.takeIf { it.version != dismissed }

    init { readCache() }

    private fun readCache() {
        val v = prefs.getString("latest", null)
        val u = prefs.getString("url", null)
        latest = if (v != null && u != null && Versions.isTrustedLink(u) && Versions.isNewer(v, current)) Release(v, u) else null
    }

    fun setAutomatic(on: Boolean) {
        auto = on
        prefs.edit().putBoolean("auto", on).apply()
    }

    /** Hides the notice for this release. A newer release brings it back. */
    fun dismiss() {
        val v = latest?.version ?: return
        dismissed = v
        prefs.edit().putString("dismissed", v).apply()
    }

    fun open(context: Context) {
        val r = latest ?: return
        if (!Versions.isTrustedLink(r.url)) return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** [force] is for the Check now button. Automatic checks run at most every 12 hours and only when switched on. */
    suspend fun check(force: Boolean): CheckResult {
        val now = System.currentTimeMillis()
        if (!force && (!auto || now - prefs.getLong("checked", 0L) < 12L * 60 * 60 * 1000)) {
            readCache()
            return CheckResult.SKIPPED
        }
        if (checking) return CheckResult.SKIPPED
        checking = true
        val found = try { withContext(Dispatchers.IO) { runCatching { fetch() }.getOrNull() } } finally { checking = false }
        if (found == null) return CheckResult.FAILED
        prefs.edit().putString("latest", found.version).putString("url", found.url).putLong("checked", now).apply()
        readCache()
        return if (latest != null) CheckResult.AVAILABLE else CheckResult.UP_TO_DATE
    }

    private fun fetch(): Release? {
        val conn = URL("https://api.github.com/repos/notfuz/QuickScan/releases/latest").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "QuickScan/$current")
            if (conn.responseCode != 200) return null
            val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
            val tag = o.optString("tag_name")
            val url = o.optString("html_url")
            if (Versions.parse(tag) == null || !Versions.isTrustedLink(url)) return null
            return Release(tag.removePrefix("v"), url)
        } finally {
            conn.disconnect()
        }
    }
}

val LocalUpdates = staticCompositionLocalOf<UpdateState?> { null }

/** The notice on the home screen. Shows nothing when there is no newer release or it was dismissed. */
@Composable
fun UpdateBanner() {
    val updates = LocalUpdates.current ?: return
    val release = updates.banner ?: return
    val context = LocalContext.current
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlyphIcon(Glyph.BOLT, tint = MaterialTheme.colorScheme.primary)
                Text("QuickScan ${release.version} is available", fontWeight = FontWeight.Bold)
            }
            Text(
                "You have ${updates.current}. Updating is recommended for bug fixes, improvements and the best experience.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GradientButton("View release", { updates.open(context) }, compact = true)
                TextButton({ updates.dismiss() }) { Text("Not now") }
            }
        }
    }
}
