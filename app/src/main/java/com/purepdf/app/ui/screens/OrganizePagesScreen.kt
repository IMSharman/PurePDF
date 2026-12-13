package com.purepdf.app.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.CropMargins
import com.purepdf.app.domain.model.InsertedPageType
import com.purepdf.app.domain.model.PageThumbnailItem
import com.purepdf.app.ui.components.BusyProgressOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizePagesScreen(
    documentId: String,
    container: AppContainer,
    onBack: () -> Unit,
    onSavedOpenDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val doc = remember(documentId) { container.documentRepository.getDocumentById(documentId) }

    var pages by remember { mutableStateOf<List<PageThumbnailItem>>(emptyList()) }
    var selectedIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var showInsertSheet by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }

    val insertImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val imgFile = File(context.cacheDir, "insert_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(imgFile).use { output -> input.copyTo(output) }
                }
                withContext(Dispatchers.Main) {
                    pages = pages + PageThumbnailItem(
                        originalPageIndex = -1,
                        insertedType = InsertedPageType.IMAGE,
                        insertedImagePath = imgFile.absolutePath
                    )
                }
            }
        }
    }

    LaunchedEffect(documentId) {
        if (doc != null) {
            val count = runCatching { container.renderEngine.getPageCount(doc.file) }.getOrDefault(doc.pageCount)
            pages = (0 until count).map { PageThumbnailItem(originalPageIndex = it) }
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
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                title = {
                    Column {
                        Text("Organize Pages", fontWeight = FontWeight.Bold)
                        Text(
                            "${pages.count { !it.isDeleted }} active pages • ${selectedIndices.size} selected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { showInsertSheet = true }) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                        Text("Insert")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                busyMessage = "Saving page layout..."
                                try {
                                    val tmp = File(doc.file.parentFile, ".org_${System.nanoTime()}.pdf")
                                    container.pageOrganizerEngine.applyPagePlan(doc.file, tmp, pages)
                                    tmp.copyTo(doc.file, overwrite = true)
                                    tmp.delete()
                                    container.renderEngine.invalidateFile(doc.filePath)
                                    container.documentRepository.registerPdfFile(doc.file, doc.name, doc.folder, doc.id)
                                    Toast.makeText(context, "Pages updated!", Toast.LENGTH_SHORT).show()
                                    onSavedOpenDocument(doc.id)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                                } finally {
                                    busyMessage = null
                                }
                            }
                        }
                    ) { Text("Save") }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 6.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    val hasSel = selectedIndices.isNotEmpty()
                    OrganizeActionButton("Rotate", Icons.Default.RotateRight, hasSel) {
                        pages = pages.mapIndexed { idx, item ->
                            if (idx in selectedIndices) item.copy(rotationDelta = (item.rotationDelta + 90) % 360) else item
                        }
                    }
                    OrganizeActionButton("Move ←", Icons.Default.ArrowBack, selectedIndices.size == 1 && selectedIndices.first() > 0) {
                        val i = selectedIndices.first()
                        val mutable = pages.toMutableList()
                        val item = mutable.removeAt(i)
                        mutable.add(i - 1, item)
                        pages = mutable
                        selectedIndices = setOf(i - 1)
                    }
                    OrganizeActionButton("Move →", Icons.Default.ArrowForward, selectedIndices.size == 1 && selectedIndices.first() < pages.lastIndex) {
                        val i = selectedIndices.first()
                        val mutable = pages.toMutableList()
                        val item = mutable.removeAt(i)
                        mutable.add(i + 1, item)
                        pages = mutable
                        selectedIndices = setOf(i + 1)
                    }
                    OrganizeActionButton("Duplicate", Icons.Default.ContentCopy, hasSel) {
                        val mutable = pages.toMutableList()
                        selectedIndices.sortedDescending().forEach { idx ->
                            mutable.add(idx + 1, mutable[idx])
                        }
                        pages = mutable
                        selectedIndices = emptySet()
                    }
                    OrganizeActionButton("Extract", Icons.Default.ContentCut, hasSel) {
                        scope.launch {
                            busyMessage = "Extracting pages..."
                            try {
                                val origIndices = selectedIndices.sorted().mapNotNull { idx ->
                                    pages.getOrNull(idx)?.originalPageIndex?.takeIf { it >= 0 }
                                }
                                if (origIndices.isEmpty()) {
                                    Toast.makeText(context, "Select existing PDF pages to extract", Toast.LENGTH_SHORT).show()
                                    return@launch
                                }
                                val out = container.documentRepository.createNewOutputFile("${doc.name.removeSuffix(".pdf")}_extracted")
                                container.pageOrganizerEngine.extractPages(doc.file, origIndices, out)
                                val created = container.documentRepository.registerPdfFile(out, out.name, "Extracted")
                                Toast.makeText(context, "Extracted to ${created.name}", Toast.LENGTH_LONG).show()
                                onSavedOpenDocument(created.id)
                            } finally {
                                busyMessage = null
                            }
                        }
                    }
                    OrganizeActionButton("Crop", Icons.Default.Crop, true) {
                        showCropDialog = true
                    }
                    OrganizeActionButton("Delete", Icons.Default.Delete, hasSel) {
                        if (pages.size - selectedIndices.size < 1) {
                            Toast.makeText(context, "Keep at least 1 page", Toast.LENGTH_SHORT).show()
                        } else {
                            pages = pages.filterIndexed { idx, _ -> idx !in selectedIndices }
                            selectedIndices = emptySet()
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 115.dp),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(pages) { index, item ->
                    val isSelected = index in selectedIndices
                    PageGridCell(
                        file = doc.file,
                        item = item,
                        displayNumber = index + 1,
                        isSelected = isSelected,
                        renderEngine = container.renderEngine,
                        onClick = {
                            selectedIndices = if (isSelected) selectedIndices - index else selectedIndices + index
                        }
                    )
                }
            }

            if (busyMessage != null) {
                BusyProgressOverlay(busyMessage!!)
            }
        }
    }

    if (showInsertSheet) {
        ModalBottomSheet(onDismissRequest = { showInsertSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text("Insert Page", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                InsertedPageType.entries.forEach { type ->
                    ListItem(
                        headlineContent = { Text(type.label) },
                        leadingContent = { Icon(Icons.Default.NoteAdd, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            showInsertSheet = false
                            if (type == InsertedPageType.IMAGE) {
                                insertImageLauncher.launch("image/*")
                            } else {
                                pages = pages + PageThumbnailItem(originalPageIndex = -1, insertedType = type)
                            }
                        }
                    )
                }
            }
        }
    }

    if (showCropDialog) {
        var topPct by remember { mutableFloatStateOf(5f) }
        var bottomPct by remember { mutableFloatStateOf(5f) }
        var leftPct by remember { mutableFloatStateOf(5f) }
        var rightPct by remember { mutableFloatStateOf(5f) }

        AlertDialog(
            onDismissRequest = { showCropDialog = false },
            title = { Text("Crop Page Margins (%)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Top: ${topPct.toInt()}%"); Slider(value = topPct, onValueChange = { topPct = it }, valueRange = 0f..35f)
                    Text("Bottom: ${bottomPct.toInt()}%"); Slider(value = bottomPct, onValueChange = { bottomPct = it }, valueRange = 0f..35f)
                    Text("Left: ${leftPct.toInt()}%"); Slider(value = leftPct, onValueChange = { leftPct = it }, valueRange = 0f..35f)
                    Text("Right: ${rightPct.toInt()}%"); Slider(value = rightPct, onValueChange = { rightPct = it }, valueRange = 0f..35f)
                }
            },
            confirmButton = {
                Button(onClick = {
                    showCropDialog = false
                    scope.launch {
                        busyMessage = "Cropping pages..."
                        try {
                            val target = selectedIndices.takeIf { it.isNotEmpty() }
                            val tmp = File(doc.file.parentFile, ".crop_${System.nanoTime()}.pdf")
                            container.pageOrganizerEngine.cropPages(
                                inputFile = doc.file,
                                outputFile = tmp,
                                margins = CropMargins(leftPct, topPct, rightPct, bottomPct),
                                targetPages = target
                            )
                            tmp.copyTo(doc.file, overwrite = true)
                            tmp.delete()
                            container.renderEngine.invalidateFile(doc.filePath)
                            container.documentRepository.registerPdfFile(doc.file, doc.name, doc.folder, doc.id)
                            Toast.makeText(context, "Cropped successfully!", Toast.LENGTH_SHORT).show()
                            onSavedOpenDocument(doc.id)
                        } finally {
                            busyMessage = null
                        }
                    }
                }) { Text("Apply Crop") }
            },
            dismissButton = { TextButton(onClick = { showCropDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun OrganizeActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun PageGridCell(
    file: File,
    item: PageThumbnailItem,
    displayNumber: Int,
    isSelected: Boolean,
    renderEngine: com.purepdf.app.pdf.PdfRenderEngine,
    onClick: () -> Unit
) {
    var bmp by remember(item.originalPageIndex, item.insertedImagePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.originalPageIndex, item.insertedImagePath) {
        bmp = if (item.originalPageIndex >= 0) {
            renderEngine.renderThumbnail(file, item.originalPageIndex, widthPx = 260)
        } else if (item.insertedImagePath != null) {
            android.graphics.BitmapFactory.decodeFile(item.insertedImagePath)
        } else null
    }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (isSelected) 2.5.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp)
            )
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = "Page $displayNumber",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .rotate(item.rotationDelta.toFloat())
                )
            } else {
                Text(
                    text = item.insertedType?.label ?: "Page $displayNumber",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }

            if (isSelected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(20.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Page $displayNumber", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}
