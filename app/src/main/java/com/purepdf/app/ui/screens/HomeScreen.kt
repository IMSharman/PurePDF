package com.purepdf.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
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
            QuickShortcut("Merge", Icons.Default.CallMerge, Color(0xFF0284C7), AcrobatToolId.MERGE_PDF),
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Brand Hero Card
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFD92B2B), Color(0xFF991B1B))
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "PurePDF Pro",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.White
                                )
                                Text(
                                    "Complete PDF Suite • 100% On-Device",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.18f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "Offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search your PDFs...", color = Color(0xFF64748B)) },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = Color(0xFF64748B)) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, null, tint = Color(0xFF64748B))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = Color(0xFF0F172A),
                                unfocusedTextColor = Color(0xFF0F172A)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Quick Actions Strip
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shortcuts) { sc ->
                            Column(
                                modifier = Modifier
                                    .width(74.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onLaunchTool(sc.toolId) }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(CircleShape)
                                        .background(sc.color.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = sc.icon,
                                        contentDescription = sc.label,
                                        tint = sc.color,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    sc.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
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
