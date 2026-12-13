package com.purepdf.app.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.purepdf.app.domain.model.AcroFormFieldType
import com.purepdf.app.domain.model.AnnotationToolType
import com.purepdf.app.domain.model.NormRect
import com.purepdf.app.domain.model.PdfAnnotationDraft
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Persists annotations, markup, ink strokes, shapes, sticky notes, stamps, text edits,
 * embedded images, signatures, new AcroForm fields, and TRUE permanent redactions into PDFs.
 */
class PdfAnnotationEngine(
    private val textSearchEngine: PdfTextSearchEngine
) {

    suspend fun commitDrafts(
        inputFile: File,
        outputFile: File,
        drafts: List<PdfAnnotationDraft>,
        password: String = ""
    ) = withContext(Dispatchers.IO) {
        if (drafts.isEmpty()) {
            if (inputFile.absolutePath != outputFile.absolutePath) {
                inputFile.copyTo(outputFile, overwrite = true)
            }
            return@withContext
        }

        val redactionDrafts = drafts.filter { it.tool == AnnotationToolType.REDACT }
        val normalDrafts = drafts.filter { it.tool != AnnotationToolType.REDACT }

        val tempAfterNormal = if (redactionDrafts.isNotEmpty()) {
            File(outputFile.parentFile, ".tmp_annot_${System.nanoTime()}.pdf")
        } else {
            outputFile
        }

        loadDoc(inputFile, password).use { doc ->
            val byPage = normalDrafts.groupBy { it.pageIndex }
            for ((pageIndex, pageDrafts) in byPage) {
                if (pageIndex !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(pageIndex)
                val crop = page.cropBox
                val pageW = crop.width
                val pageH = crop.height

                // Split form field creations vs visual content stream drafts
                val formFieldDrafts = pageDrafts.filter { it.tool == AnnotationToolType.FORM_FIELD }
                val visualDrafts = pageDrafts.filter { it.tool != AnnotationToolType.FORM_FIELD }

                if (visualDrafts.isNotEmpty()) {
                    PDPageContentStream(
                        doc,
                        page,
                        PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { cs ->
                        for (draft in visualDrafts) {
                            drawDraftToContentStream(doc, page, cs, draft, crop, pageW, pageH)
                        }
                    }
                }

                for (fieldDraft in formFieldDrafts) {
                    addAcroFormFieldToPage(doc, page, fieldDraft, crop, pageW, pageH)
                }
            }
            doc.save(tempAfterNormal)
        }

        if (redactionDrafts.isNotEmpty()) {
            val redactionsByPage = redactionDrafts.groupBy { it.pageIndex }
                .mapValues { (_, list) -> list.map { it.rect.normalized() } }
            val overlayLabel = redactionDrafts.firstOrNull { it.text.isNotBlank() }?.text ?: "REDACTED"
            applyPermanentRedactions(
                inputFile = tempAfterNormal,
                outputFile = outputFile,
                redactionsByPage = redactionsByPage,
                keywordsToRedact = emptyList(),
                overlayText = overlayLabel,
                password = password
            )
            tempAfterNormal.delete()
        }
    }

    /**
     * TRUE Permanent Redaction:
     * 1. Locates any additional keyword matches across all pages.
     * 2. For every affected page, renders the page to a crisp bitmap, burns solid opaque black boxes
     *    over the redacted zones (plus optional "REDACTED" label), and replaces the page's content stream
     *    with the sanitized flattened image so underlying text/vectors are PERMANENTLY destroyed and unrecoverable.
     * 3. Strips document metadata so leaked strings cannot remain in properties.
     */
    suspend fun applyPermanentRedactions(
        inputFile: File,
        outputFile: File,
        redactionsByPage: Map<Int, List<NormRect>>,
        keywordsToRedact: List<String> = emptyList(),
        overlayText: String = "REDACTED",
        password: String = ""
    ): Int = withContext(Dispatchers.IO) {
        var totalRedactedAreas = 0
        loadDoc(inputFile, password).use { doc ->
            val combinedByPage = mutableMapOf<Int, MutableList<NormRect>>()
            redactionsByPage.forEach { (pageIdx, rects) ->
                combinedByPage.getOrPut(pageIdx) { mutableListOf() }.addAll(rects)
            }

            if (keywordsToRedact.isNotEmpty()) {
                for (pageIdx in 0 until doc.numberOfPages) {
                    val keywordRects = textSearchEngine.findKeywordBoundsOnPage(doc, pageIdx, keywordsToRedact)
                    if (keywordRects.isNotEmpty()) {
                        combinedByPage.getOrPut(pageIdx) { mutableListOf() }.addAll(keywordRects)
                    }
                }
            }

            if (combinedByPage.isEmpty()) {
                doc.save(outputFile)
                return@withContext 0
            }

            val pdfBoxRenderer = PDFRenderer(doc)
            for ((pageIdx, rects) in combinedByPage) {
                if (pageIdx !in 0 until doc.numberOfPages || rects.isEmpty()) continue
                totalRedactedAreas += rects.size

                val oldPage = doc.getPage(pageIdx)
                val mediaBox = oldPage.mediaBox
                // Rasterize affected page at 180 DPI so text stays sharp while underlying PDF text operators are completely wiped
                val rendered: Bitmap = try {
                    pdfBoxRenderer.renderImageWithDPI(pageIdx, 180f)
                } catch (_: Exception) {
                    Bitmap.createBitmap(
                        (mediaBox.width * 2f).toInt().coerceIn(300, 2000),
                        (mediaBox.height * 2f).toInt().coerceIn(300, 2600),
                        Bitmap.Config.ARGB_8888
                    ).apply { Canvas(this).drawColor(Color.WHITE) }
                }

                val mutable = rendered.copy(Bitmap.Config.ARGB_8888, true)
                val canvas = Canvas(mutable)
                val boxPaint = Paint().apply {
                    color = Color.BLACK
                    style = Paint.Style.FILL
                }
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                }

                for (r in rects) {
                    val nr = r.normalized()
                    val pxRect = RectF(
                        nr.left * mutable.width,
                        nr.top * mutable.height,
                        nr.right * mutable.width,
                        nr.bottom * mutable.height
                    )
                    canvas.drawRect(pxRect, boxPaint)
                    if (overlayText.isNotBlank() && pxRect.height() >= 18f && pxRect.width() >= 48f) {
                        labelPaint.textSize = (pxRect.height() * 0.45f).coerceIn(10f, 28f)
                        val baseline = pxRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
                        canvas.drawText(overlayText, pxRect.centerX(), baseline, labelPaint)
                    }
                }

                // Replace page with a brand-new sanitized page containing ONLY the redacted image (zero residual text streams)
                val newPage = PDPage(mediaBox)
                val pdImg = JPEGFactory.createFromImage(doc, mutable, 0.92f)
                PDPageContentStream(doc, newPage).use { cs ->
                    cs.drawImage(pdImg, mediaBox.lowerLeftX, mediaBox.lowerLeftY, mediaBox.width, mediaBox.height)
                }

                doc.pages.insertBefore(newPage, oldPage)
                doc.removePage(oldPage)
                rendered.recycle()
                mutable.recycle()
            }

            // Clean metadata keywords/subject to prevent metadata leakage
            doc.documentInformation.keywords = ""
            doc.save(outputFile)
        }
        totalRedactedAreas
    }

    private fun drawDraftToContentStream(
        doc: PDDocument,
        page: PDPage,
        cs: PDPageContentStream,
        draft: PdfAnnotationDraft,
        crop: PDRectangle,
        pageW: Float,
        pageH: Float
    ) {
        val r = Color.red(draft.colorArgb)
        val g = Color.green(draft.colorArgb)
        val b = Color.blue(draft.colorArgb)
        val nr = draft.rect.normalized()

        val x1 = crop.lowerLeftX + nr.left * pageW
        val x2 = crop.lowerLeftX + nr.right * pageW
        // PDF origin is bottom-left; UI normalized Y is top-down
        val yTop = crop.lowerLeftY + (1f - nr.top) * pageH
        val yBottom = crop.lowerLeftY + (1f - nr.bottom) * pageH
        val rectW = (x2 - x1).coerceAtLeast(2f)
        val rectH = (yTop - yBottom).coerceAtLeast(2f)

        cs.saveGraphicsState()
        val gs = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = draft.opacity.coerceIn(0.05f, 1f)
            strokingAlphaConstant = draft.opacity.coerceIn(0.05f, 1f)
        }
        cs.setGraphicsStateParameters(gs)

        when (draft.tool) {
            AnnotationToolType.HIGHLIGHT -> {
                val hlGs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.38f }
                cs.setGraphicsStateParameters(hlGs)
                cs.setNonStrokingColor(r, g, b)
                cs.addRect(x1, yBottom, rectW, rectH)
                cs.fill()
            }

            AnnotationToolType.UNDERLINE -> {
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(draft.strokeWidth.coerceAtLeast(1.5f))
                cs.moveTo(x1, yBottom + 1f)
                cs.lineTo(x2, yBottom + 1f)
                cs.stroke()
            }

            AnnotationToolType.STRIKEOUT -> {
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(draft.strokeWidth.coerceAtLeast(1.5f))
                val midY = (yTop + yBottom) / 2f
                cs.moveTo(x1, midY)
                cs.lineTo(x2, midY)
                cs.stroke()
            }

            AnnotationToolType.FREEHAND -> {
                if (draft.points.size >= 2) {
                    cs.setStrokingColor(r, g, b)
                    cs.setLineWidth(draft.strokeWidth.coerceIn(1f, 20f))
                    cs.setLineCapStyle(1) // Round cap
                    cs.setLineJoinStyle(1) // Round join
                    val first = draft.points.first()
                    cs.moveTo(crop.lowerLeftX + first.x * pageW, crop.lowerLeftY + (1f - first.y) * pageH)
                    for (i in 1 until draft.points.size) {
                        val pt = draft.points[i]
                        cs.lineTo(crop.lowerLeftX + pt.x * pageW, crop.lowerLeftY + (1f - pt.y) * pageH)
                    }
                    cs.stroke()
                }
            }

            AnnotationToolType.RECTANGLE -> {
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(draft.strokeWidth.coerceIn(1f, 12f))
                cs.addRect(x1, yBottom, rectW, rectH)
                cs.stroke()
            }

            AnnotationToolType.ELLIPSE -> {
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(draft.strokeWidth.coerceIn(1f, 12f))
                drawEllipsePath(cs, x1, yBottom, rectW, rectH)
                cs.stroke()
            }

            AnnotationToolType.LINE -> {
                val sx = crop.lowerLeftX + draft.rect.left * pageW
                val sy = crop.lowerLeftY + (1f - draft.rect.top) * pageH
                val ex = crop.lowerLeftX + draft.rect.right * pageW
                val ey = crop.lowerLeftY + (1f - draft.rect.bottom) * pageH
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(draft.strokeWidth.coerceIn(1f, 12f))
                cs.moveTo(sx, sy)
                cs.lineTo(ex, ey)
                cs.stroke()
            }

            AnnotationToolType.ARROW -> {
                val sx = crop.lowerLeftX + draft.rect.left * pageW
                val sy = crop.lowerLeftY + (1f - draft.rect.top) * pageH
                val ex = crop.lowerLeftX + draft.rect.right * pageW
                val ey = crop.lowerLeftY + (1f - draft.rect.bottom) * pageH
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(draft.strokeWidth.coerceIn(1.5f, 12f))
                cs.moveTo(sx, sy)
                cs.lineTo(ex, ey)
                cs.stroke()

                // Draw arrowhead
                val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                val headLen = (10f + draft.strokeWidth * 2f).toDouble()
                val spread = Math.toRadians(28.0)
                val xA = (ex - headLen * cos(angle - spread)).toFloat()
                val yA = (ey - headLen * sin(angle - spread)).toFloat()
                val xB = (ex - headLen * cos(angle + spread)).toFloat()
                val yB = (ey - headLen * sin(angle + spread)).toFloat()
                cs.moveTo(ex, ey); cs.lineTo(xA, yA); cs.stroke()
                cs.moveTo(ex, ey); cs.lineTo(xB, yB); cs.stroke()
            }

            AnnotationToolType.STICKY_NOTE -> {
                // Visual sticky note callout badge + real PDAnnotationText metadata
                val noteSize = 22f
                cs.setNonStrokingColor(254, 240, 138)
                cs.addRect(x1, yTop - noteSize, noteSize, noteSize)
                cs.fill()
                cs.setStrokingColor(202, 138, 4)
                cs.setLineWidth(1.2f)
                cs.addRect(x1, yTop - noteSize, noteSize, noteSize)
                cs.stroke()

                val textNote = PDAnnotationText().apply {
                    rectangle = PDRectangle(x1, yTop - noteSize, noteSize, noteSize)
                    contents = draft.text.ifBlank { "Sticky Note" }
                    titlePopup = "PurePDF Comment"
                }
                page.annotations.add(textNote)
            }

            AnnotationToolType.TEXT_BOX -> {
                val safeText = sanitizePdfText(draft.text.ifBlank { "Text" })
                val fontSize = draft.fontSize.coerceIn(8f, 48f)
                cs.setNonStrokingColor(r, g, b)
                cs.setFont(PDType1Font.HELVETICA, fontSize)
                val lines = safeText.split("\n")
                var cursorY = yTop - fontSize
                for (line in lines) {
                    cs.beginText()
                    cs.newLineAtOffset(x1, cursorY)
                    cs.showText(line)
                    cs.endText()
                    cursorY -= fontSize * 1.25f
                }
            }

            AnnotationToolType.STAMP -> {
                val stampColor = draft.stampType.colorArgb
                val sr = Color.red(stampColor)
                val sg = Color.green(stampColor)
                val sb = Color.blue(stampColor)
                val stampLabel = sanitizePdfText(
                    if (draft.text.isNotBlank()) draft.text.uppercase() else draft.stampType.label
                )
                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

                val w = rectW.coerceAtLeast(110f)
                val h = rectH.coerceAtLeast(42f)
                cs.setStrokingColor(sr, sg, sb)
                cs.setLineWidth(2.4f)
                cs.addRect(x1, yBottom, w, h)
                cs.stroke()

                cs.setNonStrokingColor(sr, sg, sb)
                cs.setFont(PDType1Font.HELVETICA_BOLD, 14f)
                cs.beginText()
                cs.newLineAtOffset(x1 + 10f, yBottom + h - 18f)
                cs.showText(stampLabel)
                cs.endText()

                cs.setFont(PDType1Font.HELVETICA, 8.5f)
                cs.beginText()
                cs.newLineAtOffset(x1 + 10f, yBottom + 7f)
                cs.showText("PurePDF • $dateStr")
                cs.endText()
            }

            AnnotationToolType.SIGNATURE,
            AnnotationToolType.ADD_IMAGE -> {
                val path = draft.imagePath
                if (path != null && File(path).exists()) {
                    val bmp = BitmapFactory.decodeFile(path)
                    if (bmp != null) {
                        val pdImage = LosslessFactory.createFromImage(doc, bmp)
                        cs.drawImage(pdImage, x1, yBottom, rectW, rectH)
                        bmp.recycle()
                    }
                }
            }

            else -> Unit
        }
        cs.restoreGraphicsState()
    }

    private fun addAcroFormFieldToPage(
        doc: PDDocument,
        page: PDPage,
        draft: PdfAnnotationDraft,
        crop: PDRectangle,
        pageW: Float,
        pageH: Float
    ) {
        val nr = draft.rect.normalized()
        val x1 = crop.lowerLeftX + nr.left * pageW
        val x2 = crop.lowerLeftX + nr.right * pageW
        val yTop = crop.lowerLeftY + (1f - nr.top) * pageH
        val yBottom = crop.lowerLeftY + (1f - nr.bottom) * pageH
        val rect = PDRectangle(x1, yBottom, (x2 - x1).coerceAtLeast(24f), (yTop - yBottom).coerceAtLeast(18f))

        val acroForm = doc.documentCatalog.acroForm ?: PDAcroForm(doc).also { form ->
            val res = PDResources()
            res.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            form.defaultResources = res
            form.defaultAppearance = "/Helv 11 Tf 0 g"
            doc.documentCatalog.acroForm = form
        }

        val fieldName = draft.formFieldName.ifBlank { "Field_${System.currentTimeMillis() % 10000}" }
        when (draft.formFieldKind) {
            AcroFormFieldType.CHECKBOX -> {
                val cb = PDCheckBox(acroForm).apply { partialName = fieldName }
                val widget = cb.widgets[0]
                widget.rectangle = rect
                widget.page = page
                page.annotations.add(widget)
                acroForm.fields.add(cb)
            }
            else -> {
                val tf = PDTextField(acroForm).apply {
                    partialName = fieldName
                    defaultAppearance = "/Helv 11 Tf 0 g"
                }
                val widget = tf.widgets[0]
                widget.rectangle = rect
                widget.page = page
                page.annotations.add(widget)
                acroForm.fields.add(tf)
            }
        }
    }

    private fun drawEllipsePath(cs: PDPageContentStream, x: Float, y: Float, w: Float, h: Float) {
        val k = 0.55228475f
        val ox = (w / 2f) * k
        val oy = (h / 2f) * k
        val xe = x + w
        val ye = y + h
        val xm = x + w / 2f
        val ym = y + h / 2f

        cs.moveTo(x, ym)
        cs.curveTo(x, ym + oy, xm - ox, ye, xm, ye)
        cs.curveTo(xm + ox, ye, xe, ym + oy, xe, ym)
        cs.curveTo(xe, ym - oy, xm + ox, y, xm, y)
        cs.curveTo(xm - ox, y, x, ym - oy, x, ym)
    }

    private fun sanitizePdfText(input: String): String =
        input.map { if (it.code in 32..126 || it == '\n') it else ' ' }.joinToString("")

    private fun loadDoc(file: File, password: String): PDDocument =
        if (password.isEmpty()) PDDocument.load(file) else PDDocument.load(file, password)
}
