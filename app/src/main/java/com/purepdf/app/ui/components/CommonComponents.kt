package com.purepdf.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.purepdf.app.domain.model.AcrobatToolId
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.pdf.PdfRenderEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

fun formatShortDate(millis: Long): String {
    return SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(millis))
}

fun iconForTool(id: AcrobatToolId): ImageVector = when (id) {
    AcrobatToolId.VIEW_READ -> Icons.Default.Visibility
    AcrobatToolId.ANNOTATE -> Icons.Default.EditNote
    AcrobatToolId.EDIT_TEXT_IMAGE -> Icons.Default.TextFields
    AcrobatToolId.REDACT -> Icons.Default.FormatStrikethrough
    AcrobatToolId.ORGANIZE_PAGES -> Icons.Default.GridView
    AcrobatToolId.MERGE_PDF -> Icons.Default.CallMerge
    AcrobatToolId.SPLIT_PDF -> Icons.Default.CallSplit
    AcrobatToolId.CROP_PAGES -> Icons.Default.Crop
    AcrobatToolId.ROTATE_PAGES -> Icons.Default.RotateRight
    AcrobatToolId.EXTRACT_PAGES -> Icons.Default.ContentCut
    AcrobatToolId.FILL_SIGN -> Icons.Default.Draw
    AcrobatToolId.CREATE_FORM -> Icons.Default.CheckBox
    AcrobatToolId.SIGNATURE_LIBRARY -> Icons.Default.Gesture
    AcrobatToolId.SCAN_DOCUMENT -> Icons.Default.DocumentScanner
    AcrobatToolId.OCR_RECOGNIZE -> Icons.Default.FindInPage
    AcrobatToolId.IMAGES_TO_PDF -> Icons.Default.PhotoLibrary
    AcrobatToolId.TEXT_TO_PDF -> Icons.Default.NoteAdd
    AcrobatToolId.DOCX_TO_PDF -> Icons.Default.Description
    AcrobatToolId.PDF_TO_IMAGES -> Icons.Default.Image
    AcrobatToolId.PDF_TO_TEXT -> Icons.Default.TextSnippet
    AcrobatToolId.PDF_TO_DOCX -> Icons.Default.Article
    AcrobatToolId.COMPRESS_PDF -> Icons.Default.Compress
    AcrobatToolId.PROTECT_PASSWORD -> Icons.Default.Lock
    AcrobatToolId.UNLOCK_PDF -> Icons.Default.LockOpen
    AcrobatToolId.WATERMARK -> Icons.Default.BrandingWatermark
    AcrobatToolId.HEADER_FOOTER_BATES -> Icons.Default.FormatListNumbered
    AcrobatToolId.FLATTEN_PDF -> Icons.Default.LayersClear
    AcrobatToolId.SANITIZE_PDF -> Icons.Default.CleaningServices
    AcrobatToolId.METADATA_PROPERTIES -> Icons.Default.Info
    AcrobatToolId.COMPARE_PDF -> Icons.AutoMirrored.Filled.CompareArrows
}

@Composable
fun PdfDocumentRowCard(
    doc: PdfDocumentItem,
    renderEngine: PdfRenderEngine,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false
) {
    var thumb by remember(doc.filePath, doc.sizeBytes) { mutableStateOf<Bitmap?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(doc.filePath, doc.sizeBytes) {
        if (!doc.isEncrypted) {
            thumb = renderEngine.renderThumbnail(doc.file, pageIndex = 0, widthPx = 180)
        }
    }

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 50.dp, height = 66.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = doc.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (doc.isEncrypted) Icons.Default.Lock else Icons.Default.PictureAsPdf,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                if (doc.isEncrypted) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "Protected",
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (doc.isEncrypted && doc.pageCount == 0) "Protected PDF" else "${doc.pageCount} pages",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("•", color = MaterialTheme.colorScheme.outline)
                    Text(
                        text = formatFileSize(doc.sizeBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${doc.folder} • ${formatShortDate(doc.lastOpenedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onToggleStar) {
                Icon(
                    imageVector = if (doc.isStarred) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = "Star",
                    tint = if (doc.isStarred) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Share PDF") },
                        leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = {
                            menuExpanded = false
                            onShare()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentPickerBottomSheet(
    title: String,
    documents: List<PdfDocumentItem>,
    onDismiss: () -> Unit,
    onSelect: (PdfDocumentItem) -> Unit,
    onImportNew: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = {
                    onDismiss()
                    onImportNew()
                }) {
                    Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import PDF")
                }
            }
            Spacer(Modifier.height(10.dp))
            if (documents.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No PDFs yet. Import a PDF from your device first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(documents, key = { it.id }) { doc ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(doc) },
                            tonalElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (doc.isEncrypted) Icons.Default.Lock else Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(doc.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${doc.pageCount} pages • ${formatFileSize(doc.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BusyProgressOverlay(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(14.dp))
                Text(message, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
