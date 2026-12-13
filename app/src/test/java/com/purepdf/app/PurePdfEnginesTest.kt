package com.purepdf.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.purepdf.app.domain.model.*
import com.purepdf.app.pdf.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PurePdfEnginesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var renderEngine: PdfRenderEngine
    private lateinit var textSearchEngine: PdfTextSearchEngine
    private lateinit var annotationEngine: PdfAnnotationEngine
    private lateinit var organizerEngine: PdfPageOrganizerEngine
    private lateinit var fillSignEngine: PdfFillSignEngine
    private lateinit var securityEngine: PdfSecurityOptimizeEngine
    private lateinit var convertEngine: PdfConvertEngine
    private lateinit var compareEngine: PdfCompareEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        renderEngine = PdfRenderEngine(context)
        textSearchEngine = PdfTextSearchEngine()
        annotationEngine = PdfAnnotationEngine(textSearchEngine)
        organizerEngine = PdfPageOrganizerEngine()
        fillSignEngine = PdfFillSignEngine()
        securityEngine = PdfSecurityOptimizeEngine()
        convertEngine = PdfConvertEngine(context, renderEngine, textSearchEngine)
        compareEngine = PdfCompareEngine(textSearchEngine, renderEngine)
    }

    @Test
    fun textToPdf_extractAndSearchText_worksOffline() = runTest {
        val pdf = File(tempFolder.root, "notes.pdf")
        convertEngine.textOrMarkdownToPdf(
            title = "Quarterly Report",
            body = "# Highlights\nRevenue reached record levels.\n- Secret Code: AURORA-2026\n- Offline PDF verified",
            outputFile = pdf
        )

        assertTrue(pdf.exists() && pdf.length() > 500)
        val extracted = textSearchEngine.extractAllText(pdf)
        assertTrue(extracted.contains("Quarterly Report"))
        assertTrue(extracted.contains("AURORA-2026"))

        val hits = textSearchEngine.searchText(pdf, "aurora-2026")
        assertEquals(1, hits.size)
        assertEquals(0, hits.first().pageIndex)
    }

    @Test
    fun mergeSplitOrganizeAndCropPages_preserveIntegrity() = runTest {
        val pdf1 = File(tempFolder.root, "doc1.pdf")
        val pdf2 = File(tempFolder.root, "doc2.pdf")
        convertEngine.textOrMarkdownToPdf("Doc One", "First document content", pdf1)
        convertEngine.textOrMarkdownToPdf("Doc Two", "Second document content", pdf2)

        val merged = File(tempFolder.root, "merged.pdf")
        organizerEngine.mergePdfs(listOf(pdf1, pdf2), merged, createBookmarksPerFile = true)

        PDDocument.load(merged).use { doc ->
            assertEquals(2, doc.numberOfPages)
        }
        val bookmarks = textSearchEngine.readBookmarks(merged)
        assertEquals(2, bookmarks.size)
        assertEquals(0, bookmarks[0].pageIndex)
        assertEquals(1, bookmarks[1].pageIndex)

        // Split into 1-page parts
        val splitFiles = organizerEngine.splitPdfEveryNPages(merged, 1, tempFolder.root, "split")
        assertEquals(2, splitFiles.size)

        // Reorder, rotate, insert lined page
        val organized = File(tempFolder.root, "organized.pdf")
        val plan = listOf(
            PageThumbnailItem(originalPageIndex = 1, rotationDelta = 90),
            PageThumbnailItem(originalPageIndex = 0),
            PageThumbnailItem(originalPageIndex = -1, insertedType = InsertedPageType.LINED)
        )
        organizerEngine.applyPagePlan(merged, organized, plan)
        PDDocument.load(organized).use { doc ->
            assertEquals(3, doc.numberOfPages)
            assertEquals(90, doc.getPage(0).rotation)
        }

        // Crop pages
        val cropped = File(tempFolder.root, "cropped.pdf")
        organizerEngine.cropPages(organized, cropped, CropMargins(10f, 10f, 10f, 10f))
        PDDocument.load(cropped).use { doc ->
            assertTrue(doc.getPage(0).cropBox.width < 550f)
        }
    }

    @Test
    fun annotationsFormsAndFlatten_persistCleanly() = runTest {
        val base = File(tempFolder.root, "annot_base.pdf")
        convertEngine.textOrMarkdownToPdf("Contract", "Please review and sign below.", base)

        val annotated = File(tempFolder.root, "annotated.pdf")
        val drafts = listOf(
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.HIGHLIGHT, rect = NormRect(0.1f, 0.2f, 0.5f, 0.24f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.FREEHAND, points = listOf(NormPoint(0.1f, 0.4f), NormPoint(0.3f, 0.45f), NormPoint(0.5f, 0.4f))),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.STICKY_NOTE, rect = NormRect(0.7f, 0.2f, 0.75f, 0.25f), text = "Approved by legal"),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.STAMP, stampType = StampType.APPROVED, rect = NormRect(0.5f, 0.6f, 0.8f, 0.68f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.FORM_FIELD, rect = NormRect(0.1f, 0.7f, 0.5f, 0.75f), formFieldName = "SignerName", formFieldKind = AcroFormFieldType.TEXT),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.FORM_FIELD, rect = NormRect(0.1f, 0.8f, 0.14f, 0.84f), formFieldName = "Agreed", formFieldKind = AcroFormFieldType.CHECKBOX)
        )
        annotationEngine.commitDrafts(base, annotated, drafts)

        val fields = fillSignEngine.readFormFields(annotated)
        assertEquals(2, fields.size)

        val filled = File(tempFolder.root, "filled.pdf")
        val updated = fields.map { f ->
            if (f.type == AcroFormFieldType.TEXT) f.copy(value = "Alex Rivera") else f.copy(isChecked = true)
        }
        fillSignEngine.saveFormFields(annotated, filled, updated, flattenAfterSave = false)

        val reread = fillSignEngine.readFormFields(filled)
        assertEquals("Alex Rivera", reread.first { it.name == "SignerName" }.value)
        assertTrue(reread.first { it.name == "Agreed" }.isChecked)
    }

    @Test
    fun aes256EncryptionUnlockWatermarkBatesAndSanitize_workEndToEnd() = runTest {
        val base = File(tempFolder.root, "sec_base.pdf")
        convertEngine.textOrMarkdownToPdf("Board Memo", "Confidential merger timeline.", base)

        // Watermark + Bates
        val marked = File(tempFolder.root, "marked.pdf")
        securityEngine.applyWatermark(base, marked, WatermarkConfig(text = "CONFIDENTIAL", isTiled = true))
        val bates = File(tempFolder.root, "bates.pdf")
        securityEngine.applyHeadersFootersAndBates(marked, bates, HeaderFooterConfig(batesPrefix = "CASE-", batesDigits = 5))
        val batesText = textSearchEngine.extractAllText(bates)
        assertTrue(batesText.contains("CASE-00001"))

        // Encrypt AES-256
        val encrypted = File(tempFolder.root, "encrypted.pdf")
        securityEngine.encryptPdf(
            bates,
            encrypted,
            SecurityConfig(userPassword = "secret123", ownerPassword = "owner456", allowCopy = false)
        )

        // Opening without password MUST fail with InvalidPasswordException
        var threwInvalidPwd = false
        try {
            PDDocument.load(encrypted).use { }
        } catch (_: InvalidPasswordException) {
            threwInvalidPwd = true
        }
        assertTrue("Encrypted PDF must require password", threwInvalidPwd)

        // Unlock with valid password
        val unlocked = File(tempFolder.root, "unlocked.pdf")
        securityEngine.unlockPdf(encrypted, unlocked, "secret123")
        PDDocument.load(unlocked).use { doc ->
            assertFalse(doc.isEncrypted)
            assertEquals(1, doc.numberOfPages)
        }

        // Metadata update & Sanitize
        val metaUpdated = File(tempFolder.root, "meta.pdf")
        securityEngine.updateMetadata(unlocked, metaUpdated, PdfMetadata(title = "Top Secret", author = "Jane Doe"))
        assertEquals("Jane Doe", securityEngine.readMetadata(metaUpdated).author)

        val sanitized = File(tempFolder.root, "sanitized.pdf")
        securityEngine.sanitizeDocument(metaUpdated, sanitized)
        assertEquals("", securityEngine.readMetadata(sanitized).author)
    }

    @Test
    fun pdfToDocxAndBackToPdf_roundTripSucceedsOffline() = runTest {
        val srcPdf = File(tempFolder.root, "roundtrip_src.pdf")
        convertEngine.textOrMarkdownToPdf("Policy Update", "All employees must complete security onboarding.", srcPdf)

        val docxFile = File(tempFolder.root, "exported.docx")
        convertEngine.pdfToDocx(srcPdf, docxFile)
        assertTrue(docxFile.exists() && docxFile.length() > 300)

        val restoredPdf = File(tempFolder.root, "restored.pdf")
        convertEngine.docxFileToPdf(docxFile, restoredPdf)
        val extracted = textSearchEngine.extractAllText(restoredPdf)
        assertTrue(extracted.contains("security onboarding"))
    }

    @Test
    fun lineDiffAlgorithm_accuratelyDetectsAddedAndRemovedLines() {
        val diff = compareEngine.computeLineDiff(
            left = listOf("Clause 1: Payment due in 30 days", "Clause 2: Standard terms", "Clause 3: Legacy note"),
            right = listOf("Clause 1: Payment due in 15 days", "Clause 2: Standard terms", "Clause 4: New addendum")
        )
        assertEquals(2, diff.count { it.type == DiffLineType.ADDED })
        assertEquals(2, diff.count { it.type == DiffLineType.REMOVED })
        assertEquals(1, diff.count { it.type == DiffLineType.UNCHANGED })
    }
}
