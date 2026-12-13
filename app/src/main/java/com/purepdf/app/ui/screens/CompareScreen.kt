package com.purepdf.app.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.DiffLineType
import com.purepdf.app.domain.model.PdfCompareResult
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.ui.components.BusyProgressOverlay
import com.purepdf.app.ui.components.DocumentPickerBottomSheet
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onImportPdf: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allDocs by container.documentRepository.documents.collectAsState()

    var leftDoc by remember { mutableStateOf<PdfDocumentItem?>(allDocs.getOrNull(0)) }
    var rightDoc by remember { mutableStateOf<PdfDocumentItem?>(allDocs.getOrNull(1) ?: allDocs.getOrNull(0)) }
    var pickingSide by remember { mutableStateOf<String?>(null) }

    var compareResult by remember { mutableStateOf<PdfCompareResult?>(null) }
    var viewTab by remember { mutableIntStateOf(0) } // 0 = Text Diff, 1 = Visual Diff
    var activePageIdx by remember { mutableIntStateOf(0) }
    var visualBitmaps by remember { mutableStateOf<Triple<Bitmap?, Bitmap?, Bitmap?>?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(compareResult, viewTab, activePageIdx) {
        val l = leftDoc
        val r = rightDoc
        if (compareResult != null && viewTab == 1 && l != null && r != null) {
            visualBitmaps = container.compareEngine.renderVisualDiffOverlay(l.file, r.file, activePageIdx)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = { Text("Compare Two PDFs", fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CompareDocSlot("Original (A)", leftDoc, Modifier.weight(1f)) { pickingSide = "left" }
                    CompareDocSlot("Revised (B)", rightDoc, Modifier.weight(1f)) { pickingSide = "right" }
                }

                Button(
                    enabled = leftDoc != null && rightDoc != null,
                    onClick = {
                        val l = leftDoc ?: return@Button
                        val r = rightDoc ?: return@Button
                        scope.launch {
                            busyMessage = "Comparing text & visual layouts..."
                            try {
                                activePageIdx = 0
                                compareResult = container.compareEngine.comparePdfs(l.file, l.name, r.file, r.name)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Compare failed: ${e.message}", Toast.LENGTH_LONG).show()
                            } finally {
                                busyMessage = null
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Compare, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Run Comparison")
                }

                val res = compareResult
                if (res != null) {
                    // Summary strip
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = {}, label = { Text("+${res.totalAddedLines} added", color = Color(0xFF15803D)) })
                        AssistChip(onClick = {}, label = { Text("-${res.totalRemovedLines} removed", color = Color(0xFFB91C1C)) })
                        AssistChip(onClick = {}, label = { Text("${res.pages.size} pages") })
                    }

                    TabRow(selectedTabIndex = viewTab) {
                        Tab(selected = viewTab == 0, onClick = { viewTab = 0 }, text = { Text("Text Diff") })
                        Tab(selected = viewTab == 1, onClick = { viewTab = 1 }, text = { Text("Visual Overlay") })
                    }

                    // Page selector
                    if (res.pages.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(enabled = activePageIdx > 0, onClick = { activePageIdx-- }) { Text("Prev Page") }
                            val pInfo = res.pages.getOrNull(activePageIdx)
                            Text(
                                "Page ${activePageIdx + 1} (${String.format(Locale.US, "%.1f", pInfo?.visualDiffPercent ?: 0f)}% visual diff)",
                                style = MaterialTheme.typography.labelLarge
                            )
                            OutlinedButton(enabled = activePageIdx < res.pages.lastIndex, onClick = { activePageIdx++ }) { Text("Next Page") }
                        }
                    }

                    if (viewTab == 0) {
                        val pageSummary = res.pages.getOrNull(activePageIdx)
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(pageSummary?.lines ?: emptyList()) { line ->
                                val bg = when (line.type) {
                                    DiffLineType.ADDED -> Color(0xFFDCFCE7)
                                    DiffLineType.REMOVED -> Color(0xFFFEE2E2)
                                    DiffLineType.UNCHANGED -> Color.Transparent
                                }
                                val prefix = when (line.type) {
                                    DiffLineType.ADDED -> "+ "
                                    DiffLineType.REMOVED -> "- "
                                    DiffLineType.UNCHANGED -> "  "
                                }
                                val fg = when (line.type) {
                                    DiffLineType.ADDED -> Color(0xFF14532D)
                                    DiffLineType.REMOVED -> Color(0xFF7F1D1D)
                                    DiffLineType.UNCHANGED -> MaterialTheme.colorScheme.onSurface
                                }
                                Text(
                                    text = "$prefix${line.text}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = fg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    } else {
                        val bmps = visualBitmaps
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                Text("Crimson pixels highlight exact visual differences:", style = MaterialTheme.typography.labelLarge)
                            }
                            item {
                                bmps?.third?.let { overlay ->
                                    Image(
                                        bitmap = overlay.asImageBitmap(),
                                        contentDescription = "Visual diff heatmap",
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                } ?: Text("Rendering visual diff...")
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    bmps?.first?.let { lb ->
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Original (A)", style = MaterialTheme.typography.labelSmall)
                                            Image(bitmap = lb.asImageBitmap(), contentDescription = "A", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                    bmps?.second?.let { rb ->
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Revised (B)", style = MaterialTheme.typography.labelSmall)
                                            Image(bitmap = rb.asImageBitmap(), contentDescription = "B", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (busyMessage != null) {
                BusyProgressOverlay(busyMessage!!)
            }
        }
    }

    if (pickingSide != null) {
        DocumentPickerBottomSheet(
            title = if (pickingSide == "left") "Select Original PDF (A)" else "Select Revised PDF (B)",
            documents = allDocs,
            onDismiss = { pickingSide = null },
            onSelect = { doc ->
                if (pickingSide == "left") leftDoc = doc else rightDoc = doc
                pickingSide = null
            },
            onImportNew = onImportPdf
        )
    }
}

@Composable
private fun CompareDocSlot(
    label: String,
    doc: PdfDocumentItem?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = doc?.name ?: "Tap to choose",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
