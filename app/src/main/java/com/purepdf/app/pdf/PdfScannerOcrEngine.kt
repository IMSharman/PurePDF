package com.purepdf.app.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.purepdf.app.domain.model.NormPoint
import com.purepdf.app.domain.model.NormRect
import com.purepdf.app.domain.model.OcrDocumentResult
import com.purepdf.app.domain.model.OcrLineBox
import com.purepdf.app.domain.model.OcrPageResult
import com.purepdf.app.domain.model.ScanFilter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot

/**
 * On-Device Camera Scanner Enhancement + Offline ML Kit OCR + Searchable PDF Generator.
 * Embeds invisible selectable OCR text layers (RenderingMode.NEITHER) aligned to exact
 * bounding boxes just like Adobe Acrobat Pro's "Recognize Text (OCR)".
 */
class PdfScannerOcrEngine(
    private val renderEngine: PdfRenderEngine
) {
    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /**
     * Applies 4-point perspective warp (Matrix.setPolyToPoly), rotation, and document filter.
     */
    suspend fun processScanImage(
        sourceFile: File,
        outputFile: File,
        corners: List<NormPoint>,
        filter: ScanFilter,
        rotationDeg: Int = 0
    ): File = withContext(Dispatchers.IO) {
        val raw = BitmapFactory.decodeFile(sourceFile.absolutePath)
            ?: error("Unable to load scanned image.")

        val warped = if (corners.size == 4) {
            warpPerspective(raw, corners)
        } else {
            raw
        }

        val rotated = if (rotationDeg % 360 != 0) {
            val m = Matrix().apply { postRotate(rotationDeg.toFloat()) }
            Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, m, true)
        } else {
            warped
        }

        val filtered = applyScanFilter(rotated, filter)
        FileOutputStream(outputFile).use { fos ->
            filtered.compress(Bitmap.CompressFormat.JPEG, 90, fos)
        }

        if (filtered !== rotated) filtered.recycle()
        if (rotated !== warped) rotated.recycle()
        if (warped !== raw) warped.recycle()
        raw.recycle()
        outputFile
    }

    private fun warpPerspective(src: Bitmap, corners: List<NormPoint>): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val tl = corners[0]; val tr = corners[1]; val br = corners[2]; val bl = corners[3]

        val topW = hypot((tr.x - tl.x) * w, (tr.y - tl.y) * h)
        val botW = hypot((br.x - bl.x) * w, (br.y - bl.y) * h)
        val leftH = hypot((bl.x - tl.x) * w, (bl.y - tl.y) * h)
        val rightH = hypot((br.x - tr.x) * w, (br.y - tr.y) * h)

        val dstW = maxOf(topW, botW).toInt().coerceIn(300, 2200)
        val dstH = maxOf(leftH, rightH).toInt().coerceIn(300, 3000)

        val srcPts = floatArrayOf(
            tl.x * w, tl.y * h,
            tr.x * w, tr.y * h,
            br.x * w, br.y * h,
            bl.x * w, bl.y * h
        )
        val dstPts = floatArrayOf(
            0f, 0f,
            dstW.toFloat(), 0f,
            dstW.toFloat(), dstH.toFloat(),
            0f, dstH.toFloat()
        )

        val matrix = Matrix()
        matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)

        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun applyScanFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val cm = when (filter) {
            ScanFilter.ORIGINAL -> ColorMatrix()
            ScanFilter.MAGIC_COLOR -> {
                // Boost contrast & vibrance, brighten paper background
                val contrast = 1.32f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 16f
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            ScanFilter.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
            ScanFilter.HIGH_CONTRAST_BW -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val c = 2.6f
                val t = (-0.5f * c + 0.5f) * 255f + 22f
                val boost = ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                gray.postConcat(boost)
                gray
            }
            ScanFilter.WHITEBOARD -> {
                val c = 1.55f
                val t = (-0.5f * c + 0.5f) * 255f + 34f
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * Runs 100% offline ML Kit OCR on a Bitmap and returns structured text + line bounding boxes.
     */
    suspend fun recognizeBitmap(bitmap: Bitmap, pageIndex: Int = 0): OcrPageResult =
        withContext(Dispatchers.IO) {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = textRecognizer.process(image).await()
            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val h = bitmap.height.toFloat().coerceAtLeast(1f)

            val lines = mutableListOf<OcrLineBox>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox
                    val norm = if (box != null) {
                        NormRect(
                            left = (box.left / w).coerceIn(0f, 1f),
                            top = (box.top / h).coerceIn(0f, 1f),
                            right = (box.right / w).coerceIn(0f, 1f),
                            bottom = (box.bottom / h).coerceIn(0f, 1f)
                        ).normalized()
                    } else {
                        NormRect(0.05f, 0.05f, 0.95f, 0.1f)
                    }
                    lines += OcrLineBox(text = line.text, normRect = norm)
                }
            }
            OcrPageResult(
                pageIndex = pageIndex,
                fullText = result.text.trim(),
                lines = lines
            )
        }

    /**
     * Runs offline OCR across every page of an existing PDF.
     */
    suspend fun recognizePdf(pdfFile: File, password: String = ""): OcrDocumentResult =
        withContext(Dispatchers.IO) {
            val pageCount = renderEngine.getPageCount(pdfFile, password)
            val pageResults = mutableListOf<OcrPageResult>()
            for (i in 0 until pageCount) {
                val bmp = renderEngine.renderPage(pdfFile, i, targetWidthPx = 1400, password = password)
                    ?: continue
                pageResults += recognizeBitmap(bmp, i)
            }
            val combined = pageResults.joinToString("\n\n") {
                "--- Page ${it.pageIndex + 1} ---\n${it.fullText}"
            }
            OcrDocumentResult(pages = pageResults, combinedText = combined)
        }

    /**
     * Builds a multi-page PDF from scanned images and embeds an invisible searchable OCR text
     * layer aligned to each recognized line's exact coordinates.
     */
    suspend fun buildSearchablePdfFromImages(
        imageFiles: List<File>,
        outputFile: File,
        enableOcrLayer: Boolean = true
    ): File = withContext(Dispatchers.IO) {
        require(imageFiles.isNotEmpty()) { "Capture at least one scan page." }
        PDDocument().use { doc ->
            doc.documentInformation.creator = "PurePDF Scanner & OCR"
            for ((idx, file) in imageFiles.withIndex()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: continue
                val pageRect = PDRectangle.A4
                val page = PDPage(pageRect)
                doc.addPage(page)

                val ocrLines = if (enableOcrLayer) {
                    try {
                        recognizeBitmap(bmp, idx).lines
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }

                val pdImage = JPEGFactory.createFromImage(doc, bmp, 0.88f)
                val scale = minOf(pageRect.width / bmp.width.toFloat(), pageRect.height / bmp.height.toFloat())
                val drawW = bmp.width * scale
                val drawH = bmp.height * scale
                val ox = (pageRect.width - drawW) / 2f
                val oy = (pageRect.height - drawH) / 2f

                PDPageContentStream(doc, page).use { cs ->
                    // 1. Draw the crisp scanned page image
                    cs.drawImage(pdImage, ox, oy, drawW, drawH)

                    // 2. Embed invisible selectable OCR text aligned to exact bounding boxes
                    if (ocrLines.isNotEmpty()) {
                        embedInvisibleOcrLayer(cs, ocrLines, ox, oy, drawW, drawH)
                    }
                }
                bmp.recycle()
            }
            doc.save(outputFile)
        }
        outputFile
    }

    /**
     * Adds an invisible searchable OCR text layer on top of any existing scanned PDF.
     */
    suspend fun makeExistingPdfSearchable(
        inputFile: File,
        outputFile: File,
        password: String = ""
    ): OcrDocumentResult = withContext(Dispatchers.IO) {
        val ocrResult = recognizePdf(inputFile, password)
        val doc = if (password.isEmpty()) PDDocument.load(inputFile) else PDDocument.load(inputFile, password)
        doc.use { pdDoc ->
            for (pageOcr in ocrResult.pages) {
                if (pageOcr.pageIndex !in 0 until pdDoc.numberOfPages || pageOcr.lines.isEmpty()) continue
                val page = pdDoc.getPage(pageOcr.pageIndex)
                val box = page.cropBox ?: page.mediaBox
                PDPageContentStream(
                    pdDoc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    embedInvisibleOcrLayer(
                        cs = cs,
                        lines = pageOcr.lines,
                        originX = box.lowerLeftX,
                        originY = box.lowerLeftY,
                        drawWidth = box.width,
                        drawHeight = box.height
                    )
                }
            }
            pdDoc.save(outputFile)
        }
        ocrResult
    }

    private fun embedInvisibleOcrLayer(
        cs: PDPageContentStream,
        lines: List<OcrLineBox>,
        originX: Float,
        originY: Float,
        drawWidth: Float,
        drawHeight: Float
    ) {
        val font = PDType1Font.HELVETICA
        cs.saveGraphicsState()
        cs.setRenderingMode(RenderingMode.NEITHER) // Invisible, selectable & searchable!
        for (line in lines) {
            val clean = line.text.map { if (it.code in 32..126) it else ' ' }.joinToString("").trim()
            if (clean.isEmpty()) continue
            val r = line.normRect
            val boxH = (r.height * drawHeight).coerceIn(6f, 48f)
            val boxW = (r.width * drawWidth).coerceAtLeast(10f)
            val fontSize = (boxH * 0.85f).coerceIn(6f, 42f)
            val naturalW = (font.getStringWidth(clean) / 1000f) * fontSize
            val hScale = if (naturalW > 0f) ((boxW / naturalW) * 100f).coerceIn(30f, 250f) else 100f

            val pdfX = originX + r.left * drawWidth
            val pdfY = originY + (1f - r.bottom) * drawHeight
            cs.beginText()
            cs.setFont(font, fontSize)
            cs.setHorizontalScaling(hScale)
            cs.newLineAtOffset(pdfX, pdfY)
            cs.showText(clean)
            cs.endText()
        }
        cs.restoreGraphicsState()
    }
}
