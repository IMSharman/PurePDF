package com.purepdf.app.ui.screens

import android.widget.Toast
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.*
import com.purepdf.app.ui.components.BusyProgressOverlay
import com.purepdf.app.ui.components.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtectOptimizeScreen(
    documentId: String,
    initialSection: String = "compress", // compress, protect, unlock, watermark, header, sanitize, metadata
    container: AppContainer,
    onBack: () -> Unit,
    onOpenDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val doc = remember(documentId) { container.documentRepository.getDocumentById(documentId) }

    val sections = listOf("compress", "protect", "watermark", "header", "sanitize", "metadata")
    val sectionTitles = listOf("Compress", "Protect", "Watermark", "Headers/Bates", "Flatten", "Properties")
    var selectedTab by remember {
        mutableIntStateOf(
            when (initialSection) {
                "protect", "unlock" -> 1
                "watermark" -> 2
                "header" -> 3
                "sanitize", "flatten" -> 4
                "metadata" -> 5
                else -> 0
            }
        )
    }

    var busyMessage by remember { mutableStateOf<String?>(null) }

    // Compress state
    var compressionPreset by remember { mutableStateOf(CompressionPreset.BALANCED) }
    var lastCompression by remember { mutableStateOf<CompressionResult?>(null) }

    // Protect / Unlock state
    var userPwd by remember { mutableStateOf("") }
    var ownerPwd by remember { mutableStateOf("") }
    var allowPrint by remember { mutableStateOf(true) }
    var allowModify by remember { mutableStateOf(false) }
    var allowCopy by remember { mutableStateOf(false) }
    var allowAnnotate by remember { mutableStateOf(true) }
    var allowFillForms by remember { mutableStateOf(true) }
    var unlockPwd by remember { mutableStateOf("") }

    // Watermark state
    var wmText by remember { mutableStateOf("CONFIDENTIAL") }
    var wmFontSize by remember { mutableFloatStateOf(52f) }
    var wmOpacity by remember { mutableFloatStateOf(0.25f) }
    var wmRotation by remember { mutableFloatStateOf(45f) }
    var wmTiled by remember { mutableStateOf(false) }
    var wmRange by remember { mutableStateOf("") }

    // Header/Footer/Bates state
    var hLeft by remember { mutableStateOf("") }
    var hCenter by remember { mutableStateOf("") }
    var hRight by remember { mutableStateOf("{date}") }
    var fLeft by remember { mutableStateOf("") }
    var fCenter by remember { mutableStateOf("Page {page} of {total}") }
    var fRight by remember { mutableStateOf("") }
    var batesPrefix by remember { mutableStateOf("") }

    // Metadata state
    var meta by remember { mutableStateOf(PdfMetadata()) }

    LaunchedEffect(documentId) {
        if (doc != null && !doc.isEncrypted) {
            meta = runCatching { container.securityOptimizeEngine.readMetadata(doc.file) }.getOrDefault(PdfMetadata())
        }
    }

    if (doc == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Document not found") }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text("Protect & Optimize", fontWeight = FontWeight.Bold)
                        Text(doc.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                    sectionTitles.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(title) }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (sections[selectedTab]) {
                        "compress" -> {
                            Text("Optimize & Shrink File Size", style = MaterialTheme.typography.titleLarge)
                            Text("Current size: ${formatFileSize(doc.sizeBytes)}", color = MaterialTheme.colorScheme.onSurfaceVariant)

                            CompressionPreset.entries.forEach { preset ->
                                ElevatedCard(
                                    onClick = { compressionPreset = preset },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.elevatedCardColors(
                                        containerColor = if (compressionPreset == preset) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(selected = compressionPreset == preset, onClick = { compressionPreset = preset })
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(preset.label, fontWeight = FontWeight.SemiBold)
                                            Text(preset.description, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Compressing PDF..."
                                        try {
                                            val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_compressed")
                                            val res = container.securityOptimizeEngine.compressPdf(doc.file, out, compressionPreset)
                                            lastCompression = res
                                            val reg = container.documentRepository.registerPdfFile(out, out.name, "Compressed")
                                            Toast.makeText(context, "Saved ${reg.name} (${res.savedPercent}% smaller)", Toast.LENGTH_LONG).show()
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Compress failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Compress PDF") }

                            lastCompression?.let { res ->
                                ElevatedCard(shape = RoundedCornerShape(14.dp)) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Compression Complete!", fontWeight = FontWeight.Bold, color = Color(0xFF16A34A))
                                        Text("Before: ${formatFileSize(res.originalBytes)}")
                                        Text("After: ${formatFileSize(res.compressedBytes)} (Saved ${res.savedPercent}%)")
                                    }
                                }
                            }
                        }

                        "protect" -> {
                            Text("AES-256 Encryption & Permissions", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(
                                value = userPwd,
                                onValueChange = { userPwd = it },
                                label = { Text("Open Password (required to view)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = ownerPwd,
                                onValueChange = { ownerPwd = it },
                                label = { Text("Permissions / Owner Password (optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            PermissionSwitchRow("Allow Printing", allowPrint) { allowPrint = it }
                            PermissionSwitchRow("Allow Modifying Document", allowModify) { allowModify = it }
                            PermissionSwitchRow("Allow Copying Text & Images", allowCopy) { allowCopy = it }
                            PermissionSwitchRow("Allow Commenting & Annotations", allowAnnotate) { allowAnnotate = it }
                            PermissionSwitchRow("Allow Filling Form Fields", allowFillForms) { allowFillForms = it }

                            Button(
                                enabled = userPwd.isNotBlank() || ownerPwd.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Encrypting with AES-256..."
                                        try {
                                            val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_protected")
                                            container.securityOptimizeEngine.encryptPdf(
                                                doc.file,
                                                out,
                                                SecurityConfig(userPwd, ownerPwd, allowPrint, allowModify, allowCopy, allowAnnotate, allowFillForms)
                                            )
                                            val reg = container.documentRepository.registerPdfFile(out, out.name, "Protected")
                                            Toast.makeText(context, "Encrypted ${reg.name} with AES-256!", Toast.LENGTH_LONG).show()
                                            onOpenDocument(reg.id)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Encrypt error: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Lock, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Encrypt PDF (AES-256)")
                            }

                            HorizontalDivider()
                            Text("Unlock / Remove Password", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = unlockPwd,
                                onValueChange = { unlockPwd = it },
                                label = { Text("Current Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            FilledTonalButton(
                                enabled = unlockPwd.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Removing password..."
                                        try {
                                            val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_unlocked")
                                            container.securityOptimizeEngine.unlockPdf(doc.file, out, unlockPwd)
                                            val reg = container.documentRepository.registerPdfFile(out, out.name, "General")
                                            Toast.makeText(context, "Unlocked into ${reg.name}!", Toast.LENGTH_LONG).show()
                                            onOpenDocument(reg.id)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Unlock failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Unlock & Save Unprotected Copy") }
                        }

                        "watermark" -> {
                            Text("Watermark Studio", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(
                                value = wmText,
                                onValueChange = { wmText = it },
                                label = { Text("Watermark Text") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Font Size: ${wmFontSize.toInt()}pt")
                            Slider(value = wmFontSize, onValueChange = { wmFontSize = it }, valueRange = 18f..96f)
                            Text("Opacity: ${(wmOpacity * 100).toInt()}%")
                            Slider(value = wmOpacity, onValueChange = { wmOpacity = it }, valueRange = 0.08f..0.85f)
                            Text("Rotation Angle: ${wmRotation.toInt()}°")
                            Slider(value = wmRotation, onValueChange = { wmRotation = it }, valueRange = -90f..90f)
                            PermissionSwitchRow("Tile across entire page", wmTiled) { wmTiled = it }
                            OutlinedTextField(
                                value = wmRange,
                                onValueChange = { wmRange = it },
                                label = { Text("Page Range (blank = all pages, e.g. 1-3)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Applying watermark..."
                                        try {
                                            val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_watermarked")
                                            container.securityOptimizeEngine.applyWatermark(
                                                doc.file,
                                                out,
                                                WatermarkConfig(wmText, wmFontSize, Color(0xFFD92B2B).toArgb(), wmOpacity, wmRotation, wmTiled, wmRange)
                                            )
                                            val reg = container.documentRepository.registerPdfFile(out, out.name, "Edited")
                                            Toast.makeText(context, "Watermark applied!", Toast.LENGTH_SHORT).show()
                                            onOpenDocument(reg.id)
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Apply Watermark") }
                        }

                        "header" -> {
                            Text("Headers, Footers & Bates Numbering", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Tokens: {page}, {total}, {date}, {bates}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedTextField(value = hLeft, onValueChange = { hLeft = it }, label = { Text("Header Left") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = hCenter, onValueChange = { hCenter = it }, label = { Text("Header Center") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = hRight, onValueChange = { hRight = it }, label = { Text("Header Right") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = fLeft, onValueChange = { fLeft = it }, label = { Text("Footer Left") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = fCenter, onValueChange = { fCenter = it }, label = { Text("Footer Center") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = fRight, onValueChange = { fRight = it }, label = { Text("Footer Right") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = batesPrefix, onValueChange = { batesPrefix = it }, label = { Text("Bates Prefix (e.g. CASE-)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                            Button(
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Stamping headers, footers & Bates numbers..."
                                        try {
                                            val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_numbered")
                                            container.securityOptimizeEngine.applyHeadersFootersAndBates(
                                                doc.file,
                                                out,
                                                HeaderFooterConfig(
                                                    headerLeft = hLeft,
                                                    headerCenter = hCenter,
                                                    headerRight = hRight,
                                                    footerLeft = fLeft,
                                                    footerCenter = fCenter,
                                                    footerRight = fRight,
                                                    batesPrefix = batesPrefix
                                                )
                                            )
                                            val reg = container.documentRepository.registerPdfFile(out, out.name, "Edited")
                                            Toast.makeText(context, "Saved ${reg.name}!", Toast.LENGTH_SHORT).show()
                                            onOpenDocument(reg.id)
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Apply Headers, Footers & Bates") }
                        }

                        "sanitize" -> {
                            Text("Flatten & Sanitize", style = MaterialTheme.typography.titleLarge)

                            ElevatedCard(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Flatten Interactive Forms & Annotations", style = MaterialTheme.typography.titleMedium)
                                    Text("Permanently locks form fields and markup so recipients cannot edit them.")
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                busyMessage = "Flattening document..."
                                                try {
                                                    val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_flattened")
                                                    container.securityOptimizeEngine.flattenDocument(doc.file, out)
                                                    val reg = container.documentRepository.registerPdfFile(out, out.name, "Protected")
                                                    Toast.makeText(context, "Flattened into ${reg.name}", Toast.LENGTH_LONG).show()
                                                    onOpenDocument(reg.id)
                                                } finally {
                                                    busyMessage = null
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Flatten PDF") }
                                }
                            }

                            ElevatedCard(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Sanitize Hidden Data", style = MaterialTheme.typography.titleMedium)
                                    Text("Strips author/title metadata, sticky comments, bookmarks, open actions, and interactive forms for safe external sharing.")
                                    Button(
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                        onClick = {
                                            scope.launch {
                                                busyMessage = "Sanitizing document..."
                                                try {
                                                    val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_sanitized")
                                                    container.securityOptimizeEngine.sanitizeDocument(doc.file, out)
                                                    val reg = container.documentRepository.registerPdfFile(out, out.name, "Protected")
                                                    Toast.makeText(context, "Sanitized copy saved as ${reg.name}", Toast.LENGTH_LONG).show()
                                                    onOpenDocument(reg.id)
                                                } finally {
                                                    busyMessage = null
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Sanitize Document") }
                                }
                            }
                        }

                        "metadata" -> {
                            Text("Document Properties & Metadata", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "PDF v${meta.pdfVersion} • ${meta.pageCount} pages • ${formatFileSize(meta.fileSizeBytes)} • ${meta.firstPageWidthPts.toInt()}×${meta.firstPageHeightPts.toInt()} pt",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(value = meta.title, onValueChange = { meta = meta.copy(title = it) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = meta.author, onValueChange = { meta = meta.copy(author = it) }, label = { Text("Author") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = meta.subject, onValueChange = { meta = meta.copy(subject = it) }, label = { Text("Subject") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = meta.keywords, onValueChange = { meta = meta.copy(keywords = it) }, label = { Text("Keywords") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = meta.creator, onValueChange = { meta = meta.copy(creator = it) }, label = { Text("Creator") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                            Button(
                                onClick = {
                                    scope.launch {
                                        busyMessage = "Updating document properties..."
                                        try {
                                            val tmp = java.io.File(doc.file.parentFile, ".meta_${System.nanoTime()}.pdf")
                                            container.securityOptimizeEngine.updateMetadata(doc.file, tmp, meta)
                                            tmp.copyTo(doc.file, overwrite = true)
                                            tmp.delete()
                                            Toast.makeText(context, "Metadata updated!", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            busyMessage = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Save Properties") }
                        }
                    }
                }
            }

            if (busyMessage != null) {
                BusyProgressOverlay(busyMessage!!)
            }
        }
    }
}

@Composable
private fun PermissionSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
