package com.purepdf.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.purepdf.app.domain.model.*
import com.purepdf.app.pdf.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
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
    }

    @Test
    fun textSearchAndBookmarks_multiPageExtractionAndNavigation() = runTest {
        val pdf1 = File(tempFolder.root, "p1.pdf")
        val pdf2 = File(tempFolder.root, "p2.pdf")
        convertEngine.textOrMarkdownToPdf("Chapter 1", "Intro mentioning AURORA-2026 target.", pdf1)
        convertEngine.textOrMarkdownToPdf("Chapter 2", "Second page with aurora-2026 summary.", pdf2)

        val merged = File(tempFolder.root, "book.pdf")
        organizerEngine.mergePdfs(listOf(pdf1, pdf2), merged, createBookmarksPerFile = false)

        // Add custom bookmarks
        val withBm1 = File(tempFolder.root, "book_bm1.pdf")
        val withBm2 = File(tempFolder.root, "book_bm2.pdf")
        textSearchEngine.addBookmark(merged, withBm1, "Executive Intro", 0)
        textSearchEngine.addBookmark(withBm1, withBm2, "Final Summary", 1)

        val bookmarks = textSearchEngine.readBookmarks(withBm2)
        assertEquals(2, bookmarks.size)
        assertEquals("Executive Intro", bookmarks[0].title)
        assertEquals(0, bookmarks[0].pageIndex)
        assertEquals("Final Summary", bookmarks[1].title)
        assertEquals(1, bookmarks[1].pageIndex)

        // Case-insensitive search across both pages
        val hits = textSearchEngine.searchText(withBm2, "AURORA-2026")
        assertEquals(2, hits.size)
        assertEquals(0, hits[0].pageIndex)
        assertEquals(1, hits[1].pageIndex)
        assertTrue(hits[0].snippet.contains("AURORA-2026", ignoreCase = true))

        // Blank search returns empty list
        assertTrue(textSearchEngine.searchText(withBm2, "   ").isEmpty())

        // Single-page extraction & out-of-bounds safety
        assertTrue(textSearchEngine.extractPageText(withBm2, 0).contains("Chapter 1"))
        assertTrue(textSearchEngine.extractPageText(withBm2, 1).contains("Chapter 2"))
        assertEquals("", textSearchEngine.extractPageText(withBm2, 99))
    }

    @Test
    fun pageRangeParser_handlesRangesSingletonsClampingAndInvalidTokens() {
        val groups = organizerEngine.parsePageRanges("1-2, 4, 5-3, 99, abc", totalPages = 5)
        assertEquals(listOf(listOf(0, 1), listOf(3), listOf(2, 3, 4)), groups)
    }

    @Test
    fun mergeSplitExtractOrganizeInsertAndCrop_allOperationsWorkEndToEnd() = runTest {
        val pdf1 = File(tempFolder.root, "doc1.pdf")
        val pdf2 = File(tempFolder.root, "doc2.pdf")
        val pdf3 = File(tempFolder.root, "doc3.pdf")
        convertEngine.textOrMarkdownToPdf("Doc One", "Alpha content", pdf1)
        convertEngine.textOrMarkdownToPdf("Doc Two", "Beta content", pdf2)
        convertEngine.textOrMarkdownToPdf("Doc Three", "Gamma content", pdf3)

        // Merge with auto-bookmarks
        val merged = File(tempFolder.root, "merged.pdf")
        organizerEngine.mergePdfs(listOf(pdf1, pdf2, pdf3), merged, createBookmarksPerFile = true)
        PDDocument.load(merged).use { assertEquals(3, it.numberOfPages) }
        assertEquals(3, textSearchEngine.readBookmarks(merged).size)

        // Split by custom ranges
        val rangeSplits = organizerEngine.splitPdfByRanges(merged, "1-2, 3", tempFolder.root, "range_split")
        assertEquals(2, rangeSplits.size)
        PDDocument.load(rangeSplits[0]).use { assertEquals(2, it.numberOfPages) }
        PDDocument.load(rangeSplits[1]).use { assertEquals(1, it.numberOfPages) }

        // Split every N pages
        val chunkSplits = organizerEngine.splitPdfEveryNPages(merged, 2, tempFolder.root, "chunk_split")
        assertEquals(2, chunkSplits.size)
        PDDocument.load(chunkSplits[0]).use { assertEquals(2, it.numberOfPages) }
        PDDocument.load(chunkSplits[1]).use { assertEquals(1, it.numberOfPages) }

        // Extract specific pages
        val extracted = File(tempFolder.root, "extracted.pdf")
        organizerEngine.extractPages(merged, listOf(0, 2), extracted)
        PDDocument.load(extracted).use { assertEquals(2, it.numberOfPages) }
        val extractedText = textSearchEngine.extractAllText(extracted)
        assertTrue(extractedText.contains("Alpha content"))
        assertTrue(extractedText.contains("Gamma content"))
        assertFalse(extractedText.contains("Beta content"))

        // Create a sample image to insert as an Image Page
        val imgFile = createSamplePngFile("insert_photo.png", 320, 240, Color.BLUE)

        // Organize: reorder, rotate, duplicate, delete, insert Blank/Lined/Grid/Image
        val organized = File(tempFolder.root, "organized.pdf")
        val plan = listOf(
            PageThumbnailItem(originalPageIndex = 2, rotationDelta = 90),
            PageThumbnailItem(originalPageIndex = 0, rotationDelta = 180),
            PageThumbnailItem(originalPageIndex = 1, isDeleted = true),
            PageThumbnailItem(originalPageIndex = -1, insertedType = InsertedPageType.BLANK),
            PageThumbnailItem(originalPageIndex = -1, insertedType = InsertedPageType.LINED),
            PageThumbnailItem(originalPageIndex = -1, insertedType = InsertedPageType.GRID),
            PageThumbnailItem(originalPageIndex = -1, insertedType = InsertedPageType.IMAGE, insertedImagePath = imgFile.absolutePath)
        )
        organizerEngine.applyPagePlan(merged, organized, plan)
        PDDocument.load(organized).use { doc ->
            assertEquals(6, doc.numberOfPages)
            assertEquals(90, doc.getPage(0).rotation)
            assertEquals(180, doc.getPage(1).rotation)
        }

        // Crop single target page vs all pages
        val cropped = File(tempFolder.root, "cropped.pdf")
        organizerEngine.cropPages(organized, cropped, CropMargins(10f, 15f, 10f, 15f), targetPages = setOf(0))
        PDDocument.load(cropped).use { doc ->
            assertTrue(doc.getPage(0).cropBox.width < doc.getPage(1).cropBox.width)
            assertTrue(doc.getPage(0).cropBox.height < doc.getPage(1).cropBox.height)
        }
    }

    @Test
    fun pageOrganizer_rejectsInvalidInputsCleanly() = runTest {
        val pdf1 = File(tempFolder.root, "single.pdf")
        convertEngine.textOrMarkdownToPdf("Single", "Body", pdf1)

        var mergeThrew = false
        try {
            organizerEngine.mergePdfs(listOf(pdf1), File(tempFolder.root, "bad_merge.pdf"))
        } catch (_: IllegalArgumentException) {
            mergeThrew = true
        }
        assertTrue("Merging fewer than 2 PDFs must throw", mergeThrew)

        var emptyPlanThrew = false
        try {
            organizerEngine.applyPagePlan(
                pdf1,
                File(tempFolder.root, "bad_plan.pdf"),
                listOf(PageThumbnailItem(originalPageIndex = 0, isDeleted = true))
            )
        } catch (_: IllegalArgumentException) {
            emptyPlanThrew = true
        }
        assertTrue("Deleting all pages must throw", emptyPlanThrew)
    }

    @Test
    fun allAnnotationTypesAndAcroForms_commitFillAndFlattenCleanly() = runTest {
        val base = File(tempFolder.root, "annot_all.pdf")
        convertEngine.textOrMarkdownToPdf("Agreement", "Review every clause and sign below.", base)

        val sigPng = createSamplePngFile("sig.png", 240, 80, Color.DKGRAY)
        val photoPng = createSamplePngFile("photo.png", 200, 200, Color.GREEN)

        val drafts = listOf(
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.HIGHLIGHT, rect = NormRect(0.1f, 0.15f, 0.6f, 0.19f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.UNDERLINE, rect = NormRect(0.1f, 0.22f, 0.5f, 0.24f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.STRIKEOUT, rect = NormRect(0.1f, 0.26f, 0.5f, 0.28f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.FREEHAND, points = listOf(NormPoint(0.1f, 0.3f), NormPoint(0.25f, 0.35f), NormPoint(0.4f, 0.31f))),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.RECTANGLE, rect = NormRect(0.55f, 0.25f, 0.85f, 0.35f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.ELLIPSE, rect = NormRect(0.55f, 0.38f, 0.85f, 0.46f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.LINE, rect = NormRect(0.1f, 0.42f, 0.45f, 0.42f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.ARROW, rect = NormRect(0.1f, 0.46f, 0.45f, 0.50f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.STICKY_NOTE, rect = NormRect(0.8f, 0.15f, 0.85f, 0.2f), text = "Verified with team"),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.TEXT_BOX, rect = NormRect(0.1f, 0.52f, 0.5f, 0.58f), text = "Added Executive Note"),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.STAMP, stampType = StampType.CONFIDENTIAL, rect = NormRect(0.55f, 0.52f, 0.85f, 0.60f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.SIGNATURE, imagePath = sigPng.absolutePath, rect = NormRect(0.1f, 0.62f, 0.45f, 0.70f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.ADD_IMAGE, imagePath = photoPng.absolutePath, rect = NormRect(0.55f, 0.62f, 0.80f, 0.72f)),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.FORM_FIELD, rect = NormRect(0.1f, 0.75f, 0.5f, 0.80f), formFieldName = "SignerName", formFieldKind = AcroFormFieldType.TEXT),
            PdfAnnotationDraft(pageIndex = 0, tool = AnnotationToolType.FORM_FIELD, rect = NormRect(0.1f, 0.83f, 0.14f, 0.87f), formFieldName = "TermsAccepted", formFieldKind = AcroFormFieldType.CHECKBOX)
        )

        val annotated = File(tempFolder.root, "annotated_all.pdf")
        annotationEngine.commitDrafts(base, annotated, drafts)

        // Verify text box & stamp text are written into PDF content
        val extractedText = textSearchEngine.extractAllText(annotated)
        assertTrue(extractedText.contains("Added Executive Note"))
        assertTrue(extractedText.contains("CONFIDENTIAL"))

        // Verify sticky note annotation exists
        PDDocument.load(annotated).use { doc ->
            assertTrue(doc.getPage(0).annotations.isNotEmpty())
        }

        // Verify AcroForm fields read, fill, and flatten
        val fields = fillSignEngine.readFormFields(annotated)
        assertEquals(2, fields.size)

        val filled = File(tempFolder.root, "filled_all.pdf")
        val updated = fields.map { f ->
            if (f.type == AcroFormFieldType.TEXT) f.copy(value = "Sam Patel") else f.copy(isChecked = true)
        }
        fillSignEngine.saveFormFields(annotated, filled, updated, flattenAfterSave = false)

        val reread = fillSignEngine.readFormFields(filled)
        assertEquals("Sam Patel", reread.first { it.name == "SignerName" }.value)
        assertTrue(reread.first { it.name == "TermsAccepted" }.isChecked)

        // Flatten locks annotations and form fields
        val flattened = File(tempFolder.root, "flattened_all.pdf")
        securityEngine.flattenDocument(filled, flattened)
        PDDocument.load(flattened).use { doc ->
            assertEquals(1, doc.numberOfPages)
            for (annot in doc.getPage(0).annotations) {
                assertTrue(annot.isLocked)
                assertTrue(annot.isReadOnly)
            }
        }
    }

    @Test
    fun permanentRedaction_irreversiblyScrubsUnderlyingTextAndMetadata() = runTest {
        val sensitive = File(tempFolder.root, "sensitive.pdf")
        convertEngine.textOrMarkdownToPdf(
            title = "HR Confidential",
            body = "Employee SSN: 999-88-7766\nProject Code: TOPSECRET-42\nPublic note: Approved.",
            outputFile = sensitive
        )
        // Tag metadata keywords to verify redaction cleans them too
        val tagged = File(tempFolder.root, "sensitive_tagged.pdf")
        securityEngine.updateMetadata(sensitive, tagged, PdfMetadata(title = "HR", keywords = "TOPSECRET-42"))
        assertTrue(textSearchEngine.extractAllText(tagged).contains("TOPSECRET-42"))

        // Redact keywords permanently
        val redacted = File(tempFolder.root, "redacted.pdf")
        val count = annotationEngine.applyPermanentRedactions(
            inputFile = tagged,
            outputFile = redacted,
            redactionsByPage = emptyMap(),
            keywordsToRedact = listOf("999-88-7766", "TOPSECRET-42"),
            overlayText = "REDACTED"
        )
        assertEquals(2, count)

        // Underlying text streams on redacted page MUST be completely gone (unrecoverable via text extraction!)
        val postRedactText = textSearchEngine.extractAllText(redacted)
        assertFalse("Redacted SSN must not be extractable", postRedactText.contains("999-88-7766"))
        assertFalse("Redacted project code must not be extractable", postRedactText.contains("TOPSECRET-42"))
        assertEquals("", securityEngine.readMetadata(redacted).keywords)
        PDDocument.load(redacted).use { assertEquals(1, it.numberOfPages) }
    }

    @Test
    fun compressionEngine_reducesSizeOfImageHeavyPdf() = runTest {
        // Build a PDF with an uncompressed lossless noisy/gradient 1200x1200 bitmap
        val heavyPdf = File(tempFolder.root, "heavy.pdf")
        val bmp = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        for (y in 0 until 1200 step 12) {
            paint.color = Color.rgb((y * 7) % 255, (y * 13) % 255, (y * 29) % 255)
            canvas.drawRect(0f, y.toFloat(), 1200f, (y + 12).toFloat(), paint)
        }
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val pdImg = LosslessFactory.createFromImage(doc, bmp)
            PDPageContentStream(doc, page).use { cs ->
                cs.drawImage(pdImg, 20f, 20f, 550f, 550f)
            }
            doc.save(heavyPdf)
        }
        bmp.recycle()

        val compressedOut = File(tempFolder.root, "compressed_extreme.pdf")
        val result = securityEngine.compressPdf(heavyPdf, compressedOut, CompressionPreset.EXTREME)

        assertTrue(result.outputFile.exists())
        assertTrue("Expected compressed PDF (${result.compressedBytes}) <= original (${result.originalBytes})",
            result.compressedBytes <= result.originalBytes)
        PDDocument.load(compressedOut).use { assertEquals(1, it.numberOfPages) }
    }

    @Test
    fun aes256EncryptionPermissionsUnlockWatermarkBatesAndSanitize_workEndToEnd() = runTest {
        val base = File(tempFolder.root, "sec_base.pdf")
        convertEngine.textOrMarkdownToPdf("Board Memo", "Confidential merger timeline.", base)

        // Watermark (diagonal + tiled) + Headers/Footers/Bates
        val marked = File(tempFolder.root, "marked.pdf")
        securityEngine.applyWatermark(base, marked, WatermarkConfig(text = "CONFIDENTIAL", isTiled = true))
        val bates = File(tempFolder.root, "bates.pdf")
        securityEngine.applyHeadersFootersAndBates(
            marked,
            bates,
            HeaderFooterConfig(
                headerLeft = "ACME Legal",
                footerLeft = "Exhibit {page} of {total}",
                footerCenter = "",
                batesPrefix = "CASE-",
                batesDigits = 5
            )
        )
        val batesText = textSearchEngine.extractAllText(bates)
        assertTrue(batesText.contains("ACME Legal"))
        assertTrue(batesText.contains("Exhibit 1 of 1"))
        assertTrue(batesText.contains("CASE-00001"))

        // Encrypt AES-256 with restricted permissions
        val encrypted = File(tempFolder.root, "encrypted.pdf")
        securityEngine.encryptPdf(
            bates,
            encrypted,
            SecurityConfig(
                userPassword = "user123",
                ownerPassword = "owner456",
                allowPrint = true,
                allowModify = false,
                allowCopy = false,
                allowAnnotate = true,
                allowFillForms = true
            )
        )

        // Opening without password MUST fail
        var threwNoPwd = false
        try {
            PDDocument.load(encrypted).use { }
        } catch (_: InvalidPasswordException) {
            threwNoPwd = true
        }
        assertTrue("Encrypted PDF must reject empty password", threwNoPwd)

        // Opening with user password enforces granular permissions
        PDDocument.load(encrypted, "user123").use { doc ->
            assertTrue(doc.isEncrypted)
            val perms = doc.currentAccessPermission
            assertTrue(perms.canPrint())
            assertFalse(perms.canModify())
            assertFalse(perms.canExtractContent())
            assertTrue(perms.canModifyAnnotations())
            assertTrue(perms.canFillInForm())
        }

        // Wrong password on unlock MUST fail
        var threwWrongPwd = false
        try {
            securityEngine.unlockPdf(encrypted, File(tempFolder.root, "wrong.pdf"), "wrongpass")
        } catch (_: InvalidPasswordException) {
            threwWrongPwd = true
        }
        assertTrue("Unlock with wrong password must throw", threwWrongPwd)

        // Unlock with owner/user password succeeds
        val unlocked = File(tempFolder.root, "unlocked.pdf")
        securityEngine.unlockPdf(encrypted, unlocked, "owner456")
        PDDocument.load(unlocked).use { doc ->
            assertFalse(doc.isEncrypted)
            assertEquals(1, doc.numberOfPages)
        }

        // Metadata read/write & Sanitize
        val metaUpdated = File(tempFolder.root, "meta.pdf")
        securityEngine.updateMetadata(
            unlocked,
            metaUpdated,
            PdfMetadata(title = "Top Secret", author = "Jane Doe", subject = "M&A", keywords = "internal")
        )
        val readMeta = securityEngine.readMetadata(metaUpdated)
        assertEquals("Top Secret", readMeta.title)
        assertEquals("Jane Doe", readMeta.author)
        assertEquals("M&A", readMeta.subject)

        val sanitized = File(tempFolder.root, "sanitized.pdf")
        securityEngine.sanitizeDocument(metaUpdated, sanitized)
        val cleanMeta = securityEngine.readMetadata(sanitized)
        assertEquals("", cleanMeta.title)
        assertEquals("", cleanMeta.author)
        assertEquals("", cleanMeta.keywords)
    }

    private fun createSamplePngFile(name: String, w: Int, h: Int, color: Int): File {
        val f = File(tempFolder.root, name)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return f
    }
}
