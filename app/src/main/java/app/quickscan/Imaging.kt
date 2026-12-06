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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

enum class Filter(val label: String) { ORIGINAL("Original"), ENHANCE("Enhance"), GREY("Grey"), BW("B&W") }

/** corners: x,y pairs from 0 to 1, ordered top-left, top-right, bottom-right, bottom-left. */
data class Draft(val file: File, val corners: List<Float>, val filter: Filter = Filter.ENHANCE, val turns: Int = 0)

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

/** Straightens the area inside the corners into a rectangle. */
private fun crop(source: Bitmap, corners: List<Float>): Bitmap {
    val p = FloatArray(8) { corners[it] * if (it % 2 == 0) source.width else source.height }
    fun side(a: Int, b: Int) = hypot(p[a * 2] - p[b * 2], p[a * 2 + 1] - p[b * 2 + 1])
    val w = max(side(0, 1), side(3, 2)).roundToInt().coerceAtLeast(1)
    val h = max(side(0, 3), side(1, 2)).roundToInt().coerceAtLeast(1)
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
        val page = rotate(applyFilter(crop(loadPhoto(draft.file, 2200), draft.corners), draft.filter), draft.turns)
        File(context.cacheDir, "page-${System.currentTimeMillis()}-$i.jpg").also { file ->
            file.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            page.recycle()
        }
    }
