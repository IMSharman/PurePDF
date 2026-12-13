package com.purepdf.app.pdf

import com.purepdf.app.domain.model.NormRect
import com.purepdf.app.domain.model.PdfBookmark
import com.purepdf.app.domain.model.TextSearchHit
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-text extraction, Reflow mode text provider, exact coordinate text search,
 * and Document Outline (Bookmarks) reader/editor.
 */
class PdfTextSearchEngine {

    suspend fun extractAllText(file: File, password: String = ""): String = withContext(Dispatchers.IO) {
        loadDoc(file, password).use { doc ->
            val stripper = PDFTextStripper()
            stripper.sortByPosition = true
            stripper.getText(doc).trim()
        }
    }

    suspend fun extractPageText(file: File, pageIndex: Int, password: String = ""): String =
        withContext(Dispatchers.IO) {
            loadDoc(file, password).use { doc ->
                if (pageIndex !in 0 until doc.numberOfPages) return@withContext ""
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }
                stripper.getText(doc).trim()
            }
        }

    suspend fun extractPagesText(file: File, password: String = ""): List<String> =
        withContext(Dispatchers.IO) {
            loadDoc(file, password).use { doc ->
                val result = mutableListOf<String>()
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                for (p in 1..doc.numberOfPages) {
                    stripper.startPage = p
                    stripper.endPage = p
                    result += stripper.getText(doc).trim()
                }
                result
            }
        }

    suspend fun searchText(
        file: File,
        query: String,
        password: String = ""
    ): List<TextSearchHit> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()

        val hits = mutableListOf<TextSearchHit>()
        loadDoc(file, password).use { doc ->
            for (pageIndex in 0 until doc.numberOfPages) {
                val page = doc.getPage(pageIndex)
                val pageWidth = page.cropBox.width.coerceAtLeast(1f)
                val pageHeight = page.cropBox.height.coerceAtLeast(1f)
                val positions = mutableListOf<TextPosition>()

                val locator = object : PDFTextStripper() {
                    override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                        if (textPositions != null) {
                            positions.addAll(textPositions)
                        }
                        super.writeString(text, textPositions)
                    }
                }.apply {
                    sortByPosition = true
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }

                val pageText = locator.getText(doc)
                val lowerText = pageText.lowercase()
                val lowerQuery = cleanQuery.lowercase()
                var startIdx = 0
                var matchCount = 0

                // Also build a flat string from positions to approximate bounding boxes
                val posString = buildString {
                    for (tp in positions) append(tp.unicode ?: "")
                }.lowercase()

                while (true) {
                    val found = lowerText.indexOf(lowerQuery, startIdx)
                    if (found < 0) break
                    val snippetStart = (found - 32).coerceAtLeast(0)
                    val snippetEnd = (found + cleanQuery.length + 40).coerceAtMost(pageText.length)
                    val snippet = pageText.substring(snippetStart, snippetEnd)
                        .replace('\n', ' ')
                        .replace(Regex("\\s+"), " ")
                        .trim()

                    // Try finding bounding box from TextPositions
                    var bounds: NormRect? = null
                    val posMatchIdx = posString.indexOf(lowerQuery, (matchCount).coerceAtMost(posString.length))
                    if (posMatchIdx >= 0 && posMatchIdx + lowerQuery.length <= positions.size) {
                        val slice = positions.subList(posMatchIdx, posMatchIdx + lowerQuery.length)
                        val minX = slice.minOf { it.xDirAdj }
                        val maxX = slice.maxOf { it.xDirAdj + it.widthDirAdj }
                        val minY = slice.minOf { it.yDirAdj - it.heightDir }
                        val maxY = slice.maxOf { it.yDirAdj + 2f }
                        bounds = NormRect(
                            left = (minX / pageWidth).coerceIn(0f, 1f),
                            top = (minY / pageHeight).coerceIn(0f, 1f),
                            right = (maxX / pageWidth).coerceIn(0f, 1f),
                            bottom = (maxY / pageHeight).coerceIn(0f, 1f)
                        ).normalized()
                    }

                    hits += TextSearchHit(
                        pageIndex = pageIndex,
                        snippet = snippet,
                        matchIndexOnPage = matchCount,
                        bounds = bounds
                    )
                    matchCount++
                    startIdx = found + cleanQuery.length
                }
            }
        }
        hits
    }

    suspend fun findKeywordBoundsOnPage(
        doc: PDDocument,
        pageIndex: Int,
        keywords: List<String>
    ): List<NormRect> {
        if (keywords.isEmpty() || pageIndex !in 0 until doc.numberOfPages) return emptyList()
        val page = doc.getPage(pageIndex)
        val pageWidth = page.cropBox.width.coerceAtLeast(1f)
        val pageHeight = page.cropBox.height.coerceAtLeast(1f)
        val positions = mutableListOf<TextPosition>()

        val locator = object : PDFTextStripper() {
            override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                if (textPositions != null) positions.addAll(textPositions)
                super.writeString(text, textPositions)
            }
        }.apply {
            sortByPosition = true
            startPage = pageIndex + 1
            endPage = pageIndex + 1
        }
        locator.getText(doc)

        val flat = buildString {
            for (tp in positions) append(tp.unicode ?: "")
        }.lowercase()

        val rects = mutableListOf<NormRect>()
        for (kw in keywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }) {
            var idx = 0
            while (true) {
                val found = flat.indexOf(kw, idx)
                if (found < 0 || found + kw.length > positions.size) break
                val slice = positions.subList(found, found + kw.length)
                val minX = slice.minOf { it.xDirAdj } - 2f
                val maxX = slice.maxOf { it.xDirAdj + it.widthDirAdj } + 2f
                val minY = slice.minOf { it.yDirAdj - it.heightDir } - 2f
                val maxY = slice.maxOf { it.yDirAdj + 3f }
                rects += NormRect(
                    left = (minX / pageWidth).coerceIn(0f, 1f),
                    top = (minY / pageHeight).coerceIn(0f, 1f),
                    right = (maxX / pageWidth).coerceIn(0f, 1f),
                    bottom = (maxY / pageHeight).coerceIn(0f, 1f)
                ).normalized()
                idx = found + kw.length
            }
        }
        return rects
    }

    suspend fun readBookmarks(file: File, password: String = ""): List<PdfBookmark> =
        withContext(Dispatchers.IO) {
            loadDoc(file, password).use { doc ->
                val outline = doc.documentCatalog.documentOutline ?: return@withContext emptyList()
                val bookmarks = mutableListOf<PdfBookmark>()
                collectOutline(doc, outline, 0, bookmarks)
                bookmarks
            }
        }

    private fun collectOutline(
        doc: PDDocument,
        node: PDOutlineNode,
        level: Int,
        out: MutableList<PdfBookmark>
    ) {
        var current: PDOutlineItem? = node.firstChild
        while (current != null) {
            val pageIndex = resolveOutlinePageIndex(doc, current)
            out += PdfBookmark(
                title = current.title ?: "Untitled Bookmark",
                pageIndex = pageIndex,
                level = level
            )
            collectOutline(doc, current, level + 1, out)
            current = current.nextSibling
        }
    }

    private fun resolveOutlinePageIndex(doc: PDDocument, item: PDOutlineItem): Int {
        return try {
            val page = item.findDestinationPage(doc)
            if (page != null) {
                doc.pages.indexOf(page).coerceAtLeast(0)
            } else {
                val dest = item.destination ?: (item.action as? PDActionGoTo)?.destination
                if (dest is PDPageDestination) dest.retrievePageNumber().coerceAtLeast(0) else 0
            }
        } catch (_: Exception) {
            0
        }
    }

    suspend fun addBookmark(
        inputFile: File,
        outputFile: File,
        title: String,
        pageIndex: Int,
        password: String = ""
    ) = withContext(Dispatchers.IO) {
        loadDoc(inputFile, password).use { doc ->
            val safeIndex = pageIndex.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0))
            val outline = doc.documentCatalog.documentOutline ?: PDDocumentOutline().also {
                doc.documentCatalog.documentOutline = it
            }
            val item = PDOutlineItem().apply {
                this.title = title.ifBlank { "Page ${safeIndex + 1}" }
                action = PDActionGoTo().apply {
                    destination = PDPageFitWidthDestination().apply {
                        page = doc.getPage(safeIndex)
                    }
                }
            }
            outline.addLast(item)
            doc.save(outputFile)
        }
    }

    private fun loadDoc(file: File, password: String): PDDocument =
        if (password.isEmpty()) PDDocument.load(file) else PDDocument.load(file, password)
}
