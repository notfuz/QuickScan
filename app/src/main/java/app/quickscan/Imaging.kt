package app.quickscan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Filter(val label: String) { ORIGINAL("Original"), ENHANCE("Enhance"), GREY("Grey"), BW("B&W") }

/** corners: x,y pairs from 0 to 1, ordered top-left, top-right, bottom-right, bottom-left. */
data class Draft(val file: File, val corners: List<Float>, val filter: Filter = Filter.ENHANCE, val turns: Int = 0, val timestamp: Boolean = false)

val fullPage = listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

/** Loads a photo upright, with its long side no larger than maxSide. */
fun loadPhoto(file: File, maxSide: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Cannot read photo")
    val exif = ExifInterface(file.path)
    val scale = minOf(1f, maxSide.toFloat() / max(raw.width, raw.height))
    val matrix = Matrix().apply {
        postScale(scale, scale)
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
}

/** Finds the largest four-sided outline, or null if there is none. */
fun detectCorners(bitmap: Bitmap): List<Float>? {
    val scale = 500f / max(bitmap.width, bitmap.height)
    val small = Bitmap.createScaledBitmap(
        bitmap, (bitmap.width * scale).roundToInt(), (bitmap.height * scale).roundToInt(), true
    )
    val mat = Mat()
    val kernel = Mat.ones(3, 3, org.opencv.core.CvType.CV_8U)
    val hierarchy = Mat()
    val contours = ArrayList<MatOfPoint>()
    try {
        Utils.bitmapToMat(small, mat)
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(mat, mat, Size(5.0, 5.0), 0.0)
        Imgproc.Canny(mat, mat, 50.0, 150.0)
        Imgproc.dilate(mat, mat, kernel)
        Imgproc.findContours(mat, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        var best: List<Float>? = null
        var bestArea = small.width * small.height * 0.15
        for (contour in contours) {
            val curve = MatOfPoint2f(*contour.toArray())
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(curve, approx, 0.02 * Imgproc.arcLength(curve, true), true)
            val points = approx.toArray()
            val area = Imgproc.contourArea(approx)
            val polygon = MatOfPoint(*points)
            if (points.size == 4 && area > bestArea && Imgproc.isContourConvex(polygon)) {
                val tl = points.minBy { it.x + it.y }
                val br = points.maxBy { it.x + it.y }
                val tr = points.maxBy { it.x - it.y }
                val bl = points.minBy { it.x - it.y }
                val ordered = listOf(tl, tr, br, bl)
                if (ordered.distinct().size == 4) {
                    bestArea = area
                    best = ordered.flatMap {
                        listOf((it.x / small.width).toFloat(), (it.y / small.height).toFloat())
                    }
                }
            }
            curve.release()
            approx.release()
            polygon.release()
        }
        return best
    } finally {
        contours.forEach { it.release() }
        mat.release()
        kernel.release()
        hierarchy.release()
    }
}

/**
 * Estimates the real width / height of a photographed rectangle (Zhang and He's method),
 * assuming the lens centre is the middle of the photo.
 */
private fun trueRatio(p: FloatArray, cx: Double, cy: Double): Double? {
    fun point(i: Int) = doubleArrayOf(p[i * 2] - cx, p[i * 2 + 1] - cy, 1.0)
    fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]
    )
    fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    val m1 = point(0) // top left
    val m2 = point(1) // top right
    val m3 = point(3) // bottom left
    val m4 = point(2) // bottom right
    val k2 = dot(cross(m1, m4), m3) / dot(cross(m2, m4), m3)
    val k3 = dot(cross(m1, m4), m2) / dot(cross(m3, m4), m2)
    val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }
    val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }
    // With tilt in only one direction the focal length cannot be solved for,
    // so fall back to a typical phone lens (about 1.5 times the half height).
    val typical = (1.55 * max(cx, cy)).let { it * it }
    val solved = -(n2[0] * n3[0] + n2[1] * n3[1]) / (n2[2] * n3[2])
    val f2 = if (solved.isFinite() && solved > typical / 4 && solved < typical * 4) solved else typical
    fun length(n: DoubleArray) = sqrt((n[0] * n[0] + n[1] * n[1]) / f2 + n[2] * n[2])
    return (length(n2) / length(n3)).takeIf { it.isFinite() }
}

/** Straightens the area inside the corners into a rectangle. */
private fun crop(source: Bitmap, corners: List<Float>): Bitmap {
    val p = FloatArray(8) { corners[it] * if (it % 2 == 0) source.width else source.height }
    fun side(a: Int, b: Int) = hypot(p[a * 2] - p[b * 2], p[a * 2 + 1] - p[b * 2 + 1])
    var width = max(side(0, 1), side(3, 2))
    var height = max(side(0, 3), side(1, 2))
    // Undo foreshortening: stretch whichever side the camera angle shortened.
    val ratio = trueRatio(p, source.width / 2.0, source.height / 2.0)
    if (ratio != null && ratio / (width / height) in 0.35..2.8) {
        if (ratio > width / height) width = (height * ratio).toFloat() else height = (width / ratio).toFloat()
    }
    val shrink = minOf(1f, 3000f / max(width, height))
    val w = (width * shrink).roundToInt().coerceAtLeast(1)
    val h = (height * shrink).roundToInt().coerceAtLeast(1)
    val target = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
    val matrix = Matrix()
    matrix.setPolyToPoly(p, 0, target, 0, 4)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
        drawColor(Color.WHITE)
        drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    return out
}

fun applyFilter(source: Bitmap, filter: Filter): Bitmap {
    if (filter == Filter.ORIGINAL) return source
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    if (filter == Filter.BW) {
        val mat = Mat()
        Utils.bitmapToMat(source, mat)
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.adaptiveThreshold(mat, mat, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 31, 12.0)
        Utils.matToBitmap(mat, out)
        mat.release()
        return out
    }
    val matrix = ColorMatrix()
    if (filter == Filter.GREY) {
        matrix.setSaturation(0f)
    } else {
        val c = 1.3f
        matrix.set(floatArrayOf(c, 0f, 0f, 0f, -20f, 0f, c, 0f, 0f, -20f, 0f, 0f, c, 0f, -20f, 0f, 0f, 0f, 1f, 0f))
    }
    Canvas(out).drawBitmap(source, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
    return out
}

fun rotate(source: Bitmap, turns: Int): Bitmap =
    if (turns % 4 == 0) source else Bitmap.createBitmap(
        source, 0, 0, source.width, source.height, Matrix().apply { postRotate(90f * turns) }, true
    )

/** Applies crop, filter and rotation and writes each finished page to the cache. */
fun renderDrafts(context: Context, drafts: List<Draft>): List<File> =
    drafts.mapIndexed { i, draft ->
        var page = rotate(applyFilter(crop(loadPhoto(draft.file, 2200), draft.corners), draft.filter), draft.turns)
        if (draft.timestamp) page = stamped(page)
        File(context.cacheDir, "page-${System.currentTimeMillis()}-$i.jpg").also { file ->
            file.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            page.recycle()
        }
    }

private fun stamped(source: Bitmap): Bitmap {
    val out = source.copy(Bitmap.Config.ARGB_8888, true)
    val text = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
    val size = out.width / 28f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        color = Color.rgb(255, 140, 0)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setShadowLayer(size / 8, 0f, 0f, Color.BLACK)
    }
    Canvas(out).drawText(text, out.width - paint.measureText(text) - size, out.height - size, paint)
    return out
}

/** Puts the front and back of an ID card on one A4 page. */
fun composeId(context: Context, front: Draft, back: Draft): Draft {
    val sides = renderDrafts(context, listOf(front.copy(timestamp = false), back.copy(timestamp = false)))
    val w = 1240
    val h = 1754
    val sheet = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    canvas.drawColor(Color.WHITE)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    sides.forEachIndexed { i, file ->
        val card = BitmapFactory.decodeFile(file.path) ?: error("Cannot read card")
        val scale = minOf(900f / card.width, 600f / card.height)
        val cw = card.width * scale
        val ch = card.height * scale
        val cy = if (i == 0) 520f else 1230f
        canvas.drawBitmap(card, null, android.graphics.RectF(w / 2f - cw / 2, cy - ch / 2, w / 2f + cw / 2, cy + ch / 2), paint)
        card.recycle()
        file.delete()
    }
    front.file.delete()
    back.file.delete()
    val out = File(context.cacheDir, "id-${System.nanoTime()}.jpg")
    out.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    sheet.recycle()
    return Draft(out, fullPage, Filter.ORIGINAL)
}
