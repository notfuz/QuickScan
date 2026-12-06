package app.quickscan

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
