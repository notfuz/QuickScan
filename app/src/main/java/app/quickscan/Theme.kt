package app.quickscan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

val brand = Brush.linearGradient(listOf(Color(0xFF5B4BE1), Color(0xFF0F9D8A)))

@Composable
fun QuickScanTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Color(0xFFB9B0FF), onPrimary = Color(0xFF22146B),
            secondaryContainer = Color(0xFF2F2A5C), onSecondaryContainer = Color(0xFFE6E1FF),
            background = Color(0xFF0F0F17), surface = Color(0xFF0F0F17),
            surfaceVariant = Color(0xFF23232F),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF4B3CC9), onPrimary = Color.White,
            secondaryContainer = Color(0xFFE5E1FF), onSecondaryContainer = Color(0xFF1B1157),
            background = Color(0xFFF7F6FD), surface = Color(0xFFF7F6FD),
            surfaceVariant = Color(0xFFEBE9F6),
        )
    }
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp)),
        content = content,
    )
}

/** Gradient header shared by every screen except the home page. */
@Composable
fun AppHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .background(brand).statusBarsPadding().padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(
                title,
                Modifier.weight(1f).padding(horizontal = 4.dp),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
    }
}

@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.clip(RoundedCornerShape(50))
            .background(if (enabled) brand else SolidColor(Color.Gray))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 16.dp, horizontal = 24.dp),
        Alignment.Center,
    ) { Text(text, color = Color.White, fontWeight = FontWeight.Bold) }
}
