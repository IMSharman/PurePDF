package com.purepdf.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.pdf.PdfRenderEngine
import com.purepdf.app.ui.components.PdfDocumentRowCard
import com.purepdf.app.ui.components.formatFileSize

private enum class FileSortMode(val label: String) {
    RECENT("Most Recent"),
    NAME("Name (A-Z)"),
    SIZE("Largest First")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    documents: List<PdfDocumentItem>,
    renderEngine: PdfRenderEngine,
    onOpenDocument: (PdfDocumentItem) -> Unit,
    onImportPdf: () -> Unit,
    onCreateFromText: () -> Unit,
    onToggleStar: (PdfDocumentItem) -> Unit,
    onShare: (PdfDocumentItem) -> Unit,
    onDelete: (PdfDocumentItem) -> Unit
) {
    var selectedFolder by remember { mutableStateOf("All") }
    var sortMode by remember { mutableStateOf(FileSortMode.RECENT) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    val folders = remember(documents) {
        val dynamic = documents.map { it.folder }.distinct().sorted()
        listOf("All", "Starred", "Protected") + dynamic.filter { it !in listOf("All", "Starred", "Protected") }
    }

    val displayed = remember(documents, selectedFolder, sortMode) {
        val filtered = when (selectedFolder) {
            "All" -> documents
            "Starred" -> documents.filter { it.isStarred }
            "Protected" -> documents.filter { it.isEncrypted }
            else -> documents.filter { it.folder == selectedFolder }
        }
        when (sortMode) {
            FileSortMode.RECENT -> filtered.sortedByDescending { it.lastOpenedAt }
            FileSortMode.NAME -> filtered.sortedBy { it.name.lowercase() }
            FileSortMode.SIZE -> filtered.sortedByDescending { it.sizeBytes }
        }
    }

    val totalBytes = remember(documents) { documents.sumOf { it.sizeBytes } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Local Vault", fontWeight = FontWeight.Bold)
                        Text(
                            "${documents.size} PDFs • ${formatFileSize(totalBytes)} on device",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onCreateFromText) {
                        Icon(Icons.Default.NoteAdd, contentDescription = "Create PDF")
                    }
                    IconButton(onClick = onImportPdf) {
                        Icon(Icons.Default.UploadFile, contentDescription = "Import PDF")
                    }
                    Box {
                        IconButton(onClick = { sortMenuOpen = true }) {
                            Icon(Icons.Default.Sort, contentDescription = "Sort")
                        }
                        DropdownMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = { sortMenuOpen = false }
                        ) {
                            FileSortMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(mode.label) },
                                    trailingIcon = {
                                        if (sortMode == mode) Icon(Icons.Default.Check, null)
                                    },
                                    onClick = {
                                        sortMode = mode
                                        sortMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(folders) { folder ->
                    FilterChip(
                        selected = selectedFolder == folder,
                        onClick = { selectedFolder = folder },
                        label = { Text(folder) }
                    )
                }
            }

            if (displayed.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("No documents in $selectedFolder", style = MaterialTheme.typography.titleMedium)
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(displayed, key = { it.id }) { doc ->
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
            }
        }
    }
}
