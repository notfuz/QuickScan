package app.quickscan

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class Format(val label: String, val mime: String) {
    PDF("PDF document", "application/pdf"),
    JPG("JPG images", "image/jpeg"),
    PNG("PNG images", "image/png"),
    TXT("Plain text (.txt)", "text/plain"),
    DOCX("Word document (.docx)", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
}

/** Writes the files for one export into the cache. Does disk work. */
fun export(context: Context, scan: Scan, format: Format): List<File> {
    val dir = File(context.cacheDir, "export/${scan.dir.name}-${format.name}")
    dir.deleteRecursively()
    dir.mkdirs()
    val name = scan.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(60).ifBlank { "Scan" }
    return when (format) {
        Format.PDF -> listOf(scan.pdf.copyTo(File(dir, "$name.pdf")))
        Format.TXT -> listOf(File(dir, "$name.txt").apply { writeText(scan.text) })
        Format.DOCX -> listOf(File(dir, "$name.docx").also { writeDocx(it, scan.text) })
        Format.JPG, Format.PNG -> (0 until pageCount(scan.pdf)).map { i ->
            val file = File(dir, "$name ${i + 1}.${format.name.lowercase()}")
            val bitmap = renderPage(scan.pdf, i, 1654)
            val type = if (format == Format.JPG) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
            file.outputStream().use { bitmap.compress(type, 92, it) }
            bitmap.recycle()
            file
        }
    }
}

fun shareIntent(context: Context, files: List<File>, format: Format): Intent {
    val uris = ArrayList<Uri>(files.map {
        FileProvider.getUriForFile(context, "${context.packageName}.files", it)
    })
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.type = format.mime
    intent.clipData = ClipData.newRawUri("scan", uris[0]).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return Intent.createChooser(intent, "Export")
}

private fun writeDocx(file: File, text: String) {
    fun escape(s: String) = s.filter { it >= ' ' || it == '\t' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val body = text.lines().joinToString("") {
        "<w:p><w:r><w:t xml:space=\"preserve\">${escape(it)}</w:t></w:r></w:p>"
    }
    ZipOutputStream(file.outputStream()).use { zip ->
        fun put(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>$xml").toByteArray())
            zip.closeEntry()
        }
        put("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>")
        put("_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>")
        put("word/document.xml", "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body</w:body></w:document>")
    }
}
