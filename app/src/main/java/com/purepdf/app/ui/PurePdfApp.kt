package com.purepdf.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.purepdf.app.AppContainer
import com.purepdf.app.domain.model.AcrobatToolId
import com.purepdf.app.domain.model.AnnotationToolType
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.ui.components.DocumentPickerBottomSheet
import com.purepdf.app.ui.screens.*
import kotlinx.coroutines.launch

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun PurePdfApp(
    container: AppContainer,
    incomingUri: Uri? = null,
    incomingMimeType: String? = null,
    onConsumeIncomingIntent: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val documents by container.documentRepository.documents.collectAsState()

    var pendingToolRequiringDoc by remember { mutableStateOf<AcrobatToolId?>(null) }

    val openPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val imported = container.documentRepository.importPdfFromUri(uri)
                    navController.navigate("viewer/${imported.id}/${AnnotationToolType.NONE.name}")
                } catch (e: Exception) {
                    Toast.makeText(context, "Could not import PDF: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        container.documentRepository.ensureStarterSampleIfEmpty()
    }

    // Handle external "Open with PurePDF" or "Share to PurePDF" intents
    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            onConsumeIncomingIntent()
            try {
                if (incomingMimeType?.startsWith("image/") == true) {
                    val out = container.documentRepository.createNewOutputFile("Shared_Image")
                    container.convertEngine.imagesToPdf(listOf(incomingUri), out)
                    val reg = container.documentRepository.registerPdfFile(out, out.name, "Converted")
                    navController.navigate("viewer/${reg.id}/${AnnotationToolType.NONE.name}")
                } else {
                    val imported = container.documentRepository.importPdfFromUri(incomingUri)
                    navController.navigate("viewer/${imported.id}/${AnnotationToolType.NONE.name}")
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Could not open shared file: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun shareDocument(doc: PdfDocumentItem) {
        try {
            val intent = container.documentRepository.createShareIntent(doc.file, "application/pdf")
            context.startActivity(Intent.createChooser(intent, "Share ${doc.name}"))
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun dispatchToolWithDoc(toolId: AcrobatToolId, doc: PdfDocumentItem) {
        when (toolId) {
            AcrobatToolId.VIEW_READ -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.NONE.name}")
            AcrobatToolId.ANNOTATE -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.HIGHLIGHT.name}")
            AcrobatToolId.EDIT_TEXT_IMAGE -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.TEXT_BOX.name}")
            AcrobatToolId.REDACT -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.REDACT.name}")
            AcrobatToolId.FILL_SIGN -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.SIGNATURE.name}")
            AcrobatToolId.CREATE_FORM -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.FORM_FIELD.name}")
            AcrobatToolId.ORGANIZE_PAGES,
            AcrobatToolId.CROP_PAGES,
            AcrobatToolId.ROTATE_PAGES,
            AcrobatToolId.EXTRACT_PAGES -> navController.navigate("organize/${doc.id}")
            AcrobatToolId.COMPRESS_PDF -> navController.navigate("protect/${doc.id}/compress")
            AcrobatToolId.PROTECT_PASSWORD -> navController.navigate("protect/${doc.id}/protect")
            AcrobatToolId.UNLOCK_PDF -> navController.navigate("protect/${doc.id}/unlock")
            AcrobatToolId.WATERMARK -> navController.navigate("protect/${doc.id}/watermark")
            AcrobatToolId.HEADER_FOOTER_BATES -> navController.navigate("protect/${doc.id}/header")
            AcrobatToolId.FLATTEN_PDF,
            AcrobatToolId.SANITIZE_PDF -> navController.navigate("protect/${doc.id}/sanitize")
            AcrobatToolId.METADATA_PROPERTIES -> navController.navigate("protect/${doc.id}/metadata")
            AcrobatToolId.OCR_RECOGNIZE -> navController.navigate("ocr?docId=${doc.id}")
            else -> navController.navigate("viewer/${doc.id}/${AnnotationToolType.NONE.name}")
        }
    }

    fun launchTool(toolId: AcrobatToolId) {
        when (toolId) {
            AcrobatToolId.SCAN_DOCUMENT -> navController.navigate("scanner")
            AcrobatToolId.MERGE_PDF -> navController.navigate("merge_split/0")
            AcrobatToolId.SPLIT_PDF -> navController.navigate("merge_split/1")
            AcrobatToolId.SIGNATURE_LIBRARY -> navController.navigate("signatures")
            AcrobatToolId.IMAGES_TO_PDF,
            AcrobatToolId.DOCX_TO_PDF -> navController.navigate("convert/to_pdf")
            AcrobatToolId.TEXT_TO_PDF -> navController.navigate("convert/text_to_pdf")
            AcrobatToolId.PDF_TO_IMAGES,
            AcrobatToolId.PDF_TO_TEXT,
            AcrobatToolId.PDF_TO_DOCX -> navController.navigate("convert/from_pdf")
            AcrobatToolId.COMPARE_PDF -> navController.navigate("compare")
            AcrobatToolId.OCR_RECOGNIZE -> navController.navigate("ocr")
            else -> {
                // Single-document tool: ask user which PDF to work on
                pendingToolRequiringDoc = toolId
            }
        }
    }

    val topTabs = remember {
        listOf(
            BottomNavTab("home", "Home", Icons.Default.Home),
            BottomNavTab("tools", "Tools", Icons.Default.Build),
            BottomNavTab("scanner", "Scan", Icons.Default.DocumentScanner),
            BottomNavTab("files", "Files", Icons.Default.Folder)
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in topTabs.map { it.route }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (showBottomBar) innerPadding else androidx.compose.foundation.layout.PaddingValues())
        ) {
            NavHost(
                navController = navController,
                startDestination = "home"
            ) {
                composable("home") {
                    HomeScreen(
                        documents = documents,
                        renderEngine = container.renderEngine,
                        onOpenDocument = { doc ->
                            navController.navigate("viewer/${doc.id}/${AnnotationToolType.NONE.name}")
                        },
                        onImportPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                        onLaunchTool = ::launchTool,
                        onToggleStar = { doc -> scope.launch { container.documentRepository.toggleStar(doc.id) } },
                        onShare = ::shareDocument,
                        onDelete = { doc -> scope.launch { container.documentRepository.deleteDocument(doc.id) } }
                    )
                }

                composable("tools") {
                    ToolsScreen(onSelectTool = ::launchTool)
                }

                composable("scanner") {
                    ScannerScreen(
                        container = container,
                        onOpenDocument = { id ->
                            navController.navigate("viewer/$id/${AnnotationToolType.NONE.name}")
                        }
                    )
                }

                composable("files") {
                    FilesScreen(
                        documents = documents,
                        renderEngine = container.renderEngine,
                        onOpenDocument = { doc ->
                            navController.navigate("viewer/${doc.id}/${AnnotationToolType.NONE.name}")
                        },
                        onImportPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                        onCreateFromText = { navController.navigate("convert/text_to_pdf") },
                        onToggleStar = { doc -> scope.launch { container.documentRepository.toggleStar(doc.id) } },
                        onShare = ::shareDocument,
                        onDelete = { doc -> scope.launch { container.documentRepository.deleteDocument(doc.id) } }
                    )
                }

                composable(
                    route = "viewer/{docId}/{tool}",
                    arguments = listOf(
                        navArgument("docId") { type = NavType.StringType },
                        navArgument("tool") { type = NavType.StringType }
                    )
                ) { entry ->
                    val docId = entry.arguments?.getString("docId") ?: return@composable
                    val toolName = entry.arguments?.getString("tool") ?: AnnotationToolType.NONE.name
                    val initialTool = runCatching { AnnotationToolType.valueOf(toolName) }.getOrDefault(AnnotationToolType.NONE)
                    ViewerScreen(
                        documentId = docId,
                        initialTool = initialTool,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onOpenOrganize = { id -> navController.navigate("organize/$id") },
                        onOpenProtectTool = { id, section -> navController.navigate("protect/$id/$section") },
                        onOpenOcr = { id -> navController.navigate("ocr?docId=$id") },
                        onOpenSignatures = { navController.navigate("signatures") },
                        onShare = ::shareDocument
                    )
                }

                composable(
                    route = "organize/{docId}",
                    arguments = listOf(navArgument("docId") { type = NavType.StringType })
                ) { entry ->
                    val docId = entry.arguments?.getString("docId") ?: return@composable
                    OrganizePagesScreen(
                        documentId = docId,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onSavedOpenDocument = { id ->
                            navController.navigate("viewer/$id/${AnnotationToolType.NONE.name}") {
                                popUpTo("organize/$docId") { inclusive = true }
                            }
                        }
                    )
                }

                composable(
                    route = "merge_split/{tab}",
                    arguments = listOf(navArgument("tab") { type = NavType.IntType })
                ) { entry ->
                    val tab = entry.arguments?.getInt("tab") ?: 0
                    MergeSplitScreen(
                        initialTab = tab,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onImportPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                        onOpenDocument = { id ->
                            navController.navigate("viewer/$id/${AnnotationToolType.NONE.name}")
                        }
                    )
                }

                composable("signatures") {
                    SignatureManagerScreen(
                        container = container,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = "convert/{mode}",
                    arguments = listOf(navArgument("mode") { type = NavType.StringType })
                ) { entry ->
                    val mode = entry.arguments?.getString("mode") ?: "to_pdf"
                    ConvertScreen(
                        initialMode = mode,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onImportPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                        onOpenDocument = { id ->
                            navController.navigate("viewer/$id/${AnnotationToolType.NONE.name}")
                        }
                    )
                }

                composable(
                    route = "protect/{docId}/{section}",
                    arguments = listOf(
                        navArgument("docId") { type = NavType.StringType },
                        navArgument("section") { type = NavType.StringType }
                    )
                ) { entry ->
                    val docId = entry.arguments?.getString("docId") ?: return@composable
                    val section = entry.arguments?.getString("section") ?: "compress"
                    ProtectOptimizeScreen(
                        documentId = docId,
                        initialSection = section,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onOpenDocument = { id ->
                            navController.navigate("viewer/$id/${AnnotationToolType.NONE.name}")
                        }
                    )
                }

                composable("compare") {
                    CompareScreen(
                        container = container,
                        onBack = { navController.popBackStack() },
                        onImportPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }

                composable(
                    route = "ocr?docId={docId}",
                    arguments = listOf(
                        navArgument("docId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val docId = entry.arguments?.getString("docId")
                    OcrScreen(
                        initialDocumentId = docId,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onImportPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                        onOpenDocument = { id ->
                            navController.navigate("viewer/$id/${AnnotationToolType.NONE.name}")
                        }
                    )
                }
            }
        }
    }

    pendingToolRequiringDoc?.let { toolId ->
        DocumentPickerBottomSheet(
            title = "Select PDF to Continue",
            documents = documents,
            onDismiss = { pendingToolRequiringDoc = null },
            onSelect = { doc ->
                pendingToolRequiringDoc = null
                dispatchToolWithDoc(toolId, doc)
            },
            onImportNew = {
                pendingToolRequiringDoc = null
                openPdfLauncher.launch(arrayOf("application/pdf"))
            }
        )
    }
}
