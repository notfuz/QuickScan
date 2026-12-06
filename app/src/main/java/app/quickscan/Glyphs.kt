package app.quickscan

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val DOC = "M7,3h7l5,5v12a1,1 0 0 1 -1,1h-11a1,1 0 0 1 -1,-1v-16a1,1 0 0 1 1,-1zM14,3v5h5"

/** QuickScan's own line icons. 24 by 24, drawn with a 1.8 stroke. */
enum class Glyph(val d: String) {
    CAMERA("M4,8h3l1.5,-2h7l1.5,2h3a1,1 0 0 1 1,1v9a1,1 0 0 1 -1,1h-16a1,1 0 0 1 -1,-1v-9a1,1 0 0 1 1,-1zM8.5,13.5a3.5,3.5 0 1,0 7,0a3.5,3.5 0 1,0 -7,0"),
    BATCH("M8,3h9a1,1 0 0 1 1,1v11a1,1 0 0 1 -1,1h-9a1,1 0 0 1 -1,-1v-11a1,1 0 0 1 1,-1zM3.5,7v12a1,1 0 0 0 1,1h10M10,8h5M10,11.5h5"),
    ID("M3,6h18v12h-18zM6.5,10.8a1.8,1.8 0 1,0 3.6,0a1.8,1.8 0 1,0 -3.6,0M5.8,15.5c0.5,-1.4 1.5,-2 2.5,-2s2,0.6 2.5,2M14,10h4M14,13.5h4"),
    TEXT("M4,7v-2a1,1 0 0 1 1,-1h2M17,4h2a1,1 0 0 1 1,1v2M20,17v2a1,1 0 0 1 -1,1h-2M7,20h-2a1,1 0 0 1 -1,-1v-2M8,9h8M12,9v7"),
    CLOCK("M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0M12,7v5l3,2"),
    QR("M4,4h6v6h-6zM14,4h6v6h-6zM4,14h6v6h-6zM14,14h2M18,14h2M14,18h2v2M20,17v3M7,7h0M17,7h0M7,17h0"),
    IMAGE("M4,5h16a1,1 0 0 1 1,1v12a1,1 0 0 1 -1,1h-16a1,1 0 0 1 -1,-1v-12a1,1 0 0 1 1,-1zM7,9.5a1.5,1.5 0 1,0 3,0a1.5,1.5 0 1,0 -3,0M3,17l5,-5l4,4l3,-3l6,6"),
    FOLDER("M3,7a1,1 0 0 1 1,-1h5l2,2h8a1,1 0 0 1 1,1v9a1,1 0 0 1 -1,1h-15a1,1 0 0 1 -1,-1z"),
    WORD("$DOC" + "M8,12l1.6,6l2.4,-4.5l2.4,4.5l1.6,-6"),
    PICTURE_DOC("$DOC" + "M8,18l2.5,-3l2,2l1.5,-1.5l2.5,2.5M9,12.5h0"),
    TEXT_DOC("$DOC" + "M8.5,12h7M8.5,15h7M8.5,18h4"),
    PDF_DOC("$DOC" + "M12,11v6M9.5,14.5l2.5,2.5l2.5,-2.5"),
    PENCIL("M4,20l1,-4l11,-11l3,3l-11,11zM14,7l3,3"),
    MERGE("M6,4v3c0,3 6,4 6,8M18,4v3c0,3 -6,4 -6,8M12,15v5M9.5,17.5l2.5,2.5l2.5,-2.5"),
    SIGN("M3,15c2,-6 4,-9 5,-8s-2,8 0,8s3,-6 5,-6s1,4 3,4s2,-2 3,-2M3,20h18"),
    SEARCH("M4,10.5a6.5,6.5 0 1,0 13,0a6.5,6.5 0 1,0 -13,0M15.5,15.5l5,5"),
    TOOLS("M14.5,5.5a4,4 0 0 0 -5,5l-5.5,5.5a1.8,1.8 0 0 0 2.5,2.5l5.5,-5.5a4,4 0 0 0 5,-5l-2.5,2.5l-2,-0.5l-0.5,-2z"),
    GRID("M4,4h6v6h-6zM14,4h6v6h-6zM4,14h6v6h-6zM14,14h6v6h-6z"),
    MONITOR("M3,5h18v11h-18zM8,20h8M12,16v4"),
    BOLT("M13,3l-8,10h6l-1,8l8,-10h-6z"),
}

private val cache = HashMap<Glyph, ImageVector>()

val Glyph.vector: ImageVector
    get() = cache.getOrPut(this) {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(d),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }

@Composable
fun GlyphIcon(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) {
    Icon(glyph.vector, null, modifier.size(size), tint)
}
