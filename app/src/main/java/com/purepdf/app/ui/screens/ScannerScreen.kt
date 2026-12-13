package com.purepdf.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.ScanFilter
import com.purepdf.app.domain.model.ScanPageItem
import com.purepdf.app.ui.components.BusyProgressOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    container: AppContainer,
    onOpenDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var scannedPages by remember { mutableStateOf<List<ScanPageItem>>(emptyList()) }
    var activeFilter by remember { mutableStateOf(ScanFilter.MAGIC_COLOR) }
    var enableSearchableOcr by remember { mutableStateOf(true) }
    var flashOn by remember { mutableStateOf(false) }
    var reviewMode by remember { mutableStateOf(false) }
    var selectedReviewIdx by remember { mutableIntStateOf(0) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var docName by remember { mutableStateOf("Scan_${System.currentTimeMillis() % 100000}") }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    fun addRawImageFile(rawFile: File) {
        scope.launch {
            busyMessage = "Enhancing scan..."
            try {
                val processed = File(container.documentRepository.scansDir, "proc_${System.nanoTime()}.jpg")
                val item = ScanPageItem(
                    sourcePath = rawFile.absolutePath,
                    processedPath = processed.absolutePath,
                    filter = activeFilter
                )
                container.scannerOcrEngine.processScanImage(
                    sourceFile = rawFile,
                    outputFile = processed,
                    corners = item.corners,
                    filter = item.filter,
                    rotationDeg = item.rotationDeg
                )
                scannedPages = scannedPages + item
                selectedReviewIdx = scannedPages.lastIndex
            } catch (e: Exception) {
                Toast.makeText(context, "Scan enhance failed: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                busyMessage = null
            }
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                for (uri in uris) {
                    val tmp = File(container.documentRepository.scansDir, "gal_${System.nanoTime()}.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tmp).use { output -> input.copyTo(output) }
                    }
                    withContext(Dispatchers.Main) { addRawImageFile(tmp) }
                }
            }
        }
    }

    fun reprocessSelected(newFilter: ScanFilter, rotateDelta: Int = 0) {
        val item = scannedPages.getOrNull(selectedReviewIdx) ?: return
        scope.launch {
            busyMessage = "Applying ${newFilter.label}..."
            try {
                val out = File(container.documentRepository.scansDir, "proc_${System.nanoTime()}.jpg")
                val nextRot = (item.rotationDeg + rotateDelta) % 360
                container.scannerOcrEngine.processScanImage(
                    sourceFile = File(item.sourcePath),
                    outputFile = out,
                    corners = item.corners,
                    filter = newFilter,
                    rotationDeg = nextRot
                )
                scannedPages = scannedPages.toMutableList().also {
                    it[selectedReviewIdx] = item.copy(
                        processedPath = out.absolutePath,
                        filter = newFilter,
                        rotationDeg = nextRot
                    )
                }
            } finally {
                busyMessage = null
            }
        }
    }

    fun saveScanAsPdf() {
        if (scannedPages.isEmpty()) return
        scope.launch {
            busyMessage = if (enableSearchableOcr) {
                "Running offline OCR & building Searchable PDF..."
            } else {
                "Building PDF from scans..."
            }
            try {
                val outFile = container.documentRepository.createNewOutputFile(docName)
                container.scannerOcrEngine.buildSearchablePdfFromImages(
                    imageFiles = scannedPages.map { File(it.processedPath) },
                    outputFile = outFile,
                    enableOcrLayer = enableSearchableOcr
                )
                val registered = container.documentRepository.registerPdfFile(outFile, outFile.name, "Scanned")
                scannedPages = emptyList()
                reviewMode = false
                Toast.makeText(context, "Saved ${registered.name}!", Toast.LENGTH_LONG).show()
                onOpenDocument(registered.id)
            } catch (e: Exception) {
                Toast.makeText(context, "Save scan failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                busyMessage = null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (reviewMode) "Enhance & Save Scan" else "Document Scanner", fontWeight = FontWeight.Bold)
                        Text(
                            "${scannedPages.size} page(s) captured • Offline OCR Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (!reviewMode && hasCameraPermission) {
                        IconButton(onClick = {
                            flashOn = !flashOn
                            imageCapture?.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                        }) {
                            Icon(if (flashOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Flash")
                        }
                    }
                    if (scannedPages.isNotEmpty()) {
                        FilledTonalButton(onClick = { reviewMode = !reviewMode }) {
                            Text(if (reviewMode) "+ Capture" else "Review (${scannedPages.size})")
                        }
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
            if (reviewMode && scannedPages.isNotEmpty()) {
                val current = scannedPages.getOrElse(selectedReviewIdx) { scannedPages.first() }
                val bmp = remember(current.processedPath) { BitmapFactory.decodeFile(current.processedPath) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = docName,
                        onValueChange = { docName = it },
                        label = { Text("PDF Filename") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0F172A)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Scanned page",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Filter chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ScanFilter.entries) { f ->
                            FilterChip(
                                selected = current.filter == f,
                                onClick = { reprocessSelected(f, 0) },
                                label = { Text(f.label) }
                            )
                        }
                    }

                    // Page strip + rotate/delete
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(scannedPages) { idx, _ ->
                                FilterChip(
                                    selected = idx == selectedReviewIdx,
                                    onClick = { selectedReviewIdx = idx },
                                    label = { Text("P${idx + 1}") }
                                )
                            }
                        }
                        IconButton(onClick = { reprocessSelected(current.filter, 90) }) {
                            Icon(Icons.Default.RotateRight, "Rotate")
                        }
                        IconButton(onClick = {
                            scannedPages = scannedPages.filterIndexed { i, _ -> i != selectedReviewIdx }
                            selectedReviewIdx = selectedReviewIdx.coerceAtMost((scannedPages.size - 1).coerceAtLeast(0))
                            if (scannedPages.isEmpty()) reviewMode = false
                        }) {
                            Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = enableSearchableOcr, onCheckedChange = { enableSearchableOcr = it })
                        Spacer(Modifier.width(10.dp))
                        Text("Embed invisible Searchable OCR text layer (Offline)")
                    }

                    Button(
                        onClick = { saveScanAsPdf() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Save, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save ${scannedPages.size}-Page PDF")
                    }
                }
            } else {
                // Live CameraX Viewfinder
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        if (hasCameraPermission) {
                            AndroidView(
                                factory = { ctx ->
                                    val previewView = PreviewView(ctx)
                                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                    cameraProviderFuture.addListener({
                                        runCatching {
                                            val provider = cameraProviderFuture.get()
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            val capture = ImageCapture.Builder()
                                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                                .build()
                                            imageCapture = capture
                                            provider.unbindAll()
                                            provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                capture
                                            )
                                        }
                                    }, ContextCompat.getMainExecutor(ctx))
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            // Document alignment frame guide
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.84f)
                                    .border(2.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, null, tint = Color.White, modifier = Modifier.size(56.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Camera permission lets you scan documents directly to searchable PDFs.",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                    Text("Enable Camera Scanner")
                                }
                            }
                        }
                    }

                    // Bottom Scanner Controls
                    Surface(color = Color(0xFF0F172A)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(ScanFilter.entries) { filter ->
                                    FilterChip(
                                        selected = activeFilter == filter,
                                        onClick = { activeFilter = filter },
                                        label = { Text(filter.label) }
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { galleryPicker.launch("image/*") }) {
                                    Icon(Icons.Default.PhotoLibrary, null, tint = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Gallery", color = Color.White)
                                }

                                // Shutter Button
                                Box(
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .border(4.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                        .clickable(enabled = hasCameraPermission && imageCapture != null) {
                                            val cap = imageCapture ?: return@clickable
                                            val rawFile = File(container.documentRepository.scansDir, "cam_${System.nanoTime()}.jpg")
                                            val opts = ImageCapture.OutputFileOptions.Builder(rawFile).build()
                                            cap.takePicture(
                                                opts,
                                                ContextCompat.getMainExecutor(context),
                                                object : ImageCapture.OnImageSavedCallback {
                                                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                                        addRawImageFile(rawFile)
                                                    }
                                                    override fun onError(exc: ImageCaptureException) {
                                                        Toast.makeText(context, "Capture failed: ${exc.message}", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            )
                                        }
                                )

                                TextButton(
                                    enabled = scannedPages.isNotEmpty(),
                                    onClick = { reviewMode = true }
                                ) {
                                    Text(
                                        "Done (${scannedPages.size})",
                                        color = if (scannedPages.isNotEmpty()) Color(0xFF4ADE80) else Color.Gray,
                                        fontWeight = FontWeight.Bold
                                    )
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
}
