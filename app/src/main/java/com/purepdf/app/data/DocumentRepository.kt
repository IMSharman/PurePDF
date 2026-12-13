package com.purepdf.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.domain.model.SavedSignature
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDResources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class DocumentRepository(
    private val context: Context,
    private val db: PurePdfDatabase
) {
    val documentsDir: File = File(context.filesDir, "documents").apply { mkdirs() }
    val signaturesDir: File = File(context.filesDir, "signatures").apply { mkdirs() }
    val exportsDir: File = File(context.filesDir, "exports").apply { mkdirs() }
    val scansDir: File = File(context.cacheDir, "scans").apply { mkdirs() }

    private val _documents = MutableStateFlow<List<PdfDocumentItem>>(emptyList())
    val documents: StateFlow<List<PdfDocumentItem>> = _documents.asStateFlow()

    private val _signatures = MutableStateFlow<List<SavedSignature>>(emptyList())
    val signatures: StateFlow<List<SavedSignature>> = _signatures.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val existing = db.getAllDocuments().filter { it.file.exists() }
        // Clean orphaned entries
        val allInDb = db.getAllDocuments()
        for (doc in allInDb) {
            if (!doc.file.exists()) {
                db.deleteDocument(doc.id)
            }
        }
        _documents.value = existing

        val sigs = db.getAllSignatures().filter { File(it.imagePath).exists() }
        _signatures.value = sigs
    }

    suspend fun ensureStarterSampleIfEmpty() = withContext(Dispatchers.IO) {
        refresh()
        if (_documents.value.isEmpty()) {
            createSampleAgreementPdf()
        }
    }

    fun getDocumentById(id: String): PdfDocumentItem? = db.getDocumentById(id)

    suspend fun registerPdfFile(
        file: File,
        displayName: String = file.name,
        folder: String = "General",
        existingId: String? = null
    ): PdfDocumentItem = withContext(Dispatchers.IO) {
        val (pageCount, isEncrypted) = inspectPdfBasics(file)
        val existing = existingId?.let { db.getDocumentById(it) }
        val item = PdfDocumentItem(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = displayName.ifBlank { file.name },
            filePath = file.absolutePath,
            sizeBytes = file.length(),
            pageCount = pageCount,
            isEncrypted = isEncrypted,
            isStarred = existing?.isStarred ?: false,
            folder = existing?.folder ?: folder,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            lastOpenedAt = System.currentTimeMillis()
        )
        db.upsertDocument(item)
        refresh()
        item
    }

    suspend fun importPdfFromUri(uri: Uri, folder: String = "Imported"): PdfDocumentItem =
        withContext(Dispatchers.IO) {
            val originalName = queryDisplayName(uri) ?: "Imported_${System.currentTimeMillis()}.pdf"
            val safeName = sanitizeFilename(
                if (originalName.endsWith(".pdf", ignoreCase = true)) originalName else "$originalName.pdf"
            )
            val targetFile = createUniqueFile(documentsDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("Unable to open selected document.")
            registerPdfFile(targetFile, displayName = originalName, folder = folder)
        }

    suspend fun copyFileToUri(sourceFile: File, targetUri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(targetUri)?.use { output ->
            sourceFile.inputStream().use { input -> input.copyTo(output) }
        } ?: error("Unable to write to destination.")
    }

    fun createShareIntent(file: File, mimeType: String = "application/pdf"): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun toggleStar(id: String) = withContext(Dispatchers.IO) {
        val current = db.getDocumentById(id) ?: return@withContext
        db.updateStarred(id, !current.isStarred)
        refresh()
    }

    suspend fun markOpened(id: String) = withContext(Dispatchers.IO) {
        db.updateLastOpened(id, System.currentTimeMillis())
        refresh()
    }

    suspend fun renameDocument(id: String, newName: String) = withContext(Dispatchers.IO) {
        val current = db.getDocumentById(id) ?: return@withContext
        val cleanName = if (newName.endsWith(".pdf", ignoreCase = true)) newName else "$newName.pdf"
        val updated = current.copy(name = cleanName)
        db.upsertDocument(updated)
        refresh()
    }

    suspend fun moveToFolder(id: String, folder: String) = withContext(Dispatchers.IO) {
        db.updateFolder(id, folder)
        refresh()
    }

    suspend fun deleteDocument(id: String) = withContext(Dispatchers.IO) {
        val doc = db.getDocumentById(id)
        if (doc != null && doc.file.exists()) {
            doc.file.delete()
        }
        db.deleteDocument(id)
        refresh()
    }

    suspend fun saveSignatureBitmap(
        bitmap: Bitmap,
        label: String,
        isInitials: Boolean
    ): SavedSignature = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val file = File(signaturesDir, "sig_$id.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val sig = SavedSignature(
            id = id,
            label = label.ifBlank { if (isInitials) "Initials" else "My Signature" },
            isInitials = isInitials,
            imagePath = file.absolutePath
        )
        db.upsertSignature(sig)
        refresh()
        sig
    }

    suspend fun deleteSignature(id: String) = withContext(Dispatchers.IO) {
        val sig = _signatures.value.find { it.id == id }
        if (sig != null) {
            File(sig.imagePath).delete()
        }
        db.deleteSignature(id)
        refresh()
    }

    fun createNewOutputFile(baseName: String, extension: String = "pdf", dir: File = documentsDir): File {
        val sanitized = sanitizeFilename(baseName.removeSuffix(".$extension"))
        return createUniqueFile(dir, "$sanitized.$extension")
    }

    fun inspectPdfBasics(file: File): Pair<Int, Boolean> {
        return try {
            PDDocument.load(file).use { doc ->
                Pair(doc.numberOfPages, doc.isEncrypted)
            }
        } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            Pair(0, true)
        } catch (e: Exception) {
            Pair(0, false)
        }
    }

    /**
     * Creates a rich multi-page sample PDF with Bookmarks and Interactive AcroForm fields
     * so users can explore viewing, search, annotations, Fill & Sign, redaction, and compression right away.
     */
    suspend fun createSampleAgreementPdf(): PdfDocumentItem = withContext(Dispatchers.IO) {
        val outFile = createUniqueFile(documentsDir, "PurePDF_Welcome_Guide.pdf")
        PDDocument().use { doc ->
            doc.documentInformation.apply {
                title = "PurePDF Quick Start & Interactive Form"
                author = "PurePDF Studio"
                subject = "All-in-One On-Device PDF Suite"
                keywords = "PurePDF, Acrobat, Offline, OCR, Sign, Redact"
                creator = "PurePDF Android"
            }

            // Page 1: Welcome Overview
            val page1 = PDPage(PDRectangle.LETTER)
            doc.addPage(page1)
            PDPageContentStream(doc, page1).use { cs ->
                // Crimson header banner
                cs.setNonStrokingColor(217, 43, 43)
                cs.addRect(0f, 710f, 612f, 82f)
                cs.fill()

                cs.beginText()
                cs.setNonStrokingColor(255, 255, 255)
                cs.setFont(PDType1Font.HELVETICA_BOLD, 24f)
                cs.newLineAtOffset(48f, 742f)
                cs.showText("PurePDF Pro — On-Device PDF Studio")
                cs.endText()

                cs.beginText()
                cs.setNonStrokingColor(30, 41, 59)
                cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                cs.newLineAtOffset(48f, 665f)
                cs.showText("100% Private. Zero Cloud Uploads. Every Acrobat Pro Tool.")
                cs.endText()

                val bullets = listOf(
                    "1. View & Read: Smooth zoom, Night/Sepia mode, Text Search, Reflow & Bookmarks.",
                    "2. Annotate & Markup: Highlight, Underline, Freehand Draw, Sticky Notes, Shapes & Stamps.",
                    "3. Organize Pages: Merge, Split, Reorder, Rotate, Crop, Duplicate, Delete & Insert.",
                    "4. Fill & Sign: Interactive AcroForm fields, saved signatures, initials & Form Creator.",
                    "5. Edit & Redact: Add text/images, true permanent Redaction, Watermarks & Bates numbering.",
                    "6. Scan & OCR: CameraX scanner with perspective crop, filters & offline Searchable PDF OCR.",
                    "7. Protect & Optimize: AES-256 encryption, permissions, Compression, Flatten & Sanitize.",
                    "8. Convert & Compare: PDF <-> Images/TXT/DOCX and side-by-side Visual + Text Diff."
                )
                var y = 628f
                cs.setFont(PDType1Font.HELVETICA, 11.5f)
                for (line in bullets) {
                    cs.beginText()
                    cs.setNonStrokingColor(51, 65, 85)
                    cs.newLineAtOffset(52f, y)
                    cs.showText(line)
                    cs.endText()
                    y -= 28f
                }

                // Confidential sample line for testing Redaction & Search
                cs.setNonStrokingColor(254, 242, 242)
                cs.addRect(48f, 320f, 516f, 68f)
                cs.fill()
                cs.beginText()
                cs.setNonStrokingColor(153, 27, 27)
                cs.setFont(PDType1Font.HELVETICA_BOLD, 12f)
                cs.newLineAtOffset(62f, 362f)
                cs.showText("Sample Sensitive Data (Try Redact or Search):")
                cs.endText()
                cs.beginText()
                cs.setNonStrokingColor(71, 85, 105)
                cs.setFont(PDType1Font.COURIER, 11f)
                cs.newLineAtOffset(62f, 340f)
                cs.showText("Project Code: AURORA-2026   |   Account Ref: #8841-9920")
                cs.endText()

                cs.beginText()
                cs.setNonStrokingColor(100, 116, 139)
                cs.setFont(PDType1Font.HELVETICA_OBLIQUE, 10f)
                cs.newLineAtOffset(48f, 48f)
                cs.showText("Page 1 of 2 — Generated locally by PurePDF")
                cs.endText()
            }

            // Page 2: Interactive AcroForm Demo Page
            val page2 = PDPage(PDRectangle.LETTER)
            doc.addPage(page2)
            PDPageContentStream(doc, page2).use { cs ->
                cs.beginText()
                cs.setNonStrokingColor(217, 43, 43)
                cs.setFont(PDType1Font.HELVETICA_BOLD, 20f)
                cs.newLineAtOffset(48f, 725f)
                cs.showText("Interactive Fill & Sign Demo Form")
                cs.endText()

                cs.beginText()
                cs.setNonStrokingColor(51, 65, 85)
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(48f, 695f)
                cs.showText("Tap 'Fill Form' in the viewer to edit these live AcroForm fields, or tap 'Sign' to add your signature.")
                cs.endText()

                cs.setNonStrokingColor(30, 41, 59)
                cs.setFont(PDType1Font.HELVETICA_BOLD, 12f)
                cs.beginText(); cs.newLineAtOffset(48f, 645f); cs.showText("Full Name:"); cs.endText()
                cs.beginText(); cs.newLineAtOffset(48f, 590f); cs.showText("Email / Organization:"); cs.endText()
                cs.beginText(); cs.newLineAtOffset(48f, 535f); cs.showText("Approval Notes:"); cs.endText()
                cs.beginText(); cs.newLineAtOffset(76f, 472f); cs.showText("I confirm this document was reviewed offline with PurePDF"); cs.endText()
                cs.beginText(); cs.newLineAtOffset(48f, 410f); cs.showText("Signature Area:"); cs.endText()

                // Draw clean field outlines
                cs.setStrokingColor(148, 163, 184)
                cs.setLineWidth(1f)
                cs.addRect(180f, 634f, 360f, 26f)
                cs.addRect(180f, 579f, 360f, 26f)
                cs.addRect(180f, 524f, 360f, 26f)
                cs.addRect(48f, 466f, 18f, 18f)
                cs.addRect(48f, 320f, 492f, 76f)
                cs.stroke()
            }

            // Add real interactive AcroForm fields
            val acroForm = PDAcroForm(doc)
            val resources = PDResources()
            resources.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            acroForm.defaultResources = resources
            acroForm.defaultAppearance = "/Helv 12 Tf 0 g"
            doc.documentCatalog.acroForm = acroForm

            fun addTextField(name: String, rect: PDRectangle, defaultVal: String = "") {
                val tf = PDTextField(acroForm).apply {
                    partialName = name
                    defaultAppearance = "/Helv 11 Tf 0 g"
                }
                val widget: PDAnnotationWidget = tf.widgets[0]
                widget.rectangle = rect
                widget.page = page2
                page2.annotations.add(widget)
                acroForm.fields.add(tf)
                if (defaultVal.isNotEmpty()) {
                    tf.value = defaultVal
                }
            }

            addTextField("FullName", PDRectangle(182f, 636f, 356f, 22f))
            addTextField("Organization", PDRectangle(182f, 581f, 356f, 22f))
            addTextField("ApprovalNotes", PDRectangle(182f, 526f, 356f, 22f))

            val checkBox = PDCheckBox(acroForm).apply {
                partialName = "ReviewConfirmed"
            }
            val cbWidget = checkBox.widgets[0]
            cbWidget.rectangle = PDRectangle(48f, 466f, 18f, 18f)
            cbWidget.page = page2
            page2.annotations.add(cbWidget)
            acroForm.fields.add(checkBox)

            // Add Document Outline / Bookmarks
            val outline = PDDocumentOutline()
            doc.documentCatalog.documentOutline = outline
            val b1 = PDOutlineItem().apply {
                title = "1. Welcome & Capabilities"
                action = PDActionGoTo().apply {
                    destination = PDPageFitWidthDestination().apply { page = page1 }
                }
            }
            val b2 = PDOutlineItem().apply {
                title = "2. Interactive Fill & Sign Form"
                action = PDActionGoTo().apply {
                    destination = PDPageFitWidthDestination().apply { page = page2 }
                }
            }
            outline.addLast(b1)
            outline.addLast(b2)

            doc.save(outFile)
        }
        registerPdfFile(outFile, displayName = "PurePDF_Welcome_Guide.pdf", folder = "General")
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun sanitizeFilename(name: String): String {
        return name.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").trim().ifBlank { "Document" }
    }

    private fun createUniqueFile(dir: File, fileName: String): File {
        dir.mkdirs()
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$index$ext")
            index++
        }
        return candidate
    }
}
