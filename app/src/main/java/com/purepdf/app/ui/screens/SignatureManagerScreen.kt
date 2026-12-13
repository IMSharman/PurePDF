package com.purepdf.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.purepdf.app.AppContainer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignatureManagerScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val signatures by container.documentRepository.signatures.collectAsState()

    var modeTab by remember { mutableIntStateOf(0) } // 0=Draw, 1=Type, 2=Import
    var label by remember { mutableStateOf("My Signature") }
    var isInitials by remember { mutableStateOf(false) }
    var inkColor by remember { mutableStateOf(Color(0xFF0F172A)) }

    // Draw state
    var strokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize(800, 320)) }

    // Type state
    var typedName by remember { mutableStateOf("") }

    val importImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    container.documentRepository.saveSignatureBitmap(bmp, label, isInitials)
                    bmp.recycle()
                    Toast.makeText(context, "Signature imported!", Toast.LENGTH_SHORT).show()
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
                title = { Text("Signature Studio", fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TabRow(selectedTabIndex = modeTab) {
                Tab(selected = modeTab == 0, onClick = { modeTab = 0 }, text = { Text("Draw") })
                Tab(selected = modeTab == 1, onClick = { modeTab = 1 }, text = { Text("Type") })
                Tab(selected = modeTab == 2, onClick = { modeTab = 2 }, text = { Text("Image") })
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = isInitials,
                    onClick = { isInitials = !isInitials },
                    label = { Text("Initials") }
                )
            }

            // Ink color row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Ink:", style = MaterialTheme.typography.labelLarge)
                listOf(Color(0xFF0F172A), Color(0xFF1D4ED8), Color(0xFFB91C1C)).forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(
                                if (inkColor == c) 2.5.dp else 1.dp,
                                if (inkColor == c) MaterialTheme.colorScheme.primary else Color.LightGray,
                                CircleShape
                            )
                            .clickable { inkColor = c }
                    )
                }
            }

            when (modeTab) {
                0 -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(175.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .onSizeChanged { canvasSize = it }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { start -> currentStroke = listOf(start) },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        currentStroke = currentStroke + change.position
                                    },
                                    onDragEnd = {
                                        if (currentStroke.size >= 2) strokes = strokes + listOf(currentStroke)
                                        currentStroke = emptyList()
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            fun drawPoly(pts: List<Offset>) {
                                if (pts.size < 2) return
                                val path = Path().apply {
                                    moveTo(pts[0].x, pts[0].y)
                                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                                }
                                drawPath(path, inkColor, style = Stroke(8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                            strokes.forEach(::drawPoly)
                            drawPoly(currentStroke)
                        }
                        if (strokes.isEmpty() && currentStroke.isEmpty()) {
                            Text(
                                "Sign here with your finger",
                                color = Color.Gray,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { strokes = emptyList(); currentStroke = emptyList() },
                            modifier = Modifier.weight(1f)
                        ) { Text("Clear") }
                        Button(
                            enabled = strokes.isNotEmpty(),
                            onClick = {
                                val bmp = renderDrawnSignatureBitmap(canvasSize, strokes, inkColor.toArgb())
                                scope.launch {
                                    container.documentRepository.saveSignatureBitmap(bmp, label, isInitials)
                                    bmp.recycle()
                                    strokes = emptyList()
                                    Toast.makeText(context, "Signature saved!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Save Signature") }
                    }
                }
                1 -> {
                    OutlinedTextField(
                        value = typedName,
                        onValueChange = { typedName = it },
                        label = { Text("Type your name or initials") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = typedName.isNotBlank(),
                        onClick = {
                            val bmp = renderTypedSignatureBitmap(typedName, inkColor.toArgb())
                            scope.launch {
                                container.documentRepository.saveSignatureBitmap(bmp, label.ifBlank { typedName }, isInitials)
                                bmp.recycle()
                                typedName = ""
                                Toast.makeText(context, "Typed signature saved!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Generate & Save") }
                }
                else -> {
                    FilledTonalButton(
                        onClick = { importImageLauncher.launch("image/*") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.UploadFile, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Import Signature PNG / Photo")
                    }
                }
            }

            HorizontalDivider()
            Text("Saved Signatures (${signatures.size})", style = MaterialTheme.typography.titleMedium)

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(signatures, key = { it.id }) { sig ->
                    val bmp = remember(sig.imagePath) { BitmapFactory.decodeFile(sig.imagePath) }
                    ElevatedCard(shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = sig.label,
                                    modifier = Modifier
                                        .size(width = 120.dp, height = 48.dp)
                                        .background(Color.White, RoundedCornerShape(8.dp))
                                        .padding(4.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sig.label, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (sig.isInitials) "Initials" else "Full Signature",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                scope.launch { container.documentRepository.deleteSignature(sig.id) }
                            }) {
                                Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun renderDrawnSignatureBitmap(size: IntSize, strokes: List<List<Offset>>, colorArgb: Int): Bitmap {
    val w = size.width.coerceAtLeast(400)
    val h = size.height.coerceAtLeast(160)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorArgb
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (pts in strokes) {
        if (pts.size < 2) continue
        val path = AndroidPath().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        }
        canvas.drawPath(path, paint)
    }
    return bmp
}

private fun renderTypedSignatureBitmap(text: String, colorArgb: Int): Bitmap {
    val bmp = Bitmap.createBitmap(720, 200, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorArgb
        textSize = 78f
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        textAlign = Paint.Align.CENTER
    }
    val y = bmp.height / 2f - (paint.descent() + paint.ascent()) / 2f
    canvas.drawText(text, bmp.width / 2f, y, paint)
    return bmp
}
