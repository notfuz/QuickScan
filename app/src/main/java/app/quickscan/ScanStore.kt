package app.quickscan

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Scan(val dir: File, val name: String, val text: String, val created: Long) {
    val pdf get() = File(dir, "scan.pdf")
}

/** Each scan is a folder holding scan.pdf, name.txt and text.txt. All calls do disk work. */
class ScanStore(private val context: Context) {
    private val root = File(context.filesDir, "scans").apply { mkdirs() }

    fun list(): List<Scan> = root.listFiles().orEmpty()
        .filter { File(it, "scan.pdf").exists() }
        .map {
            Scan(
                dir = it,
                name = File(it, "name.txt").readTextOr("Scan"),
                text = File(it, "text.txt").readTextOr(""),
                created = it.name.toLongOrNull() ?: 0L,
            )
        }
        .sortedByDescending { it.created }

    /** Builds a PDF from finished page images. */
    fun save(pages: List<File>): File {
        val now = System.currentTimeMillis()
        val dir = File(root, now.toString()).apply { mkdirs() }
        val document = PdfDocument()
        try {
            pages.forEachIndexed { i, file ->
                val bitmap = BitmapFactory.decodeFile(file.path) ?: error("Cannot read page")
                val height = 595 * bitmap.height / bitmap.width
                val page = document.startPage(PdfDocument.PageInfo.Builder(595, height, i + 1).create())
                page.canvas.drawBitmap(bitmap, null, Rect(0, 0, 595, height), Paint(Paint.FILTER_BITMAP_FLAG))
                document.finishPage(page)
                bitmap.recycle()
            }
            File(dir, "scan.pdf").outputStream().use { document.writeTo(it) }
            val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date(now))
            File(dir, "name.txt").writeText("Scan $stamp")
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        } finally {
            document.close()
        }
        return dir
    }

    /** Runs on-device OCR over the page images and stores the result. */
    fun recognise(dir: File, pages: List<Uri>) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = pages.joinToString("\n\n") { page ->
                Tasks.await(recognizer.process(InputImage.fromFilePath(context, page))).text
            }
            if (dir.exists()) File(dir, "text.txt").writeText(text)
        } finally {
            recognizer.close()
        }
    }

    fun rename(scan: Scan, name: String) = File(scan.dir, "name.txt").writeText(name)

    fun saveText(scan: Scan, text: String) = File(scan.dir, "text.txt").writeText(text)

    fun delete(scan: Scan) {
        scan.dir.deleteRecursively()
    }

    private fun File.readTextOr(fallback: String) = if (exists()) readText() else fallback
}
