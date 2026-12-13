package com.purepdf.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.purepdf.app.data.DocumentRepository
import com.purepdf.app.data.PurePdfDatabase
import com.purepdf.app.domain.model.AcrobatToolCatalog
import com.purepdf.app.domain.model.NormRect
import com.purepdf.app.pdf.PdfFillSignEngine
import com.purepdf.app.pdf.PdfTextSearchEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentVaultAndModelsTest {

    private lateinit var context: Context
    private lateinit var db: PurePdfDatabase
    private lateinit var repository: DocumentRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        db = PurePdfDatabase(context)
        repository = DocumentRepository(context, db)
    }

    @Test
    fun starterSamplePdf_containsBookmarksInteractiveAcroFormsAndSensitiveSampleText() = runTest {
        repository.ensureStarterSampleIfEmpty()
        assertEquals(1, repository.documents.value.size)

        val sample = repository.documents.value.first()
        assertEquals("PurePDF_Welcome_Guide.pdf", sample.name)
        assertEquals(2, sample.pageCount)
        assertFalse(sample.isEncrypted)
        assertTrue(sample.file.exists())

        val textEngine = PdfTextSearchEngine()
        val fullText = textEngine.extractAllText(sample.file)
        assertTrue(fullText.contains("PurePDF Pro"))
        assertTrue(fullText.contains("AURORA-2026"))

        val bookmarks = textEngine.readBookmarks(sample.file)
        assertEquals(2, bookmarks.size)

        val formFields = PdfFillSignEngine().readFormFields(sample.file)
        assertEquals(4, formFields.size)
        assertTrue(formFields.any { it.name == "FullName" })
        assertTrue(formFields.any { it.name == "ReviewConfirmed" })
    }

    @Test
    fun documentVaultCrud_starRenameMoveFolderDeleteAndOrphanCleanup() = runTest {
        val sample = repository.createSampleAgreementPdf()
        assertFalse(sample.isStarred)

        // Toggle star
        repository.toggleStar(sample.id)
        assertTrue(repository.getDocumentById(sample.id)!!.isStarred)

        // Rename (auto-appends .pdf)
        repository.renameDocument(sample.id, "Client_Contract_Final")
        assertEquals("Client_Contract_Final.pdf", repository.getDocumentById(sample.id)!!.name)

        // Move folder
        repository.moveToFolder(sample.id, "Work")
        assertEquals("Work", repository.getDocumentById(sample.id)!!.folder)

        // Delete removes both DB row and underlying file
        val filePath = sample.filePath
        repository.deleteDocument(sample.id)
        assertNull(repository.getDocumentById(sample.id))
        assertFalse(File(filePath).exists())

        // Orphan cleanup removes DB record if file disappeared externally
        val doc2 = repository.createSampleAgreementPdf()
        assertTrue(doc2.file.delete())
        repository.refresh()
        assertNull(repository.getDocumentById(doc2.id))
    }

    @Test
    fun signatureVault_savesPersistsAndDeletesPngSignatures() = runTest {
        val bmp = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.BLACK)

        val saved = repository.saveSignatureBitmap(bmp, label = "Work Signature", isInitials = false)
        bmp.recycle()

        assertTrue(File(saved.imagePath).exists())
        assertEquals(1, repository.signatures.value.size)
        assertEquals("Work Signature", repository.signatures.value.first().label)

        repository.deleteSignature(saved.id)
        assertTrue(repository.signatures.value.isEmpty())
        assertFalse(File(saved.imagePath).exists())
    }

    @Test
    fun models_normRectNormalizesAndClampsAndCatalogIsConsistent() {
        val inverted = NormRect(left = 1.4f, top = 0.8f, right = -0.2f, bottom = 0.2f).normalized()
        assertEquals(0f, inverted.left, 0.0001f)
        assertEquals(0.2f, inverted.top, 0.0001f)
        assertEquals(1f, inverted.right, 0.0001f)
        assertEquals(0.8f, inverted.bottom, 0.0001f)

        val ids = AcrobatToolCatalog.allTools.map { it.id }
        assertEquals("Every catalog tool must have a unique ID", ids.size, ids.toSet().size)
        assertTrue("Catalog should expose >= 25 Acrobat Pro tools", ids.size >= 25)
        assertTrue(AcrobatToolCatalog.allTools.all { it.title.isNotBlank() && it.subtitle.isNotBlank() })
    }
}
