package app.quickscan

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * Every look the app can wear. To add one: add an entry here, give it a branch in [styleOf], add its launcher
 * icon (see LookStore.kt and the manifest) and a preview badge in ThemePicker.kt.
 */
enum class Look(val id: String, val label: String, val blurb: String) {
    NIGHT("night", "Night", "Dark, flat and bold. The default."),
    CLASSIC_LIGHT("classic-light", "Classic Light", "The original QuickScan look."),
    CLASSIC_DARK("classic-dark", "Classic Dark", "The original QuickScan look, in the dark.");

    companion object {
        fun fromId(id: String?): Look? = entries.firstOrNull { it.id == id }
    }
}

/** Everything a screen needs to know about the current look beyond Material's colours and shapes. */
@Immutable
class QsStyle(
    val look: Look,
    val colors: ColorScheme,
    val shapes: Shapes,
    val headerBrush: Brush,
    val buttonBrush: Brush,
    val onButton: Color,
    val accent: Color,
    val line: Color,
    val headerShape: Shape,
    val buttonShape: Shape,
    val tileShape: Shape,
    val flat: Boolean,
    val titleFont: FontFamily?,
)

private val classicBrand = Brush.linearGradient(listOf(Color(0xFF5B4BE1), Color(0xFF0F9D8A)))
private val classicShapes = Shapes(medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp))
private val nightShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(2.dp), medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(4.dp), extraLarge = RoundedCornerShape(4.dp),
)

fun styleOf(look: Look): QsStyle = when (look) {
    Look.NIGHT -> QsStyle(
        look = look,
        colors = darkColorScheme(
            primary = Color(0xFF2BD4A8), onPrimary = Color(0xFF0A0A0F),
            secondaryContainer = Color(0xFF11231F), onSecondaryContainer = Color(0xFF2BD4A8),
            background = Color(0xFF0A0A0F), onBackground = Color(0xFFECEBF5),
            surface = Color(0xFF0A0A0F), onSurface = Color(0xFFECEBF5),
            surfaceVariant = Color(0xFF1B1B27), onSurfaceVariant = Color(0xFFA3A1B8),
            surfaceContainerLow = Color(0xFF12121A), surfaceContainer = Color(0xFF07070B),
            surfaceContainerHigh = Color(0xFF1B1B27), surfaceContainerHighest = Color(0xFF1B1B27),
            outline = Color(0xFF55556E), outlineVariant = Color(0xFF2B2B3D),
        ),
        shapes = nightShapes,
        headerBrush = SolidColor(Color(0xFF07070B)),
        buttonBrush = SolidColor(Color(0xFF8F82FF)),
        onButton = Color(0xFF0A0A0F),
        accent = Color(0xFF8F82FF),
        line = Color(0xFF2B2B3D),
        headerShape = RectangleShape,
        buttonShape = RoundedCornerShape(2.dp),
        tileShape = RoundedCornerShape(4.dp),
        flat = true,
        titleFont = FontFamily.Monospace,
    )
    Look.CLASSIC_LIGHT -> classicStyle(
        look,
        lightColorScheme(
            primary = Color(0xFF4B3CC9), onPrimary = Color.White,
            secondaryContainer = Color(0xFFE5E1FF), onSecondaryContainer = Color(0xFF1B1157),
            background = Color(0xFFF7F6FD), surface = Color(0xFFF7F6FD),
            surfaceVariant = Color(0xFFEBE9F6),
        ),
    )
    Look.CLASSIC_DARK -> classicStyle(
        look,
        darkColorScheme(
            primary = Color(0xFFB9B0FF), onPrimary = Color(0xFF22146B),
            secondaryContainer = Color(0xFF2F2A5C), onSecondaryContainer = Color(0xFFE6E1FF),
            background = Color(0xFF0F0F17), surface = Color(0xFF0F0F17),
            surfaceVariant = Color(0xFF23232F),
        ),
    )
}

private fun classicStyle(look: Look, colors: ColorScheme) = QsStyle(
    look = look, colors = colors, shapes = classicShapes,
    headerBrush = classicBrand, buttonBrush = classicBrand, onButton = Color.White,
    accent = Color(0xFF5B4BE1), line = Color.Transparent,
    headerShape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
    buttonShape = RoundedCornerShape(50), tileShape = CircleShape, flat = false, titleFont = null,
)

val LocalQs = staticCompositionLocalOf { styleOf(Look.CLASSIC_LIGHT) }

/** Lets a screen deep in the app open the theme picker without passing a callback down every level. */
val LocalOpenThemes = staticCompositionLocalOf<() -> Unit> { {} }

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** [chrome] is true for the real app and false for previews, which must not touch the window. */
@Composable
fun QuickScanTheme(look: Look, chrome: Boolean = true, content: @Composable () -> Unit) {
    val s = remember(look) { styleOf(look) }
    val typography = remember(look) {
        val f = s.titleFont
        if (f == null) Typography() else Typography().let { t ->
            t.copy(
                headlineLarge = t.headlineLarge.copy(fontFamily = f), headlineMedium = t.headlineMedium.copy(fontFamily = f),
                titleLarge = t.titleLarge.copy(fontFamily = f), titleMedium = t.titleMedium.copy(fontFamily = f),
            )
        }
    }
    val view = LocalView.current
    if (chrome && !view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window
            if (window != null) {
                window.setBackgroundDrawable(ColorDrawable(s.colors.background.toArgb()))
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            }
        }
    }
    CompositionLocalProvider(LocalQs provides s) {
        MaterialTheme(colorScheme = s.colors, shapes = s.shapes, typography = typography, content = content)
    }
}

/** The look's header background: a rounded gradient for Classic, a flat bar with an underline for Night. */
@Composable
fun Modifier.headerLook(): Modifier {
    val s = LocalQs.current
    val line = s.line
    return this.clip(s.headerShape).background(s.headerBrush).then(
        if (s.flat) Modifier.drawBehind { drawLine(line, Offset(0f, size.height - 2f), Offset(size.width, size.height - 2f), strokeWidth = 4f) }
        else Modifier,
    )
}

/** Header shared by every screen except the home page. */
@Composable
fun AppHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val s = LocalQs.current
    Row(
        Modifier.fillMaxWidth().headerLook().statusBarsPadding().padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(
                (if (s.flat) "# " else "") + title,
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
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, compact: Boolean = false) {
    val s = LocalQs.current
    Box(
        modifier.clip(s.buttonShape)
            .background(if (enabled) s.buttonBrush else SolidColor(Color.Gray))
            .then(if (s.flat && enabled) Modifier.border(2.dp, s.colors.onSurface, s.buttonShape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = if (compact) 8.dp else 16.dp, horizontal = if (compact) 16.dp else 24.dp),
        Alignment.Center,
    ) { Text(text, color = if (enabled) s.onButton else Color.White, fontWeight = FontWeight.Bold, fontFamily = s.titleFont) }
}
