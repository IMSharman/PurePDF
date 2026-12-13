package com.purepdf.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.purepdf.app.domain.model.DiffLineType
import com.purepdf.app.domain.model.NormPoint
import com.purepdf.app.domain.model.ScanFilter
import com.purepdf.app.pdf.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfConvertCompareScannerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var renderEngine: PdfRenderEngine
    private lateinit var textSearchEngine: PdfTextSearchEngine
    private lateinit var convertEngine: PdfConvertEngine
    private lateinit var compareEngine: PdfCompareEngine
    private lateinit var scannerOcrEngine: PdfScannerOcrEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        renderEngine = PdfRenderEngine(context)
        textSearchEngine = PdfTextSearchEngine()
        convertEngine = PdfConvertEngine(context, renderEngine, textSearchEngine)
        compareEngine = PdfCompareEngine(textSearchEngine, renderEngine)
        scannerOcrEngine = PdfScannerOcrEngine(renderEngine)
    }

    @Test
    fun imageFilesToPdf_supportsAllPageSizePresets() = runTest {
        val img1 = createTestImage("scan1.jpg", 600, 800, Color.WHITE, Color.BLACK)
        val img2 = createTestImage("scan2.jpg", 800, 600, Color.LTGRAY, Color.BLUE)

        for (preset in PdfPageSizePreset.entries) {
            val out = File(tempFolder.root, "imgs_${preset.name}.pdf")
            convertEngine.imageFilesToPdf(listOf(img1, img2), out, pageSize = preset, marginPts = 12f)
            assertTrue(out.exists() && out.length() > 500)
            PDDocument.load(out).use { doc ->
                assertEquals("Expected 2 pages for preset ${preset.name}", 2, doc.numberOfPages)
            }
        }
    }

    @Test
    fun pdfToDocxAndBackToPdf_handlesXmlSpecialCharactersCleanly() = runTest {
        val srcPdf = File(tempFolder.root, "xml_edge.pdf")
        convertEngine.textOrMarkdownToPdf(
            title = "R&D <Budget> & \"Quotes\"",
            body = "# Phase 1\nVerify A < B & C > D with 'single' and \"double\" quotes.\n- Item 1: 100% offline",
            outputFile = srcPdf
        )

        val docx = File(tempFolder.root, "xml_edge.docx")
        convertEngine.pdfToDocx(srcPdf, docx)
        assertTrue(docx.exists() && docx.length() > 300)

        val restoredPdf = File(tempFolder.root, "restored.pdf")
        convertEngine.docxFileToPdf(docx, restoredPdf)
        val text = textSearchEngine.extractAllText(restoredPdf)
        assertTrue(text.contains("A < B & C > D"))
        assertTrue(text.contains("100% offline"))
    }

    @Test
    fun pdfToTextFile_exportsFormattedMultiPageText() = runTest {
        val longBody = (1..90).joinToString("\n") { "Line $it: Automated multi-page PDF pagination verification sentence." }
        val multiPagePdf = File(tempFolder.root, "long.pdf")
        convertEngine.textOrMarkdownToPdf("Long Specification", longBody, multiPagePdf)

        PDDocument.load(multiPagePdf).use { doc ->
            assertTrue("Long body should paginate to >= 2 pages", doc.numberOfPages >= 2)
        }

        val txtOut = File(tempFolder.root, "long.txt")
        convertEngine.pdfToTextFile(multiPagePdf, txtOut)
        val content = txtOut.readText()
        assertTrue(content.contains("--- Page 1 ---"))
        assertTrue(content.contains("--- Page 2 ---"))
        assertTrue(content.contains("Line 1:"))
        assertTrue(content.contains("Line 90:"))
    }

    @Test
    fun scannerPipeline_appliesPerspectiveWarpRotationAllFiltersAndBuildsMultiPagePdf() = runTest {
        val rawPhoto = createTestImage("camera_raw.jpg", 640, 860, Color.WHITE, Color.DKGRAY)
        val corners = listOf(
            NormPoint(0.08f, 0.06f),
            NormPoint(0.92f, 0.08f),
            NormPoint(0.94f, 0.94f),
            NormPoint(0.06f, 0.92f)
        )

        val processedFiles = mutableListOf<File>()
        for (filter in ScanFilter.entries) {
            val outImg = File(tempFolder.root, "proc_${filter.name}.jpg")
            scannerOcrEngine.processScanImage(
                sourceFile = rawPhoto,
                outputFile = outImg,
                corners = corners,
                filter = filter,
                rotationDeg = if (filter == ScanFilter.GRAYSCALE) 90 else 0
            )
            assertTrue(outImg.exists() && outImg.length() > 100)
            val decoded = BitmapFactory.decodeFile(outImg.absolutePath)
            assertNotNull("Filter ${filter.name} must produce valid bitmap", decoded)
            assertTrue(decoded.width >= 300 && decoded.height >= 300)
            decoded.recycle()
            processedFiles += outImg
        }

        // Build multi-page PDF from processed scans (without ML Kit native service in JVM test)
        val scanPdf = File(tempFolder.root, "scanned_bundle.pdf")
        scannerOcrEngine.buildSearchablePdfFromImages(processedFiles, scanPdf, enableOcrLayer = false)
        PDDocument.load(scanPdf).use { doc ->
            assertEquals(ScanFilter.entries.size, doc.numberOfPages)
        }
    }

    @Test
    fun compareLineDiff_coversIdenticalEmptyAddedRemovedAndMultiHunkCases() {
        // Identical
        val same = compareEngine.computeLineDiff(listOf("A", "B", "C"), listOf("A", "B", "C"))
        assertEquals(0, same.count { it.type != DiffLineType.UNCHANGED })
        assertEquals(3, same.size)

        // Empty left -> all added
        val allAdded = compareEngine.computeLineDiff(emptyList(), listOf("New 1", "New 2"))
        assertEquals(2, allAdded.count { it.type == DiffLineType.ADDED })
        assertEquals(0, allAdded.count { it.type == DiffLineType.REMOVED })

        // Empty right -> all removed
        val allRemoved = compareEngine.computeLineDiff(listOf("Old 1", "Old 2"), emptyList())
        assertEquals(0, allRemoved.count { it.type == DiffLineType.ADDED })
        assertEquals(2, allRemoved.count { it.type == DiffLineType.REMOVED })

        // Multi-hunk edit
        val mixed = compareEngine.computeLineDiff(
            left = listOf("Header", "Clause A", "Shared", "Clause B", "Footer"),
            right = listOf("Header", "Clause A v2", "Shared", "Clause C", "Extra", "Footer")
        )
        assertEquals(3, mixed.count { it.type == DiffLineType.UNCHANGED })
        assertEquals(2, mixed.count { it.type == DiffLineType.REMOVED })
        assertEquals(3, mixed.count { it.type == DiffLineType.ADDED })
    }

    private fun createTestImage(name: String, w: Int, h: Int, bg: Int, fg: Int): File {
        val f = File(tempFolder.root, name)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bg)
        val paint = Paint().apply { color = fg; strokeWidth = 6f }
        canvas.drawRect(w * 0.15f, h * 0.15f, w * 0.85f, h * 0.85f, paint)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return f
    }
}
