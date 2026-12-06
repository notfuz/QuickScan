package app.quickscan

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun Home(
    scans: List<Scan>,
    total: Int,
    folders: List<String>,
    folder: String?,
    query: String,
    onQuery: (String) -> Unit,
    onFolder: (String?) -> Unit,
    onOpen: (Scan) -> Unit,
    onScan: () -> Unit,
) {
    Scaffold(
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(brand).clickable(onClick = onScan)
                    .padding(horizontal = 36.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Add, null, tint = Color.White)
                Text("  New scan", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
    ) { padding ->
        Column(Modifier.padding(bottom = padding.calculateBottomPadding()).fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                    .background(brand).statusBarsPadding().padding(20.dp)
            ) {
                Text("QuickScan", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                Text(if (total == 1) "1 document" else "$total documents", color = Color.White.copy(alpha = 0.8f))
                Spacer(Modifier.height(16.dp))
                TextField(
                    value = query,
                    onValueChange = onQuery,
                    placeholder = { Text("Search names and text") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    shape = RoundedCornerShape(28.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (folders.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(folder == null, { onFolder(null) }, { Text("All") })
                    folders.forEach { FilterChip(folder == it, { onFolder(it) }, { Text(it) }) }
                }
            }
            if (scans.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                    Text(if (total == 0) "Your documents will appear here.\nTap New scan to start." else "No matches.")
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(scans, key = { it.dir.name }) { scan -> ScanCard(scan) { onOpen(scan) } }
            }
        }
    }
}

@Composable
private fun ScanCard(scan: Scan, onClick: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, scan.dir, scan.stamp) {
        value = withContext(Dispatchers.IO) { runCatching { renderPage(scan.pdf, 0, 400) }.getOrNull() }
    }
    ElevatedCard(onClick = onClick) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.8f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            thumb?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
            }
        }
        Column(Modifier.padding(12.dp)) {
            Text(scan.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                DateFormat.getDateInstance().format(Date(scan.created)) +
                    if (scan.folder.isBlank()) "" else " · ${scan.folder}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
