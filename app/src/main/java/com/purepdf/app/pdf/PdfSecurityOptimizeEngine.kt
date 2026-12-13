package com.purepdf.app.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.purepdf.app.domain.model.CompressionPreset
import com.purepdf.app.domain.model.CompressionResult
import com.purepdf.app.domain.model.HeaderFooterConfig
import com.purepdf.app.domain.model.PdfMetadata
import com.purepdf.app.domain.model.SecurityConfig
import com.purepdf.app.domain.model.WatermarkConfig
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Security, Encryption, Optimization, Compression, Watermarks, Headers/Footers,
 * Bates Numbering, Flattening, Sanitization, and Metadata Properties Engine.
 */
class PdfSecurityOptimizeEngine {

    suspend fun encryptPdf(
        inputFile: File,
        outputFile: File,
        config: SecurityConfig,
        currentPassword: String = ""
    ): File = withContext(Dispatchers.IO) {
        require(config.userPassword.isNotEmpty() || config.ownerPassword.isNotEmpty()) {
            "Enter at least an open password or owner password."
        }
        loadDoc(inputFile, currentPassword).use { doc ->
            val ap = AccessPermission().apply {
                setCanPrint(config.allowPrint)
                setCanPrintDegraded(config.allowPrint)
                setCanModify(config.allowModify)
                setCanExtractContent(config.allowCopy)
                setCanExtractForAccessibility(true)
                setCanModifyAnnotations(config.allowAnnotate)
                setCanFillInForm(config.allowFillForms)
                setCanAssembleDocument(config.allowModify)
            }
            val ownerPwd = config.ownerPassword.ifEmpty { config.userPassword }
            val spp = StandardProtectionPolicy(ownerPwd, config.userPassword, ap).apply {
                encryptionKeyLength = 256
            }
            doc.protect(spp)
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun unlockPdf(
        inputFile: File,
        outputFile: File,
        password: String
    ): File = withContext(Dispatchers.IO) {
        PDDocument.load(inputFile, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun compressPdf(
        inputFile: File,
        outputFile: File,
        preset: CompressionPreset,
        password: String = ""
    ): CompressionResult = withContext(Dispatchers.IO) {
        val originalSize = inputFile.length()
        loadDoc(inputFile, password).use { doc ->
            val qualityFloat = preset.jpegQuality / 100f
            val maxDim = preset.maxImageDimension

            for (page in doc.pages) {
                val resources = page.resources ?: continue
                for (name in resources.xObjectNames) {
                    val xObj = try {
                        resources.getXObject(name)
                    } catch (_: Exception) {
                        null
                    }
                    if (xObj is PDImageXObject) {
                        try {
                            val bmp = xObj.image ?: continue
                            val scaled = downscaleIfNeeded(bmp, maxDim)
                            val compressedImg = JPEGFactory.createFromImage(doc, scaled, qualityFloat)
                            resources.put(name, compressedImg)
                            if (scaled !== bmp) scaled.recycle()
                            bmp.recycle()
                        } catch (_: Exception) {
                            // Keep original image if format cannot be re-encoded
                        }
                    }
                }
            }
            doc.save(outputFile)
        }
        // If recompression somehow didn't save bytes (e.g., pure vector PDF), keep whichever is smaller
        if (outputFile.length() > originalSize && inputFile.absolutePath != outputFile.absolutePath) {
            inputFile.copyTo(outputFile, overwrite = true)
        }
        CompressionResult(
            outputFile = outputFile,
            originalBytes = originalSize,
            compressedBytes = outputFile.length()
        )
    }

    suspend fun applyWatermark(
        inputFile: File,
        outputFile: File,
        config: WatermarkConfig,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        val text = sanitizePdfText(config.text.ifBlank { "CONFIDENTIAL" })
        val r = Color.red(config.colorArgb)
        val g = Color.green(config.colorArgb)
        val b = Color.blue(config.colorArgb)
        val rad = Math.toRadians(config.rotationDeg.toDouble())

        loadDoc(inputFile, password).use { doc ->
            val targetSet = parsePageSet(config.pageRange, doc.numberOfPages)
            for (i in 0 until doc.numberOfPages) {
                if (i !in targetSet) continue
                val page = doc.getPage(i)
                val box = page.cropBox ?: page.mediaBox
                val cx = box.lowerLeftX + box.width / 2f
                val cy = box.lowerLeftY + box.height / 2f
                val font = PDType1Font.HELVETICA_BOLD
                val fontSize = config.fontSize.coerceIn(12f, 120f)
                val textWidth = (font.getStringWidth(text) / 1000f) * fontSize

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.saveGraphicsState()
                    val gs = PDExtendedGraphicsState().apply {
                        nonStrokingAlphaConstant = config.opacity.coerceIn(0.05f, 1f)
                    }
                    cs.setGraphicsStateParameters(gs)
                    cs.setNonStrokingColor(r, g, b)
                    cs.setFont(font, fontSize)

                    if (config.isTiled) {
                        val stepX = (textWidth + 90f).coerceAtLeast(160f)
                        val stepY = (fontSize * 3.2f).coerceAtLeast(120f)
                        var y = box.lowerLeftY
                        while (y <= box.upperRightY) {
                            var x = box.lowerLeftX
                            while (x <= box.upperRightX) {
                                cs.beginText()
                                cs.setTextMatrix(Matrix.getRotateInstance(rad, x, y))
                                cs.showText(text)
                                cs.endText()
                                x += stepX
                            }
                            y += stepY
                        }
                    } else {
                        cs.beginText()
                        val matrix = Matrix.getTranslateInstance(cx, cy)
                        matrix.concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
                        matrix.concatenate(Matrix.getTranslateInstance(-textWidth / 2f, -fontSize / 3f))
                        cs.setTextMatrix(matrix)
                        cs.showText(text)
                        cs.endText()
                    }
                    cs.restoreGraphicsState()
                }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun applyHeadersFootersAndBates(
        inputFile: File,
        outputFile: File,
        config: HeaderFooterConfig,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        loadDoc(inputFile, password).use { doc ->
            val total = doc.numberOfPages
            val font = PDType1Font.HELVETICA
            val fontSize = config.fontSize.coerceIn(7f, 20f)
            val margin = config.marginPts.coerceIn(14f, 72f)

            for (i in 0 until total) {
                val page = doc.getPage(i)
                val box = page.cropBox ?: page.mediaBox
                val pageNum = config.startPageNumber + i
                val bates = if (config.batesPrefix.isNotBlank()) {
                    "${config.batesPrefix}${pageNum.toString().padStart(config.batesDigits.coerceIn(3, 10), '0')}"
                } else ""

                fun resolve(template: String): String {
                    if (template.isBlank()) return ""
                    return sanitizePdfText(
                        template
                            .replace("{page}", pageNum.toString())
                            .replace("{total}", total.toString())
                            .replace("{date}", dateStr)
                            .replace("{bates}", bates)
                    )
                }

                val hL = resolve(config.headerLeft)
                val hC = resolve(config.headerCenter)
                val hR = resolve(config.headerRight)
                val fL = resolve(config.footerLeft)
                val fC = resolve(config.footerCenter)
                val fR = resolve(config.footerRight.ifBlank { if (bates.isNotBlank()) "{bates}" else "" })

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.setNonStrokingColor(71, 85, 105)
                    cs.setFont(font, fontSize)

                    val topY = box.upperRightY - margin
                    val bottomY = box.lowerLeftY + margin - fontSize * 0.3f

                    fun drawAligned(text: String, y: Float, align: Int) {
                        if (text.isBlank()) return
                        val tw = (font.getStringWidth(text) / 1000f) * fontSize
                        val x = when (align) {
                            0 -> box.lowerLeftX + margin
                            1 -> box.lowerLeftX + (box.width - tw) / 2f
                            else -> box.upperRightX - margin - tw
                        }
                        cs.beginText()
                        cs.newLineAtOffset(x, y)
                        cs.showText(text)
                        cs.endText()
                    }

                    drawAligned(hL, topY, 0)
                    drawAligned(hC, topY, 1)
                    drawAligned(hR, topY, 2)
                    drawAligned(fL, bottomY, 0)
                    drawAligned(fC, bottomY, 1)
                    drawAligned(fR, bottomY, 2)
                }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun flattenDocument(
        inputFile: File,
        outputFile: File,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        loadDoc(inputFile, password).use { doc ->
            doc.documentCatalog.acroForm?.let { form ->
                try {
                    form.flatten()
                } catch (_: Exception) {
                    // Continue even if partial form flatten throws
                }
            }
            // Mark all remaining annotations as locked/read-only
            for (page in doc.pages) {
                for (annot in page.annotations) {
                    annot.isLocked = true
                    annot.isReadOnly = true
                }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    /**
     * Acrobat Pro "Sanitize Document": removes metadata, comments/annotations,
     * bookmarks/outline, open actions, and interactive form entries.
     */
    suspend fun sanitizeDocument(
        inputFile: File,
        outputFile: File,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        loadDoc(inputFile, password).use { doc ->
            doc.documentInformation.apply {
                title = ""
                author = ""
                subject = ""
                keywords = ""
                creator = ""
                producer = ""
            }
            doc.documentCatalog.documentOutline = null
            doc.documentCatalog.openAction = null
            doc.documentCatalog.acroForm?.let { form ->
                try {
                    form.flatten()
                } catch (_: Exception) {
                    doc.documentCatalog.acroForm = null
                }
            }
            for (page in doc.pages) {
                page.annotations = emptyList()
            }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun readMetadata(file: File, password: String = ""): PdfMetadata = withContext(Dispatchers.IO) {
        loadDoc(file, password).use { doc ->
            val info = doc.documentInformation
            val firstBox = if (doc.numberOfPages > 0) doc.getPage(0).mediaBox else null
            PdfMetadata(
                title = info.title ?: "",
                author = info.author ?: "",
                subject = info.subject ?: "",
                keywords = info.keywords ?: "",
                creator = info.creator ?: "",
                producer = info.producer ?: "",
                pdfVersion = doc.version.toString(),
                pageCount = doc.numberOfPages,
                fileSizeBytes = file.length(),
                isEncrypted = doc.isEncrypted,
                firstPageWidthPts = firstBox?.width ?: 612f,
                firstPageHeightPts = firstBox?.height ?: 792f
            )
        }
    }

    suspend fun updateMetadata(
        inputFile: File,
        outputFile: File,
        metadata: PdfMetadata,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        loadDoc(inputFile, password).use { doc ->
            doc.documentInformation.apply {
                title = metadata.title
                author = metadata.author
                subject = metadata.subject
                keywords = metadata.keywords
                creator = metadata.creator
                producer = metadata.producer.ifBlank { "PurePDF Android" }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    private fun downscaleIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDim) return src
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (src.width * ratio).toInt().coerceAtLeast(1)
        val newH = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, newW, newH, true)
    }

    private fun parsePageSet(spec: String, totalPages: Int): Set<Int> {
        if (spec.isBlank()) return (0 until totalPages).toSet()
        val set = mutableSetOf<Int>()
        for (part in spec.split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
            if (part.contains("-")) {
                val p = part.split("-").mapNotNull { it.trim().toIntOrNull() }
                if (p.size == 2) {
                    val s = p[0].coerceIn(1, totalPages)
                    val e = p[1].coerceIn(1, totalPages)
                    for (idx in minOf(s, e)..maxOf(s, e)) set += idx - 1
                }
            } else {
                part.toIntOrNull()?.let { if (it in 1..totalPages) set += it - 1 }
            }
        }
        return set.ifEmpty { (0 until totalPages).toSet() }
    }

    private fun sanitizePdfText(input: String): String =
        input.map { if (it.code in 32..126) it else ' ' }.joinToString("")

    private fun loadDoc(file: File, password: String): PDDocument =
        if (password.isEmpty()) PDDocument.load(file) else PDDocument.load(file, password)
}
