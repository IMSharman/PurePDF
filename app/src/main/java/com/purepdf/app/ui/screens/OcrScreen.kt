package com.purepdf.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.ui.components.BusyProgressOverlay
import com.purepdf.app.ui.components.DocumentPickerBottomSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrScreen(
    initialDocumentId: String? = null,
    container: AppContainer,
    onBack: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allDocs by container.documentRepository.documents.collectAsState()

    var targetDoc by remember {
        mutableStateOf(
            initialDocumentId?.let { container.documentRepository.getDocumentById(it) } ?: allDocs.firstOrNull()
        )
    }
    var showPicker by remember { mutableStateOf(false) }
    var recognizedText by remember { mutableStateOf("") }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = { Text("Offline OCR & Searchable PDF", fontWeight = FontWeight.Bold) }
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
                ElevatedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPicker = true },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FindInPage, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(targetDoc?.name ?: "Select PDF for OCR", fontWeight = FontWeight.SemiBold)
                            Text("100% On-Device ML Kit Latin Text Recognition", style = MaterialTheme.typography.labelSmall)
                        }
                        Text("Change", color = MaterialTheme.colorScheme.primary)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        enabled = targetDoc != null,
                        onClick = {
                            val doc = targetDoc ?: return@OutlinedButton
                            scope.launch {
                                busyMessage = "Recognizing text offline..."
                                try {
                                    val result = container.scannerOcrEngine.recognizePdf(doc.file)
                                    recognizedText = result.combinedText.ifBlank { "No text detected on rendered pages." }
                                } catch (e: Exception) {
                                    Toast.makeText(context, "OCR error: ${e.message}", Toast.LENGTH_LONG).show()
                                } finally {
                                    busyMessage = null
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.TextSnippet, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Extract Text")
                    }

                    Button(
                        enabled = targetDoc != null,
                        onClick = {
                            val doc = targetDoc ?: return@Button
                            scope.launch {
                                busyMessage = "Embedding invisible OCR text layer..."
                                try {
                                    val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_searchable")
                                    val res = container.scannerOcrEngine.makeExistingPdfSearchable(doc.file, out)
                                    recognizedText = res.combinedText
                                    val reg = container.documentRepository.registerPdfFile(out, out.name, "OCR")
                                    Toast.makeText(context, "Created Searchable PDF: ${reg.name}!", Toast.LENGTH_LONG).show()
                                    onOpenDocument(reg.id)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Searchable PDF error: ${e.message}", Toast.LENGTH_LONG).show()
                                } finally {
                                    busyMessage = null
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Searchable PDF")
                    }
                }

                if (recognizedText.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Recognized Text", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("OCR Text", recognizedText))
                            Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy All")
                        }
                    }

                    Surface(
                        tonalElevation = 2.dp,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        Text(
                            text = recognizedText,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (busyMessage != null) {
                BusyProgressOverlay(busyMessage!!)
            }
        }
    }

    if (showPicker) {
        DocumentPickerBottomSheet(
            title = "Select PDF for OCR",
            documents = allDocs,
            onDismiss = { showPicker = false },
            onSelect = { doc ->
                targetDoc = doc
                showPicker = false
            },
            onImportNew = onImportPdf
        )
    }
}
