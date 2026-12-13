package com.purepdf.app.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.purepdf.app.pdf.PdfPageSizePreset
import com.purepdf.app.ui.components.BusyProgressOverlay
import com.purepdf.app.ui.components.DocumentPickerBottomSheet
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConvertScreen(
    initialMode: String = "to_pdf", // "to_pdf", "text_to_pdf", "from_pdf"
    container: AppContainer,
    onBack: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allDocs by container.documentRepository.documents.collectAsState()

    var selectedTab by remember {
        mutableIntStateOf(
            when (initialMode) {
                "text_to_pdf" -> 1
                "from_pdf" -> 2
                else -> 0
            }
        )
    }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    // Tab 0: Images / DOCX -> PDF
    var pickedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var imagePageSize by remember { mutableStateOf(PdfPageSizePreset.A4) }
    var imagePdfName by remember { mutableStateOf("Photos_Document") }

    // Tab 1: Text / Markdown -> PDF
    var textTitle by remember { mutableStateOf("Meeting Notes") }
    var textBody by remember {
        mutableStateOf(
            "# Executive Summary\n\nWrite or paste any text or Markdown here to generate a crisp, multi-page PDF 100% offline.\n\n## Key Points\n- Supports headings (# and ##)\n- Supports bullet lists\n- Automatic page wrapping & page numbering"
        )
    }

    // Tab 2: Export from PDF -> PNG / JPG / TXT / DOCX
    var exportSourceDoc by remember { mutableStateOf<PdfDocumentItem?>(allDocs.firstOrNull()) }
    var showExportPicker by remember { mutableStateOf(false) }
    var lastExportedInfo by remember { mutableStateOf<Pair<File, String>?>(null) }

    val pickImagesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) pickedImages = uris
    }

    val pickDocxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busyMessage = "Converting Word (.docx) to PDF..."
                try {
                    val out = container.documentRepository.createNewOutputFile("Converted_Word_Doc")
                    container.convertEngine.docxUriToPdf(uri, "Converted Word Document", out)
                    val reg = container.documentRepository.registerPdfFile(out, out.name, "Converted")
                    Toast.makeText(context, "Converted to ${reg.name}!", Toast.LENGTH_LONG).show()
                    onOpenDocument(reg.id)
                } catch (e: Exception) {
                    Toast.makeText(context, "DOCX conversion error: ${e.message}", Toast.LENGTH_LONG).show()
                } finally {
                    busyMessage = null
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = { Text("Create & Convert", fontWeight = FontWeight.Bold) }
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
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Files → PDF") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Text → PDF") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Export PDF") })
                }

                when (selectedTab) {
                    0 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("Images to PDF", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(
                                        value = imagePdfName,
                                        onValueChange = { imagePdfName = it },
                                        label = { Text("Output PDF Name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PdfPageSizePreset.entries.forEach { preset ->
                                            FilterChip(
                                                selected = imagePageSize == preset,
                                                onClick = { imagePageSize = preset },
                                                label = { Text(preset.label) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = { pickImagesLauncher.launch("image/*") },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (pickedImages.isEmpty()) "Pick Photos" else "${pickedImages.size} Picked")
                                        }
                                        Button(
                                            enabled = pickedImages.isNotEmpty(),
                                            onClick = {
                                                scope.launch {
                                                    busyMessage = "Creating PDF from ${pickedImages.size} images..."
                                                    try {
                                                        val out = container.documentRepository.createNewOutputFile(imagePdfName)
                                                        container.convertEngine.imagesToPdf(pickedImages, out, imagePageSize)
                                                        val reg = container.documentRepository.registerPdfFile(out, out.name, "Converted")
                                                        Toast.makeText(context, "Created ${reg.name}!", Toast.LENGTH_LONG).show()
                                                        onOpenDocument(reg.id)
                                                    } catch (e: Exception) {
                                                        Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
                                                    } finally {
                                                        busyMessage = null
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Build PDF") }
                                    }
                                }
                            }

                            ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Word (.docx) to PDF", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Converts Microsoft Word .docx files into clean PDFs 100% locally on your device.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            pickDocxLauncher.launch(
                                                arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Description, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Select .docx File")
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = textTitle,
                                onValueChange = { textTitle = it },
                                label = { Text("Document Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = textBody,
                                onValueChange = { textBody = it },
                                label = { Text("Text or Markdown Content") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Generating PDF..."
                                        try {
                                            val out = container.documentRepository.createNewOutputFile(textTitle.ifBlank { "Document" })
                                            container.convertEngine.textOrMarkdownToPdf(textTitle, textBody, out)
                                            val reg = container.documentRepository.registerPdfFile(out, out.name, "Created")
                                            Toast.makeText(context, "Created ${reg.name}!", Toast.LENGTH_LONG).show()
                                            onOpenDocument(reg.id)
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.PictureAsPdf, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Generate PDF")
                            }
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            ElevatedCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showExportPicker = true },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(exportSourceDoc?.name ?: "Choose PDF to Export", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            exportSourceDoc?.let { "${it.pageCount} pages" } ?: "Tap to pick document",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    Text("Change", color = MaterialTheme.colorScheme.primary)
                                }
                            }

                            ExportOptionCard(
                                title = "Export to Word (.docx)",
                                subtitle = "Creates an editable OOXML Word document offline",
                                icon = Icons.Default.Article,
                                enabled = exportSourceDoc != null
                            ) {
                                val src = exportSourceDoc ?: return@ExportOptionCard
                                scope.launch {
                                    busyMessage = "Exporting PDF to Word (.docx)..."
                                    try {
                                        val out = container.documentRepository.createNewOutputFile(
                                            src.name.removeSuffix(".pdf"),
                                            extension = "docx",
                                            dir = container.documentRepository.exportsDir
                                        )
                                        container.convertEngine.pdfToDocx(src.file, out)
                                        lastExportedInfo = out to "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                        Toast.makeText(context, "Saved ${out.name}", Toast.LENGTH_LONG).show()
                                    } finally {
                                        busyMessage = null
                                    }
                                }
                            }

                            ExportOptionCard(
                                title = "Export to Plain Text (.txt)",
                                subtitle = "Extracts all text across every page cleanly",
                                icon = Icons.Default.TextSnippet,
                                enabled = exportSourceDoc != null
                            ) {
                                val src = exportSourceDoc ?: return@ExportOptionCard
                                scope.launch {
                                    busyMessage = "Extracting text..."
                                    try {
                                        val out = container.documentRepository.createNewOutputFile(
                                            src.name.removeSuffix(".pdf"),
                                            extension = "txt",
                                            dir = container.documentRepository.exportsDir
                                        )
                                        container.convertEngine.pdfToTextFile(src.file, out)
                                        lastExportedInfo = out to "text/plain"
                                        Toast.makeText(context, "Saved ${out.name}", Toast.LENGTH_LONG).show()
                                    } finally {
                                        busyMessage = null
                                    }
                                }
                            }

                            ExportOptionCard(
                                title = "Export Pages to PNG Images",
                                subtitle = "Renders high-resolution PNG images of every page",
                                icon = Icons.Default.Image,
                                enabled = exportSourceDoc != null
                            ) {
                                val src = exportSourceDoc ?: return@ExportOptionCard
                                scope.launch {
                                    busyMessage = "Rendering pages to PNG..."
                                    try {
                                        val files = container.convertEngine.pdfToImages(
                                            pdfFile = src.file,
                                            outputDir = container.documentRepository.exportsDir,
                                            baseName = src.name.removeSuffix(".pdf"),
                                            asPng = true
                                        )
                                        files.firstOrNull()?.let { first ->
                                            lastExportedInfo = first to "image/png"
                                        }
                                        Toast.makeText(context, "Exported ${files.size} PNG images!", Toast.LENGTH_LONG).show()
                                    } finally {
                                        busyMessage = null
                                    }
                                }
                            }

                            lastExportedInfo?.let { (file, mime) ->
                                ElevatedCard(
                                    colors = CardDefaults.elevatedCardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Ready to Share", fontWeight = FontWeight.Bold)
                                            Text(file.name, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Button(onClick = {
                                            val intent = container.documentRepository.createShareIntent(file, mime)
                                            context.startActivity(android.content.Intent.createChooser(intent, "Share Export"))
                                        }) {
                                            Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Share")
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

    if (showExportPicker) {
        DocumentPickerBottomSheet(
            title = "Select PDF to Export",
            documents = allDocs,
            onDismiss = { showExportPicker = false },
            onSelect = { doc ->
                exportSourceDoc = doc
                showExportPicker = false
            },
            onImportNew = onImportPdf
        )
    }
}

@Composable
private fun ExportOptionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}
