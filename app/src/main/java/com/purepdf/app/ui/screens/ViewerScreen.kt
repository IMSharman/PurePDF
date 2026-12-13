package com.purepdf.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.*
import com.purepdf.app.ui.components.BusyProgressOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    documentId: String,
    initialTool: AnnotationToolType = AnnotationToolType.NONE,
    container: AppContainer,
    onBack: () -> Unit,
    onOpenOrganize: (String) -> Unit,
    onOpenProtectTool: (String, String) -> Unit,
    onOpenOcr: (String) -> Unit,
    onOpenSignatures: () -> Unit,
    onShare: (PdfDocumentItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedSignatures by container.documentRepository.signatures.collectAsState()

    var docItem by remember { mutableStateOf(container.documentRepository.getDocumentById(documentId)) }
    var password by remember { mutableStateOf("") }
    var needsPasswordPrompt by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    var pageCount by remember { mutableIntStateOf(0) }
    var currentPage by remember { mutableIntStateOf(0) }
    var docVersion by remember { mutableIntStateOf(0) }

    var readingMode by remember { mutableStateOf(ReadingMode.CONTINUOUS_VERTICAL) }
    var readingTheme by remember { mutableStateOf(ReadingTheme.LIGHT) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // Search state
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<TextSearchHit>>(emptyList()) }
    var activeHitIndex by remember { mutableIntStateOf(0) }

    // Bookmarks & Reflow
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf<List<PdfBookmark>>(emptyList()) }
    var reflowText by remember { mutableStateOf("") }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    // AcroForm state
    var formFields by remember { mutableStateOf<List<AcroFormFieldItem>>(emptyList()) }
    var showFormSheet by remember { mutableStateOf(false) }

    // Annotation & Editing state
    var activeTool by remember { mutableStateOf(initialTool) }
    var activeColor by remember { mutableStateOf(Color(0xFFFFEB3B)) }
    var strokeWidth by remember { mutableFloatStateOf(4f) }
    var selectedStamp by remember { mutableStateOf(StampType.APPROVED) }
    var selectedSignature by remember { mutableStateOf<SavedSignature?>(null) }
    var pendingImagePath by remember { mutableStateOf<String?>(null) }

    var drafts by remember { mutableStateOf<List<PdfAnnotationDraft>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<PdfAnnotationDraft>>(emptyList()) }

    // Text / Note / Redact / Form Field placement dialogs
    var pendingPlacement by remember { mutableStateOf<Pair<Int, NormRect>?>(null) }
    var showKeywordRedactDialog by remember { mutableStateOf(false) }
    var showSignaturePickerSheet by remember { mutableStateOf(false) }
    var showMoreToolsSheet by remember { mutableStateOf(false) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()

    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val tmp = File(context.cacheDir, "embed_${System.currentTimeMillis()}.png")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                withContext(Dispatchers.Main) {
                    pendingImagePath = tmp.absolutePath
                    activeTool = AnnotationToolType.ADD_IMAGE
                    Toast.makeText(context, "Tap & drag on a page to place your image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun loadDocumentMetadata() {
        val doc = docItem ?: return
        scope.launch {
            try {
                container.documentRepository.markOpened(doc.id)
                val count = container.renderEngine.getPageCount(doc.file, password)
                pageCount = count
                needsPasswordPrompt = false
                passwordError = null
                bookmarks = runCatching { container.textSearchEngine.readBookmarks(doc.file, password) }.getOrDefault(emptyList())
                formFields = runCatching { container.fillSignEngine.readFormFields(doc.file, password) }.getOrDefault(emptyList())
            } catch (e: Exception) {
                if (doc.isEncrypted || e.message?.contains("password", ignoreCase = true) == true) {
                    needsPasswordPrompt = true
                    if (password.isNotEmpty()) passwordError = "Incorrect password"
                } else {
                    Toast.makeText(context, "Could not open PDF: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(documentId, docVersion) {
        docItem = container.documentRepository.getDocumentById(documentId)
        loadDocumentMetadata()
    }

    LaunchedEffect(readingMode, currentPage, docVersion) {
        val doc = docItem ?: return@LaunchedEffect
        if (readingMode == ReadingMode.REFLOW_TEXT && pageCount > 0) {
            reflowText = runCatching {
                container.textSearchEngine.extractPageText(doc.file, currentPage, password)
            }.getOrDefault("No extractable text on this page. Try running OCR from Tools.")
        }
    }

    // Track current page in continuous scroll mode
    LaunchedEffect(listState.firstVisibleItemIndex) {
        if (readingMode == ReadingMode.CONTINUOUS_VERTICAL && pageCount > 0) {
            currentPage = listState.firstVisibleItemIndex.coerceIn(0, pageCount - 1)
        }
    }

    // Auto-pick default tool color
    LaunchedEffect(activeTool) {
        activeColor = when (activeTool) {
            AnnotationToolType.HIGHLIGHT -> Color(0xFFFFEB3B)
            AnnotationToolType.UNDERLINE -> Color(0xFF2563EB)
            AnnotationToolType.STRIKEOUT, AnnotationToolType.REDACT -> Color(0xFFDC2626)
            AnnotationToolType.TEXT_BOX -> Color(0xFF0F172A)
            else -> Color(0xFFD92B2B)
        }
    }

    fun commitDraftsToPdf() {
        val doc = docItem ?: return
        if (drafts.isEmpty()) return
        scope.launch {
            busyMessage = if (drafts.any { it.tool == AnnotationToolType.REDACT }) {
                "Applying permanent redactions..."
            } else {
                "Saving edits to PDF..."
            }
            try {
                val tempOut = File(doc.file.parentFile, ".save_${System.nanoTime()}.pdf")
                container.annotationEngine.commitDrafts(doc.file, tempOut, drafts, password)
                tempOut.copyTo(doc.file, overwrite = true)
                tempOut.delete()
                container.renderEngine.invalidateFile(doc.filePath)
                docItem = container.documentRepository.registerPdfFile(
                    file = doc.file,
                    displayName = doc.name,
                    folder = doc.folder,
                    existingId = doc.id
                )
                drafts = emptyList()
                redoStack = emptyList()
                docVersion++
                Toast.makeText(context, "Saved permanently to ${doc.name}", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                busyMessage = null
            }
        }
    }

    val colorFilter = remember(readingTheme) {
        when (readingTheme) {
            ReadingTheme.LIGHT -> null
            ReadingTheme.DARK_NIGHT -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            ReadingTheme.SEPIA -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        0.95f, 0f, 0f, 0f, 0f,
                        0f, 0.90f, 0f, 0f, 0f,
                        0f, 0f, 0.78f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }

    val doc = docItem
    if (doc == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Document not found.")
        }
        return
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = doc.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (pageCount > 0) "Page ${currentPage + 1} of $pageCount • ${readingMode.label}" else "Loading...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        if (drafts.isNotEmpty()) {
                            IconButton(onClick = {
                                val last = drafts.last()
                                drafts = drafts.dropLast(1)
                                redoStack = redoStack + last
                            }) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                            }
                            if (redoStack.isNotEmpty()) {
                                IconButton(onClick = {
                                    val restore = redoStack.last()
                                    redoStack = redoStack.dropLast(1)
                                    drafts = drafts + restore
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                                }
                            }
                            FilledTonalButton(
                                onClick = { commitDraftsToPdf() },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Save (${drafts.size})")
                            }
                        } else {
                            IconButton(onClick = { showSearchBar = !showSearchBar }) {
                                Icon(Icons.Default.Search, contentDescription = "Search")
                            }
                            IconButton(onClick = { showBookmarksSheet = true }) {
                                Icon(Icons.Default.Bookmarks, contentDescription = "Bookmarks")
                            }
                            IconButton(onClick = { showMoreToolsSheet = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More Tools")
                            }
                        }
                    }
                )

                // Search bar strip
                if (showSearchBar) {
                    Surface(tonalElevation = 4.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Find in PDF...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            IconButton(onClick = {
                                scope.launch {
                                    searchHits = container.textSearchEngine.searchText(doc.file, searchQuery, password)
                                    activeHitIndex = 0
                                    searchHits.firstOrNull()?.let { hit ->
                                        currentPage = hit.pageIndex
                                        listState.animateScrollToItem(hit.pageIndex)
                                    }
                                    if (searchHits.isEmpty()) {
                                        Toast.makeText(context, "No matches found", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }) {
                                Icon(Icons.Default.Search, "Run Search")
                            }
                            if (searchHits.isNotEmpty()) {
                                Text("${activeHitIndex + 1}/${searchHits.size}", style = MaterialTheme.typography.labelSmall)
                                IconButton(onClick = {
                                    activeHitIndex = (activeHitIndex + 1) % searchHits.size
                                    val hit = searchHits[activeHitIndex]
                                    currentPage = hit.pageIndex
                                    scope.launch { listState.animateScrollToItem(hit.pageIndex) }
                                }) {
                                    Icon(Icons.Default.KeyboardArrowDown, "Next")
                                }
                            }
                            IconButton(onClick = {
                                showSearchBar = false
                                searchHits = emptyList()
                            }) {
                                Icon(Icons.Default.Close, "Close")
                            }
                        }
                    }
                }

                // AcroForm detected banner
                if (formFields.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showFormSheet = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Assignment, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${formFields.size} interactive form fields detected",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                "Fill Form →",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 6.dp, shadowElevation = 8.dp) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    // Contextual sub-controls when an annotation/editing tool is active
                    if (activeTool != AnnotationToolType.NONE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (activeTool) {
                                AnnotationToolType.STAMP -> {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(StampType.entries) { st ->
                                            FilterChip(
                                                selected = selectedStamp == st,
                                                onClick = { selectedStamp = st },
                                                label = { Text(st.label, fontSize = 11.sp) }
                                            )
                                        }
                                    }
                                }
                                AnnotationToolType.REDACT -> {
                                    Text(
                                        "Drag to mark redaction",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = { showKeywordRedactDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Redact Keywords", fontSize = 12.sp)
                                    }
                                }
                                AnnotationToolType.SIGNATURE -> {
                                    Text(
                                        selectedSignature?.label ?: "Pick signature first",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = { showSignaturePickerSheet = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Choose Signature", fontSize = 12.sp)
                                    }
                                }
                                AnnotationToolType.ADD_IMAGE -> {
                                    Text(
                                        if (pendingImagePath != null) "Drag on page to place image" else "Pick an image first",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = { pickImageLauncher.launch("image/*") },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Pick Photo", fontSize = 12.sp)
                                    }
                                }
                                else -> {
                                    val palette = listOf(
                                        Color(0xFFFFEB3B),
                                        Color(0xFFD92B2B),
                                        Color(0xFF2563EB),
                                        Color(0xFF16A34A),
                                        Color(0xFF7C3AED),
                                        Color(0xFF0F172A)
                                    )
                                    palette.forEach { swatch ->
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(swatch)
                                                .border(
                                                    width = if (activeColor == swatch) 2.5.dp else 1.dp,
                                                    color = if (activeColor == swatch) MaterialTheme.colorScheme.primary else Color.Gray,
                                                    shape = CircleShape
                                                )
                                                .clickable { activeColor = swatch }
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text("${strokeWidth.toInt()}pt", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = strokeWidth,
                                        onValueChange = { strokeWidth = it },
                                        valueRange = 2f..12f,
                                        modifier = Modifier.width(96.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                    }

                    // Main Acrobat Interactive Toolbar
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(AnnotationToolType.entries) { tool ->
                            val selected = activeTool == tool
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    activeTool = tool
                                    if (tool == AnnotationToolType.SIGNATURE && selectedSignature == null) {
                                        showSignaturePickerSheet = true
                                    } else if (tool == AnnotationToolType.ADD_IMAGE && pendingImagePath == null) {
                                        pickImageLauncher.launch("image/*")
                                    }
                                },
                                label = { Text(tool.label, fontSize = 12.sp) }
                            )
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
                .background(
                    when (readingTheme) {
                        ReadingTheme.DARK_NIGHT -> Color(0xFF0B0F19)
                        ReadingTheme.SEPIA -> Color(0xFFF3EAD8)
                        ReadingTheme.LIGHT -> MaterialTheme.colorScheme.surfaceVariant
                    }
                )
        ) {
            if (readingMode == ReadingMode.REFLOW_TEXT) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Reflow Reading Mode — Page ${currentPage + 1} / $pageCount",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row {
                            IconButton(
                                enabled = currentPage > 0,
                                onClick = { currentPage-- }
                            ) { Icon(Icons.Default.ChevronLeft, "Prev") }
                            IconButton(
                                enabled = currentPage < pageCount - 1,
                                onClick = { currentPage++ }
                            ) { Icon(Icons.Default.ChevronRight, "Next") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = reflowText.ifBlank { "No text found on this page. Use Tools -> OCR to recognize scanned text." },
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp, fontSize = 17.sp),
                        color = if (readingTheme == ReadingTheme.DARK_NIGHT) Color(0xFFE2E8F0) else Color(0xFF1E293B)
                    )
                }
            } else if (pageCount > 0) {
                val pagesToShow = if (readingMode == ReadingMode.SINGLE_PAGE) {
                    listOf(currentPage)
                } else {
                    (0 until pageCount).toList()
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .let { mod ->
                            if (activeTool == AnnotationToolType.NONE) {
                                mod.pointerInput(Unit) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                        zoomScale = nextScale
                                        panOffset = if (nextScale <= 1.01f) Offset.Zero else panOffset + pan
                                    }
                                }
                            } else mod
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        userScrollEnabled = activeTool == AnnotationToolType.NONE,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = zoomScale,
                                scaleY = zoomScale,
                                translationX = panOffset.x,
                                translationY = panOffset.y
                            )
                    ) {
                        items(pagesToShow, key = { "${docVersion}_$it" }) { pageIdx ->
                            PdfInteractivePageCanvas(
                                file = doc.file,
                                pageIndex = pageIdx,
                                password = password,
                                docVersion = docVersion,
                                renderEngine = container.renderEngine,
                                colorFilter = colorFilter,
                                activeTool = activeTool,
                                activeColor = activeColor,
                                strokeWidth = strokeWidth,
                                selectedStamp = selectedStamp,
                                selectedSignature = selectedSignature,
                                pendingImagePath = pendingImagePath,
                                existingDrafts = drafts.filter { it.pageIndex == pageIdx },
                                searchHits = searchHits.filter { it.pageIndex == pageIdx },
                                onAddDraft = { newDraft ->
                                    drafts = drafts + newDraft
                                    redoStack = emptyList()
                                },
                                onRequestTextPlacement = { rect ->
                                    pendingPlacement = pageIdx to rect
                                }
                            )
                        }
                    }

                    // Single-page navigation pills
                    if (readingMode == ReadingMode.SINGLE_PAGE && pageCount > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                enabled = currentPage > 0,
                                onClick = { currentPage-- }
                            ) { Icon(Icons.Default.ChevronLeft, "Prev Page") }
                            Text("${currentPage + 1} / $pageCount", fontWeight = FontWeight.SemiBold)
                            IconButton(
                                enabled = currentPage < pageCount - 1,
                                onClick = { currentPage++ }
                            ) { Icon(Icons.Default.ChevronRight, "Next Page") }
                        }
                    }
                }
            }

            if (busyMessage != null) {
                BusyProgressOverlay(busyMessage!!)
            }
        }
    }

    // Password Unlock Dialog for Encrypted PDFs
    if (needsPasswordPrompt) {
        var pwdInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("Password Protected PDF") },
            text = {
                Column {
                    Text("Enter the password to unlock ${doc.name}.")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pwdInput,
                        onValueChange = { pwdInput = it },
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = passwordError != null
                    )
                    if (passwordError != null) {
                        Text(passwordError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    password = pwdInput
                    loadDocumentMetadata()
                }) { Text("Unlock") }
            },
            dismissButton = {
                TextButton(onClick = onBack) { Text("Cancel") }
            }
        )
    }

    // Text / Sticky Note / Form Field Placement Dialog
    pendingPlacement?.let { (pIdx, rect) ->
        var textInput by remember { mutableStateOf("") }
        var fieldKind by remember { mutableStateOf(AcroFormFieldType.TEXT) }
        AlertDialog(
            onDismissRequest = { pendingPlacement = null },
            title = {
                Text(
                    when (activeTool) {
                        AnnotationToolType.STICKY_NOTE -> "Add Sticky Note"
                        AnnotationToolType.FORM_FIELD -> "Create Form Field"
                        else -> "Add Text to PDF"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        label = {
                            Text(
                                when (activeTool) {
                                    AnnotationToolType.STICKY_NOTE -> "Comment note"
                                    AnnotationToolType.FORM_FIELD -> "Field Name (e.g. ClientName)"
                                    else -> "Text content"
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (activeTool == AnnotationToolType.FORM_FIELD) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = fieldKind == AcroFormFieldType.TEXT,
                                onClick = { fieldKind = AcroFormFieldType.TEXT },
                                label = { Text("Text Box") }
                            )
                            FilterChip(
                                selected = fieldKind == AcroFormFieldType.CHECKBOX,
                                onClick = { fieldKind = AcroFormFieldType.CHECKBOX },
                                label = { Text("Checkbox") }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    drafts = drafts + PdfAnnotationDraft(
                        pageIndex = pIdx,
                        tool = activeTool,
                        colorArgb = activeColor.toArgb(),
                        rect = rect,
                        text = textInput,
                        formFieldName = textInput,
                        formFieldKind = fieldKind
                    )
                    pendingPlacement = null
                }) { Text("Place") }
            },
            dismissButton = {
                TextButton(onClick = { pendingPlacement = null }) { Text("Cancel") }
            }
        )
    }

    // Keyword Redaction Dialog (Acrobat Pro "Find & Redact")
    if (showKeywordRedactDialog) {
        var keywordsInput by remember { mutableStateOf("") }
        var overlayText by remember { mutableStateOf("REDACTED") }
        AlertDialog(
            onDismissRequest = { showKeywordRedactDialog = false },
            title = { Text("Permanent Keyword Redaction") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter comma-separated words or codes to permanently scrub from every page. Underlying text is irreversibly destroyed.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = keywordsInput,
                        onValueChange = { keywordsInput = it },
                        label = { Text("Keywords (e.g. AURORA-2026, 8841-9920)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = overlayText,
                        onValueChange = { overlayText = it },
                        label = { Text("Overlay Label (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        val keywords = keywordsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        showKeywordRedactDialog = false
                        if (keywords.isNotEmpty()) {
                            scope.launch {
                                busyMessage = "Scrubbing sensitive data permanently..."
                                try {
                                    val tmp = File(doc.file.parentFile, ".redact_${System.nanoTime()}.pdf")
                                    val count = container.annotationEngine.applyPermanentRedactions(
                                        inputFile = doc.file,
                                        outputFile = tmp,
                                        redactionsByPage = emptyMap(),
                                        keywordsToRedact = keywords,
                                        overlayText = overlayText,
                                        password = password
                                    )
                                    tmp.copyTo(doc.file, overwrite = true)
                                    tmp.delete()
                                    container.renderEngine.invalidateFile(doc.filePath)
                                    container.documentRepository.registerPdfFile(doc.file, doc.name, doc.folder, doc.id)
                                    docVersion++
                                    Toast.makeText(context, "Permanently redacted $count matches!", Toast.LENGTH_LONG).show()
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Redaction failed: ${e.message}", Toast.LENGTH_LONG).show()
                                } finally {
                                    busyMessage = null
                                }
                            }
                        }
                    }
                ) { Text("Redact Permanently") }
            },
            dismissButton = {
                TextButton(onClick = { showKeywordRedactDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Bookmarks Bottom Sheet
    if (showBookmarksSheet) {
        ModalBottomSheet(onDismissRequest = { showBookmarksSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bookmarks & Outline", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { showAddBookmarkDialog = true }) {
                        Icon(Icons.Default.BookmarkAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Here")
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (bookmarks.isEmpty()) {
                    Text(
                        "No bookmarks in this PDF yet. Tap 'Add Here' to bookmark Page ${currentPage + 1}.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    bookmarks.forEach { bm ->
                        ListItem(
                            headlineContent = { Text(bm.title) },
                            supportingContent = { Text("Page ${bm.pageIndex + 1}") },
                            leadingContent = { Icon(Icons.Default.Bookmark, null, tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier
                                .padding(start = (bm.level * 12).dp)
                                .clickable {
                                    currentPage = bm.pageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                    showBookmarksSheet = false
                                    scope.launch { listState.animateScrollToItem(currentPage) }
                                }
                        )
                    }
                }
            }
        }
    }

    if (showAddBookmarkDialog) {
        var bmTitle by remember { mutableStateOf("Section — Page ${currentPage + 1}") }
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            title = { Text("Add Bookmark") },
            text = {
                OutlinedTextField(
                    value = bmTitle,
                    onValueChange = { bmTitle = it },
                    label = { Text("Bookmark Title") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    showAddBookmarkDialog = false
                    scope.launch {
                        val tmp = File(doc.file.parentFile, ".bm_${System.nanoTime()}.pdf")
                        container.textSearchEngine.addBookmark(doc.file, tmp, bmTitle, currentPage, password)
                        tmp.copyTo(doc.file, overwrite = true)
                        tmp.delete()
                        bookmarks = container.textSearchEngine.readBookmarks(doc.file, password)
                        Toast.makeText(context, "Bookmark added", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddBookmarkDialog = false }) { Text("Cancel") } }
        )
    }

    // Interactive AcroForm Fill Bottom Sheet
    if (showFormSheet) {
        var editableFields by remember(formFields) { mutableStateOf(formFields) }
        var flattenOnSave by remember { mutableStateOf(false) }

        ModalBottomSheet(onDismissRequest = { showFormSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text("Fill Interactive PDF Form", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(editableFields) { idx, field ->
                        when (field.type) {
                            AcroFormFieldType.CHECKBOX -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Checkbox(
                                        checked = field.isChecked,
                                        onCheckedChange = { checked ->
                                            editableFields = editableFields.toMutableList().also {
                                                it[idx] = field.copy(isChecked = checked)
                                            }
                                        }
                                    )
                                    Text(field.label, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                            else -> {
                                OutlinedTextField(
                                    value = field.value,
                                    onValueChange = { v ->
                                        editableFields = editableFields.toMutableList().also {
                                            it[idx] = field.copy(value = v)
                                        }
                                    },
                                    label = { Text(field.label) },
                                    singleLine = true,
                                    enabled = !field.isReadOnly,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = flattenOnSave, onCheckedChange = { flattenOnSave = it })
                    Spacer(Modifier.width(10.dp))
                    Text("Flatten form (lock answers permanently)", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        showFormSheet = false
                        scope.launch {
                            busyMessage = "Saving form data..."
                            try {
                                val tmp = File(doc.file.parentFile, ".form_${System.nanoTime()}.pdf")
                                container.fillSignEngine.saveFormFields(doc.file, tmp, editableFields, flattenOnSave, password)
                                tmp.copyTo(doc.file, overwrite = true)
                                tmp.delete()
                                container.renderEngine.invalidateFile(doc.filePath)
                                container.documentRepository.registerPdfFile(doc.file, doc.name, doc.folder, doc.id)
                                docVersion++
                                Toast.makeText(context, "Form saved!", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Form save error: ${e.message}", Toast.LENGTH_LONG).show()
                            } finally {
                                busyMessage = null
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Form Fields")
                }
            }
        }
    }

    // Signature Picker Sheet
    if (showSignaturePickerSheet) {
        ModalBottomSheet(onDismissRequest = { showSignaturePickerSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Choose Signature", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        showSignaturePickerSheet = false
                        onOpenSignatures()
                    }) { Text("+ Create New") }
                }
                Spacer(Modifier.height(10.dp))
                if (savedSignatures.isEmpty()) {
                    Text(
                        "No saved signatures yet. Create a drawn, typed, or image signature first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            showSignaturePickerSheet = false
                            onOpenSignatures()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open Signature Studio") }
                } else {
                    savedSignatures.forEach { sig ->
                        val bmp = remember(sig.imagePath) { BitmapFactory.decodeFile(sig.imagePath) }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedSignature = sig
                                    activeTool = AnnotationToolType.SIGNATURE
                                    showSignaturePickerSheet = false
                                    Toast.makeText(context, "Drag on any page to place '${sig.label}'", Toast.LENGTH_SHORT).show()
                                },
                            tonalElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = sig.label,
                                        modifier = Modifier
                                            .size(width = 110.dp, height = 44.dp)
                                            .background(Color.White, RoundedCornerShape(6.dp))
                                            .padding(4.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(sig.label, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    // Viewer More Tools & Reading Options Sheet
    if (showMoreToolsSheet) {
        ModalBottomSheet(onDismissRequest = { showMoreToolsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("View & Document Tools", style = MaterialTheme.typography.titleLarge)

                Text("Reading Mode", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = readingMode == mode,
                            onClick = { readingMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Text("Color Theme", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadingTheme.entries.forEach { theme ->
                        FilterChip(
                            selected = readingTheme == theme,
                            onClick = { readingTheme = theme },
                            label = { Text(theme.label) }
                        )
                    }
                }

                HorizontalDivider()

                val actions = listOf(
                    Triple("Organize / Rotate / Crop Pages", Icons.Default.GridView) {
                        showMoreToolsSheet = false; onOpenOrganize(doc.id)
                    },
                    Triple("Compress / Protect / Watermark / Bates", Icons.Default.Security) {
                        showMoreToolsSheet = false; onOpenProtectTool(doc.id, "compress")
                    },
                    Triple("Document Properties & Metadata", Icons.Default.Info) {
                        showMoreToolsSheet = false; onOpenProtectTool(doc.id, "metadata")
                    },
                    Triple("OCR Recognize Text & Searchable PDF", Icons.Default.FindInPage) {
                        showMoreToolsSheet = false; onOpenOcr(doc.id)
                    },
                    Triple("Print PDF", Icons.Default.Print) {
                        showMoreToolsSheet = false
                        container.renderEngine.printPdf(context, doc.file, doc.name)
                    },
                    Triple("Share PDF", Icons.Default.Share) {
                        showMoreToolsSheet = false
                        onShare(doc)
                    }
                )

                actions.forEach { (label, icon, handler) ->
                    ListItem(
                        headlineContent = { Text(label) },
                        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable(onClick = handler)
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfInteractivePageCanvas(
    file: File,
    pageIndex: Int,
    password: String,
    docVersion: Int,
    renderEngine: com.purepdf.app.pdf.PdfRenderEngine,
    colorFilter: ColorFilter?,
    activeTool: AnnotationToolType,
    activeColor: Color,
    strokeWidth: Float,
    selectedStamp: StampType,
    selectedSignature: SavedSignature?,
    pendingImagePath: String?,
    existingDrafts: List<PdfAnnotationDraft>,
    searchHits: List<TextSearchHit>,
    onAddDraft: (PdfAnnotationDraft) -> Unit,
    onRequestTextPlacement: (NormRect) -> Unit
) {
    var bitmap by remember(file.absolutePath, pageIndex, docVersion) { mutableStateOf<Bitmap?>(null) }
    var activeStrokePoints by remember { mutableStateOf<List<NormPoint>>(emptyList()) }
    var dragStart by remember { mutableStateOf<NormPoint?>(null) }
    var dragEnd by remember { mutableStateOf<NormPoint?>(null) }

    LaunchedEffect(file.absolutePath, pageIndex, docVersion, password) {
        bitmap = renderEngine.renderPage(file, pageIndex, targetWidthPx = 1280, password = password)
    }

    val bmp = bitmap
    val aspectRatio = if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 0.772f

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .background(Color.White)
                .let { mod ->
                    if (activeTool != AnnotationToolType.NONE) {
                        mod
                            .pointerInput(activeTool, activeColor, strokeWidth, selectedStamp, selectedSignature, pendingImagePath) {
                                detectTapGestures { offset ->
                                    val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    when (activeTool) {
                                        AnnotationToolType.STICKY_NOTE,
                                        AnnotationToolType.TEXT_BOX,
                                        AnnotationToolType.FORM_FIELD -> {
                                            val w = if (activeTool == AnnotationToolType.STICKY_NOTE) 0.06f else 0.36f
                                            val h = if (activeTool == AnnotationToolType.STICKY_NOTE) 0.05f else 0.055f
                                            onRequestTextPlacement(NormRect(nx, ny, (nx + w).coerceAtMost(0.98f), (ny + h).coerceAtMost(0.98f)))
                                        }
                                        AnnotationToolType.STAMP -> {
                                            onAddDraft(
                                                PdfAnnotationDraft(
                                                    pageIndex = pageIndex,
                                                    tool = AnnotationToolType.STAMP,
                                                    colorArgb = selectedStamp.colorArgb,
                                                    stampType = selectedStamp,
                                                    rect = NormRect(nx, ny, (nx + 0.28f).coerceAtMost(0.98f), (ny + 0.08f).coerceAtMost(0.98f))
                                                )
                                            )
                                        }
                                        AnnotationToolType.SIGNATURE -> {
                                            val sig = selectedSignature ?: return@detectTapGestures
                                            onAddDraft(
                                                PdfAnnotationDraft(
                                                    pageIndex = pageIndex,
                                                    tool = AnnotationToolType.SIGNATURE,
                                                    imagePath = sig.imagePath,
                                                    rect = NormRect(nx, ny, (nx + 0.30f).coerceAtMost(0.98f), (ny + 0.09f).coerceAtMost(0.98f))
                                                )
                                            )
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                            .pointerInput(activeTool, activeColor, strokeWidth, selectedStamp, selectedSignature, pendingImagePath) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val pt = NormPoint(
                                            (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                            (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        )
                                        if (activeTool == AnnotationToolType.FREEHAND) {
                                            activeStrokePoints = listOf(pt)
                                        } else {
                                            dragStart = pt
                                            dragEnd = pt
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val pos = change.position
                                        val pt = NormPoint(
                                            (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                            (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        )
                                        if (activeTool == AnnotationToolType.FREEHAND) {
                                            activeStrokePoints = activeStrokePoints + pt
                                        } else {
                                            dragEnd = pt
                                        }
                                    },
                                    onDragEnd = {
                                        if (activeTool == AnnotationToolType.FREEHAND && activeStrokePoints.size >= 2) {
                                            onAddDraft(
                                                PdfAnnotationDraft(
                                                    pageIndex = pageIndex,
                                                    tool = AnnotationToolType.FREEHAND,
                                                    colorArgb = activeColor.toArgb(),
                                                    strokeWidth = strokeWidth,
                                                    points = activeStrokePoints
                                                )
                                            )
                                        } else {
                                            val s = dragStart
                                            val e = dragEnd
                                            if (s != null && e != null) {
                                                val rect = NormRect(s.x, s.y, e.x, e.y)
                                                when (activeTool) {
                                                    AnnotationToolType.TEXT_BOX,
                                                    AnnotationToolType.STICKY_NOTE,
                                                    AnnotationToolType.FORM_FIELD -> onRequestTextPlacement(rect.normalized())
                                                    AnnotationToolType.SIGNATURE -> {
                                                        selectedSignature?.let { sig ->
                                                            onAddDraft(
                                                                PdfAnnotationDraft(
                                                                    pageIndex = pageIndex,
                                                                    tool = AnnotationToolType.SIGNATURE,
                                                                    imagePath = sig.imagePath,
                                                                    rect = rect.normalized()
                                                                )
                                                            )
                                                        }
                                                    }
                                                    AnnotationToolType.ADD_IMAGE -> {
                                                        pendingImagePath?.let { path ->
                                                            onAddDraft(
                                                                PdfAnnotationDraft(
                                                                    pageIndex = pageIndex,
                                                                    tool = AnnotationToolType.ADD_IMAGE,
                                                                    imagePath = path,
                                                                    rect = rect.normalized()
                                                                )
                                                            )
                                                        }
                                                    }
                                                    else -> {
                                                        onAddDraft(
                                                            PdfAnnotationDraft(
                                                                pageIndex = pageIndex,
                                                                tool = activeTool,
                                                                colorArgb = activeColor.toArgb(),
                                                                strokeWidth = strokeWidth,
                                                                stampType = selectedStamp,
                                                                rect = rect
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        activeStrokePoints = emptyList()
                                        dragStart = null
                                        dragEnd = null
                                    },
                                    onDragCancel = {
                                        activeStrokePoints = emptyList()
                                        dragStart = null
                                        dragEnd = null
                                    }
                                )
                            }
                    } else mod
                }
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    contentScale = ContentScale.FillBounds,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }

            // Live Overlay Canvas for Search Highlights, Saved Drafts, and Active Gesture Preview
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Search hit highlights
                for (hit in searchHits) {
                    hit.bounds?.let { b ->
                        drawRect(
                            color = Color(0x66FF9800),
                            topLeft = Offset(b.left * w, b.top * h),
                            size = Size(b.width * w, b.height * h)
                        )
                    }
                }

                // Existing unsaved drafts
                for (draft in existingDrafts) {
                    drawDraftPreview(draft, w, h)
                }

                // Active freehand preview
                if (activeStrokePoints.size >= 2) {
                    val path = Path().apply {
                        moveTo(activeStrokePoints[0].x * w, activeStrokePoints[0].y * h)
                        for (i in 1 until activeStrokePoints.size) {
                            lineTo(activeStrokePoints[i].x * w, activeStrokePoints[i].y * h)
                        }
                    }
                    drawPath(
                        path = path,
                        color = activeColor,
                        style = Stroke(width = strokeWidth * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Active drag rectangle preview
                val s = dragStart
                val e = dragEnd
                if (s != null && e != null) {
                    val previewDraft = PdfAnnotationDraft(
                        pageIndex = pageIndex,
                        tool = activeTool,
                        colorArgb = activeColor.toArgb(),
                        strokeWidth = strokeWidth,
                        stampType = selectedStamp,
                        rect = NormRect(s.x, s.y, e.x, e.y)
                    )
                    drawDraftPreview(previewDraft, w, h)
                }
            }

            // Subtle page badge
            Surface(
                color = Color.Black.copy(alpha = 0.45f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            ) {
                Text(
                    text = "${pageIndex + 1}",
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDraftPreview(
    draft: PdfAnnotationDraft,
    w: Float,
    h: Float
) {
    val color = Color(draft.colorArgb)
    val nr = draft.rect.normalized()
    val tl = Offset(nr.left * w, nr.top * h)
    val sz = Size(nr.width * w, nr.height * h)

    when (draft.tool) {
        AnnotationToolType.HIGHLIGHT -> {
            drawRect(color = color.copy(alpha = 0.38f), topLeft = tl, size = sz)
        }
        AnnotationToolType.UNDERLINE -> {
            drawLine(color = color, start = Offset(nr.left * w, nr.bottom * h), end = Offset(nr.right * w, nr.bottom * h), strokeWidth = draft.strokeWidth * 1.5f)
        }
        AnnotationToolType.STRIKEOUT -> {
            val midY = ((nr.top + nr.bottom) / 2f) * h
            drawLine(color = color, start = Offset(nr.left * w, midY), end = Offset(nr.right * w, midY), strokeWidth = draft.strokeWidth * 1.5f)
        }
        AnnotationToolType.FREEHAND -> {
            if (draft.points.size >= 2) {
                val path = Path().apply {
                    moveTo(draft.points[0].x * w, draft.points[0].y * h)
                    for (i in 1 until draft.points.size) {
                        lineTo(draft.points[i].x * w, draft.points[i].y * h)
                    }
                }
                drawPath(path, color = color, style = Stroke(width = draft.strokeWidth * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        AnnotationToolType.RECTANGLE,
        AnnotationToolType.TEXT_BOX,
        AnnotationToolType.FORM_FIELD,
        AnnotationToolType.STAMP,
        AnnotationToolType.SIGNATURE,
        AnnotationToolType.ADD_IMAGE -> {
            val strokeColor = if (draft.tool == AnnotationToolType.STAMP) Color(draft.stampType.colorArgb) else color
            drawRect(color = strokeColor.copy(alpha = 0.14f), topLeft = tl, size = sz)
            drawRect(color = strokeColor, topLeft = tl, size = sz, style = Stroke(width = draft.strokeWidth * 1.4f))
        }
        AnnotationToolType.ELLIPSE -> {
            drawOval(color = color, topLeft = tl, size = sz, style = Stroke(width = draft.strokeWidth * 1.5f))
        }
        AnnotationToolType.LINE,
        AnnotationToolType.ARROW -> {
            drawLine(
                color = color,
                start = Offset(draft.rect.left * w, draft.rect.top * h),
                end = Offset(draft.rect.right * w, draft.rect.bottom * h),
                strokeWidth = draft.strokeWidth * 1.6f
            )
        }
        AnnotationToolType.STICKY_NOTE -> {
            drawRect(color = Color(0xFFFEF08A), topLeft = tl, size = Size(28f, 28f))
            drawRect(color = Color(0xFFCA8A04), topLeft = tl, size = Size(28f, 28f), style = Stroke(2f))
        }
        AnnotationToolType.REDACT -> {
            drawRect(color = Color.Black.copy(alpha = 0.72f), topLeft = tl, size = sz)
            drawRect(
                color = Color(0xFFEF4444),
                topLeft = tl,
                size = sz,
                style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
            )
        }
        else -> Unit
    }
}
