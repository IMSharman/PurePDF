package com.purepdf.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.purepdf.app.domain.model.AcrobatToolId
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.pdf.PdfRenderEngine
import com.purepdf.app.ui.components.PdfDocumentRowCard

private data class QuickShortcut(
    val label: String,
    val icon: ImageVector,
    val color: Color,
    val toolId: AcrobatToolId
)

@Composable
fun HomeScreen(
    documents: List<PdfDocumentItem>,
    renderEngine: PdfRenderEngine,
    onOpenDocument: (PdfDocumentItem) -> Unit,
    onImportPdf: () -> Unit,
    onLaunchTool: (AcrobatToolId) -> Unit,
    onToggleStar: (PdfDocumentItem) -> Unit,
    onShare: (PdfDocumentItem) -> Unit,
    onDelete: (PdfDocumentItem) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showStarredOnly by remember { mutableStateOf(false) }

    val shortcuts = remember {
        listOf(
            QuickShortcut("Scan", Icons.Default.DocumentScanner, Color(0xFF0F766E), AcrobatToolId.SCAN_DOCUMENT),
            QuickShortcut("Merge", Icons.AutoMirrored.Filled.CallMerge, Color(0xFF0284C7), AcrobatToolId.MERGE_PDF),
            QuickShortcut("Fill & Sign", Icons.Default.Draw, Color(0xFF2563EB), AcrobatToolId.FILL_SIGN),
            QuickShortcut("Compress", Icons.Default.Compress, Color(0xFF16A34A), AcrobatToolId.COMPRESS_PDF),
            QuickShortcut("Convert", Icons.Default.SwapHoriz, Color(0xFFEA580C), AcrobatToolId.IMAGES_TO_PDF),
            QuickShortcut("OCR", Icons.Default.FindInPage, Color(0xFF14B8A6), AcrobatToolId.OCR_RECOGNIZE),
            QuickShortcut("Protect", Icons.Default.Lock, Color(0xFF7C3AED), AcrobatToolId.PROTECT_PASSWORD),
            QuickShortcut("Compare", Icons.Default.Difference, Color(0xFF9333EA), AcrobatToolId.COMPARE_PDF)
        )
    }

    val filtered = remember(documents, searchQuery, showStarredOnly) {
        documents.filter { doc ->
            val matchesQuery = searchQuery.isBlank() || doc.name.contains(searchQuery, ignoreCase = true) ||
                doc.folder.contains(searchQuery, ignoreCase = true)
            val matchesStar = !showStarredOnly || doc.isStarred
            matchesQuery && matchesStar
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onImportPdf,
                icon = { Icon(Icons.Default.Add, contentDescription = "Import PDF") },
                text = { Text("Open / Import") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Compact Top Header: Brand Name + Inline Pill Search Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureAsPdf,
                                contentDescription = "PurePDF",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "PurePDF",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search PDFs...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .clickable { searchQuery = "" }
                                )
                            }
                        }
                    }
                }
            }

            // Double-Row Quick Actions Grid (2 rows x 4 columns)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
                    ElevatedCard(
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            shortcuts.chunked(4).forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    rowItems.forEach { sc ->
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { onLaunchTool(sc.toolId) }
                                                .padding(vertical = 6.dp, horizontal = 2.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(46.dp)
                                                    .clip(CircleShape)
                                                    .background(sc.color.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = sc.icon,
                                                    contentDescription = sc.label,
                                                    tint = sc.color,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = sc.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Recent / Starred Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (showStarredOnly) "Starred Documents" else "Recent Documents",
                        style = MaterialTheme.typography.titleLarge
                    )
                    FilterChip(
                        selected = showStarredOnly,
                        onClick = { showStarredOnly = !showStarredOnly },
                        label = { Text("Starred") },
                        leadingIcon = {
                            Icon(
                                if (showStarredOnly) Icons.Default.Star else Icons.Default.StarOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            if (filtered.isEmpty()) {
                item {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("No matching PDFs", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Import a PDF, scan a document with your camera, or create one from text or images.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { doc ->
                    PdfDocumentRowCard(
                        doc = doc,
                        renderEngine = renderEngine,
                        onClick = { onOpenDocument(doc) },
                        onToggleStar = { onToggleStar(doc) },
                        onShare = { onShare(doc) },
                        onDelete = { onDelete(doc) }
                    )
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}
