package com.purepdf.app.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.purepdf.app.domain.model.DiffLineType
import com.purepdf.app.domain.model.PageDiffSummary
import com.purepdf.app.domain.model.PdfCompareResult
import com.purepdf.app.domain.model.TextDiffLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * Adobe Acrobat Pro "Compare Files" Engine:
 * - Page-by-page LCS Text Diff (Added / Removed / Unchanged lines)
 * - Pixel-level Visual Diff Heatmap highlighting exact visual changes between two PDF pages
 */
class PdfCompareEngine(
    private val textSearchEngine: PdfTextSearchEngine,
    private val renderEngine: PdfRenderEngine
) {

    suspend fun comparePdfs(
        leftFile: File,
        leftName: String,
        rightFile: File,
        rightName: String,
        leftPassword: String = "",
        rightPassword: String = ""
    ): PdfCompareResult = withContext(Dispatchers.IO) {
        val leftPages = textSearchEngine.extractPagesText(leftFile, leftPassword)
        val rightPages = textSearchEngine.extractPagesText(rightFile, rightPassword)
        val maxPages = maxOf(leftPages.size, rightPages.size)

        val summaries = mutableListOf<PageDiffSummary>()
        var totalAdded = 0
        var totalRemoved = 0

        for (i in 0 until maxPages) {
            val lLines = leftPages.getOrNull(i)?.lines()?.map { it.trimEnd() } ?: emptyList()
            val rLines = rightPages.getOrNull(i)?.lines()?.map { it.trimEnd() } ?: emptyList()
            val diffLines = computeLineDiff(lLines, rLines)
            val added = diffLines.count { it.type == DiffLineType.ADDED }
            val removed = diffLines.count { it.type == DiffLineType.REMOVED }
            totalAdded += added
            totalRemoved += removed

            val visualDiffPct = computeVisualDiffPercent(leftFile, rightFile, i, leftPassword, rightPassword)
            summaries += PageDiffSummary(
                pageNumber = i + 1,
                addedCount = added,
                removedCount = removed,
                visualDiffPercent = visualDiffPct,
                lines = diffLines
            )
        }

        PdfCompareResult(
            leftName = leftName,
            rightName = rightName,
            leftPageCount = leftPages.size,
            rightPageCount = rightPages.size,
            totalAddedLines = totalAdded,
            totalRemovedLines = totalRemoved,
            pages = summaries
        )
    }

    /**
     * Generates a visual difference overlay bitmap where matching areas are dimmed grayscale
     * and differing pixels between Left & Right PDF pages glow vivid red/magenta.
     */
    suspend fun renderVisualDiffOverlay(
        leftFile: File,
        rightFile: File,
        pageIndex: Int,
        widthPx: Int = 900,
        leftPassword: String = "",
        rightPassword: String = ""
    ): Triple<Bitmap?, Bitmap?, Bitmap?> = withContext(Dispatchers.IO) {
        val leftBmp = renderEngine.renderPage(leftFile, pageIndex, widthPx, leftPassword)
        val rightBmp = renderEngine.renderPage(rightFile, pageIndex, widthPx, rightPassword)
        if (leftBmp == null || rightBmp == null) {
            return@withContext Triple(leftBmp, rightBmp, null)
        }

        val w = minOf(leftBmp.width, rightBmp.width)
        val h = minOf(leftBmp.height, rightBmp.height)
        val leftPixels = IntArray(w * h)
        val rightPixels = IntArray(w * h)
        leftBmp.getPixels(leftPixels, 0, w, 0, 0, w, h)
        rightBmp.getPixels(rightPixels, 0, w, 0, 0, w, h)

        val diffPixels = IntArray(w * h)
        for (idx in diffPixels.indices) {
            val lp = leftPixels[idx]
            val rp = rightPixels[idx]
            val dr = abs(Color.red(lp) - Color.red(rp))
            val dg = abs(Color.green(lp) - Color.green(rp))
            val db = abs(Color.blue(lp) - Color.blue(rp))
            if (dr + dg + db > 42) {
                // Highlight visual change in vivid crimson
                diffPixels[idx] = Color.argb(255, 220, 38, 38)
            } else {
                // Soften unchanged background so changes pop
                val lum = (Color.red(rp) * 30 + Color.green(rp) * 59 + Color.blue(rp) * 11) / 100
                val faded = (lum + 255) / 2
                diffPixels[idx] = Color.argb(255, faded, faded, faded)
            }
        }
        val overlay = Bitmap.createBitmap(diffPixels, w, h, Bitmap.Config.ARGB_8888)
        Triple(leftBmp, rightBmp, overlay)
    }

    private suspend fun computeVisualDiffPercent(
        leftFile: File,
        rightFile: File,
        pageIndex: Int,
        leftPassword: String,
        rightPassword: String
    ): Float {
        val leftBmp = renderEngine.renderPage(leftFile, pageIndex, 320, leftPassword)
        val rightBmp = renderEngine.renderPage(rightFile, pageIndex, 320, rightPassword)
        if (leftBmp == null && rightBmp == null) return 0f
        if (leftBmp == null || rightBmp == null) return 100f

        val w = minOf(leftBmp.width, rightBmp.width)
        val h = minOf(leftBmp.height, rightBmp.height)
        val lp = IntArray(w * h)
        val rp = IntArray(w * h)
        leftBmp.getPixels(lp, 0, w, 0, 0, w, h)
        rightBmp.getPixels(rp, 0, w, 0, 0, w, h)

        var diffCount = 0
        for (idx in lp.indices) {
            val d = abs(Color.red(lp[idx]) - Color.red(rp[idx])) +
                abs(Color.green(lp[idx]) - Color.green(rp[idx])) +
                abs(Color.blue(lp[idx]) - Color.blue(rp[idx]))
            if (d > 42) diffCount++
        }
        return (diffCount * 100f) / lp.size.coerceAtLeast(1)
    }

    /**
     * Exact Longest Common Subsequence (LCS) line diff algorithm.
     */
    fun computeLineDiff(left: List<String>, right: List<String>): List<TextDiffLine> {
        val n = left.size
        val m = right.size
        // Guard very large pages by capping DP matrix cleanly
        if (n * m > 250_000) {
            val out = mutableListOf<TextDiffLine>()
            val max = maxOf(n, m)
            for (i in 0 until max) {
                val l = left.getOrNull(i)
                val r = right.getOrNull(i)
                when {
                    l == r && l != null -> out += TextDiffLine(DiffLineType.UNCHANGED, l, i + 1, i + 1)
                    else -> {
                        if (l != null) out += TextDiffLine(DiffLineType.REMOVED, l, i + 1, null)
                        if (r != null) out += TextDiffLine(DiffLineType.ADDED, r, null, i + 1)
                    }
                }
            }
            return out
        }

        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (left[i] == right[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }

        val result = mutableListOf<TextDiffLine>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                left[i] == right[j] -> {
                    result += TextDiffLine(DiffLineType.UNCHANGED, left[i], i + 1, j + 1)
                    i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    result += TextDiffLine(DiffLineType.REMOVED, left[i], i + 1, null)
                    i++
                }
                else -> {
                    result += TextDiffLine(DiffLineType.ADDED, right[j], null, j + 1)
                    j++
                }
            }
        }
        while (i < n) {
            result += TextDiffLine(DiffLineType.REMOVED, left[i], i + 1, null)
            i++
        }
        while (j < m) {
            result += TextDiffLine(DiffLineType.ADDED, right[j], null, j + 1)
            j++
        }
        return result
    }
}
