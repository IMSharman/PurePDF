# PurePDF — Native Android All-in-One PDF Studio

**PurePDF** is a **100% on-device, offline-first** native Android app built with **Kotlin** and **Jetpack Compose (Material 3)** delivering the complete Adobe Acrobat Pro toolkit directly on your phone — with zero cloud uploads and complete privacy.

## Features

- **Read & Navigate**: Native `PdfRenderer` engine with pinch-to-zoom, Continuous / Single Page / Reflow Reading modes, Day / Night (inverted) / Sepia themes, full-text search with coordinate highlights, and interactive Bookmarks / Outline editor.
- **Comment & Annotate**: Highlight, Underline, Strikeout, Freehand Ink Drawing, Shapes (Rectangle, Oval, Line, Arrow), Sticky Notes, Styled Text Boxes, Rubber Stamps (`APPROVED`, `CONFIDENTIAL`, `DRAFT`, `FINAL`, `REVIEWED`, `VOID`, `URGENT`, custom), Undo/Redo, and direct PDF saving.
- **Edit & Permanent Redact**: Embed text blocks and gallery images onto pages; **true permanent redaction** (drag-select boxes or whole-document keyword redaction that permanently scrubs underlying PDF text streams so redacted content is unrecoverable).
- **Fill & Sign + Form Creator**: Auto-detects interactive AcroForm fields (`Text`, `Checkbox`, `Radio`, `Dropdown`), lets you fill and optionally flatten them, create new interactive form fields on any page, and build a reusable **Signature Studio** (drawn, typed, or image-imported signatures & initials).
- **Organize Pages**: Visual thumbnail grid with Reorder, Rotate, Duplicate, Delete, Extract selected pages, Insert Blank / Lined / Grid / Image pages, Crop page margins, **Combine / Merge PDFs** (with auto-bookmarks), and **Split PDF** (by custom ranges or fixed page intervals).
- **Camera Scanner & Offline OCR**: Live **CameraX** document scanner + gallery import, 4-corner perspective warp, filters (`Original`, `Magic Color`, `B&W Doc`, `Grayscale`, `Whiteboard`), and **100% offline ML Kit OCR** that extracts text and creates **Searchable PDFs** with invisible selectable text layers.
- **Create & Convert (Offline)**:
  - **To PDF**: Images → PDF, Text/Markdown → PDF, Word (`.docx`) → PDF
  - **From PDF**: PDF → PNG/JPEG Images, PDF → Plain Text (`.txt`), PDF → Word (`.docx`)
- **Protect & Optimize**: AES-256 password encryption with granular permissions (Print, Modify, Copy, Annotate, Fill Forms), Unlock PDF, PDF Compression with before/after size metrics, Watermark Studio (diagonal or tiled), Headers/Footers & Bates Numbering, Flatten PDF, Sanitize Hidden Data, and Metadata Properties editor.
- **Compare Two PDFs**: Line-by-line LCS Text Diff (`+Added` / `-Removed`) plus pixel-level **Visual Diff Heatmap Overlay** highlighting exact visual changes.

## Build & Install

Requires JDK 17+ and Android SDK (API 35).

```bash
# Run all unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug
```

The installable APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
