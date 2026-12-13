package com.purepdf.app

import android.content.Context
import com.purepdf.app.data.DocumentRepository
import com.purepdf.app.data.PurePdfDatabase
import com.purepdf.app.pdf.PdfAnnotationEngine
import com.purepdf.app.pdf.PdfCompareEngine
import com.purepdf.app.pdf.PdfConvertEngine
import com.purepdf.app.pdf.PdfFillSignEngine
import com.purepdf.app.pdf.PdfPageOrganizerEngine
import com.purepdf.app.pdf.PdfRenderEngine
import com.purepdf.app.pdf.PdfScannerOcrEngine
import com.purepdf.app.pdf.PdfSecurityOptimizeEngine
import com.purepdf.app.pdf.PdfTextSearchEngine

/**
 * Lightweight dependency container providing all on-device repositories and PDF engines.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database = PurePdfDatabase(appContext)
    val documentRepository = DocumentRepository(appContext, database)

    val renderEngine = PdfRenderEngine(appContext)
    val textSearchEngine = PdfTextSearchEngine()
    val annotationEngine = PdfAnnotationEngine(textSearchEngine)
    val pageOrganizerEngine = PdfPageOrganizerEngine()
    val fillSignEngine = PdfFillSignEngine()
    val securityOptimizeEngine = PdfSecurityOptimizeEngine()
    val convertEngine = PdfConvertEngine(appContext, renderEngine, textSearchEngine)
    val compareEngine = PdfCompareEngine(textSearchEngine, renderEngine)
    val scannerOcrEngine = PdfScannerOcrEngine(renderEngine)
}
