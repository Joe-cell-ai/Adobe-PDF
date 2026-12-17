package com.joecell.adobepdf

import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.graphics.Rect
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Ink = Color(0xFF1B1B1B)
private val Accent = Color(0xFF1473E6)
private val Canvas = Color(0xFFFFFFFF)

private enum class PdfScreen { HOME, VIEWER, ORGANIZER }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val nightMode = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = if (nightMode) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (nightMode) 0 else android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        setContent {
            MaterialTheme(
                colorScheme = if (nightMode) darkColorScheme(primary = Accent) else lightColorScheme(primary = Accent, background = Canvas),
                shapes = Shapes(
                    small = RoundedCornerShape(10.dp),
                    medium = RoundedCornerShape(16.dp),
                    large = RoundedCornerShape(22.dp)
                )
            ) { PdfHome() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfHome() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val selectionHostView = androidx.compose.ui.platform.LocalView.current
    val launchIntent = remember { (context as? android.app.Activity)?.intent }
    val launchUri = remember { launchIntent?.data }
    val createPdfFromImages = remember { launchIntent?.getBooleanExtra("create_pdf_from_images", false) == true }
    val createPdfText = remember { launchIntent?.getStringExtra("create_pdf_text") }
    val fillSignOnOpen = remember { launchIntent?.getBooleanExtra("fill_sign_on_open", false) == true }
    val organizeOnOpen = remember { launchIntent?.getBooleanExtra("organize_pages_on_open", false) == true }
    val runOcrOnOpen = remember { launchIntent?.getBooleanExtra("run_ocr_on_open", false) == true }
    val compressPdfOnOpen = remember { launchIntent?.getBooleanExtra("compress_pdf_on_open", false) == true }
    val toolActionOnOpen = remember { launchIntent?.getStringExtra("tool_action_on_open").orEmpty() }
    val openBatchTools = remember { launchIntent?.getBooleanExtra("show_batch_tools", false) == true }
    val mergePdfUris = remember {
        launchIntent?.getParcelableArrayListExtra<Uri>("merge_pdf_uris")?.toList().orEmpty()
    }
    val engine = remember { PdfEngine(context) }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(launchUri?.let { listOf(it) } ?: emptyList()) }
    var activeUri by remember { mutableStateOf<Uri?>(launchUri) }
    val editHistory = remember { PdfEditHistory(maxEntries = 30) }
    var historyRevision by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf(if (launchUri != null) PdfScreen.VIEWER else PdfScreen.HOME) }
    var message by remember { mutableStateOf("Your documents stay on this device during processing.") }
    var busy by remember { mutableStateOf(false) }
    var output by remember { mutableStateOf<File?>(null) }
    var extractedImageOutput by remember { mutableStateOf<File?>(null) }
    var compressionQuality by remember { mutableFloatStateOf(68f) }
    var showCompressionDialog by remember { mutableStateOf(false) }
    var showImageExportDialog by remember { mutableStateOf(false) }
    var exportFirstPage by remember { mutableStateOf("1") }
    var exportLastPage by remember { mutableStateOf("1") }
    var exportQuality by remember { mutableStateOf("85") }
    var exportMaxDimension by remember { mutableStateOf("2400") }
    var zipOutput by remember { mutableStateOf<File?>(null) }
    var textToAdd by remember { mutableStateOf("Approved") }
    var textPage by remember { mutableStateOf("1") }
    var textX by remember { mutableStateOf("8") }
    var textY by remember { mutableStateOf("10") }
    var textSize by remember { mutableStateOf("14") }
    var pageCount by remember { mutableIntStateOf(0) }
    var showTextDialog by remember { mutableStateOf(false) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var signatureText by remember { mutableStateOf("") }
    var signaturePage by remember { mutableStateOf("1") }
    var signatureLeft by remember { mutableStateOf("8") }
    var signatureTop by remember { mutableStateOf("72") }
    var signatureWidth by remember { mutableStateOf("32") }
    var signatureHeight by remember { mutableStateOf("12") }
    var notePage by remember { mutableStateOf("1") }
    var highlightPage by remember { mutableStateOf("1") }
    var showHighlightDialog by remember { mutableStateOf(false) }
    var linkPage by remember { mutableStateOf("1") }
    var imagePage by remember { mutableStateOf("1") }
    var imageX by remember { mutableStateOf("29") }
    var imageY by remember { mutableStateOf("30") }
    var imageWidth by remember { mutableStateOf("42") }
    var imageHeight by remember { mutableStateOf("35") }
    var showImagePlacementDialog by remember { mutableStateOf(false) }
    var replaceImageArea by remember { mutableStateOf(false) }
    var replaceEmbeddedImage by remember { mutableStateOf(false) }
    var embeddedImageName by remember { mutableStateOf("") }
    var embeddedImageItems by remember { mutableStateOf<List<PdfEmbeddedImageInfo>>(emptyList()) }
    var showEmbeddedImageDialog by remember { mutableStateOf(false) }
    var showEmbeddedImageTransformDialog by remember { mutableStateOf(false) }
    var embeddedImageOccurrence by remember { mutableIntStateOf(0) }
    var embeddedImageLeft by remember { mutableStateOf("10") }
    var embeddedImageTop by remember { mutableStateOf("10") }
    var embeddedImageWidth by remember { mutableStateOf("40") }
    var embeddedImageHeight by remember { mutableStateOf("30") }
    var showNoteDialog by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkText by remember { mutableStateOf("https://") }
    var linkLeft by remember { mutableStateOf("8") }
    var linkTop by remember { mutableStateOf("10") }
    var linkWidth by remember { mutableStateOf("84") }
    var linkHeight by remember { mutableStateOf("6") }
    var showMetadataDialog by remember { mutableStateOf(false) }
    var metadataTitle by remember { mutableStateOf("") }
    var metadataAuthor by remember { mutableStateOf("") }
    var metadataSubject by remember { mutableStateOf("") }
    var metadataKeywords by remember { mutableStateOf("") }
    var showProtectDialog by remember { mutableStateOf(false) }
    var userPassword by remember { mutableStateOf("") }
    var ownerPassword by remember { mutableStateOf("") }
    var showCropDialog by remember { mutableStateOf(false) }
    var cropLeft by remember { mutableStateOf("5") }
    var cropTop by remember { mutableStateOf("5") }
    var cropRight by remember { mutableStateOf("95") }
    var cropBottom by remember { mutableStateOf("95") }
    var showUnlockDialog by remember { mutableStateOf(false) }
    var unlockPassword by remember { mutableStateOf("") }

    var showPositionDialog by remember { mutableStateOf(false) }
    var positionX by remember { mutableStateOf("10") }
    var positionY by remember { mutableStateOf("15") }
    var positionPage by remember { mutableStateOf("1") }
    var positionFontSize by remember { mutableStateOf("16") }
    var showRedactDialog by remember { mutableStateOf(false) }
    var showWhiteoutDialog by remember { mutableStateOf(false) }
    var showTextReplaceDialog by remember { mutableStateOf(false) }
    var replaceTextValue by remember { mutableStateOf("") }
    var replaceTextPage by remember { mutableStateOf("1") }
    var replaceTextLeft by remember { mutableStateOf("20") }
    var replaceTextTop by remember { mutableStateOf("25") }
    var replaceTextWidth by remember { mutableStateOf("60") }
    var replaceTextHeight by remember { mutableStateOf("8") }
    var replaceTextFontSize by remember { mutableStateOf("14") }
    var showMarkupDialog by remember { mutableStateOf(false) }
    var showTextObjectEditDialog by remember { mutableStateOf(false) }
    var existingTextPage by remember { mutableStateOf("1") }
    var existingTextOriginal by remember { mutableStateOf("") }
    var existingTextReplacement by remember { mutableStateOf("") }
    var textSelectionMode by remember { mutableStateOf(false) }
    var selectedPdfTextPage by remember { mutableIntStateOf(-1) }
    var selectedPdfTextStart by remember { mutableIntStateOf(-1) }
    var selectedPdfTextEnd by remember { mutableIntStateOf(-1) }
    var selectedPdfText by remember { mutableStateOf("") }
    var selectionMenuOffset by remember { mutableStateOf(androidx.compose.ui.unit.IntOffset(16, 96)) }
    var selectionActionMode by remember { mutableStateOf<ActionMode?>(null) }
    var markupType by remember { mutableStateOf("Underline") }
    var markupPage by remember { mutableStateOf("1") }
    var markupLeft by remember { mutableStateOf("10") }
    var markupTop by remember { mutableStateOf("20") }
    var markupWidth by remember { mutableStateOf("70") }
    var markupHeight by remember { mutableStateOf("3") }
    var whiteoutPage by remember { mutableStateOf("1") }
    var whiteoutLeft by remember { mutableStateOf("25") }
    var whiteoutTop by remember { mutableStateOf("25") }
    var whiteoutWidth by remember { mutableStateOf("35") }
    var whiteoutHeight by remember { mutableStateOf("12") }
    var redactLeft by remember { mutableStateOf("25") }
    var redactTop by remember { mutableStateOf("25") }
    var redactWidth by remember { mutableStateOf("35") }
    var redactHeight by remember { mutableStateOf("12") }
    var redactPage by remember { mutableStateOf("1") }
    var showFormDialog by remember { mutableStateOf(false) }
    var formFieldNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var formFieldName by remember { mutableStateOf("") }
    var formFieldValue by remember { mutableStateOf("") }
    var showCreateFormFieldDialog by remember { mutableStateOf(false) }
    var newFormFieldName by remember { mutableStateOf("field_1") }
    var newFormFieldPage by remember { mutableStateOf("1") }
    var newFormFieldLeft by remember { mutableStateOf("10") }
    var newFormFieldTop by remember { mutableStateOf("20") }
    var newFormFieldWidth by remember { mutableStateOf("40") }
    var newFormFieldHeight by remember { mutableStateOf("6") }
    var annotationItems by remember { mutableStateOf<List<PdfAnnotationInfo>>(emptyList()) }
    var annotationIndex by remember { mutableIntStateOf(0) }
    var annotationPage by remember { mutableStateOf("1") }
    var annotationX by remember { mutableStateOf("") }
    var annotationY by remember { mutableStateOf("") }
    var annotationWidth by remember { mutableStateOf("") }
    var annotationHeight by remember { mutableStateOf("") }
    var showAnnotationDialog by remember { mutableStateOf(false) }
    var signatureStrokes by remember { mutableStateOf<List<List<Pair<Float, Float>>>>(emptyList()) }
    var showDrawnSignatureDialog by remember { mutableStateOf(false) }
    var replaceSignatureArea by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var documentMenuExpanded by remember { mutableStateOf(false) }
    var showDocumentSearch by remember { mutableStateOf(false) }
    var documentSearchQuery by remember { mutableStateOf("") }
    var activeBottomTool by remember { mutableStateOf("Edit PDF") }
    var showMoreTools by remember { mutableStateOf(false) }
    var showEditorWorkspace by remember { mutableStateOf(false) }
    var readAloud by remember { mutableStateOf(false) }
    var showReflowText by remember { mutableStateOf(false) }
    var reflowDocumentText by remember { mutableStateOf("") }
    var reflowBusy by remember { mutableStateOf(false) }
    var searchMatches by remember { mutableStateOf<List<PdfSearchMatch>>(emptyList()) }
    var searchBusy by remember { mutableStateOf(false) }
    var batchAction by remember { mutableStateOf("Rotate pages") }
    var showBatchDialog by remember { mutableStateOf(false) }
    var lastProtectedPassword by remember { mutableStateOf<String?>(null) }
    val readerListState = rememberLazyListState()
    var speechReady by remember { mutableStateOf(false) }
    val textToSpeech = remember(context) {
        TextToSpeech(context.applicationContext, { status -> speechReady = status == TextToSpeech.SUCCESS })
    }
    DisposableEffect(textToSpeech) {
        onDispose { textToSpeech.stop(); textToSpeech.shutdown() }
    }
    LaunchedEffect(activeUri) {
        textToSpeech.stop()
        readAloud = false
        showReflowText = false
        reflowDocumentText = ""
        searchMatches = emptyList()
    }

    LaunchedEffect(pageCount, showImageExportDialog) {
        if (showImageExportDialog && exportLastPage == "1" && pageCount > 1) exportLastPage = pageCount.toString()
    }

    LaunchedEffect(openBatchTools) { if (openBatchTools) showBatchDialog = true }

    val pageOrder = remember { mutableStateListOf<Int>() }
    val selectedPages = remember { mutableStateListOf<Int>() }
    val rotations = remember { mutableStateMapOf<Int, Int>() }

    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { selected = it }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selected = listOf(uri)
            editHistory.clear()
            historyRevision++
            output = null
            activeUri = uri
            screen = PdfScreen.VIEWER
        }
    }
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val file = zipOutput
        if (uri != null && file != null) runCatching { engine.saveToUri(file, context.contentResolver, uri) }
            .onSuccess { message = "ZIP archive saved successfully." }
            .onFailure { message = it.message ?: "ZIP save failed." }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = output
        if (uri != null && file != null) runCatching { engine.savePdfToUri(file, context.contentResolver, uri, lastProtectedPassword) }
            .onSuccess { verification -> message = "Saved and reopened successfully · ${verification.pageCount} pages · ${verification.byteCount} bytes. Original PDF is unchanged." }
            .onFailure { message = it.message ?: "Save failed." }
    }
    val saveImageFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val file = extractedImageOutput
        if (uri != null && file != null) runCatching { engine.saveToUri(file, context.contentResolver, uri) }
            .onSuccess { message = "Embedded image exported successfully." }
            .onFailure { message = it.message ?: "Image export failed." }
    }

    LaunchedEffect(activeUri) {
        val uri = activeUri ?: return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { engine.pageCount(uri) } }
            .onSuccess { count ->
                pageCount = count
                pageOrder.clear()
                pageOrder.addAll((0 until count).toList())
                selectedPages.clear()
                rotations.clear()
            }
            .onFailure { message = it.message ?: "Could not read this PDF." }
    }

    fun runOperation(label: String, task: suspend () -> File) {
        scope.launch {
            busy = true
            message = "$label…"
            var beforeSnapshot: File? = null
            try {
                val beforeUri = activeUri
                if (beforeUri != null) {
                    beforeSnapshot = withContext(Dispatchers.IO) {
                        val snapshot = File(context.cacheDir, "pdf_history_" + System.nanoTime() + "_before.pdf")
                        val input = if (beforeUri.scheme == "file") File(beforeUri.path ?: error("Invalid draft path.")).inputStream() else context.contentResolver.openInputStream(beforeUri) ?: error("Cannot snapshot PDF.")
                        input.use { source -> snapshot.outputStream().use { target -> source.copyTo(target) } }
                        snapshot
                    }
                }
                val result = withContext(Dispatchers.IO) { task() }
                if (label == "Protecting PDF") beforeSnapshot?.delete()
                else if (beforeSnapshot != null) { editHistory.record(beforeSnapshot!!, result, label); historyRevision++ }
                output = result
                lastProtectedPassword = if (label == "Protecting PDF") userPassword else null
                if (label == "Protecting PDF") { userPassword = ""; ownerPassword = "" }
                else activeUri = Uri.fromFile(result)
                message = if (label == "Protecting PDF") "Protected copy ready to save. The unlocked source remains open in the reader."
                    else "$label completed. Undo is available; save the PDF to keep changes."
            } catch (e: Exception) { beforeSnapshot?.delete(); message = e.message ?: "$label failed." }
            finally { busy = false }
        }
    }

    LaunchedEffect(selectedPdfTextPage, selectedPdfTextStart, selectedPdfTextEnd, selectedPdfText) {
        val hasSelection = selectedPdfTextStart >= 0 &&
            selectedPdfTextEnd > selectedPdfTextStart && selectedPdfText.isNotBlank()
        if (!hasSelection) {
            selectionActionMode?.finish()
            selectionActionMode = null
        } else {
            val currentMode = selectionActionMode
            if (currentMode != null) {
                currentMode.invalidateContentRect()
            } else {
                val callback = object : ActionMode.Callback2() {
                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                        // Keep Copy in Android’s primary action slot; formatting actions remain in the native overflow list.
                        menu.add(Menu.NONE, 1, 0, "Copy").apply {
                            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                        }
                        menu.add(Menu.NONE, 2, 1, "Highlight")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        menu.add(Menu.NONE, 3, 2, "Underline")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        menu.add(Menu.NONE, 4, 3, "Strikethrough")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        return true
                    }

                    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

                    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                        val docUri = activeUri ?: selected.firstOrNull() ?: return false
                        val page = selectedPdfTextPage
                        val start = selectedPdfTextStart
                        val end = selectedPdfTextEnd
                        when (item.itemId) {
                            1 -> {
                                val systemClipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                systemClipboard.setPrimaryClip(android.content.ClipData.newPlainText("PDF text", selectedPdfText))
                                message = "Selected PDF text copied."
                            }
                            2, 3, 4 -> {
                                val markup = when (item.itemId) {
                                    2 -> "highlight"
                                    3 -> "underline"
                                    else -> "strikethrough"
                                }
                                val label = when (item.itemId) {
                                    2 -> "Highlighting"
                                    3 -> "Underlining"
                                    else -> "Striking through"
                                }
                                runOperation("$label selected PDF text") {
                                    engine.addTextMarkupForSelection(docUri, page, start, end, markup)
                                }
                            }
                            else -> return false
                        }
                        selectedPdfTextStart = -1
                        selectedPdfTextEnd = -1
                        selectedPdfText = ""
                        mode.finish()
                        return true
                    }

                    override fun onDestroyActionMode(mode: ActionMode) {
                        if (selectionActionMode === mode) selectionActionMode = null
                    }

                    override fun onGetContentRect(mode: ActionMode, view: android.view.View, outRect: Rect) {
                        val hostLocation = IntArray(2)
                        view.getLocationInWindow(hostLocation)
                        val x = selectionMenuOffset.x - hostLocation[0]
                        val y = selectionMenuOffset.y - hostLocation[1]
                        outRect.set(x, y, x + 1, y + 1)
                    }
                }
                selectionActionMode = selectionHostView.startActionMode(callback, ActionMode.TYPE_FLOATING)
            }
        }
    }

    val pickManyForMerge = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size >= 2) runOperation("Merging PDFs") { engine.merge(uris) }
        else if (uris.isNotEmpty()) message = "Select at least two PDFs to merge."
    }

    val pickBatchPdfs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            message = "Running $batchAction on ${uris.size} PDF(s)…"
            try {
                val result = withContext(Dispatchers.IO) { engine.batchProcess(uris, batchAction) }
                zipOutput = result.archive
                message = "Batch complete: ${result.succeeded} succeeded, ${result.failed} failed. Save the ZIP with the per-file report."
            } catch (e: Exception) { message = e.message ?: "Batch processing failed." }
            finally { busy = false }
        }
    }

    val pickImagesForPdf = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { imageUris ->
        if (imageUris.isNotEmpty()) runOperation("Converting images to PDF") { engine.imagesToPdf(imageUris) }
    }

    LaunchedEffect(mergePdfUris) {
        if (mergePdfUris.size >= 2) {
            screen = PdfScreen.VIEWER
            message = "Combining ${mergePdfUris.size} selected PDFs in the chosen order."
            runOperation("Merging PDFs") { engine.merge(mergePdfUris) }
        } else if (mergePdfUris.isNotEmpty()) {
            message = "Select at least two PDF files to merge."
        }
    }

    LaunchedEffect(createPdfText) {
        val text = createPdfText
        if (!text.isNullOrBlank()) {
            screen = PdfScreen.VIEWER
            message = "Creating your PDF document."
            runOperation("Creating PDF") { engine.createPdfFromText("My document", text) }
        }
    }

    LaunchedEffect(createPdfFromImages) {
        if (createPdfFromImages) {
            message = "Choose one or more images to create a PDF."
            pickImagesForPdf.launch("image/*")
        }
    }
    LaunchedEffect(fillSignOnOpen, launchUri) {
        if (fillSignOnOpen && launchUri != null) {
            screen = PdfScreen.VIEWER
            showSignatureDialog = true
            message = "Choose a typed or handwritten signature for this PDF."
        }
    }
    LaunchedEffect(organizeOnOpen, launchUri) {
        if (organizeOnOpen && launchUri != null) {
            screen = PdfScreen.ORGANIZER
            message = "Reorder, rotate, duplicate, extract or delete pages."
        }
    }
    LaunchedEffect(runOcrOnOpen, launchUri) {
        val uri = launchUri
        if (runOcrOnOpen && uri != null) {
            screen = PdfScreen.VIEWER
            runOperation("Creating searchable PDF") { engine.createSearchablePdf(uri) }
        }
    }
    LaunchedEffect(compressPdfOnOpen, launchUri) {
        if (compressPdfOnOpen && launchUri != null) {
            screen = PdfScreen.VIEWER
            showCompressionDialog = true
            message = "Choose compression quality. The original PDF will remain unchanged until you save the compressed copy."
        }
    }
    LaunchedEffect(toolActionOnOpen, launchUri) {
        if (launchUri == null || toolActionOnOpen.isBlank()) return@LaunchedEffect
        screen = PdfScreen.VIEWER
        when (toolActionOnOpen) {
            "Edit PDF" -> { showEditorWorkspace = true; activeBottomTool = "Edit PDF"; message = "Edit PDF workspace ready. Select existing text or choose an editing tool." }
            "Fill & Sign" -> showSignatureDialog = true
            "Add comments" -> showNoteDialog = true
            "Organize pages" -> screen = PdfScreen.ORGANIZER
            "Split PDF" -> {
                busy = true
                try {
                    zipOutput = withContext(Dispatchers.IO) { engine.splitToZip(launchUri) }
                    message = "Split complete: $pageCount single-page PDFs. Use Save ZIP."
                } catch (e: Exception) { message = e.message ?: "Split failed." }
                finally { busy = false }
            }
            "Remove blank pages" -> runOperation("Removing blank pages") { engine.removeBlankPages(launchUri) }
            "PDF to images" -> {
                exportLastPage = pageCount.coerceAtLeast(1).toString()
                showImageExportDialog = true
            }
            "Crop PDF" -> showCropDialog = true
            "Protect PDF" -> showProtectDialog = true
            "Unlock PDF" -> showUnlockDialog = true
            "Redact PDF" -> showRedactDialog = true
            "Edit metadata" -> showMetadataDialog = true
            "Batch PDF workflows" -> showBatchDialog = true
            "Add form fields" -> {
                busy = true
                try {
                    formFieldNames = withContext(Dispatchers.IO) { engine.listFormFields(launchUri) }
                    formFieldName = formFieldNames.firstOrNull().orEmpty()
                    formFieldValue = ""
                    showFormDialog = true
                    if (formFieldNames.isEmpty()) message = "No existing form fields. Choose Create field to add one."
                } catch (e: Exception) { message = e.message ?: "Could not inspect form fields." }
                finally { busy = false }
            }
        }
    }

    fun undoEdit() { val restored = editHistory.undo() ?: return; historyRevision++; activeUri = Uri.fromFile(restored); output = restored; message = "Undo restored the previous PDF snapshot." }
    fun redoEdit() { val restored = editHistory.redo() ?: return; historyRevision++; activeUri = Uri.fromFile(restored); output = restored; message = "Redo restored the edited PDF snapshot." }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { imageUri ->
        val documentUri = activeUri
        if (imageUri != null && documentUri != null) {
            when {
                replaceEmbeddedImage -> {
                    val targetPage = (imagePage.toIntOrNull() ?: 1) - 1
                    val resource = embeddedImageName
                    val occurrence = embeddedImageOccurrence
                    replaceEmbeddedImage = false
                    runOperation("Replacing embedded PDF image") {
                        engine.replaceEmbeddedImage(documentUri, imageUri, targetPage, resource, occurrence)
                    }
                }
                replaceImageArea -> runOperation("Replacing image region") {
                    engine.replaceImageRegion(documentUri, imageUri, (imagePage.toIntOrNull() ?: 1) - 1,
                        (imageX.toFloatOrNull() ?: 29f) / 100f, (imageY.toFloatOrNull() ?: 30f) / 100f,
                        (imageWidth.toFloatOrNull() ?: 42f) / 100f, (imageHeight.toFloatOrNull() ?: 35f) / 100f)
                }
                else -> runOperation("Inserting image") {
                    engine.insertImage(documentUri, imageUri, (imagePage.toIntOrNull() ?: 1) - 1,
                        (imageX.toFloatOrNull() ?: 29f) / 100f, (imageY.toFloatOrNull() ?: 30f) / 100f,
                        (imageWidth.toFloatOrNull() ?: 42f) / 100f,
                        (imageHeight.toFloatOrNull() ?: 35f) / 100f)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { if (screen != PdfScreen.VIEWER) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(if (screen == PdfScreen.HOME) "Acrobat" else activeUri?.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Organize pages",
                            fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 16.sp, maxLines = 1)
                        Text(if (screen == PdfScreen.HOME) "PDF tools and documents" else "Select, reorder and manage pages",
                            fontSize = 11.sp, color = Color(0xFF666666), maxLines = 1)
                    }
                } },
                navigationIcon = {
                    if (screen != PdfScreen.HOME) IconButton(onClick = { screen = if (screen == PdfScreen.ORGANIZER) PdfScreen.VIEWER else PdfScreen.HOME }) {
                        Icon(Icons.Default.ArrowBack, "Back", tint = Ink)
                    } else Icon(Icons.Default.PictureAsPdf, "Acrobat", tint = Color(0xFFDF1F26), modifier = Modifier.padding(start = 16.dp).size(26.dp))
                },
                actions = {
                    if (screen == PdfScreen.VIEWER && activeUri != null) {
                        IconButton(onClick = {
                            if (readAloud) { textToSpeech.stop(); readAloud = false }
                            else if (!speechReady) message = "Android text-to-speech is not ready. Check that a speech engine is installed."
                            else {
                                val readingUri = activeUri ?: return@IconButton
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { engine.getDocumentText(readingUri) } }
                                        .onSuccess { text ->
                                            if (text.isBlank()) message = "No selectable text. Use OCR before reading aloud."
                                            else {
                                                // Android TTS has an utterance length limit. Speak in bounded chunks.
                                                textToSpeech.language = java.util.Locale.getDefault()
                                                text.chunked(2500).forEachIndexed { index, chunk ->
                                                    textToSpeech.speak(chunk, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "pdf_$index")
                                                }
                                                readAloud = true
                                            }
                                        }.onFailure { message = it.message ?: "Read aloud failed." }
                                }
                            }
                        }) { Icon(if (readAloud) Icons.Default.VolumeUp else Icons.Default.VolumeOff, "Read aloud / stop", tint = Ink) }
                        IconButton(onClick = {
                            showReflowText = true
                            val readingUri = activeUri ?: return@IconButton
                            scope.launch {
                                reflowBusy = true
                                runCatching { withContext(Dispatchers.IO) { engine.getDocumentText(readingUri) } }
                                    .onSuccess { reflowDocumentText = it }
                                    .onFailure { message = it.message ?: "Text view failed." }
                                reflowBusy = false
                            }
                        }) { Icon(Icons.Default.Article, "Reflowed text view", tint = Ink) }
                        IconButton(onClick = { showDocumentSearch = true }) { Icon(Icons.Default.Search, "Search in PDF", tint = Ink) }
                        IconButton(onClick = {
                            runCatching {
                                val documentUri = activeUri
                                if (documentUri == null) {
                                    message = "Open a PDF before sharing."
                                } else {
                                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        val sharable = if (documentUri.scheme == "file") {
                                            androidx.core.content.FileProvider.getUriForFile(context,
                                                "${context.packageName}.fileprovider", File(documentUri.path ?: error("Invalid PDF path.")))
                                        } else documentUri
                                        putExtra(android.content.Intent.EXTRA_STREAM, sharable)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Share PDF"))
                                }
                            }.onFailure { message = it.message ?: "Unable to share this PDF." }
                        }) { Icon(Icons.Default.Share, "Share PDF", tint = Ink) }
                        Box {
                            IconButton(onClick = { documentMenuExpanded = true }) { Icon(Icons.Default.MoreVert, "More", tint = Ink) }
                            DropdownMenu(expanded = documentMenuExpanded, onDismissRequest = { documentMenuExpanded = false }) {
                                DropdownMenuItem(text = { Text("Organize pages") }, leadingIcon = { Icon(Icons.Default.GridView, null) }, onClick = { documentMenuExpanded = false; screen = PdfScreen.ORGANIZER })
                                DropdownMenuItem(text = { Text("Document properties") }, leadingIcon = { Icon(Icons.Default.Info, null) }, onClick = { documentMenuExpanded = false; showMetadataDialog = true })
                                DropdownMenuItem(text = { Text("Crop pages") }, leadingIcon = { Icon(Icons.Default.Crop, null) }, onClick = { documentMenuExpanded = false; showCropDialog = true })
                                DropdownMenuItem(text = { Text("Protect PDF") }, leadingIcon = { Icon(Icons.Default.Lock, null) }, onClick = { documentMenuExpanded = false; showProtectDialog = true })
                                if (output != null) DropdownMenuItem(text = { Text("Save a copy") }, leadingIcon = { Icon(Icons.Default.SaveAlt, null) }, onClick = { documentMenuExpanded = false; saveFile.launch(output!!.name) })
                            }
                        }
                    }
                    if (screen == PdfScreen.HOME) IconButton(onClick = { pickMany.launch(arrayOf("application/pdf")) }) { Icon(Icons.Default.Add, "Add PDFs", tint = Ink) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White, titleContentColor = Ink)
            )
        },
        containerColor = if (screen == PdfScreen.HOME) Color.White else Color(0xFFF2F2F2)
    ) { padding ->
        when (screen) {
            PdfScreen.HOME -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF242424)), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("YOUR PDF WORKSPACE", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("Everything you need\nto work with PDFs.", color = Color.White, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                            Text("Read, organize and edit documents with on-device tools.", color = Color(0xFFD0D0D0))
                            Button(onClick = { pickOne.launch(arrayOf("application/pdf")) }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)) {
                                Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Open and read PDF")
                            }
                        }
                    }
                }
                item { Text("Selected documents", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink) }
                if (selected.isEmpty()) {
                    item { Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PictureAsPdf, null, tint = Accent, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.width(12.dp)); Column { Text("No PDF selected", fontWeight = FontWeight.SemiBold); Text("Choose one or more files to get started.", color = Color.Gray, fontSize = 12.sp) }
                        }
                    } }
                } else {
                    itemsIndexed(selected) { _, uri ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PictureAsPdf, null, tint = Accent)
                                Spacer(Modifier.width(10.dp))
                                Text(uri.lastPathSegment?.substringAfterLast('/') ?: "Selected PDF", Modifier.weight(1f), maxLines = 1)
                                IconButton(onClick = { editHistory.clear(); historyRevision++; output = null; activeUri = uri; screen = PdfScreen.VIEWER }) { Icon(Icons.Default.Visibility, "View") }
                                IconButton(onClick = { selected = selected - uri }) { Icon(Icons.Default.Close, "Remove") }
                            }
                        }
                    }
                }
                item { Text("PDF tools", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink) }
                item { ToolCard("Merge PDFs", "Combine selected PDFs into one document", Icons.Default.MergeType, selected.size < 2 || busy) {
                    runOperation("Merging PDFs") { engine.merge(selected) }
                } }
                item { ToolCard("Extract first page", "Create a new PDF from page one", Icons.Default.ContentCut, selected.size != 1 || busy) {
                    runOperation("Extracting page") { engine.extractPages(activeUri ?: selected.first(), listOf(0)) }
                } }
                item { ToolCard("Rotate pages", "Rotate every page by 90 degrees", Icons.Default.RotateRight, selected.size != 1 || busy) {
                    runOperation("Rotating pages") { engine.rotateAllPages(activeUri ?: selected.first()) }
                } }
                item { ToolCard("Add text", "Place a text label on the first page", Icons.Default.Edit, selected.size != 1 || busy) { showTextDialog = true } }
                item { ToolCard("Compress PDF", "Choose image quality and reduce file size; output is flattened", Icons.Default.Compress, selected.size != 1 || busy) {
                    showCompressionDialog = true
                } }
                item { ToolCard("PDF to images", "Export a page range as JPEG images in a ZIP file", Icons.Default.Image, selected.size != 1 || busy) {
                    exportLastPage = pageCount.takeIf { it > 0 }?.toString() ?: "1"
                    showImageExportDialog = true
                } }
                item { ToolCard("Batch PDF workflows", "Rotate, remove metadata, OCR or compress multiple PDFs into a ZIP", Icons.Default.FolderZip, busy) {
                    showBatchDialog = true
                } }
                item { ToolCard("Images to PDF", "Combine photos and images into a multi-page PDF", Icons.Default.Collections, busy) {
                    pickImagesForPdf.launch("image/*")
                } }
                item { ToolCard("Edit PDF metadata", "Set document title, author, subject and keywords", Icons.Default.Info, selected.size != 1 || busy) {
                    showMetadataDialog = true
                } }
                item { ToolCard("PDF Multi Tool", "Merge, extract, reorder, duplicate, rotate and delete pages", Icons.Default.Dashboard, selected.size != 1 || busy) {
                    activeUri = selected.first(); screen = PdfScreen.ORGANIZER
                } }
                item { ToolCard("Crop PDF", "Trim page margins with a custom crop rectangle", Icons.Default.Crop, selected.size != 1 || busy) { showCropDialog = true } }
                item { ToolCard("Remove blank pages", "Detect mostly-white pages on-device and remove them", Icons.Default.AutoDelete, selected.size != 1 || busy) {
                    runOperation("Removing blank pages") { engine.removeBlankPages(activeUri ?: selected.first()) }
                } }
                item { ToolCard("Remove metadata", "Clear title, author, dates and embedded XMP metadata", Icons.Default.DeleteSweep, selected.size != 1 || busy) {
                    runOperation("Removing metadata") { engine.removeMetadata(activeUri ?: selected.first()) }
                } }
                item { ToolCard("Unlock PDF", "Remove password protection using the correct document password", Icons.Default.LockOpen, selected.size != 1 || busy) { showUnlockDialog = true } }
                item { ToolCard("Password protect PDF", "Encrypt a PDF with an open password and owner password", Icons.Default.Lock, selected.size != 1 || busy) {
                    showProtectDialog = true
                } }
                item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Result", fontWeight = FontWeight.Bold, color = Ink)
                            Text(message, color = Color.Gray, fontSize = 13.sp)
                            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (output != null) Button(onClick = { saveFile.launch(output!!.name) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.SaveAlt, null); Spacer(Modifier.width(8.dp)); Text("Save PDF")
                            }
                            if (zipOutput != null) Button(onClick = { saveZip.launch(zipOutput!!.name) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.SaveAlt, null); Spacer(Modifier.width(8.dp)); Text("Save image ZIP")
                            }
                        }
                    }
                }
                item { Text("Convert images to PDF or reduce image-heavy PDF file sizes with on-device tools.", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(bottom = 24.dp)) }
            }

            PdfScreen.VIEWER -> {
                val uri = activeUri
                if (uri == null) Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text("Open a PDF to view it.") }
                else Column(Modifier.fillMaxSize().padding(padding).background(Color(0xFFF1F1F1))) {
                    var zoom by remember(uri) { mutableFloatStateOf(1f) }
                    var pan by remember(uri) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                    // Match Acrobat's edge-to-edge, fit-width reading canvas.
                    // Zoom is gesture-only: pinch with two fingers or double-tap.
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = readerListState,
                        userScrollEnabled = zoom <= 1.001f,
                        modifier = Modifier.fillMaxSize()
                            .pointerInput(Unit) {
                                detectTransformGestures { centroid, panChange, zoomChange, _ ->
                                    val previousZoom = zoom
                                    val nextZoom = (previousZoom * zoomChange).coerceIn(0.5f, 5f)
                                    val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                                    val focalOffset = centroid - center
                                    val ratio = nextZoom / previousZoom
                                    pan = if (nextZoom <= 1.001f) androidx.compose.ui.geometry.Offset.Zero
                                        else (pan - focalOffset) * ratio + focalOffset + panChange
                                    zoom = nextZoom
                                }
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = { tap ->
                                    val previousZoom = zoom
                                    val nextZoom = if (previousZoom > 1.01f) 1f else 2f
                                    val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                                    val focalOffset = tap - center
                                    val ratio = nextZoom / previousZoom
                                    pan = if (nextZoom <= 1.001f) androidx.compose.ui.geometry.Offset.Zero else (pan - focalOffset) * ratio + focalOffset
                                    zoom = nextZoom
                                })
                            }
                            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        itemsIndexed((0 until pageCount).toList()) { index, _ ->
                            PdfPagePreview(
                                uri, index, 2400, Modifier.fillMaxWidth(),
                                selectionMode = textSelectionMode,
                                longPressSelection = true,
                                editMode = showEditorWorkspace,
                                engine = engine,
                                onTextTap = { page, start, end, text ->
                                    selectedPdfTextPage = page
                                    selectedPdfTextStart = start
                                    selectedPdfTextEnd = end
                                    selectedPdfText = text
                                    existingTextPage = (page + 1).toString()
                                    existingTextOriginal = text
                                    existingTextReplacement = ""
                                    showTextObjectEditDialog = true
                                },
                                onTextSelection = { page, start, end, text ->
                                    selectedPdfTextPage = page
                                    selectedPdfTextStart = start
                                    selectedPdfTextEnd = end
                                    selectedPdfText = text
                                },
                                onSelectionError = { message = it },
                                onSelectionMenuPosition = { x, y -> selectionMenuOffset = androidx.compose.ui.unit.IntOffset(x, y) }
                            )
                        }
                    }
                    }
                    if (busy || output != null || zipOutput != null || message != "Your documents stay on this device during processing.") {
                        Surface(color = Color.White) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (output != null) "Editor result · ready to save" else "Editor status", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                    Text(message, color = Color.Gray, fontSize = 10.sp, maxLines = 1)
                                }
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                if (output != null) TextButton(onClick = { saveFile.launch(output!!.name) }) { Icon(Icons.Default.SaveAlt, null); Text("Save") }
                                if (zipOutput != null) TextButton(onClick = { saveZip.launch(zipOutput!!.name) }) { Icon(Icons.Default.FolderZip, null); Text("Save ZIP") }
                            }
                        }
                    }
                    if (!showEditorWorkspace) Surface(color = Color.White, shadowElevation = 10.dp) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 2.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            AcrobatBottomTool("Edit PDF", Icons.Default.Edit, activeBottomTool == "Edit PDF") { activeBottomTool = "Edit PDF"; showEditorWorkspace = true }
                            AcrobatBottomTool("Comment", Icons.Default.Comment, activeBottomTool == "Comment") { activeBottomTool = "Comment"; showNoteDialog = true }
                            AcrobatBottomTool("Highlight", Icons.Default.Highlight, activeBottomTool == "Highlight") { activeBottomTool = "Highlight"; showHighlightDialog = true }
                            AcrobatBottomTool("Draw", Icons.Default.Draw, activeBottomTool == "Draw") { activeBottomTool = "Draw"; signatureStrokes = emptyList(); showDrawnSignatureDialog = true }
                            AcrobatBottomTool("Fill & Sign", Icons.Default.EditNote, activeBottomTool == "Fill & Sign") { activeBottomTool = "Fill & Sign"; showSignatureDialog = true }
                            AcrobatBottomTool("More tools", Icons.Default.Dashboard, activeBottomTool == "More tools") { activeBottomTool = "More tools"; showMoreTools = true }
                        }
                    }
                    if (showEditorWorkspace) {
                        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Edit PDF", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp))
                                    TextButton(enabled = editHistory.canUndo && !busy, onClick = { undoEdit() }) {
                                        Icon(Icons.Default.Undo, null); Text("Undo")
                                    }
                                    TextButton(enabled = editHistory.canRedo && !busy, onClick = { redoEdit() }) {
                                        Icon(Icons.Default.Redo, null); Text("Redo")
                                    }
                                    TextButton(enabled = output != null && !busy, onClick = { output?.let { saveFile.launch(it.name) } }) {
                                        Icon(Icons.Default.Save, null); Text("Save")
                                    }
                                    TextButton(onClick = { showTextDialog = true }) { Icon(Icons.Default.TextFields, null); Text("Text") }
                                    TextButton(onClick = { showImagePlacementDialog = true }) { Icon(Icons.Default.Image, null); Text("Images") }
                                    TextButton(onClick = { signatureStrokes = emptyList(); showDrawnSignatureDialog = true }) { Icon(Icons.Default.Draw, null); Text("Sign") }
                                    TextButton(onClick = { showWhiteoutDialog = true }) { Icon(Icons.Default.Rectangle, null); Text("Whiteout") }
                                    TextButton(onClick = { showHighlightDialog = true }) { Icon(Icons.Default.Highlight, null); Text("Annotate") }
                                    TextButton(onClick = { showMoreTools = true }) { Icon(Icons.Default.MoreHoriz, null); Text("More") }
                                    IconButton(onClick = { showEditorWorkspace = false; activeBottomTool = "Edit PDF" }) { Icon(Icons.Default.Close, "Close editor") }
                                }
                                Text("Tap existing text to edit it, or choose a tool and tap the page to place new content.",
                                    color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp))
                            }
                        }
                    }
                    if (showMoreTools) AlertDialog(
                        onDismissRequest = { showMoreTools = false },
                        title = { Text("More tools") },
                        text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Organize pages", "Split PDF", "Add text", "Add image", "Position text", "Edit annotations", "Create form field", "Replace existing text", "Whiteout", "Underline", "Strikethrough", "Redact", "Crop", "Merge PDFs", "OCR", "Export images", "Protect PDF", "Document properties").forEach { item ->
                                TextButton(onClick = {
                                    showMoreTools = false
                                    when (item) {
                                        "Organize pages" -> screen = PdfScreen.ORGANIZER
                                        "Split PDF" -> scope.launch {
                                            busy = true
                                            try {
                                                zipOutput = withContext(Dispatchers.IO) { engine.splitToZip(activeUri ?: uri) }
                                                message = "Pages split into individual PDFs. Use Save ZIP."
                                            } catch (e: Exception) { message = e.message ?: "Split failed." }
                                            finally { busy = false }
                                        }
                                        "Add text" -> showTextDialog = true
                                        "Add image" -> showImagePlacementDialog = true
                                        "Position text" -> showPositionDialog = true
                                        "Replace existing text" -> {
                                            replaceTextPage = "1"
                                            showTextReplaceDialog = true
                                        }
                                        "Create form field" -> {
                                            newFormFieldPage = "1"
                                            newFormFieldName = "field_${System.currentTimeMillis() % 100000}"
                                            showCreateFormFieldDialog = true
                                        }
                                        "Edit annotations" -> {
                                            annotationPage = "1"
                                            annotationIndex = 0
                                            scope.launch {
                                                val docUri = activeUri ?: uri
                                                runCatching { withContext(Dispatchers.IO) { engine.listPageAnnotations(docUri, 0) } }
                                                    .onSuccess { items ->
                                                        annotationItems = items
                                                        if (items.isEmpty()) message = "No annotations found on page 1."
                                                        else {
                                                            val first = items.first()
                                                            annotationX = first.x.toString()
                                                            annotationY = first.y.toString()
                                                            annotationWidth = first.width.toString()
                                                            annotationHeight = first.height.toString()
                                                            showAnnotationDialog = true
                                                        }
                                                    }
                                                    .onFailure { message = it.message ?: "Could not load annotations." }
                                            }
                                        }
                                        "Whiteout" -> showWhiteoutDialog = true
                                        "Underline" -> { markupType = "Underline"; showMarkupDialog = true }
                                        "Strikethrough" -> { markupType = "Strikethrough"; showMarkupDialog = true }
                                        "Redact" -> showRedactDialog = true
                                        "Crop" -> showCropDialog = true
                                        "Merge PDFs" -> pickManyForMerge.launch(arrayOf("application/pdf"))
                                        "OCR" -> runOperation("Creating searchable PDF") { engine.createSearchablePdf(activeUri ?: uri) }
                                        "Export images" -> { exportLastPage = pageCount.coerceAtLeast(1).toString(); showImageExportDialog = true }
                                        "Protect PDF" -> showProtectDialog = true
                                        "Document properties" -> showMetadataDialog = true
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text(item, modifier = Modifier.fillMaxWidth()) }
                            }
                        } },
                        confirmButton = { TextButton(onClick = { showMoreTools = false }) { Text("Close") } }
                    )
                }
            }

            PdfScreen.ORGANIZER -> {
                val uri = activeUri
                if (uri == null) Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text("Open a PDF first.") }
                else Column(Modifier.fillMaxSize().padding(padding)) {
                    Surface(color = Color.White) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Organize pages", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                            Text("Select, reorder and manage pages. Your original stays untouched until you save.", color = Color(0xFF666666), fontSize = 12.sp)
                        }
                    }
                    Surface(color = Color.White) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy && pageOrder.isNotEmpty(), onClick = {
                            runOperation("Applying page order") { engine.rebuild(uri, pageOrder.toList(), rotations.toMap()) }
                        }) { Icon(Icons.Default.Save, null); Text("Apply order") }
                        OutlinedButton(enabled = selectedPages.isNotEmpty() && !busy, onClick = {
                            val removed = selectedPages.toSet()
                            val newOrder = pageOrder.filterNot { it in removed }
                            runOperation("Removing selected pages") { engine.rebuild(uri, newOrder, rotations.toMap()) }
                        }) { Icon(Icons.Default.Delete, null); Text("Delete") }
                        OutlinedButton(enabled = selectedPages.isNotEmpty() && !busy, onClick = {
                            val chosen = selectedPages.sorted()
                            runOperation("Duplicating selected pages") { engine.rebuild(uri, pageOrder.flatMap { p -> if (p in chosen) listOf(p, p) else listOf(p) }, rotations.toMap()) }
                        }) { Icon(Icons.Default.ContentCopy, null); Text("Duplicate") }
                        OutlinedButton(enabled = selectedPages.isNotEmpty() && !busy, onClick = {
                            val chosen = pageOrder.filter { it in selectedPages }
                            runOperation("Extracting selected pages") { engine.extractPages(uri, chosen) }
                        }) { Icon(Icons.Default.FileDownload, null); Text("Extract") }
                        OutlinedButton(enabled = selectedPages.isNotEmpty() && !busy, onClick = {
                            val updated = rotations.toMutableMap()
                            selectedPages.forEach { updated[it] = ((updated[it] ?: 0) + 90) % 360 }
                            rotations.clear(); rotations.putAll(updated)
                            runOperation("Rotating selected pages") { engine.rebuild(uri, pageOrder.toList(), rotations.toMap()) }
                        }) { Icon(Icons.Default.RotateRight, null); Text("Rotate") }
                    }
                    }
                    Surface(color = Color.White) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${selectedPages.size} selected", color = Ink, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { if (selectedPages.size == pageOrder.size) selectedPages.clear() else { selectedPages.clear(); selectedPages.addAll(pageOrder) } }) { Text("Select all") }
                    }
                    }
                    LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(1f).padding(horizontal = 10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                        gridItemsIndexed(pageOrder) { position, sourceIndex ->
                            val isSelected = sourceIndex in selectedPages
                            Card(Modifier.padding(5.dp).fillMaxWidth().clickable {
                                if (isSelected) selectedPages.remove(sourceIndex) else selectedPages.add(sourceIndex)
                            }, colors = CardDefaults.cardColors(containerColor = if (isSelected) Color(0xFFE5EBFF) else Color.White), border = if (isSelected) androidx.compose.foundation.BorderStroke(2.dp, Accent) else null) {
                                Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    PdfPagePreview(uri, sourceIndex, 360, Modifier.fillMaxWidth().height(130.dp))
                                    Text("Page ${sourceIndex + 1}", fontSize = 11.sp, color = Ink, fontWeight = FontWeight.SemiBold)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = isSelected, onCheckedChange = { checked -> if (checked) selectedPages.add(sourceIndex) else selectedPages.remove(sourceIndex) })
                                        IconButton(enabled = position > 0, onClick = {
                                            val swap = pageOrder[position - 1]; pageOrder[position - 1] = pageOrder[position]; pageOrder[position] = swap
                                        }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.ArrowBack, "Move earlier", modifier = Modifier.size(16.dp)) }
                                        IconButton(enabled = position < pageOrder.lastIndex, onClick = {
                                            val swap = pageOrder[position + 1]; pageOrder[position + 1] = pageOrder[position]; pageOrder[position] = swap
                                        }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.ArrowForward, "Move later", modifier = Modifier.size(16.dp)) }
                                    }
                                }
                            }
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Card(Modifier.fillMaxWidth().padding(10.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(message, color = Color.Gray, fontSize = 12.sp)
                            if (output != null) Button(onClick = { saveFile.launch(output!!.name) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.SaveAlt, null); Spacer(Modifier.width(8.dp)); Text("Save modified PDF") }
                        }
                    }
                }
            }
        }
    }
    if (showReflowText) AlertDialog(
        onDismissRequest = { showReflowText = false },
        title = { Text("Text reading view") },
        text = {
            Column {
                Text("Selectable text in reading order. PDF columns, complex layouts and images are not reproduced here.", fontSize = 12.sp)
                if (reflowBusy) CircularProgressIndicator()
                else if (reflowDocumentText.isBlank()) Text("No selectable text found. Use OCR for scanned PDFs.")
                else Text(reflowDocumentText, Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp))
            }
        },
        confirmButton = { TextButton(onClick = { showReflowText = false }) { Text("Close") } }
    )

    if (showDocumentSearch) AlertDialog(
        onDismissRequest = { showDocumentSearch = false },
        title = { Text("Search in PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = documentSearchQuery, onValueChange = { documentSearchQuery = it }, label = { Text("Find in document") }, singleLine = true)
                Text("Text search requires a searchable PDF. OCR can make scans searchable.", color = Color.Gray, fontSize = 12.sp)
                if (searchBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("${searchMatches.size} matches", fontSize = 12.sp)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(searchMatches) { _, match ->
                        TextButton(onClick = {
                            showDocumentSearch = false
                            scope.launch { readerListState.animateScrollToItem(match.pageIndex) }
                        }) {
                            Text("Page ${match.pageIndex + 1}: ${match.excerpt}", maxLines = 3, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !searchBusy && documentSearchQuery.isNotBlank(), onClick = {
            val searchUri = activeUri ?: return@TextButton
            scope.launch {
                searchBusy = true
                runCatching { withContext(Dispatchers.IO) { engine.searchText(searchUri, documentSearchQuery) } }
                    .onSuccess { searchMatches = it }
                    .onFailure { message = it.message ?: "Search failed."; searchMatches = emptyList() }
                searchBusy = false
            }
        }) { Text("Find") } },
        dismissButton = { TextButton(onClick = { showDocumentSearch = false }) { Text("Close") } }
    )

    if (showBatchDialog) AlertDialog(
        onDismissRequest = { showBatchDialog = false },
        title = { Text("Batch PDF workflows") },
        text = { Column {
            Text("Choose a local operation to run on up to 100 selected PDFs. Outputs and a success/error report are bundled into a ZIP.")
            listOf("Rotate pages", "Remove metadata", "OCR PDF", "Compress PDF").forEach { action ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = batchAction == action, onClick = { batchAction = action })
                    Text(action)
                }
            }
        } },
        confirmButton = { TextButton(onClick = {
            showBatchDialog = false
            pickBatchPdfs.launch(arrayOf("application/pdf"))
        }) { Text("Choose PDFs") } },
        dismissButton = { TextButton(onClick = { showBatchDialog = false }) { Text("Cancel") } }
    )

    if (showHistoryDialog) AlertDialog(
        onDismissRequest = { showHistoryDialog = false },
        title = { Text("Editing history") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Recent PDF edits · ${editHistory.size} retained", color = Color.Gray, fontSize = 12.sp)
                if (editHistory.size == 0) Text("No edits have been recorded for this document yet.")
                else LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(editHistory.entries().reversed()) { reverseIndex, entry ->
                        val index = editHistory.size - reverseIndex
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("$index. ${entry.label}", fontWeight = FontWeight.SemiBold)
                                Text("PDF snapshot", color = Color.Gray, fontSize = 11.sp)
                            }
                            Text(if (index <= editHistory.currentEntryIndex) "Applied" else "Redo", color = Color.Gray, fontSize = 11.sp)
                        }
                        HorizontalDivider()
                    }
                }
                Text("Undo and redo restore immutable PDF snapshots. Clearing history deletes temporary snapshots, not the current document.", color = Color.Gray, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = { showHistoryDialog = false }) { Text("Close") } },
        dismissButton = { TextButton(onClick = {
            val currentDraft = activeUri?.takeIf { it.scheme == "file" }?.path?.let(::File)
            editHistory.clear(currentDraft?.let { setOf(it) } ?: emptySet())
            historyRevision++
            showHistoryDialog = false
            message = "Editing history cleared. Current PDF remains open."
        }, enabled = !busy) { Text("Clear history") } }
    )

    if (showTextDialog) AlertDialog(
        onDismissRequest = { showTextDialog = false },
        title = { Text("Add text to PDF") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(value = textToAdd, onValueChange = { textToAdd = it }, label = { Text("Text") }, minLines = 2)
            OutlinedTextField(value = textPage, onValueChange = { textPage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = textX, onValueChange = { textX = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = textY, onValueChange = { textY = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = textSize, onValueChange = { textSize = it }, label = { Text("Size pt") }, modifier = Modifier.weight(1f))
            }
            Text("Adds a new text overlay. Existing embedded PDF text is not directly rewritten by this tool.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showTextDialog = false
            activeUri?.let { uri -> runOperation("Adding text") {
                engine.addTextOverlay(uri, textToAdd, (textPage.toIntOrNull() ?: 1) - 1,
                    (textX.toFloatOrNull() ?: 8f) / 100f, (textY.toFloatOrNull() ?: 10f) / 100f,
                    textSize.toFloatOrNull() ?: 14f)
            } }
        }) { Text("Add text") } },
        dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("Cancel") } }
    )

    if (showHighlightDialog) AlertDialog(
        onDismissRequest = { showHighlightDialog = false },
        title = { Text("Add highlight") },
        text = { OutlinedTextField(value = highlightPage, onValueChange = { highlightPage = it }, label = { Text("Page number") }, singleLine = true) },
        confirmButton = { TextButton(onClick = {
            showHighlightDialog = false
            activeUri?.let { uri -> runOperation("Adding highlight") { engine.addHighlight(uri, (highlightPage.toIntOrNull() ?: 1) - 1) } }
        }) { Text("Add highlight") } },
        dismissButton = { TextButton(onClick = { showHighlightDialog = false }) { Text("Cancel") } }
    )

    if (showNoteDialog) AlertDialog(
        onDismissRequest = { showNoteDialog = false },
        title = { Text("Add note annotation") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = noteText, onValueChange = { noteText = it }, label = { Text("Note") }, minLines = 3)
            OutlinedTextField(value = notePage, onValueChange = { notePage = it }, label = { Text("Page number") }, singleLine = true)
            Text("Adds a PDF sticky-note annotation to the selected page.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { showNoteDialog = false; activeUri?.let { uri -> runOperation("Adding note") { engine.addNoteAnnotation(uri, noteText, (notePage.toIntOrNull() ?: 1) - 1) } } }) { Text("Add note") } },
        dismissButton = { TextButton(onClick = { showNoteDialog = false }) { Text("Cancel") } }
    )
    if (showLinkDialog) AlertDialog(
        onDismissRequest = { showLinkDialog = false },
        title = { Text("Add web link") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = linkText, onValueChange = { linkText = it }, label = { Text("https:// address") }, singleLine = true)
            OutlinedTextField(value = linkPage, onValueChange = { linkPage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = linkLeft, onValueChange = { linkLeft = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = linkTop, onValueChange = { linkTop = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = linkWidth, onValueChange = { linkWidth = it }, label = { Text("Width %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = linkHeight, onValueChange = { linkHeight = it }, label = { Text("Height %") }, modifier = Modifier.weight(1f))
            }
            Text("Adds a clickable link area. Position and size are measured from the top-left of the page.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { showLinkDialog = false; activeUri?.let { uri -> runOperation("Adding link") { engine.addWebLink(uri, linkText, (linkPage.toIntOrNull() ?: 1) - 1,
                    (linkLeft.toFloatOrNull() ?: 8f) / 100f, (linkTop.toFloatOrNull() ?: 10f) / 100f,
                    (linkWidth.toFloatOrNull() ?: 84f) / 100f, (linkHeight.toFloatOrNull() ?: 6f) / 100f) } } }) { Text("Add link") } },
        dismissButton = { TextButton(onClick = { showLinkDialog = false }) { Text("Cancel") } }
    )
    if (showImageExportDialog) AlertDialog(
        onDismissRequest = { showImageExportDialog = false },
        title = { Text("Export PDF pages as images") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = exportFirstPage, onValueChange = { exportFirstPage = it }, label = { Text("First page") }, singleLine = true)
            OutlinedTextField(value = exportLastPage, onValueChange = { exportLastPage = it }, label = { Text("Last page") }, singleLine = true)
            OutlinedTextField(value = exportQuality, onValueChange = { exportQuality = it }, label = { Text("JPEG quality (40–95)") }, singleLine = true)
            OutlinedTextField(value = exportMaxDimension, onValueChange = { exportMaxDimension = it }, label = { Text("Maximum image dimension (800–4000 px)") }, singleLine = true)
            Text("Each page is rendered separately to limit memory use. The ZIP contains one JPEG per page.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            val uri = activeUri ?: selected.singleOrNull()
            val first = exportFirstPage.toIntOrNull() ?: 0
            val last = exportLastPage.toIntOrNull() ?: 0
            val quality = exportQuality.toIntOrNull() ?: 0
            val dimension = exportMaxDimension.toIntOrNull() ?: 0
            showImageExportDialog = false
            if (uri != null) {
                scope.launch {
                    busy = true
                    message = "Exporting PDF pages to images…"
                    try {
                        zipOutput = withContext(Dispatchers.IO) { engine.exportPagesAsImages(uri, first, last, quality, dimension) }
                        message = "Image ZIP is ready. Use Save ZIP to export the archive."
                    } catch (e: Exception) { message = e.message ?: "Image export failed." }
                    finally { busy = false }
                }
            }
        }) { Text("Export images") } },
        dismissButton = { TextButton(onClick = { showImageExportDialog = false }) { Text("Cancel") } }
    )

    if (showCompressionDialog) AlertDialog(
        onDismissRequest = { showCompressionDialog = false },
        title = { Text("Compress PDF") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("JPEG quality: ${compressionQuality.toInt()}%", fontWeight = FontWeight.SemiBold)
            Slider(value = compressionQuality, onValueChange = { compressionQuality = it }, valueRange = 35f..90f, steps = 10)
            Text("Lower quality usually creates a smaller file. This mode rasterizes pages, so selectable text, vector graphics, forms, links and annotations are not preserved.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showCompressionDialog = false
            activeUri?.let { uri -> runOperation("Compressing PDF") { engine.compressPdf(uri, compressionQuality.toInt()) } }
        }) { Text("Compress") } },
        dismissButton = { TextButton(onClick = { showCompressionDialog = false }) { Text("Cancel") } }
    )

    if (showMetadataDialog) AlertDialog(
        onDismissRequest = { showMetadataDialog = false },
        title = { Text("PDF document properties") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = metadataTitle, onValueChange = { metadataTitle = it }, label = { Text("Title") }, singleLine = true)
            OutlinedTextField(value = metadataAuthor, onValueChange = { metadataAuthor = it }, label = { Text("Author") }, singleLine = true)
            OutlinedTextField(value = metadataSubject, onValueChange = { metadataSubject = it }, label = { Text("Subject") }, singleLine = true)
            OutlinedTextField(value = metadataKeywords, onValueChange = { metadataKeywords = it }, label = { Text("Keywords") }, singleLine = true)
        } },
        confirmButton = { TextButton(onClick = { showMetadataDialog = false; activeUri?.let { uri -> runOperation("Updating metadata") { engine.updateMetadata(uri, metadataTitle, metadataAuthor, metadataSubject, metadataKeywords) } } }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = { showMetadataDialog = false }) { Text("Cancel") } }
    )
    if (showCropDialog) AlertDialog(
        onDismissRequest = { showCropDialog = false },
        title = { Text("Crop PDF pages") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Set the visible page area as percentages. Values apply to every page.", color = Color.Gray, fontSize = 12.sp)
            OutlinedTextField(value = cropLeft, onValueChange = { cropLeft = it }, label = { Text("Left %") }, singleLine = true)
            OutlinedTextField(value = cropTop, onValueChange = { cropTop = it }, label = { Text("Top %") }, singleLine = true)
            OutlinedTextField(value = cropRight, onValueChange = { cropRight = it }, label = { Text("Right %") }, singleLine = true)
            OutlinedTextField(value = cropBottom, onValueChange = { cropBottom = it }, label = { Text("Bottom %") }, singleLine = true)
        } },
        confirmButton = { TextButton(onClick = {
            val l = cropLeft.toFloatOrNull(); val t = cropTop.toFloatOrNull()
            val r = cropRight.toFloatOrNull(); val b = cropBottom.toFloatOrNull()
            if (l == null || t == null || r == null || b == null) message = "Enter valid crop percentages."
            else { showCropDialog = false; activeUri?.let { uri -> runOperation("Cropping PDF") { engine.cropPages(uri, l / 100f, t / 100f, r / 100f, b / 100f) } } }
        }) { Text("Crop pages") } },
        dismissButton = { TextButton(onClick = { showCropDialog = false }) { Text("Cancel") } }
    )
    if (showUnlockDialog) AlertDialog(
        onDismissRequest = { showUnlockDialog = false },
        title = { Text("Unlock PDF") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = unlockPassword, onValueChange = { unlockPassword = it }, label = { Text("Current PDF password") }, singleLine = true)
            Text("Requires the correct password. The original file is not changed.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showUnlockDialog = false
            activeUri?.let { uri -> runOperation("Unlocking PDF") { engine.unlockPdf(uri, unlockPassword) } }
            unlockPassword = ""
        }) { Text("Unlock") } },
        dismissButton = { TextButton(onClick = { showUnlockDialog = false }) { Text("Cancel") } }
    )
    if (showProtectDialog) AlertDialog(
        onDismissRequest = { showProtectDialog = false },
        title = { Text("Password protect PDF") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = userPassword, onValueChange = { userPassword = it }, label = { Text("Open password (6+ characters)") }, singleLine = true)
            OutlinedTextField(value = ownerPassword, onValueChange = { ownerPassword = it }, label = { Text("Owner password (8+ characters)") }, singleLine = true)
            Text("The open password is required to view the output. Keep both passwords safe.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { showProtectDialog = false; activeUri?.let { uri -> runOperation("Protecting PDF") { engine.protectPdf(uri, userPassword, ownerPassword) } } }) { Text("Protect") } },
        dismissButton = { TextButton(onClick = { showProtectDialog = false }) { Text("Cancel") } }
    )


    if (showDrawnSignatureDialog) AlertDialog(
        onDismissRequest = { showDrawnSignatureDialog = false },
        title = { Text("Draw your signature") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = signaturePage, onValueChange = { signaturePage = it }, label = { Text("Page number") }, singleLine = true)
            Text("Draw below, then choose where the signature should appear and its size on the PDF page.", color = Color.Gray, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = replaceSignatureArea, onCheckedChange = { replaceSignatureArea = it })
                Text("Replace an existing signature in this area")
            }
            if (replaceSignatureArea) Text("The chosen region is covered and redrawn. This flattens every page and removes selectable text, links, form fields and vector content.", color = Color(0xFF9A5B00), fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = signatureLeft, onValueChange = { signatureLeft = it },
                    label = { Text("Left %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = signatureTop, onValueChange = { signatureTop = it },
                    label = { Text("Top %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = signatureWidth, onValueChange = { signatureWidth = it },
                    label = { Text("Width %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = signatureHeight, onValueChange = { signatureHeight = it },
                    label = { Text("Height %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Canvas(
                modifier = Modifier.fillMaxWidth().height(150.dp)
                    .background(Color(0xFFF7F9FF), RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val point = (start.x / size.width).coerceIn(0f, 1f) to (start.y / size.height).coerceIn(0f, 1f)
                                signatureStrokes = signatureStrokes + listOf(listOf(point))
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val point = (change.position.x / size.width).coerceIn(0f, 1f) to (change.position.y / size.height).coerceIn(0f, 1f)
                                signatureStrokes = signatureStrokes.dropLast(1) + listOf(signatureStrokes.last() + point)
                            }
                        )
                    }
            ) {
                signatureStrokes.forEach { stroke ->
                    for (i in 1 until stroke.size) {
                        drawLine(
                            color = Color(0xFF192D55),
                            start = androidx.compose.ui.geometry.Offset(stroke[i - 1].first * size.width, stroke[i - 1].second * size.height),
                            end = androidx.compose.ui.geometry.Offset(stroke[i].first * size.width, stroke[i].second * size.height),
                            strokeWidth = 3.5.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                    }
                }
            }
            TextButton(onClick = { signatureStrokes = emptyList() }) { Text("Clear signature") }
        } },
        confirmButton = { TextButton(enabled = signatureStrokes.sumOf { it.size } > 1, onClick = {
            showDrawnSignatureDialog = false
            activeUri?.let { uri ->
                runOperation(if (replaceSignatureArea) "Replacing signature" else "Adding handwritten signature") {
                    val page = (signaturePage.toIntOrNull() ?: 1) - 1
                    val left = (signatureLeft.toFloatOrNull() ?: 8f) / 100f
                    val top = (signatureTop.toFloatOrNull() ?: 72f) / 100f
                    val width = (signatureWidth.toFloatOrNull() ?: 32f) / 100f
                    val height = (signatureHeight.toFloatOrNull() ?: 12f) / 100f
                    if (replaceSignatureArea) engine.replaceSignatureRegion(uri, page, left, top, width, height, signatureStrokes)
                    else engine.addDrawnSignature(uri, page, signatureStrokes, left, top, width, height)
                }
            }
        }) { Text("Add signature") } },
        dismissButton = { TextButton(onClick = { showDrawnSignatureDialog = false }) { Text("Cancel") } }
    )

    if (showImagePlacementDialog) AlertDialog(
        onDismissRequest = { showImagePlacementDialog = false },
        title = { Text("Place image on PDF") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            PositionPicker(
                x = (imageX.toFloatOrNull() ?: 29f) / 100f,
                y = (imageY.toFloatOrNull() ?: 30f) / 100f,
                onPositionChange = { x, y -> imageX = (x * 100).toInt().toString(); imageY = (y * 100).toInt().toString() }
            )
            OutlinedTextField(value = imagePage, onValueChange = { imagePage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = imageX, onValueChange = { imageX = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = imageY, onValueChange = { imageY = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = imageWidth, onValueChange = { imageWidth = it }, label = { Text("Max width %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = imageHeight, onValueChange = { imageHeight = it }, label = { Text("Max height %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = replaceImageArea, onCheckedChange = { replaceImageArea = it })
                Text("Replace existing image in this area")
            }
            Text(if (replaceImageArea) "The selected area is covered and replaced. This flattens every page, removing selectable text, vector objects, links and form fields." else "The image keeps its original proportions and fits inside both size limits. Move it with the position picker.", color = if (replaceImageArea) Color(0xFF9A5B00) else Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { showImagePlacementDialog = false; pickImage.launch("image/*") }) { Text("Choose image") } },
        dismissButton = { TextButton(onClick = { showImagePlacementDialog = false }) { Text("Cancel") } }
    )

    if (showPositionDialog) AlertDialog(
        onDismissRequest = { showPositionDialog = false },
        title = { Text("Position text on a page") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = textToAdd, onValueChange = { textToAdd = it }, label = { Text("Text") })
            PositionPicker(
                x = (positionX.toFloatOrNull() ?: 10f) / 100f,
                y = (positionY.toFloatOrNull() ?: 15f) / 100f,
                onPositionChange = { x, y -> positionX = (x * 100).toInt().toString(); positionY = (y * 100).toInt().toString() }
            )
            OutlinedTextField(value = positionPage, onValueChange = { positionPage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = positionX, onValueChange = { positionX = it }, label = { Text("X %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = positionY, onValueChange = { positionY = it }, label = { Text("Y %") }, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(value = positionFontSize, onValueChange = { positionFontSize = it }, label = { Text("Font size (pt)") }, singleLine = true)
            Text("Coordinates are percentages measured from the page's top-left corner.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showPositionDialog = false
            activeUri?.let { uri ->
                runOperation("Placing text") {
                    engine.addPositionedText(uri, textToAdd, (positionPage.toIntOrNull() ?: 1) - 1,
                        (positionX.toFloatOrNull() ?: 10f) / 100f, (positionY.toFloatOrNull() ?: 15f) / 100f,
                        positionFontSize.toFloatOrNull() ?: 16f)
                }
            }
        }) { Text("Place text") } },
        dismissButton = { TextButton(onClick = { showPositionDialog = false }) { Text("Cancel") } }
    )

    if (showMarkupDialog) AlertDialog(
        onDismissRequest = { showMarkupDialog = false },
        title = { Text("$markupType text") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = markupPage, onValueChange = { markupPage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = markupLeft, onValueChange = { markupLeft = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = markupTop, onValueChange = { markupTop = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = markupWidth, onValueChange = { markupWidth = it }, label = { Text("Width %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = markupHeight, onValueChange = { markupHeight = it }, label = { Text("Height %") }, modifier = Modifier.weight(1f))
            }
            Text("Adds a selectable PDF annotation over the selected area. Adjust the rectangle to match the text.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showMarkupDialog = false
            activeUri?.let { uri ->
                runOperation("Applying $markupType") {
                    engine.addTextMarkup(uri, (markupPage.toIntOrNull() ?: 1) - 1,
                        (markupLeft.toFloatOrNull() ?: 10f) / 100f, (markupTop.toFloatOrNull() ?: 20f) / 100f,
                        (markupWidth.toFloatOrNull() ?: 70f) / 100f, (markupHeight.toFloatOrNull() ?: 3f) / 100f,
                        markupType)
                }
            }
        }) { Text("Apply $markupType") } },
        dismissButton = { TextButton(onClick = { showMarkupDialog = false }) { Text("Cancel") } }
    )

    if (showTextReplaceDialog) AlertDialog(
        onDismissRequest = { showTextReplaceDialog = false },
        title = { Text("Replace visible PDF text") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = replaceTextValue, onValueChange = { replaceTextValue = it },
                label = { Text("Replacement text") }, minLines = 2)
            OutlinedTextField(value = replaceTextPage, onValueChange = { replaceTextPage = it },
                label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = replaceTextLeft, onValueChange = { replaceTextLeft = it },
                    label = { Text("Left %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = replaceTextTop, onValueChange = { replaceTextTop = it },
                    label = { Text("Top %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = replaceTextWidth, onValueChange = { replaceTextWidth = it },
                    label = { Text("Width %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = replaceTextHeight, onValueChange = { replaceTextHeight = it },
                    label = { Text("Height %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            OutlinedTextField(value = replaceTextFontSize, onValueChange = { replaceTextFontSize = it },
                label = { Text("Font size (pt)") }, singleLine = true)
            Text("This visually covers the selected area and writes replacement text. For safe removal, the PDF pages are flattened to images; selectable text, vector objects, links and form fields are not retained.", color = Color(0xFF9A5B00), fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showTextReplaceDialog = false
            activeUri?.let { uri ->
                runOperation("Replacing visible text") {
                    engine.replaceTextRegion(uri, (replaceTextPage.toIntOrNull() ?: 1) - 1,
                        (replaceTextLeft.toFloatOrNull() ?: 20f) / 100f,
                        (replaceTextTop.toFloatOrNull() ?: 25f) / 100f,
                        (replaceTextWidth.toFloatOrNull() ?: 60f) / 100f,
                        (replaceTextHeight.toFloatOrNull() ?: 8f) / 100f,
                        replaceTextValue, replaceTextFontSize.toFloatOrNull() ?: 14f)
                }
            }
        }) { Text("Replace text") } },
        dismissButton = { TextButton(onClick = { showTextReplaceDialog = false }) { Text("Cancel") } }
    )

    if (showWhiteoutDialog) AlertDialog(
        onDismissRequest = { showWhiteoutDialog = false },
        title = { Text("Whiteout PDF region") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = whiteoutPage, onValueChange = { whiteoutPage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = whiteoutLeft, onValueChange = { whiteoutLeft = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = whiteoutTop, onValueChange = { whiteoutTop = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = whiteoutWidth, onValueChange = { whiteoutWidth = it }, label = { Text("Width %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = whiteoutHeight, onValueChange = { whiteoutHeight = it }, label = { Text("Height %") }, modifier = Modifier.weight(1f))
            }
            Text("Covers the selected area with white. This is visual whiteout, not secure redaction; hidden source content may remain extractable.", color = Color(0xFF9A5B00), fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showWhiteoutDialog = false
            activeUri?.let { uri ->
                runOperation("Applying whiteout") {
                    engine.whiteoutRegion(uri, (whiteoutPage.toIntOrNull() ?: 1) - 1,
                        (whiteoutLeft.toFloatOrNull() ?: 25f) / 100f, (whiteoutTop.toFloatOrNull() ?: 25f) / 100f,
                        (whiteoutWidth.toFloatOrNull() ?: 35f) / 100f, (whiteoutHeight.toFloatOrNull() ?: 12f) / 100f)
                }
            }
        }) { Text("Apply whiteout") } },
        dismissButton = { TextButton(onClick = { showWhiteoutDialog = false }) { Text("Cancel") } }
    )

    if (showRedactDialog) AlertDialog(
        onDismissRequest = { showRedactDialog = false },
        title = { Text("Permanently redact a region") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = redactPage, onValueChange = { redactPage = it }, label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = redactLeft, onValueChange = { redactLeft = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = redactTop, onValueChange = { redactTop = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = redactWidth, onValueChange = { redactWidth = it }, label = { Text("Width %") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = redactHeight, onValueChange = { redactHeight = it }, label = { Text("Height %") }, modifier = Modifier.weight(1f))
            }
            Text("Warning: creates a flattened, image-based PDF. The selected page's underlying text and objects are removed, and form fields, links and annotations are not retained.", color = Color(0xFFB3261E), fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showRedactDialog = false
            activeUri?.let { uri ->
                runOperation("Applying permanent redaction") {
                    engine.redactRegion(uri, (redactPage.toIntOrNull() ?: 1) - 1,
                        (redactLeft.toFloatOrNull() ?: 25f) / 100f, (redactTop.toFloatOrNull() ?: 25f) / 100f,
                        (redactWidth.toFloatOrNull() ?: 35f) / 100f, (redactHeight.toFloatOrNull() ?: 12f) / 100f)
                }
            }
        }) { Text("Redact permanently") } },
        dismissButton = { TextButton(onClick = { showRedactDialog = false }) { Text("Cancel") } }
    )

    if (showCreateFormFieldDialog) AlertDialog(
        onDismissRequest = { showCreateFormFieldDialog = false },
        title = { Text("Create interactive text field") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(value = newFormFieldName, onValueChange = { newFormFieldName = it },
                label = { Text("Field name") }, singleLine = true)
            OutlinedTextField(value = newFormFieldPage, onValueChange = { newFormFieldPage = it },
                label = { Text("Page number") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = newFormFieldLeft, onValueChange = { newFormFieldLeft = it },
                    label = { Text("Left %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = newFormFieldTop, onValueChange = { newFormFieldTop = it },
                    label = { Text("Top %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = newFormFieldWidth, onValueChange = { newFormFieldWidth = it },
                    label = { Text("Width %") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(value = newFormFieldHeight, onValueChange = { newFormFieldHeight = it },
                    label = { Text("Height %") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Text("Creates a real editable PDF text field. Coordinates are measured from the page's top-left corner.",
                color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = {
            showCreateFormFieldDialog = false
            activeUri?.let { uri -> runOperation("Creating form field") {
                engine.addTextFormField(uri, newFormFieldName.trim(),
                    (newFormFieldPage.toIntOrNull() ?: 1) - 1,
                    (newFormFieldLeft.toFloatOrNull() ?: 10f) / 100f,
                    (newFormFieldTop.toFloatOrNull() ?: 20f) / 100f,
                    (newFormFieldWidth.toFloatOrNull() ?: 40f) / 100f,
                    (newFormFieldHeight.toFloatOrNull() ?: 6f) / 100f)
            } }
        }) { Text("Create field") } },
        dismissButton = { TextButton(onClick = { showCreateFormFieldDialog = false }) { Text("Cancel") } }
    )

    if (showFormDialog) AlertDialog(
        onDismissRequest = { showFormDialog = false },
        title = { Text("Fill PDF form") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (formFieldNames.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(value = formFieldName, onValueChange = {}, readOnly = true, label = { Text("Form field") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        formFieldNames.forEach { name -> DropdownMenuItem(text = { Text(name) }, onClick = { formFieldName = name; expanded = false }) }
                    }
                }
                OutlinedTextField(value = formFieldValue, onValueChange = { formFieldValue = it }, label = { Text("Value") })
            } else Text("No editable AcroForm fields were found in this document.")
            TextButton(onClick = { showFormDialog = false; showCreateFormFieldDialog = true }) { Text("Create a new text field") }
        } },
        confirmButton = { TextButton(enabled = formFieldName.isNotBlank() && formFieldValue.isNotEmpty(), onClick = {
            showFormDialog = false
            activeUri?.let { uri -> runOperation("Filling PDF form") { engine.fillFormField(uri, formFieldName, formFieldValue) } }
        }) { Text("Apply value") } },
        dismissButton = { TextButton(onClick = { showFormDialog = false }) { Text("Close") } }
    )

    if (showAnnotationDialog) AlertDialog(
        onDismissRequest = { showAnnotationDialog = false },
        title = { Text("Move or resize annotation") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var expanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    val selectedAnnotation = annotationItems.getOrNull(annotationIndex)
                    OutlinedTextField(
                        value = selectedAnnotation?.let { "${it.subtype}: ${it.contents.ifBlank { "Annotation ${it.index + 1}" }}" } ?: "",
                        onValueChange = {}, readOnly = true, label = { Text("Selected annotation — page ${annotationPage.ifBlank { "1" }}") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        annotationItems.forEachIndexed { index, item ->
                            DropdownMenuItem(
                                text = { Text("${item.subtype}: ${item.contents.ifBlank { "Annotation ${item.index + 1}" }}") },
                                onClick = {
                                    annotationIndex = index
                                    annotationX = item.x.toString()
                                    annotationY = item.y.toString()
                                    annotationWidth = item.width.toString()
                                    annotationHeight = item.height.toString()
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = annotationPage, onValueChange = { annotationPage = it }, label = { Text("Page number") }, modifier = Modifier.weight(1f), singleLine = true)
                    TextButton(onClick = {
                        val targetPage = (annotationPage.toIntOrNull() ?: 0) - 1
                        val docUri = activeUri
                        if (docUri != null && targetPage >= 0 && targetPage < pageCount) scope.launch {
                            runCatching { withContext(Dispatchers.IO) { engine.listPageAnnotations(docUri, targetPage) } }
                                .onSuccess { items ->
                                    annotationItems = items
                                    annotationIndex = 0
                                    items.firstOrNull()?.let { item ->
                                        annotationX = item.x.toString()
                                        annotationY = item.y.toString()
                                        annotationWidth = item.width.toString()
                                        annotationHeight = item.height.toString()
                                    }
                                    if (items.isEmpty()) message = "No annotations found on page ${targetPage + 1}."
                                }
                                .onFailure { message = it.message ?: "Could not load annotations." }
                        } else message = "Enter a valid page number."
                    }) { Text("Load page") }
                }
                OutlinedTextField(value = annotationX, onValueChange = { annotationX = it }, label = { Text("X (PDF points)") }, singleLine = true)
                OutlinedTextField(value = annotationY, onValueChange = { annotationY = it }, label = { Text("Y (PDF points)") }, singleLine = true)
                OutlinedTextField(value = annotationWidth, onValueChange = { annotationWidth = it }, label = { Text("Width (points)") }, singleLine = true)
                OutlinedTextField(value = annotationHeight, onValueChange = { annotationHeight = it }, label = { Text("Height (points)") }, singleLine = true)
                Text("Coordinates are measured from the PDF page's lower-left corner. Read-only annotations cannot be changed.", color = Color.Gray, fontSize = 11.sp)
            }
        },
        confirmButton = {
            val selected = annotationItems.getOrNull(annotationIndex)
            TextButton(enabled = selected != null && !selected.readOnly &&
                listOf(annotationX, annotationY, annotationWidth, annotationHeight).all { it.toFloatOrNull()?.isFinite() == true } &&
                (annotationWidth.toFloatOrNull() ?: 0f) > 0f && (annotationHeight.toFloatOrNull() ?: 0f) > 0f,
                onClick = {
                    showAnnotationDialog = false
                    activeUri?.let { documentUri ->
                        runOperation("Updating annotation") {
                            engine.transformAnnotation(documentUri, (annotationPage.toIntOrNull() ?: 1) - 1, selected!!.index,
                                annotationX.toFloat(), annotationY.toFloat(), annotationWidth.toFloat(), annotationHeight.toFloat())
                        }
                    }
                }
            ) { Text("Apply position") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = annotationItems.getOrNull(annotationIndex)
                TextButton(enabled = selected != null && !selected.readOnly, onClick = {
                    showAnnotationDialog = false
                    activeUri?.let { documentUri -> runOperation("Deleting annotation") {
                        engine.deleteAnnotation(documentUri, (annotationPage.toIntOrNull() ?: 1) - 1, selected!!.index)
                    } }
                }) { Text("Delete selected") }
                TextButton(onClick = { showAnnotationDialog = false }) { Text("Cancel") }
            }
        }
    )

    if (showTextObjectEditDialog) AlertDialog(
        onDismissRequest = { showTextObjectEditDialog = false },
        title = { Text("Edit existing PDF text") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = existingTextPage, onValueChange = { existingTextPage = it }, label = { Text("Page number") }, singleLine = true)
                OutlinedTextField(value = existingTextOriginal, onValueChange = { existingTextOriginal = it }, label = { Text("Exact existing text") }, minLines = 2)
                OutlinedTextField(value = existingTextReplacement, onValueChange = { existingTextReplacement = it }, label = { Text("Replacement text") }, minLines = 2)
                Text("This edits one exact, simple ASCII text-show object in the PDF content stream and preserves its existing font and position. It rejects complex or wider replacements instead of painting over the page.", color = Color.Gray, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && existingTextOriginal.isNotBlank() && existingTextReplacement.isNotBlank() &&
                (existingTextPage.toIntOrNull() ?: 0) in 1..pageCount,
                onClick = {
                    val docUri = activeUri
                    if (docUri != null) {
                        val pageIndex = (existingTextPage.toIntOrNull() ?: 1) - 1
                        val oldText = existingTextOriginal
                        val newText = existingTextReplacement
                        showTextObjectEditDialog = false
                        textSelectionMode = false
                        selectedPdfTextStart = -1
                        selectedPdfTextEnd = -1
                        runOperation("Editing existing PDF text") {
                            engine.replaceSimpleTextObject(docUri, pageIndex, oldText, newText)
                        }
                    }
                }
            ) { Text("Apply text edit") }
        },
        dismissButton = { TextButton(onClick = { showTextObjectEditDialog = false }) { Text("Cancel") } }
    )

    if (showEmbeddedImageDialog) AlertDialog(
        onDismissRequest = { showEmbeddedImageDialog = false },
        title = { Text("Replace embedded image") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = imagePage, onValueChange = { imagePage = it }, label = { Text("Page number") },
                        modifier = Modifier.weight(1f), singleLine = true)
                    TextButton(onClick = {
                        val targetPage = (imagePage.toIntOrNull() ?: 0) - 1
                        val docUri = activeUri
                        if (docUri != null && targetPage in 0 until pageCount) scope.launch {
                            runCatching { withContext(Dispatchers.IO) { engine.listEmbeddedImages(docUri, targetPage) } }
                                .onSuccess { embeddedImageItems = it }
                                .onFailure { message = it.message ?: "Could not inspect page images." }
                        } else message = "Enter a page number between 1 and $pageCount."
                    }) { Text("Load") }
                }
                Text("Choose an image object already used on page ${imagePage.toIntOrNull() ?: 1}. Replacement preserves its existing PDF placement and size.", color = Color.Gray, fontSize = 12.sp)
                embeddedImageItems.forEach { item ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF7F8FA))) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Image ${item.resourceName} · use ${item.occurrence + 1}", fontWeight = FontWeight.SemiBold)
                            Text("${item.width} × ${item.height} px", color = Color.Gray, fontSize = 11.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    embeddedImageName = item.resourceName
                                    replaceEmbeddedImage = true
                                    embeddedImageOccurrence = item.occurrence
                                    showEmbeddedImageDialog = false
                                    pickImage.launch("image/*")
                                }) { Text("Replace") }
                                TextButton(onClick = {
                                    embeddedImageName = item.resourceName
                                    embeddedImageOccurrence = item.occurrence
                                    showEmbeddedImageDialog = false
                                    showEmbeddedImageTransformDialog = true
                                }) { Text("Move / resize") }
                                TextButton(onClick = {
                                    val docUri = activeUri
                                    val targetPage = (imagePage.toIntOrNull() ?: 1) - 1
                                    if (docUri != null) scope.launch {
                                        runCatching { withContext(Dispatchers.IO) { engine.extractEmbeddedImage(docUri, targetPage, item.resourceName) } }
                                            .onSuccess { file -> extractedImageOutput = file; saveImageFile.launch(file.name) }
                                            .onFailure { message = it.message ?: "Could not export embedded image." }
                                    }
                                }) { Text("Export") }
                                TextButton(enabled = !busy, onClick = {
                                    val docUri = activeUri
                                    val targetPage = (imagePage.toIntOrNull() ?: 1) - 1
                                    if (docUri != null) {
                                        showEmbeddedImageDialog = false
                                        runOperation("Removing embedded image") {
                                            engine.deleteEmbeddedImage(docUri, targetPage, item.resourceName, item.occurrence)
                                        }
                                    }
                                }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showEmbeddedImageDialog = false }) { Text("Cancel") } }
    )

    if (showEmbeddedImageTransformDialog) AlertDialog(
        onDismissRequest = { showEmbeddedImageTransformDialog = false },
        title = { Text("Move or resize embedded image") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Set the new rectangle on page ${imagePage}. This changes the image's original PDF transformation matrix; rotated or skewed images are rejected.", color = Color.Gray, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = embeddedImageLeft, onValueChange = { embeddedImageLeft = it }, label = { Text("Left %") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = embeddedImageTop, onValueChange = { embeddedImageTop = it }, label = { Text("Top %") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = embeddedImageWidth, onValueChange = { embeddedImageWidth = it }, label = { Text("Width %") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = embeddedImageHeight, onValueChange = { embeddedImageHeight = it }, label = { Text("Height %") }, modifier = Modifier.weight(1f), singleLine = true)
                }
            }
        },
        confirmButton = {
            val values = listOf(embeddedImageLeft, embeddedImageTop, embeddedImageWidth, embeddedImageHeight).map { it.toFloatOrNull() }
            val valid = values.all { it != null && it.isFinite() } &&
                (values[0] ?: -1f) >= 0f && (values[1] ?: -1f) >= 0f &&
                (values[2] ?: 0f) > 0f && (values[3] ?: 0f) > 0f &&
                (values[0] ?: 1f) + (values[2] ?: 1f) <= 100f &&
                (values[1] ?: 1f) + (values[3] ?: 1f) <= 100f
            TextButton(enabled = !busy && valid, onClick = {
                val docUri = activeUri
                if (docUri != null) {
                    showEmbeddedImageTransformDialog = false
                    runOperation("Moving/resizing embedded image") {
                        engine.transformEmbeddedImage(docUri, (imagePage.toIntOrNull() ?: 1) - 1,
                            embeddedImageName, embeddedImageOccurrence,
                            (values[0] ?: 0f) / 100f, (values[1] ?: 0f) / 100f,
                            (values[2] ?: 0f) / 100f, (values[3] ?: 0f) / 100f)
                    }
                }
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = { showEmbeddedImageTransformDialog = false }) { Text("Cancel") } }
    )

    if (showSignatureDialog) AlertDialog(
        onDismissRequest = { showSignatureDialog = false },
        title = { Text("Add typed signature") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = signatureText, onValueChange = { signatureText = it }, label = { Text("Name or signature text") }, singleLine = true)
            OutlinedTextField(value = signaturePage, onValueChange = { signaturePage = it }, label = { Text("Page number") }, singleLine = true)
            Text("Adds an italic signature near the bottom of the selected page.", color = Color.Gray, fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { showSignatureDialog = false; activeUri?.let { uri -> runOperation("Adding signature") { engine.addTypedSignature(uri, signatureText, (signaturePage.toIntOrNull() ?: 1) - 1) } } }) { Text("Add signature") } },
        dismissButton = { TextButton(onClick = { showSignatureDialog = false }) { Text("Cancel") } }
    )
}

@Composable
private fun PositionPicker(x: Float, y: Float, onPositionChange: (Float, Float) -> Unit) {
    androidx.compose.foundation.Canvas(
        modifier = Modifier.fillMaxWidth().height(116.dp)
            .background(Color(0xFFF1F4FC), RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { point ->
                        onPositionChange((point.x / size.width).coerceIn(0f, 1f), (point.y / size.height).coerceIn(0f, 1f))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        onPositionChange((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
                    }
                )
            }
    ) {
        drawRoundRect(color = Color.White, topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.06f, size.height * 0.08f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.88f, size.height * 0.84f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
        val px = size.width * (0.06f + x.coerceIn(0f, 1f) * 0.88f)
        val py = size.height * (0.08f + y.coerceIn(0f, 1f) * 0.84f)
        drawCircle(Accent, radius = 8.dp.toPx(), center = androidx.compose.ui.geometry.Offset(px, py))
        drawLine(Accent.copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(px - 14.dp.toPx(), py), androidx.compose.ui.geometry.Offset(px + 14.dp.toPx(), py), strokeWidth = 1.dp.toPx())
        drawLine(Accent.copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(px, py - 14.dp.toPx()), androidx.compose.ui.geometry.Offset(px, py + 14.dp.toPx()), strokeWidth = 1.dp.toPx())
    }
    Text("Drag the marker to position. Set image width below to resize.", color = Color.Gray, fontSize = 11.sp)
}

@Composable
private fun PdfPagePreview(
    uri: Uri, pageIndex: Int, maxDimension: Int, modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    longPressSelection: Boolean = false,
    editMode: Boolean = false,
    engine: PdfEngine? = null,
    onTextTap: (Int, Int, Int, String) -> Unit = { _, _, _, _ -> },
    onTextSelection: (Int, Int, Int, String) -> Unit = { _, _, _, _ -> },
    onSelectionError: (String) -> Unit = {},
    onSelectionMenuPosition: (Int, Int) -> Unit = { _, _ -> }
) {
    var bitmap by remember(uri, pageIndex, maxDimension) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var textLayout by remember(uri, pageIndex, selectionMode) { mutableStateOf<PdfPageTextLayout?>(null) }
    var anchorGlyph by remember(uri, pageIndex) { mutableStateOf<PdfTextGlyph?>(null) }
    var focusGlyph by remember(uri, pageIndex) { mutableStateOf<PdfTextGlyph?>(null) }
    var pageWindowOrigin by remember(uri, pageIndex) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var pagePixelSize by remember(uri, pageIndex) { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(uri, pageIndex, selectionMode, longPressSelection, engine) {
        if ((selectionMode || longPressSelection) && engine != null) {
            runCatching { withContext(Dispatchers.IO) { engine.getPageTextLayout(uri, pageIndex) } }
                .onSuccess { textLayout = it }
                .onFailure { textLayout = null; if (selectionMode) onSelectionError(it.message ?: "This page has no selectable text. Run OCR first.") }
        } else { textLayout = null; anchorGlyph = null; focusGlyph = null }
    }
    LaunchedEffect(uri, pageIndex, maxDimension) {
        bitmap = withContext(Dispatchers.IO) {
            val descriptor = if (uri.scheme == "file") {
                android.os.ParcelFileDescriptor.open(
                    File(uri.path ?: error("Invalid draft PDF path.")),
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY
                )
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")
            } ?: error("Cannot open PDF.")
            descriptor.use { pfd ->
                android.graphics.pdf.PdfRenderer(pfd).use { renderer ->
                    require(pageIndex in 0 until renderer.pageCount) { "Page not found." }
                    val page = renderer.openPage(pageIndex)
                    try {
                        // Render at high resolution so fit-to-width pages stay sharp on phones.
                        val ratio = maxDimension.toFloat() / maxOf(page.width, page.height)
                        val width = (page.width * ratio).toInt().coerceAtLeast(1)
                        val height = (page.height * ratio).toInt().coerceAtLeast(1)
                        android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888).also { image ->
                            image.eraseColor(android.graphics.Color.WHITE)
                            page.render(image, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    } finally { page.close() }
                }
            }
        }
    }
    LaunchedEffect(anchorGlyph, focusGlyph, textLayout, pageWindowOrigin, pagePixelSize) {
        val layout = textLayout
        val first = anchorGlyph
        val last = focusGlyph
        if (layout != null && first != null && last != null && pagePixelSize.width > 0f && pagePixelSize.height > 0f) {
            val start = if (first.start <= last.start) first else last
            val end = if (first.start <= last.start) last else first
            val x = pageWindowOrigin.x + (end.x + end.width) / layout.pageWidth * pagePixelSize.width
            val y = pageWindowOrigin.y + end.top / layout.pageHeight * pagePixelSize.height
            val menuX = (x + 10f).toInt().coerceAtLeast(8)
            val menuY = (y - 36f).toInt().coerceAtLeast(48)
            onSelectionMenuPosition(menuX, menuY)
        }
    }
    val image = bitmap
    Box(modifier, contentAlignment = Alignment.Center) {
        if (image == null) {
            Box(Modifier.fillMaxWidth().height(150.dp).background(Color.White), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
        } else {
            val pageAspectRatio = image.width.toFloat() / image.height.toFloat()
            Box(Modifier.fillMaxWidth().aspectRatio(pageAspectRatio).onGloballyPositioned { coordinates ->
                pageWindowOrigin = coordinates.positionInWindow()
                pagePixelSize = androidx.compose.ui.geometry.Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat())
            }) {
                Image(
                    image.asImageBitmap(),
                    contentDescription = "PDF page ${pageIndex + 1}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.FillBounds
                )
                val layout = textLayout
                if ((selectionMode || longPressSelection) && layout != null) {
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxSize()
                            .pointerInput(layout, pageIndex, longPressSelection) {
                                if (longPressSelection) {
                                    detectTapGestures(
                                        onTap = { point ->
                                            if (editMode) {
                                                val x = point.x / size.width * layout.pageWidth
                                                val y = point.y / size.height * layout.pageHeight
                                                val glyph = layout.glyphs.minByOrNull { candidate ->
                                                    val dx = when {
                                                        x < candidate.x -> candidate.x - x
                                                        x > candidate.x + candidate.width -> x - (candidate.x + candidate.width)
                                                        else -> 0f
                                                    }
                                                    val dy = when {
                                                        y < candidate.top -> candidate.top - y
                                                        y > candidate.top + candidate.height -> y - (candidate.top + candidate.height)
                                                        else -> 0f
                                                    }
                                                    dx * dx + dy * dy
                                                }
                                                if (glyph != null) {
                                                    val start = glyph.start.coerceIn(0, layout.text.length)
                                                    val end = glyph.end.coerceIn(start, layout.text.length)
                                                    if (end > start) onTextTap(pageIndex, start, end, layout.text.substring(start, end))
                                                }
                                            }
                                        },
                                        onLongPress = { point ->
                                        val x = point.x / size.width * layout.pageWidth
                                        val y = point.y / size.height * layout.pageHeight
                                        val glyph = layout.glyphs.minByOrNull { candidate ->
                                            val dx = when {
                                                x < candidate.x -> candidate.x - x
                                                x > candidate.x + candidate.width -> x - (candidate.x + candidate.width)
                                                else -> 0f
                                            }
                                            val dy = when {
                                                y < candidate.top -> candidate.top - y
                                                y > candidate.top + candidate.height -> y - (candidate.top + candidate.height)
                                                else -> 0f
                                            }
                                            dx * dx + dy * dy
                                        }
                                        if (glyph != null) {
                                            val pivot = glyph.start.coerceIn(0, layout.text.length)
                                            var start = pivot
                                            var end = glyph.end.coerceIn(pivot, layout.text.length)
                                            while (start > 0 && !layout.text[start - 1].isWhitespace()) start--
                                            while (end < layout.text.length && !layout.text[end].isWhitespace()) end++
                                            while (start < end && layout.text[start].isWhitespace()) start++
                                            if (end > start) {
                                                anchorGlyph = layout.glyphs.firstOrNull { it.start <= start && it.end > start } ?: glyph
                                                focusGlyph = layout.glyphs.lastOrNull { it.start < end && it.end >= end } ?: glyph
                                                onTextSelection(pageIndex, start, end, layout.text.substring(start, end))
                                            }
                                        }
                                    })
                                }
                            }
                            .pointerInput(layout, pageIndex, anchorGlyph, focusGlyph, longPressSelection) {
                                if (longPressSelection && anchorGlyph != null && focusGlyph != null) {
                                    var activeHandle: Int? = null
                                    fun nearestGlyph(point: androidx.compose.ui.geometry.Offset): PdfTextGlyph? {
                                        val x = point.x / size.width * layout.pageWidth
                                        val y = point.y / size.height * layout.pageHeight
                                        return layout.glyphs.minByOrNull { glyph ->
                                            val dx = when {
                                                x < glyph.x -> glyph.x - x
                                                x > glyph.x + glyph.width -> x - (glyph.x + glyph.width)
                                                else -> 0f
                                            }
                                            val dy = when {
                                                y < glyph.top -> glyph.top - y
                                                y > glyph.top + glyph.height -> y - (glyph.top + glyph.height)
                                                else -> 0f
                                            }
                                            dx * dx + dy * dy
                                        }
                                    }
                                    detectDragGestures(
                                        onDragStart = { point ->
                                            val first = anchorGlyph ?: return@detectDragGestures
                                            val last = focusGlyph ?: return@detectDragGestures
                                            val startGlyph = if (first.start <= last.start) first else last
                                            val endGlyph = if (first.start <= last.start) last else first
                                            val startPoint = androidx.compose.ui.geometry.Offset(
                                                startGlyph.x / layout.pageWidth * size.width,
                                                (startGlyph.top + startGlyph.height) / layout.pageHeight * size.height
                                            )
                                            val endPoint = androidx.compose.ui.geometry.Offset(
                                                (endGlyph.x + endGlyph.width) / layout.pageWidth * size.width,
                                                (endGlyph.top + endGlyph.height) / layout.pageHeight * size.height
                                            )
                                            val hitRadius = 32.dp.toPx()
                                            val startDistance = (point - startPoint).getDistance()
                                            val endDistance = (point - endPoint).getDistance()
                                            activeHandle = when {
                                                startDistance <= hitRadius && startDistance <= endDistance -> 0
                                                endDistance <= hitRadius -> 1
                                                else -> null
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            if (activeHandle != null) {
                                                val glyph = nearestGlyph(change.position)
                                                if (glyph != null) {
                                                    if (activeHandle == 0) anchorGlyph = glyph else focusGlyph = glyph
                                                    // If the dragged endpoint crosses the opposite endpoint, swap their
                                                    // logical roles while retaining the same physical handle under the finger.
                                                    if ((anchorGlyph?.start ?: 0) > (focusGlyph?.start ?: 0)) {
                                                        val crossed = anchorGlyph
                                                        anchorGlyph = focusGlyph
                                                        focusGlyph = crossed
                                                        activeHandle = if (activeHandle == 0) 1 else 0
                                                    }
                                                    val first = anchorGlyph ?: glyph
                                                    val last = focusGlyph ?: glyph
                                                    val start = minOf(first.start, last.start).coerceAtLeast(0)
                                                    val end = maxOf(first.end, last.end).coerceAtMost(layout.text.length)
                                                    if (end > start) onTextSelection(pageIndex, start, end, layout.text.substring(start, end))
                                                    change.consume()
                                                }
                                            }
                                        },
                                        onDragEnd = { activeHandle = null },
                                        onDragCancel = { activeHandle = null }
                                    )
                                }
                            }
                            .pointerInput(layout, pageIndex, selectionMode) {
                            if (selectionMode) {
                            fun nearestGlyph(point: androidx.compose.ui.geometry.Offset): PdfTextGlyph? {
                                val x = point.x / size.width * layout.pageWidth
                                val y = point.y / size.height * layout.pageHeight
                                return layout.glyphs.minByOrNull { glyph ->
                                    val dx = when {
                                        x < glyph.x -> glyph.x - x
                                        x > glyph.x + glyph.width -> x - (glyph.x + glyph.width)
                                        else -> 0f
                                    }
                                    val dy = when {
                                        y < glyph.top -> glyph.top - y
                                        y > glyph.top + glyph.height -> y - (glyph.top + glyph.height)
                                        else -> 0f
                                    }
                                    dx * dx + dy * dy
                                }
                            }
                            detectDragGestures(
                                onDragStart = { point ->
                                    anchorGlyph = nearestGlyph(point)
                                    focusGlyph = anchorGlyph
                                },
                                onDrag = { change, _ ->
                                    focusGlyph = nearestGlyph(change.position)
                                    change.consume()
                                },
                                onDragEnd = {
                                    val first = anchorGlyph
                                    val last = focusGlyph
                                    if (first != null && last != null) {
                                        val start = minOf(first.start, last.start)
                                        val end = maxOf(first.end, last.end)
                                        if (end > start && end <= layout.text.length) {
                                            onTextSelection(pageIndex, start, end, layout.text.substring(start, end))
                                        }
                                    }
                                }
                            )
                            }
                        }
                    ) {
                        val first = anchorGlyph
                        val last = focusGlyph
                        if (first != null && last != null) {
                            val start = minOf(first.start, last.start)
                            val end = maxOf(first.end, last.end)
                            layout.glyphs.filter { it.start < end && it.end > start }.forEach { glyph ->
                                drawRect(
                                    color = Color(0x66528BFF),
                                    topLeft = androidx.compose.ui.geometry.Offset(
                                        glyph.x / layout.pageWidth * size.width,
                                        glyph.top / layout.pageHeight * size.height
                                    ),
                                    size = androidx.compose.ui.geometry.Size(
                                        glyph.width / layout.pageWidth * size.width,
                                        glyph.height / layout.pageHeight * size.height
                                    )
                                )
                            }
                            val startGlyph = layout.glyphs.firstOrNull { it.start <= start && it.end > start }
                            val endGlyph = layout.glyphs.lastOrNull { it.start < end && it.end >= end }
                            if (startGlyph != null && endGlyph != null) {
                                val startX = startGlyph.x / layout.pageWidth * size.width
                                val startY = (startGlyph.top + startGlyph.height) / layout.pageHeight * size.height
                                val endX = (endGlyph.x + endGlyph.width) / layout.pageWidth * size.width
                                val endY = (endGlyph.top + endGlyph.height) / layout.pageHeight * size.height
                                val radius = 7.dp.toPx()
                                drawLine(Color(0xFF2878F0), androidx.compose.ui.geometry.Offset(startX, startY - radius), androidx.compose.ui.geometry.Offset(startX, startY), 2.dp.toPx())
                                drawCircle(Color(0xFF2878F0), radius, androidx.compose.ui.geometry.Offset(startX, startY + radius))
                                drawLine(Color(0xFF2878F0), androidx.compose.ui.geometry.Offset(endX, endY - radius), androidx.compose.ui.geometry.Offset(endX, endY), 2.dp.toPx())
                                drawCircle(Color(0xFF2878F0), radius, androidx.compose.ui.geometry.Offset(endX, endY + radius))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AcrobatToolChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        color = if (selected) Color(0xFFE8F0FE) else Color(0xFFF5F5F5),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(icon, null, tint = if (selected) Accent else Color(0xFF444444), modifier = Modifier.size(18.dp))
            Text(label, color = if (selected) Accent else Color(0xFF333333), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ToolCard(title: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector, disabled: Boolean, action: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Color(0xFFEAF0FF), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Accent) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold, color = Ink); Text(description, color = Color.Gray, fontSize = 12.sp) }
            IconButton(onClick = action, enabled = !disabled) { Icon(Icons.Default.ChevronRight, "Open tool", tint = if (disabled) Color.LightGray else Accent) }
        }
    }
}


@Composable
private fun AcrobatBottomTool(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 3.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = label, tint = if (selected) Color(0xFFD52A31) else Color(0xFF242424), modifier = Modifier.size(25.dp))
        Text(label, color = if (selected) Color(0xFFD52A31) else Color(0xFF242424), fontSize = 9.sp, maxLines = 1, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
