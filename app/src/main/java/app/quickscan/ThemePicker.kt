package app.quickscan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full-screen theme chooser. Each card is a small live preview drawn with that look's own colours, shapes,
 * header, button and icon, and the heading and button below wear whichever look is selected.
 */
@Composable
fun ThemePicker(current: Look, cancellable: Boolean, onUse: (Look) -> Unit, onCancel: () -> Unit) {
    var selected by remember { mutableStateOf(current) }
    BackHandler(enabled = cancellable, onBack = onCancel)
    QuickScanTheme(selected, chrome = false) {
        Surface(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } },   // keeps taps from reaching the app underneath
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(if (cancellable) "Change theme" else "Pick your look", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                Text("You can change this any time under More.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Look.entries.forEach { look -> LookCard(look, look == selected) { selected = look } }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (cancellable) OutlinedButton(onCancel) { Text("Cancel") }
                    GradientButton("Use ${selected.label}", { onUse(selected) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LookCard(look: Look, on: Boolean, onPick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val ring = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier.fillMaxWidth().clip(shape).border(if (on) 3.dp else 1.dp, ring, shape)
            .selectable(selected = on, onClick = onPick, role = Role.RadioButton).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LookPreview(look)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LookBadge(look)
            Column(Modifier.weight(1f)) {
                Text(look.label, fontWeight = FontWeight.Bold)
                Text(look.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (on) Icon(Icons.Default.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A miniature home screen using the real header, button, tile and card styles of [look]. */
@Composable
private fun LookPreview(look: Look) {
    QuickScanTheme(look, chrome = false) {
        val s = LocalQs.current
        val c = MaterialTheme.colorScheme
        val frame = MaterialTheme.shapes.medium
        Column(Modifier.fillMaxWidth().clip(frame).background(c.background).border(1.dp, c.outlineVariant, frame)) {
            Row(Modifier.fillMaxWidth().headerLook().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text((if (s.flat) "# " else "") + "Library", color = Color.White, fontWeight = FontWeight.Bold, fontFamily = s.titleFont)
            }
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GradientButton("Scan", {}, compact = true)
                Box(Modifier.size(36.dp).clip(s.tileShape).background(c.secondaryContainer), Alignment.Center) {
                    GlyphIcon(Glyph.CAMERA, size = 20.dp, tint = c.onSecondaryContainer)
                }
                Text(
                    "PDF", Modifier.border(1.dp, c.outlineVariant, RoundedCornerShape(if (s.flat) 2.dp else 50.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                    fontSize = 12.sp, color = c.onSurface,
                )
            }
            ElevatedCard(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).fillMaxWidth()) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(28.dp, 36.dp).clip(RoundedCornerShape(4.dp)).background(c.surfaceVariant))
                    Text("Receipt", Modifier.padding(start = 10.dp), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** A small stand-in for the launcher icon of [look]. The real icons are in res/drawable. */
@Composable
private fun LookBadge(look: Look) {
    val (brush, ink) = when (look) {
        Look.NIGHT -> Brush.linearGradient(listOf(Color(0xFF12121A), Color(0xFF12121A))) to Color(0xFF8F82FF)
        Look.CLASSIC_LIGHT -> Brush.linearGradient(listOf(Color(0xFF2BD4A8), Color(0xFF0B5D75))) to Color.White
        Look.CLASSIC_DARK -> Brush.linearGradient(listOf(Color(0xFF23232F), Color(0xFF0F0F17))) to Color(0xFFB9B0FF)
    }
    val night = look == Look.NIGHT
    val shape = RoundedCornerShape(if (night) 6.dp else 12.dp)
    Box(
        Modifier.size(44.dp).clip(shape).background(brush).then(if (night) Modifier.border(2.dp, Color(0xFFECEBF5), shape) else Modifier),
        Alignment.Center,
    ) { Text("QS", color = ink, fontWeight = FontWeight.Black, fontSize = 16.sp, fontFamily = if (night) FontFamily.Monospace else null) }
}
