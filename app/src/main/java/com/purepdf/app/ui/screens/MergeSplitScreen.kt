package com.purepdf.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.ui.components.BusyProgressOverlay
import com.purepdf.app.ui.components.DocumentPickerBottomSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergeSplitScreen(
    initialTab: Int = 0, // 0 = Merge, 1 = Split
    container: AppContainer,
    onBack: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allDocs by container.documentRepository.documents.collectAsState()

    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    // Merge state
    var mergeList by remember { mutableStateOf<List<PdfDocumentItem>>(emptyList()) }
    var mergedName by remember { mutableStateOf("Combined_Document") }
    var addBookmarks by remember { mutableStateOf(true) }
    var showMergePicker by remember { mutableStateOf(false) }

    // Split state
    var splitDoc by remember { mutableStateOf<PdfDocumentItem?>(allDocs.firstOrNull()) }
    var showSplitPicker by remember { mutableStateOf(false) }
    var splitByRanges by remember { mutableStateOf(true) }
    var rangeSpec by remember { mutableStateOf("1-1, 2-2") }
    var pagesPerChunk by remember { mutableStateOf("1") }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = { Text("Combine & Split PDFs", fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Merge PDFs") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Split PDF") })
                }

                if (selectedTab == 0) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = mergedName,
                            onValueChange = { mergedName = it },
                            label = { Text("Output Filename") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = addBookmarks, onCheckedChange = { addBookmarks = it })
                            Spacer(Modifier.width(10.dp))
                            Text("Create Table of Contents bookmark for each file")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Files to Combine (${mergeList.size})", style = MaterialTheme.typography.titleMedium)
                            FilledTonalButton(onClick = { showMergePicker = true }) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add PDF")
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(mergeList) { index, item ->
                                ElevatedCard(shape = RoundedCornerShape(12.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${index + 1}.", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                            Text("${item.pageCount} pages", style = MaterialTheme.typography.labelSmall)
                                        }
                                        IconButton(
                                            enabled = index > 0,
                                            onClick = {
                                                val m = mergeList.toMutableList()
                                                val el = m.removeAt(index)
                                                m.add(index - 1, el)
                                                mergeList = m
                                            }
                                        ) { Icon(Icons.Default.KeyboardArrowUp, "Up") }
                                        IconButton(
                                            enabled = index < mergeList.lastIndex,
                                            onClick = {
                                                val m = mergeList.toMutableList()
                                                val el = m.removeAt(index)
                                                m.add(index + 1, el)
                                                mergeList = m
                                            }
                                        ) { Icon(Icons.Default.KeyboardArrowDown, "Down") }
                                        IconButton(onClick = {
                                            mergeList = mergeList.filterIndexed { i, _ -> i != index }
                                        }) { Icon(Icons.Default.Close, "Remove") }
                                    }
                                }
                            }
                        }

                        Button(
                            enabled = mergeList.size >= 2,
                            onClick = {
                                scope.launch {
                                    busyMessage = "Merging ${mergeList.size} PDFs..."
                                    try {
                                        val outFile = container.documentRepository.createNewOutputFile(mergedName)
                                        container.pageOrganizerEngine.mergePdfs(
                                            inputFiles = mergeList.map { it.file },
                                            outputFile = outFile,
                                            createBookmarksPerFile = addBookmarks
                                        )
                                        val created = container.documentRepository.registerPdfFile(outFile, outFile.name, "Merged")
                                        Toast.makeText(context, "Merged into ${created.name}!", Toast.LENGTH_LONG).show()
                                        onOpenDocument(created.id)
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Merge failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    } finally {
                                        busyMessage = null
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Combine ${mergeList.size} PDFs")
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showSplitPicker = true },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(splitDoc?.name ?: "Tap to select a PDF", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        splitDoc?.let { "${it.pageCount} pages" } ?: "Choose source document",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Text("Change", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = splitByRanges,
                                onClick = { splitByRanges = true },
                                label = { Text("Custom Ranges") }
                            )
                            FilterChip(
                                selected = !splitByRanges,
                                onClick = { splitByRanges = false },
                                label = { Text("Every N Pages") }
                            )
                        }

                        if (splitByRanges) {
                            OutlinedTextField(
                                value = rangeSpec,
                                onValueChange = { rangeSpec = it },
                                label = { Text("Page Ranges (e.g. 1-2, 3-5, 6)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            OutlinedTextField(
                                value = pagesPerChunk,
                                onValueChange = { pagesPerChunk = it.filter { c -> c.isDigit() } },
                                label = { Text("Pages per split file") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        Button(
                            enabled = splitDoc != null,
                            onClick = {
                                val target = splitDoc ?: return@Button
                                scope.launch {
                                    busyMessage = "Splitting PDF..."
                                    try {
                                        val base = target.name.removeSuffix(".pdf")
                                        val outFiles = if (splitByRanges) {
                                            container.pageOrganizerEngine.splitPdfByRanges(
                                                target.file,
                                                rangeSpec,
                                                container.documentRepository.documentsDir,
                                                base
                                            )
                                        } else {
                                            container.pageOrganizerEngine.splitPdfEveryNPages(
                                                target.file,
                                                pagesPerChunk.toIntOrNull() ?: 1,
                                                container.documentRepository.documentsDir,
                                                base
                                            )
                                        }
                                        var firstId: String? = null
                                        for (f in outFiles) {
                                            val reg = container.documentRepository.registerPdfFile(f, f.name, "Split")
                                            if (firstId == null) firstId = reg.id
                                        }
                                        Toast.makeText(context, "Created ${outFiles.size} split PDFs!", Toast.LENGTH_LONG).show()
                                        firstId?.let(onOpenDocument)
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Split failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    } finally {
                                        busyMessage = null
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Split PDF Now")
                        }
                    }
                }
            }

            if (busyMessage != null) {
                BusyProgressOverlay(busyMessage!!)
            }
        }
    }

    if (showMergePicker) {
        DocumentPickerBottomSheet(
            title = "Add PDF to Merge",
            documents = allDocs,
            onDismiss = { showMergePicker = false },
            onSelect = { doc ->
                mergeList = mergeList + doc
                showMergePicker = false
            },
            onImportNew = onImportPdf
        )
    }

    if (showSplitPicker) {
        DocumentPickerBottomSheet(
            title = "Select PDF to Split",
            documents = allDocs,
            onDismiss = { showSplitPicker = false },
            onSelect = { doc ->
                splitDoc = doc
                showSplitPicker = false
            },
            onImportNew = onImportPdf
        )
    }
}
