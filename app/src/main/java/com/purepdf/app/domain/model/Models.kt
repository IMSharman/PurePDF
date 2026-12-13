package com.purepdf.app.domain.model

import java.io.File
import java.util.UUID

data class PdfDocumentItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val filePath: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val isEncrypted: Boolean = false,
    val isStarred: Boolean = false,
    val folder: String = "General",
    val createdAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis()
) {
    val file: File get() = File(filePath)
}

data class PdfMetadata(
    val title: String = "",
    val author: String = "",
    val subject: String = "",
    val keywords: String = "",
    val creator: String = "",
    val producer: String = "",
    val pdfVersion: String = "1.7",
    val pageCount: Int = 0,
    val fileSizeBytes: Long = 0L,
    val isEncrypted: Boolean = false,
    val firstPageWidthPts: Float = 612f,
    val firstPageHeightPts: Float = 792f
)

data class PdfBookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val pageIndex: Int,
    val level: Int = 0
)

enum class ReadingMode(val label: String) {
    CONTINUOUS_VERTICAL("Continuous"),
    SINGLE_PAGE("Single Page"),
    REFLOW_TEXT("Reflow Text")
}

enum class ReadingTheme(val label: String) {
    LIGHT("Day"),
    DARK_NIGHT("Night"),
    SEPIA("Sepia")
}

data class NormPoint(
    val x: Float,
    val y: Float
)

data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.001f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.001f)

    fun normalized(): NormRect = NormRect(
        left = minOf(left, right).coerceIn(0f, 1f),
        top = minOf(top, bottom).coerceIn(0f, 1f),
        right = maxOf(left, right).coerceIn(0f, 1f),
        bottom = maxOf(top, bottom).coerceIn(0f, 1f)
    )
}

enum class AnnotationToolType(val label: String) {
    NONE("Browse"),
    HIGHLIGHT("Highlight"),
    UNDERLINE("Underline"),
    STRIKEOUT("Strikeout"),
    FREEHAND("Draw"),
    RECTANGLE("Box"),
    ELLIPSE("Oval"),
    LINE("Line"),
    ARROW("Arrow"),
    STICKY_NOTE("Note"),
    TEXT_BOX("Text"),
    STAMP("Stamp"),
    SIGNATURE("Sign"),
    ADD_IMAGE("Image"),
    REDACT("Redact"),
    FORM_FIELD("Add Field")
}

enum class StampType(val label: String, val colorArgb: Int) {
    APPROVED("APPROVED", 0xFF1B8A4B.toInt()),
    CONFIDENTIAL("CONFIDENTIAL", 0xFFD92B2B.toInt()),
    DRAFT("DRAFT", 0xFF2563EB.toInt()),
    FINAL("FINAL", 0xFF0F766E.toInt()),
    REVIEWED("REVIEWED", 0xFF7C3AED.toInt()),
    VOID("VOID", 0xFF991B1B.toInt()),
    URGENT("URGENT", 0xFFEA580C.toInt()),
    CUSTOM("CUSTOM", 0xFF334155.toInt())
}

data class PdfAnnotationDraft(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int,
    val tool: AnnotationToolType,
    val colorArgb: Int = 0xFFFFEB3B.toInt(),
    val strokeWidth: Float = 3f,
    val opacity: Float = 0.85f,
    val rect: NormRect = NormRect(0.2f, 0.2f, 0.5f, 0.25f),
    val points: List<NormPoint> = emptyList(),
    val text: String = "",
    val stampType: StampType = StampType.APPROVED,
    val imagePath: String? = null,
    val fontSize: Float = 14f,
    val formFieldName: String = "",
    val formFieldKind: AcroFormFieldType = AcroFormFieldType.TEXT
)

data class SavedSignature(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val isInitials: Boolean = false,
    val imagePath: String,
    val createdAt: Long = System.currentTimeMillis()
)

enum class AcroFormFieldType(val label: String) {
    TEXT("Text Field"),
    CHECKBOX("Checkbox"),
    RADIO("Radio Button"),
    DROPDOWN("Dropdown"),
    SIGNATURE("Signature Field")
}

data class AcroFormFieldItem(
    val name: String,
    val label: String,
    val type: AcroFormFieldType,
    val value: String = "",
    val isChecked: Boolean = false,
    val options: List<String> = emptyList(),
    val isReadOnly: Boolean = false,
    val pageIndex: Int = 0
)

data class TextSearchHit(
    val pageIndex: Int,
    val snippet: String,
    val matchIndexOnPage: Int,
    val bounds: NormRect? = null
)

data class PageThumbnailItem(
    val originalPageIndex: Int,
    val rotationDelta: Int = 0,
    val isDeleted: Boolean = false,
    val insertedType: InsertedPageType? = null,
    val insertedImagePath: String? = null
)

enum class InsertedPageType(val label: String) {
    BLANK("Blank Page"),
    LINED("Lined Paper"),
    GRID("Grid Paper"),
    IMAGE("Image Page")
}

data class CropMargins(
    val leftPercent: Float = 0f,
    val topPercent: Float = 0f,
    val rightPercent: Float = 0f,
    val bottomPercent: Float = 0f
)

data class WatermarkConfig(
    val text: String = "CONFIDENTIAL",
    val fontSize: Float = 52f,
    val colorArgb: Int = 0xFFD92B2B.toInt(),
    val opacity: Float = 0.25f,
    val rotationDeg: Float = 45f,
    val isTiled: Boolean = false,
    val pageRange: String = "" // blank = all pages
)

data class HeaderFooterConfig(
    val headerLeft: String = "",
    val headerCenter: String = "",
    val headerRight: String = "",
    val footerLeft: String = "",
    val footerCenter: String = "Page {page} of {total}",
    val footerRight: String = "",
    val fontSize: Float = 10f,
    val marginPts: Float = 28f,
    val startPageNumber: Int = 1,
    val batesPrefix: String = "",
    val batesDigits: Int = 6
)

data class SecurityConfig(
    val userPassword: String = "",
    val ownerPassword: String = "",
    val allowPrint: Boolean = true,
    val allowModify: Boolean = false,
    val allowCopy: Boolean = false,
    val allowAnnotate: Boolean = true,
    val allowFillForms: Boolean = true
)

enum class CompressionPreset(
    val label: String,
    val description: String,
    val jpegQuality: Int,
    val maxImageDimension: Int
) {
    EXTREME("Maximum Compression", "Smallest file size, ideal for email & messaging", 45, 1000),
    BALANCED("Balanced (Recommended)", "Crisp text with optimized embedded images", 72, 1600),
    HIGH_QUALITY("High Quality", "Minimal visual loss, light optimization", 88, 2400)
}

data class CompressionResult(
    val outputFile: File,
    val originalBytes: Long,
    val compressedBytes: Long
) {
    val savedBytes: Long get() = (originalBytes - compressedBytes).coerceAtLeast(0L)
    val savedPercent: Int
        get() = if (originalBytes > 0) ((savedBytes * 100.0) / originalBytes).toInt() else 0
}

enum class ScanFilter(val label: String) {
    ORIGINAL("Original"),
    MAGIC_COLOR("Magic Color"),
    HIGH_CONTRAST_BW("B&W Doc"),
    GRAYSCALE("Grayscale"),
    WHITEBOARD("Whiteboard")
}

data class ScanPageItem(
    val id: String = UUID.randomUUID().toString(),
    val sourcePath: String,
    val processedPath: String,
    val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val rotationDeg: Int = 0,
    val corners: List<NormPoint> = listOf(
        NormPoint(0.05f, 0.05f),
        NormPoint(0.95f, 0.05f),
        NormPoint(0.95f, 0.95f),
        NormPoint(0.05f, 0.95f)
    )
)

enum class DiffLineType { UNCHANGED, ADDED, REMOVED }

data class TextDiffLine(
    val type: DiffLineType,
    val text: String,
    val leftLineNum: Int? = null,
    val rightLineNum: Int? = null
)

data class PageDiffSummary(
    val pageNumber: Int,
    val addedCount: Int,
    val removedCount: Int,
    val visualDiffPercent: Float,
    val lines: List<TextDiffLine>
)

data class PdfCompareResult(
    val leftName: String,
    val rightName: String,
    val leftPageCount: Int,
    val rightPageCount: Int,
    val totalAddedLines: Int,
    val totalRemovedLines: Int,
    val pages: List<PageDiffSummary>
)

data class OcrLineBox(
    val text: String,
    val normRect: NormRect
)

data class OcrPageResult(
    val pageIndex: Int,
    val fullText: String,
    val lines: List<OcrLineBox>
)

data class OcrDocumentResult(
    val pages: List<OcrPageResult>,
    val combinedText: String
)

enum class ToolCategory(val title: String) {
    EDIT_ANNOTATE("Edit & Annotate"),
    ORGANIZE("Organize Pages"),
    FILL_SIGN("Fill & Sign"),
    SCAN_OCR("Scan & OCR"),
    CONVERT("Convert & Create"),
    PROTECT_OPTIMIZE("Protect & Optimize"),
    COMPARE_INSPECT("Compare & Inspect")
}

enum class AcrobatToolId {
    VIEW_READ,
    ANNOTATE,
    EDIT_TEXT_IMAGE,
    REDACT,
    ORGANIZE_PAGES,
    MERGE_PDF,
    SPLIT_PDF,
    CROP_PAGES,
    ROTATE_PAGES,
    EXTRACT_PAGES,
    FILL_SIGN,
    CREATE_FORM,
    SIGNATURE_LIBRARY,
    SCAN_DOCUMENT,
    OCR_RECOGNIZE,
    IMAGES_TO_PDF,
    TEXT_TO_PDF,
    DOCX_TO_PDF,
    PDF_TO_IMAGES,
    PDF_TO_TEXT,
    PDF_TO_DOCX,
    COMPRESS_PDF,
    PROTECT_PASSWORD,
    UNLOCK_PDF,
    WATERMARK,
    HEADER_FOOTER_BATES,
    FLATTEN_PDF,
    SANITIZE_PDF,
    METADATA_PROPERTIES,
    COMPARE_PDF
}

data class AcrobatToolItem(
    val id: AcrobatToolId,
    val title: String,
    val subtitle: String,
    val category: ToolCategory,
    val accentColorHex: Long
)

object AcrobatToolCatalog {
    val allTools: List<AcrobatToolItem> = listOf(
        // Edit & Annotate
        AcrobatToolItem(AcrobatToolId.ANNOTATE, "Comment & Annotate", "Highlight, draw, sticky notes, shapes & stamps", ToolCategory.EDIT_ANNOTATE, 0xFFE11D48),
        AcrobatToolItem(AcrobatToolId.EDIT_TEXT_IMAGE, "Edit PDF", "Add styled text blocks & embed images", ToolCategory.EDIT_ANNOTATE, 0xFFDC2626),
        AcrobatToolItem(AcrobatToolId.REDACT, "Redact Permanently", "Permanently scrub & black-out sensitive info", ToolCategory.EDIT_ANNOTATE, 0xFF1E293B),
        AcrobatToolItem(AcrobatToolId.WATERMARK, "Add Watermark", "Diagonal or tiled custom text watermarks", ToolCategory.EDIT_ANNOTATE, 0xFF7C3AED),
        AcrobatToolItem(AcrobatToolId.HEADER_FOOTER_BATES, "Headers, Footers & Bates", "Page numbers, dates & Bates stamps", ToolCategory.EDIT_ANNOTATE, 0xFF4F46E5),

        // Organize Pages
        AcrobatToolItem(AcrobatToolId.ORGANIZE_PAGES, "Organize Pages", "Reorder, rotate, delete, duplicate & insert", ToolCategory.ORGANIZE, 0xFF0284C7),
        AcrobatToolItem(AcrobatToolId.MERGE_PDF, "Combine / Merge PDFs", "Merge multiple PDFs into one document", ToolCategory.ORGANIZE, 0xFF0369A1),
        AcrobatToolItem(AcrobatToolId.SPLIT_PDF, "Split PDF", "Split by page ranges or fixed page chunks", ToolCategory.ORGANIZE, 0xFF0891B2),
        AcrobatToolItem(AcrobatToolId.CROP_PAGES, "Crop Pages", "Trim margins across single or all pages", ToolCategory.ORGANIZE, 0xFF0D9488),
        AcrobatToolItem(AcrobatToolId.EXTRACT_PAGES, "Extract Pages", "Save selected pages into a new PDF", ToolCategory.ORGANIZE, 0xFF059669),

        // Fill & Sign
        AcrobatToolItem(AcrobatToolId.FILL_SIGN, "Fill & Sign", "Fill AcroForms, place signatures, initials & dates", ToolCategory.FILL_SIGN, 0xFF2563EB),
        AcrobatToolItem(AcrobatToolId.CREATE_FORM, "Prepare Form", "Add interactive text, checkbox & signature fields", ToolCategory.FILL_SIGN, 0xFF1D4ED8),
        AcrobatToolItem(AcrobatToolId.SIGNATURE_LIBRARY, "My Signatures", "Create & manage drawn, typed & image signatures", ToolCategory.FILL_SIGN, 0xFF3B82F6),

        // Scan & OCR
        AcrobatToolItem(AcrobatToolId.SCAN_DOCUMENT, "Scan to PDF", "Camera scanner with perspective crop & filters", ToolCategory.SCAN_OCR, 0xFF0F766E),
        AcrobatToolItem(AcrobatToolId.OCR_RECOGNIZE, "OCR & Searchable PDF", "Offline text recognition & invisible OCR layer", ToolCategory.SCAN_OCR, 0xFF14B8A6),

        // Convert & Create
        AcrobatToolItem(AcrobatToolId.IMAGES_TO_PDF, "Images to PDF", "Turn photos & gallery images into a PDF", ToolCategory.CONVERT, 0xFFEA580C),
        AcrobatToolItem(AcrobatToolId.TEXT_TO_PDF, "Create PDF from Text", "Write or paste Markdown/Text into a clean PDF", ToolCategory.CONVERT, 0xFFD97706),
        AcrobatToolItem(AcrobatToolId.DOCX_TO_PDF, "Word (.docx) to PDF", "Convert .docx documents offline on-device", ToolCategory.CONVERT, 0xFF2563EB),
        AcrobatToolItem(AcrobatToolId.PDF_TO_IMAGES, "Export PDF to Images", "Save PDF pages as high-DPI PNG or JPEG", ToolCategory.CONVERT, 0xFFC2410C),
        AcrobatToolItem(AcrobatToolId.PDF_TO_TEXT, "Export PDF to Text", "Extract clean plain text (.txt) from any PDF", ToolCategory.CONVERT, 0xFFB45309),
        AcrobatToolItem(AcrobatToolId.PDF_TO_DOCX, "Export PDF to Word", "Convert PDF text into editable .docx file", ToolCategory.CONVERT, 0xFF1D4ED8),

        // Protect & Optimize
        AcrobatToolItem(AcrobatToolId.COMPRESS_PDF, "Compress & Optimize", "Shrink PDF size with smart image recompression", ToolCategory.PROTECT_OPTIMIZE, 0xFF16A34A),
        AcrobatToolItem(AcrobatToolId.PROTECT_PASSWORD, "Protect with Password", "AES-256 encryption & granular permissions", ToolCategory.PROTECT_OPTIMIZE, 0xFF15803D),
        AcrobatToolItem(AcrobatToolId.UNLOCK_PDF, "Unlock PDF", "Remove password protection from owned PDFs", ToolCategory.PROTECT_OPTIMIZE, 0xFF047857),
        AcrobatToolItem(AcrobatToolId.FLATTEN_PDF, "Flatten Forms & Markup", "Lock all form fields & annotations permanently", ToolCategory.PROTECT_OPTIMIZE, 0xFF475569),
        AcrobatToolItem(AcrobatToolId.SANITIZE_PDF, "Sanitize Document", "Strip hidden metadata, comments & form data", ToolCategory.PROTECT_OPTIMIZE, 0xFF334155),

        // Compare & Inspect
        AcrobatToolItem(AcrobatToolId.COMPARE_PDF, "Compare Two PDFs", "Side-by-side visual diff & line-by-line text diff", ToolCategory.COMPARE_INSPECT, 0xFF9333EA),
        AcrobatToolItem(AcrobatToolId.METADATA_PROPERTIES, "Document Properties", "Inspect & edit PDF title, author & keywords", ToolCategory.COMPARE_INSPECT, 0xFF64748B)
    )
}
