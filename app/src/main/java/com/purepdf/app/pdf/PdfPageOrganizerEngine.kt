package com.purepdf.app.pdf

import android.graphics.BitmapFactory
import com.purepdf.app.domain.model.CropMargins
import com.purepdf.app.domain.model.InsertedPageType
import com.purepdf.app.domain.model.PageThumbnailItem
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full Acrobat Pro Page Organization Engine:
 * Merge, Split (by ranges or chunks), Reorder, Rotate, Delete, Duplicate,
 * Extract, Insert (Blank/Lined/Grid/Image), and Crop pages.
 */
class PdfPageOrganizerEngine {

    suspend fun mergePdfs(
        inputFiles: List<File>,
        outputFile: File,
        createBookmarksPerFile: Boolean = true
    ): File = withContext(Dispatchers.IO) {
        require(inputFiles.size >= 2) { "Select at least 2 PDF files to merge." }
        val merger = PDFMergerUtility().apply {
            destinationFileName = outputFile.absolutePath
        }
        val fileStartPages = mutableListOf<Pair<String, Int>>()
        var runningPages = 0
        for (file in inputFiles) {
            merger.addSource(file)
            if (createBookmarksPerFile) {
                PDDocument.load(file).use { d ->
                    fileStartPages += Pair(file.nameWithoutExtension, runningPages)
                    runningPages += d.numberOfPages
                }
            }
        }
        merger.mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())

        if (createBookmarksPerFile && fileStartPages.isNotEmpty()) {
            PDDocument.load(outputFile).use { merged ->
                val outline = PDDocumentOutline()
                merged.documentCatalog.documentOutline = outline
                for ((title, startIdx) in fileStartPages) {
                    if (startIdx in 0 until merged.numberOfPages) {
                        val item = PDOutlineItem().apply {
                            this.title = title
                            action = PDActionGoTo().apply {
                                destination = PDPageFitWidthDestination().apply {
                                    page = merged.getPage(startIdx)
                                }
                            }
                        }
                        outline.addLast(item)
                    }
                }
                merged.save(outputFile)
            }
        }
        outputFile
    }

    /**
     * Parses a human-friendly range string like "1-3, 4, 5-8" into 0-based page index groups.
     */
    fun parsePageRanges(rangeSpec: String, totalPages: Int): List<List<Int>> {
        val groups = mutableListOf<List<Int>>()
        val parts = rangeSpec.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        for (part in parts) {
            if (part.contains("-")) {
                val bounds = part.split("-").map { it.trim().toIntOrNull() }
                val start = (bounds.getOrNull(0) ?: 1).coerceIn(1, totalPages)
                val end = (bounds.getOrNull(1) ?: totalPages).coerceIn(1, totalPages)
                val range = if (start <= end) (start..end).map { it - 1 } else (end..start).map { it - 1 }
                if (range.isNotEmpty()) groups += range
            } else {
                val p = part.toIntOrNull()
                if (p != null && p in 1..totalPages) {
                    groups += listOf(p - 1)
                }
            }
        }
        return groups
    }

    suspend fun splitPdfByRanges(
        inputFile: File,
        rangeSpec: String,
        outputDir: File,
        baseName: String,
        password: String = ""
    ): List<File> = withContext(Dispatchers.IO) {
        val outFiles = mutableListOf<File>()
        loadDoc(inputFile, password).use { src ->
            val groups = parsePageRanges(rangeSpec, src.numberOfPages)
            require(groups.isNotEmpty()) { "Invalid page range. Example: 1-2, 3-5" }
            groups.forEachIndexed { idx, pageIndices ->
                val target = File(outputDir, "${baseName}_part${idx + 1}.pdf")
                PDDocument().use { dst ->
                    for (pIdx in pageIndices) {
                        dst.importPage(src.getPage(pIdx))
                    }
                    dst.save(target)
                }
                outFiles += target
            }
        }
        outFiles
    }

    suspend fun splitPdfEveryNPages(
        inputFile: File,
        pagesPerChunk: Int,
        outputDir: File,
        baseName: String,
        password: String = ""
    ): List<File> = withContext(Dispatchers.IO) {
        val chunk = pagesPerChunk.coerceAtLeast(1)
        val outFiles = mutableListOf<File>()
        loadDoc(inputFile, password).use { src ->
            var start = 0
            var part = 1
            while (start < src.numberOfPages) {
                val end = (start + chunk).coerceAtMost(src.numberOfPages)
                val target = File(outputDir, "${baseName}_part$part.pdf")
                PDDocument().use { dst ->
                    for (i in start until end) {
                        dst.importPage(src.getPage(i))
                    }
                    dst.save(target)
                }
                outFiles += target
                start = end
                part++
            }
        }
        outFiles
    }

    suspend fun extractPages(
        inputFile: File,
        pageIndices: List<Int>,
        outputFile: File,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        require(pageIndices.isNotEmpty()) { "Select at least one page to extract." }
        loadDoc(inputFile, password).use { src ->
            PDDocument().use { dst ->
                for (idx in pageIndices) {
                    if (idx in 0 until src.numberOfPages) {
                        dst.importPage(src.getPage(idx))
                    }
                }
                dst.save(outputFile)
            }
        }
        outputFile
    }

    /**
     * Executes an ordered page organization plan supporting reorder, rotate, duplicate,
     * delete, and inserting Blank / Lined / Grid / Image pages.
     */
    suspend fun applyPagePlan(
        inputFile: File,
        outputFile: File,
        plan: List<PageThumbnailItem>,
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        val activeItems = plan.filter { !it.isDeleted }
        require(activeItems.isNotEmpty()) { "A PDF must have at least one page." }

        loadDoc(inputFile, password).use { src ->
            PDDocument().use { dst ->
                dst.documentInformation = src.documentInformation
                for (item in activeItems) {
                    if (item.insertedType != null) {
                        val createdPage = buildInsertedPage(dst, item.insertedType, item.insertedImagePath)
                        if (item.rotationDelta % 360 != 0) {
                            createdPage.rotation = ((createdPage.rotation + item.rotationDelta) % 360 + 360) % 360
                        }
                        dst.addPage(createdPage)
                    } else if (item.originalPageIndex in 0 until src.numberOfPages) {
                        val imported = dst.importPage(src.getPage(item.originalPageIndex))
                        if (item.rotationDelta % 360 != 0) {
                            imported.rotation = ((imported.rotation + item.rotationDelta) % 360 + 360) % 360
                        }
                    }
                }
                dst.save(outputFile)
            }
        }
        outputFile
    }

    suspend fun cropPages(
        inputFile: File,
        outputFile: File,
        margins: CropMargins,
        targetPages: Set<Int>? = null, // null = all pages
        password: String = ""
    ): File = withContext(Dispatchers.IO) {
        loadDoc(inputFile, password).use { doc ->
            for (i in 0 until doc.numberOfPages) {
                if (targetPages != null && i !in targetPages) continue
                val page = doc.getPage(i)
                val box = page.cropBox ?: page.mediaBox
                val leftCut = box.width * (margins.leftPercent.coerceIn(0f, 40f) / 100f)
                val rightCut = box.width * (margins.rightPercent.coerceIn(0f, 40f) / 100f)
                val topCut = box.height * (margins.topPercent.coerceIn(0f, 40f) / 100f)
                val bottomCut = box.height * (margins.bottomPercent.coerceIn(0f, 40f) / 100f)

                val newBox = PDRectangle(
                    box.lowerLeftX + leftCut,
                    box.lowerLeftY + bottomCut,
                    (box.width - leftCut - rightCut).coerceAtLeast(36f),
                    (box.height - topCut - bottomCut).coerceAtLeast(36f)
                )
                page.cropBox = newBox
                page.mediaBox = newBox
            }
            doc.save(outputFile)
        }
        outputFile
    }

    private fun buildInsertedPage(
        doc: PDDocument,
        type: InsertedPageType,
        imagePath: String?
    ): PDPage {
        val page = PDPage(PDRectangle.LETTER)
        val w = page.mediaBox.width
        val h = page.mediaBox.height
        when (type) {
            InsertedPageType.BLANK -> Unit
            InsertedPageType.LINED -> {
                PDPageContentStream(doc, page).use { cs ->
                    cs.setStrokingColor(203, 213, 225)
                    cs.setLineWidth(0.6f)
                    var y = h - 72f
                    while (y >= 54f) {
                        cs.moveTo(54f, y)
                        cs.lineTo(w - 54f, y)
                        cs.stroke()
                        y -= 24f
                    }
                    // Left margin line
                    cs.setStrokingColor(248, 113, 113)
                    cs.moveTo(86f, 48f)
                    cs.lineTo(86f, h - 48f)
                    cs.stroke()
                }
            }
            InsertedPageType.GRID -> {
                PDPageContentStream(doc, page).use { cs ->
                    cs.setStrokingColor(226, 232, 240)
                    cs.setLineWidth(0.5f)
                    var x = 36f
                    while (x <= w - 36f) {
                        cs.moveTo(x, 36f); cs.lineTo(x, h - 36f); cs.stroke()
                        x += 20f
                    }
                    var y = 36f
                    while (y <= h - 36f) {
                        cs.moveTo(36f, y); cs.lineTo(w - 36f, y); cs.stroke()
                        y += 20f
                    }
                }
            }
            InsertedPageType.IMAGE -> {
                if (imagePath != null && File(imagePath).exists()) {
                    val bmp = BitmapFactory.decodeFile(imagePath)
                    if (bmp != null) {
                        val pdImage = JPEGFactory.createFromImage(doc, bmp, 0.88f)
                        val margin = 28f
                        val availW = w - margin * 2
                        val availH = h - margin * 2
                        val scale = minOf(availW / bmp.width, availH / bmp.height)
                        val drawW = bmp.width * scale
                        val drawH = bmp.height * scale
                        val dx = (w - drawW) / 2f
                        val dy = (h - drawH) / 2f
                        PDPageContentStream(doc, page).use { cs ->
                            cs.drawImage(pdImage, dx, dy, drawW, drawH)
                        }
                        bmp.recycle()
                    }
                }
            }
        }
        return page
    }

    private fun loadDoc(file: File, password: String): PDDocument =
        if (password.isEmpty()) PDDocument.load(file) else PDDocument.load(file, password)
}
