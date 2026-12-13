package com.purepdf.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Xml
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class PdfPageSizePreset(val label: String, val rect: PDRectangle?) {
    A4("A4", PDRectangle.A4),
    LETTER("US Letter", PDRectangle.LETTER),
    FIT_IMAGE("Fit to Image", null)
}

/**
 * 100% On-Device Format Conversion Engine:
 * - Images -> PDF (with EXIF rotation)
 * - Text / Markdown -> PDF
 * - Word (.docx) -> PDF (native OOXML XML parser, zero heavy dependencies)
 * - PDF -> Images (PNG / JPEG)
 * - PDF -> Plain Text (.txt)
 * - PDF -> Word (.docx) (native OOXML ZIP writer)
 */
class PdfConvertEngine(
    private val context: Context,
    private val renderEngine: PdfRenderEngine,
    private val textSearchEngine: PdfTextSearchEngine
) {

    suspend fun imagesToPdf(
        imageUris: List<Uri>,
        outputFile: File,
        pageSize: PdfPageSizePreset = PdfPageSizePreset.A4,
        marginPts: Float = 24f
    ): File = withContext(Dispatchers.IO) {
        require(imageUris.isNotEmpty()) { "Select at least one image." }
        PDDocument().use { doc ->
            for (uri in imageUris) {
                val bmp = decodeRotatedBitmap(uri) ?: continue
                addBitmapPage(doc, bmp, pageSize, marginPts)
                bmp.recycle()
            }
            require(doc.numberOfPages > 0) { "No valid images could be decoded." }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun imageFilesToPdf(
        imageFiles: List<File>,
        outputFile: File,
        pageSize: PdfPageSizePreset = PdfPageSizePreset.FIT_IMAGE,
        marginPts: Float = 0f
    ): File = withContext(Dispatchers.IO) {
        require(imageFiles.isNotEmpty()) { "No images provided." }
        PDDocument().use { doc ->
            for (file in imageFiles) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: continue
                addBitmapPage(doc, bmp, pageSize, marginPts)
                bmp.recycle()
            }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun textOrMarkdownToPdf(
        title: String,
        body: String,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        PDDocument().use { doc ->
            doc.documentInformation.apply {
                this.title = title.ifBlank { "Untitled Document" }
                this.creator = "PurePDF Android"
            }

            val pageSize = PDRectangle.LETTER
            val margin = 52f
            val usableWidth = pageSize.width - margin * 2
            var currentPage = PDPage(pageSize)
            doc.addPage(currentPage)
            var cs = PDPageContentStream(doc, currentPage)
            var y = pageSize.height - margin

            fun newPage() {
                cs.close()
                currentPage = PDPage(pageSize)
                doc.addPage(currentPage)
                cs = PDPageContentStream(doc, currentPage)
                y = pageSize.height - margin
            }

            fun writeParagraph(text: String, font: PDType1Font, size: Float, r: Int, g: Int, b: Int, spacingAfter: Float) {
                val safe = sanitizeAscii(text)
                val wrapped = wrapText(safe, font, size, usableWidth)
                val leading = size * 1.38f
                for (line in wrapped) {
                    if (y - leading < margin + 16f) {
                        newPage()
                    }
                    cs.beginText()
                    cs.setNonStrokingColor(r, g, b)
                    cs.setFont(font, size)
                    cs.newLineAtOffset(margin, y)
                    cs.showText(line)
                    cs.endText()
                    y -= leading
                }
                y -= spacingAfter
            }

            if (title.isNotBlank()) {
                writeParagraph(title, PDType1Font.HELVETICA_BOLD, 20f, 15, 23, 42, 10f)
                cs.setStrokingColor(217, 43, 43)
                cs.setLineWidth(1.4f)
                cs.moveTo(margin, y + 4f)
                cs.lineTo(pageSize.width - margin, y + 4f)
                cs.stroke()
                y -= 14f
            }

            val rawLines = body.replace("\r\n", "\n").split("\n")
            for (raw in rawLines) {
                val trimmed = raw.trimEnd()
                when {
                    trimmed.isBlank() -> {
                        y -= 8f
                    }
                    trimmed.startsWith("# ") -> {
                        y -= 6f
                        writeParagraph(trimmed.removePrefix("# "), PDType1Font.HELVETICA_BOLD, 16f, 15, 23, 42, 6f)
                    }
                    trimmed.startsWith("## ") -> {
                        y -= 4f
                        writeParagraph(trimmed.removePrefix("## "), PDType1Font.HELVETICA_BOLD, 13.5f, 30, 41, 59, 4f)
                    }
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                        val bulletText = "  •  " + trimmed.substring(2)
                        writeParagraph(bulletText, PDType1Font.HELVETICA, 11.5f, 51, 65, 85, 2f)
                    }
                    else -> {
                        writeParagraph(trimmed, PDType1Font.HELVETICA, 11.5f, 51, 65, 85, 3f)
                    }
                }
            }
            cs.close()

            // Add subtle page numbers
            val total = doc.numberOfPages
            for (i in 0 until total) {
                val p = doc.getPage(i)
                PDPageContentStream(doc, p, PDPageContentStream.AppendMode.APPEND, true, true).use { footer ->
                    footer.beginText()
                    footer.setNonStrokingColor(148, 163, 184)
                    footer.setFont(PDType1Font.HELVETICA, 9f)
                    footer.newLineAtOffset(pageSize.width / 2f - 28f, 26f)
                    footer.showText("Page ${i + 1} of $total")
                    footer.endText()
                }
            }

            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun docxUriToPdf(docxUri: Uri, title: String, outputFile: File): File =
        withContext(Dispatchers.IO) {
            val extracted = context.contentResolver.openInputStream(docxUri)?.use { input ->
                extractTextFromDocxStream(input)
            } ?: error("Could not read selected .docx file.")
            textOrMarkdownToPdf(title, extracted, outputFile)
        }

    suspend fun docxFileToPdf(docxFile: File, outputFile: File): File = withContext(Dispatchers.IO) {
        val extracted = docxFile.inputStream().use { extractTextFromDocxStream(it) }
        textOrMarkdownToPdf(docxFile.nameWithoutExtension, extracted, outputFile)
    }

    fun extractTextFromDocxStream(input: InputStream): String {
        val sb = StringBuilder()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val parser = Xml.newPullParser()
                    parser.setInput(zis, "UTF-8")
                    var eventType = parser.eventType
                    var inParagraph = false
                    val paraBuf = StringBuilder()
                    while (eventType != XmlPullParser.END_DOCUMENT) {
                        when (eventType) {
                            XmlPullParser.START_TAG -> {
                                when (parser.name) {
                                    "p", "w:p" -> {
                                        inParagraph = true
                                        paraBuf.clear()
                                    }
                                    "br", "w:br" -> if (inParagraph) paraBuf.append('\n')
                                    "tab", "w:tab" -> if (inParagraph) paraBuf.append("    ")
                                }
                            }
                            XmlPullParser.TEXT -> {
                                if (inParagraph) {
                                    paraBuf.append(parser.text)
                                }
                            }
                            XmlPullParser.END_TAG -> {
                                if (parser.name == "p" || parser.name == "w:p") {
                                    sb.append(paraBuf.toString()).append("\n")
                                    inParagraph = false
                                }
                            }
                        }
                        eventType = parser.next()
                    }
                    break
                }
                entry = zis.nextEntry
            }
        }
        return sb.toString().trim()
    }

    suspend fun pdfToImages(
        pdfFile: File,
        outputDir: File,
        baseName: String,
        asPng: Boolean = true,
        targetWidthPx: Int = 1440,
        password: String = ""
    ): List<File> = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val count = renderEngine.getPageCount(pdfFile, password)
        val ext = if (asPng) "png" else "jpg"
        val format = if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (asPng) 100 else 92
        val files = mutableListOf<File>()

        for (i in 0 until count) {
            val bmp = renderEngine.renderPage(pdfFile, i, targetWidthPx, password) ?: continue
            val out = File(outputDir, "${baseName}_page_${i + 1}.$ext")
            FileOutputStream(out).use { fos ->
                bmp.compress(format, quality, fos)
            }
            files += out
        }
        files
    }

    suspend fun pdfToTextFile(
        pdfFile: File,
        outputFile: File,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        val pages = textSearchEngine.extractPagesText(pdfFile, password)
        val combined = buildString {
            pages.forEachIndexed { idx, text ->
                append("--- Page ${idx + 1} ---\n")
                append(text)
                append("\n\n")
            }
        }
        outputFile.writeText(combined.trim())
        outputFile
    }

    /**
     * Converts any PDF to a standards-compliant OOXML Word (.docx) document 100% offline.
     */
    suspend fun pdfToDocx(
        pdfFile: File,
        outputFile: File,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        val pages = textSearchEngine.extractPagesText(pdfFile, password)
        val documentXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            pages.forEachIndexed { pageIndex, pageText ->
                val lines = pageText.replace("\r\n", "\n").split("\n")
                for (line in lines) {
                    append("<w:p><w:r><w:t xml:space=\"preserve\">")
                    append(escapeXml(line))
                    append("</w:t></w:r></w:p>")
                }
                if (pageIndex < pages.lastIndex) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
            }
            append("""<w:sectPr/></w:body></w:document>""")
        }

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            fun putEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            putEntry("[Content_Types].xml", contentTypesXml)
            putEntry("_rels/.rels", relsXml)
            putEntry("word/document.xml", documentXml)
        }
        outputFile
    }

    private fun addBitmapPage(
        doc: PDDocument,
        bitmap: Bitmap,
        pageSize: PdfPageSizePreset,
        marginPts: Float
    ) {
        val pdImage = JPEGFactory.createFromImage(doc, bitmap, 0.88f)
        val rect = pageSize.rect ?: PDRectangle(bitmap.width.toFloat(), bitmap.height.toFloat())
        val page = PDPage(rect)
        doc.addPage(page)

        val availW = (rect.width - marginPts * 2).coerceAtLeast(36f)
        val availH = (rect.height - marginPts * 2).coerceAtLeast(36f)
        val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        val x = (rect.width - drawW) / 2f
        val y = (rect.height - drawH) / 2f

        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(pdImage, x, y, drawW, drawH)
        }
    }

    private fun decodeRotatedBitmap(uri: Uri): Bitmap? {
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return null

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use { exifStream ->
                ExifInterface(exifStream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return raw
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    private fun wrapText(text: String, font: PDType1Font, fontSize: Float, maxWidth: Float): List<String> {
        if (text.isBlank()) return listOf("")
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            val w = (font.getStringWidth(candidate) / 1000f) * fontSize
            if (w <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines += current.toString()
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines
    }

    private fun sanitizeAscii(input: String): String =
        input.map { if (it.code in 32..126) it else if (it == '\t') ' ' else ' ' }.joinToString("")

    private fun escapeXml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
