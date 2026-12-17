package com.joecell.adobepdf

import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AdobeBlue = Color(0xFF1473E6)
private val AdobeInk = Color(0xFF171717)
private val AdobeMuted = Color(0xFF6B6B6B)
private val AdobeSurface = Color(0xFFF7F7F7)

private data class PdfHomeDocument(val uri: Uri, val name: String, val starred: Boolean)
private data class PdfSpace(val id: String, val name: String, val documents: List<PdfHomeDocument>)
private fun loadPdfSpaces(context: Context): List<PdfSpace> {
    val prefs = homePreferences(context)
    return prefs.getString("space_ids", "").orEmpty().lineSequence().filter { it.isNotBlank() }.mapNotNull { id ->
        val name = prefs.getString("space_name_$id", null) ?: return@mapNotNull null
        val docs = prefs.getString("space_docs_$id", "").orEmpty().lineSequence().filter { it.isNotBlank() }.mapNotNull { raw ->
            runCatching {
                val uri = Uri.parse(raw)
                PdfHomeDocument(uri, queryPdfDisplayName(context, uri), false)
            }.getOrNull()
        }.toList()
        PdfSpace(id, name, docs)
    }.toList()
}
private fun persistPdfSpaces(context: Context, spaces: List<PdfSpace>) {
    val prefs = homePreferences(context)
    val editor = prefs.edit().putString("space_ids", spaces.joinToString("\n") { it.id })
    spaces.forEach { space ->
        editor.putString("space_name_${space.id}", space.name)
        editor.putString("space_docs_${space.id}", space.documents.map { it.uri.toString() }.distinct().joinToString("\n"))
    }
    editor.apply()
}
private fun homePreferences(context: Context) = context.getSharedPreferences("acrobat_home_documents", Context.MODE_PRIVATE)
private fun queryPdfDisplayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment?.substringAfterLast('/') ?: "PDF document")
}
private fun loadHomeDocuments(context: Context): List<PdfHomeDocument> {
    val prefs = homePreferences(context)
    val starred = prefs.getStringSet("starred_uris", emptySet()) ?: emptySet()
    return prefs.getString("recent_uris", "").orEmpty().lineSequence().filter { it.isNotBlank() }.distinct().mapNotNull { raw ->
        runCatching {
            val uri = Uri.parse(raw)
            val name = prefs.getString("name_$raw", null) ?: queryPdfDisplayName(context, uri)
            PdfHomeDocument(uri, name, raw in starred)
        }.getOrNull()
    }.toList()
}
private fun persistHomeDocuments(context: Context, documents: List<PdfHomeDocument>) {
    val prefs = homePreferences(context)
    val ordered = documents.map { it.uri.toString() }.distinct()
    val starred = documents.filter { it.starred }.map { it.uri.toString() }.toMutableSet()
    val editor = prefs.edit().putString("recent_uris", ordered.joinToString("\n")).putStringSet("starred_uris", starred)
    documents.forEach { editor.putString("name_${it.uri}", it.name) }
    editor.apply()
}
private fun rememberHomeDocument(context: Context, uri: Uri, current: List<PdfHomeDocument>): List<PdfHomeDocument> {
    val existing = current.firstOrNull { it.uri == uri }
    val document = PdfHomeDocument(uri, existing?.name ?: queryPdfDisplayName(context, uri), existing?.starred ?: false)
    val updated = listOf(document) + current.filterNot { it.uri == uri }
    persistHomeDocuments(context, updated)
    return updated
}

class AdobeHomeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val nightMode = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = if (nightMode) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (nightMode) 0 else android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = AdobeBlue, background = Color(0xFFF7F7F7))) {
            AdobeHomeRoot(onOpenWorkspace = { openWorkspace() }, onOpenPdf = { uri -> openPdf(uri) })
        } }
    }

    private fun openWorkspace() {
        startActivity(Intent(this, MainActivity::class.java))
    }

    private fun openPdf(uri: Uri) {
        startActivity(Intent(this, MainActivity::class.java).apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}

private enum class AdobeTab(val label: String) { HOME("Home"), CREATE("Create"), SPACES("PDF Spaces"), FILES("Files"), TOOLS("Tools") }

@Composable
private fun AdobeHomeRoot(onOpenWorkspace: () -> Unit, onOpenPdf: (Uri) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val documents = remember { mutableStateListOf<PdfHomeDocument>().apply { addAll(loadHomeDocuments(context)) } }
    val spaces = remember { mutableStateListOf<PdfSpace>().apply { addAll(loadPdfSpaces(context)) } }
    var pendingSpaceId by remember { mutableStateOf("") }
    val spacePdfPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pendingSpaceId.isNotBlank()) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = spaces.map { space ->
                if (space.id == pendingSpaceId && space.documents.none { it.uri == uri }) {
                    space.copy(documents = space.documents + PdfHomeDocument(uri, queryPdfDisplayName(context, uri), false))
                } else space
            }
            spaces.clear(); spaces.addAll(updated); persistPdfSpaces(context, updated)
        }
        pendingSpaceId = ""
    }
    val createSpace: (String) -> Unit = { name ->
        val cleanName = name.trim()
        if (cleanName.isNotEmpty()) {
            val updated = spaces + PdfSpace(java.util.UUID.randomUUID().toString(), cleanName, emptyList())
            spaces.clear(); spaces.addAll(updated); persistPdfSpaces(context, updated)
        }
    }
    val addDocumentToSpace: (String) -> Unit = { id ->
        pendingSpaceId = id
        spacePdfPicker.launch(arrayOf("application/pdf"))
    }
    val removeSpaceDocument: (String, PdfHomeDocument) -> Unit = { id, document ->
        val updated = spaces.map { space ->
            if (space.id == id) space.copy(documents = space.documents.filterNot { it.uri == document.uri }) else space
        }
        spaces.clear(); spaces.addAll(updated); persistPdfSpaces(context, updated)
    }
    val pdfPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = rememberHomeDocument(context, uri, documents.toList())
            documents.clear(); documents.addAll(updated); onOpenPdf(uri)
        }
    }
    val pickPdf = { pdfPicker.launch(arrayOf("application/pdf")) }
    val fillSignPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = rememberHomeDocument(context, uri, documents.toList())
            documents.clear()
            documents.addAll(updated)
            context.startActivity(Intent(context, MainActivity::class.java).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("fill_sign_on_open", true))
        }
    }
    val pickPdfForSigning = { fillSignPicker.launch(arrayOf("application/pdf")) }
    val organizePicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = rememberHomeDocument(context, uri, documents.toList())
            documents.clear()
            documents.addAll(updated)
            context.startActivity(Intent(context, MainActivity::class.java).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("organize_pages_on_open", true))
        }
    }
    val pickPdfForOrganization = { organizePicker.launch(arrayOf("application/pdf")) }
    val ocrPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = rememberHomeDocument(context, uri, documents.toList())
            documents.clear()
            documents.addAll(updated)
            context.startActivity(Intent(context, MainActivity::class.java).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("run_ocr_on_open", true))
        }
    }
    val pickPdfForOcr = { ocrPicker.launch(arrayOf("application/pdf")) }
    val compressPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = rememberHomeDocument(context, uri, documents.toList())
            documents.clear()
            documents.addAll(updated)
            context.startActivity(Intent(context, MainActivity::class.java).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("compress_pdf_on_open", true))
        }
    }
    val pickPdfForCompression = { compressPicker.launch(arrayOf("application/pdf")) }
    val mergePicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size >= 2) {
            val updated = uris.fold(documents.toList()) { current, uri ->
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                rememberHomeDocument(context, uri, current)
            }
            documents.clear()
            documents.addAll(updated)
            val intent = Intent(context, MainActivity::class.java)
                .putParcelableArrayListExtra("merge_pdf_uris", ArrayList(uris))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
        }
    }
    val pickPdfsForMerge = { mergePicker.launch(arrayOf("application/pdf")) }
    var pendingToolAction by remember { mutableStateOf("") }
    val toolPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val updated = rememberHomeDocument(context, uri, documents.toList())
            documents.clear()
            documents.addAll(updated)
            context.startActivity(Intent(context, MainActivity::class.java).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra("tool_action_on_open", pendingToolAction))
        }
    }
    val pickPdfForTool: (String) -> Unit = { action ->
        pendingToolAction = action
        toolPicker.launch(arrayOf("application/pdf"))
    }
    val toggleStar: (PdfHomeDocument) -> Unit = { document ->
        val updated = documents.map { if (it.uri == document.uri) it.copy(starred = !it.starred) else it }
        documents.clear(); documents.addAll(updated); persistHomeDocuments(context, updated)
    }
    val removeRecent: (PdfHomeDocument) -> Unit = { document ->
        val updated = documents.filterNot { it.uri == document.uri }
        documents.clear(); documents.addAll(updated); persistHomeDocuments(context, updated)
    }
    var tab by remember { mutableStateOf(AdobeTab.HOME) }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var showQuickActions by remember { mutableStateOf(homePreferences(context).getBoolean("show_quick_actions", true)) }
    var templateCategory by remember { mutableStateOf("All") }
    var recentTab by remember { mutableStateOf("Recent") }
    var showSettings by remember { mutableStateOf(false) }
    val categories = listOf("All", "Flyer", "Resume", "Instagram post", "Card")


    Scaffold(
        containerColor = Color.White,
        topBar = {
            Row(
                Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (searchOpen) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f),
                        placeholder = { Text("Search PDFs") }, singleLine = true, shape = RoundedCornerShape(24.dp))
                } else {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.PictureAsPdf, "PDF Workspace", tint = Color(0xFFED1C24), modifier = Modifier.size(32.dp)); Spacer(Modifier.width(8.dp)); Text("PDF Workspace", color = AdobeInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
                }
                IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" }) { Icon(Icons.Default.Search, "Search", tint = AdobeInk) }
                IconButton(onClick = { showSettings = true }) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE9E9E9)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Person, "Profile", tint = Color.DarkGray)
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 2.dp) {
                val icons = listOf(Icons.Default.Home, Icons.Default.Edit, Icons.Default.Dashboard, Icons.Default.InsertDriveFile, Icons.Default.GridView)
                AdobeTab.values().forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(icons[index], contentDescription = item.label) },
                        label = { Text(item.label, fontSize = 10.sp) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = AdobeBlue, selectedTextColor = AdobeBlue, indicatorColor = Color(0xFFEAF2FF))
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == AdobeTab.HOME || tab == AdobeTab.FILES) {
                FloatingActionButton(onClick = pickPdf, containerColor = AdobeBlue, contentColor = Color.White) {
                    Icon(Icons.Default.Add, "Add PDF")
                }
            }
        }
    ) { inset ->
        when (tab) {
            AdobeTab.HOME -> HomeContent(
                Modifier.fillMaxSize().padding(inset),
                recentTab,
                onRecentTab = { recentTab = it },
                documents = documents,
                onOpenDocument = onOpenPdf,
                onToggleStar = toggleStar,
                onRemoveRecent = removeRecent,
                onPick = pickPdf,
                onFillSign = pickPdfForSigning,
                onOrganize = pickPdfForOrganization,
                onCreatePdf = { context.startActivity(Intent(context, MainActivity::class.java).putExtra("create_pdf_from_images", true)) },
                onMerge = pickPdfsForMerge,
                onConvert = { pickPdfForTool("PDF to images") },
                query = query
            )
            AdobeTab.CREATE -> CreateContent(
                Modifier.fillMaxSize().padding(inset),
                showQuickActions,
                onToggleQuick = {
                    showQuickActions = !showQuickActions
                    homePreferences(context).edit().putBoolean("show_quick_actions", showQuickActions).apply()
                },
                category = templateCategory,
                onCategory = { templateCategory = it },
                categories = categories,
                query = query,
                onQuery = { query = it },
                onAction = onOpenWorkspace,
                onCreatePdf = { context.startActivity(Intent(context, MainActivity::class.java).putExtra("create_pdf_from_images", true)) },
                onCreateTextPdf = { text ->
                    context.startActivity(Intent(context, MainActivity::class.java).putExtra("create_pdf_text", text))
                }
            )
            AdobeTab.SPACES -> PdfSpacesContent(
                Modifier.fillMaxSize().padding(inset), spaces, createSpace, addDocumentToSpace, removeSpaceDocument, onOpenPdf
            )
            AdobeTab.FILES -> FilesContent(Modifier.fillMaxSize().padding(inset), documents, query, onOpenPdf, pickPdf, toggleStar, removeRecent)
            AdobeTab.TOOLS -> ToolsContent(Modifier.fillMaxSize().padding(inset)) { toolName ->
                when (toolName) {
                    "OCR PDF" -> pickPdfForOcr()
                    "Compress PDF" -> pickPdfForCompression()
                    "Images to PDF" -> context.startActivity(Intent(context, MainActivity::class.java).putExtra("create_pdf_from_images", true))
                    "Merge PDFs" -> pickPdfsForMerge()
                    "Batch PDF workflows" -> context.startActivity(Intent(context, MainActivity::class.java).putExtra("show_batch_tools", true))
                    else -> pickPdfForTool(toolName)
                }
            }
        }
    }
    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("PDF workspace preferences", color = AdobeMuted, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showQuickActions, onCheckedChange = {
                            showQuickActions = it
                            homePreferences(context).edit().putBoolean("show_quick_actions", it).apply()
                        })
                        Column {
                            Text("Show quick actions in Create", color = AdobeInk, fontWeight = FontWeight.Medium)
                            Text("Keep frequently used PDF actions visible on the Create screen.", color = AdobeMuted, fontSize = 12.sp)
                        }
                    }
                    Divider()
                    Text("PDF processing is performed on this device. Your original document is kept unchanged until you save an edited copy.",
                        color = AdobeMuted, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun HomeContent(
    modifier: Modifier, recentTab: String, onRecentTab: (String) -> Unit,
    documents: List<PdfHomeDocument>, onOpenDocument: (Uri) -> Unit,
    onToggleStar: (PdfHomeDocument) -> Unit, onRemoveRecent: (PdfHomeDocument) -> Unit,
    onPick: () -> Unit, onFillSign: () -> Unit, onOrganize: () -> Unit,
    onCreatePdf: () -> Unit, onMerge: () -> Unit, onConvert: () -> Unit, query: String
) {
    var moreExpanded by remember { mutableStateOf(false) }
    val visible = documents.filter { it.name.contains(query, true) }
    val shown = when (recentTab) { "Starred" -> visible.filter { it.starred }; "On device" -> emptyList(); else -> visible }
    LazyColumn(modifier.padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 30.dp)) {
        item { Text("Welcome", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.Black) }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PromoBanner("Easily edit PDFs", "Fix typos and add text or images to your PDFs.", Color(0xFFF9E8F0), Color(0xFFC52C85), Icons.Default.Edit, onPick, Modifier.width(330.dp))
                PromoBanner("Export PDF pages", "Convert pages into image files you can share.", Color(0xFFECEBFF), Color(0xFF7865D8), Icons.Default.FileDownload, onConvert, Modifier.width(280.dp))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeShortcut("Organize\npages", Icons.Default.Reorder, Color(0xFFEAF6E8), Color(0xFF69A94F), onOrganize, Modifier.weight(1f))
                HomeShortcut("Create PDF", Icons.Default.PictureAsPdf, Color(0xFFFCEBED), Color(0xFFD84A58), onCreatePdf, Modifier.weight(1f))
                HomeShortcut("Edit PDF", Icons.Default.Edit, Color(0xFFFBEAF4), Color(0xFFC52C85), onPick, Modifier.weight(1f))
                HomeShortcut("Merge PDFs", Icons.Default.MergeType, Color(0xFFECEBFF), Color(0xFF7865D8), onMerge, Modifier.weight(1f))
                HomeShortcut("Fill & Sign", Icons.Default.Draw, Color(0xFFF2ECFA), Color(0xFF8B5CC7), onFillSign, Modifier.weight(1f))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("Recent", "Starred", "On device").forEach { label ->
                    Column(Modifier.clickable { onRecentTab(label) }.padding(end = 20.dp)) {
                        Text(label, color = if (recentTab == label) Color.Black else AdobeMuted,
                            fontWeight = if (recentTab == label) FontWeight.SemiBold else FontWeight.Normal, fontSize = 16.sp)
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.width(48.dp).height(3.dp).background(if (recentTab == label) Color.Black else Color.Transparent))
                    }
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { moreExpanded = true }) { Icon(Icons.Default.MoreVert, "More options") }
                    DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                        DropdownMenuItem(text = { Text("Browse PDFs") }, onClick = { moreExpanded = false; onPick() },
                            leadingIcon = { Icon(Icons.Default.FolderOpen, null) })
                    }
                }
            }
        }
        when {
            recentTab == "On device" -> item { EmptyRecent(onPick, "Browse PDFs on your device", "Choose a PDF from Downloads or another folder.") }
            shown.isEmpty() -> item {
                EmptyRecent(onPick, if (recentTab == "Starred") "No starred PDFs yet" else "No recent PDFs",
                    if (recentTab == "Starred") "Use the star menu on a document to save it here." else "Open a PDF to see it in your recent documents.")
            }
            else -> items(shown, key = { it.uri.toString() }) { doc ->
                PdfDocumentRow(doc, { onOpenDocument(doc.uri) }, { onToggleStar(doc) }, { onRemoveRecent(doc) })
            }
        }
    }
}

@Composable
private fun FilesContent(
    modifier: Modifier, documents: List<PdfHomeDocument>, query: String, onOpen: (Uri) -> Unit,
    onPick: () -> Unit, onToggleStar: (PdfHomeDocument) -> Unit, onRemove: (PdfHomeDocument) -> Unit
) {
    var selectedFilter by remember { mutableStateOf("Recent") }
    var gridMode by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    var sortByName by remember { mutableStateOf(false) }
    val filtered = documents.filter { it.name.contains(query, true) }
        .let { if (selectedFilter == "Starred") it.filter(PdfHomeDocument::starred) else it }
        .let { if (sortByName) it.sortedBy { doc -> doc.name.lowercase() } else it }
    LazyColumn(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Files", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = AdobeInk)
                    Text("Your documents, all in one place", color = AdobeMuted, fontSize = 13.sp)
                }
                IconButton(onClick = { gridMode = !gridMode }) {
                    Icon(if (gridMode) Icons.Default.ViewList else Icons.Default.GridView,
                        if (gridMode) "List view" else "Grid view", tint = AdobeInk)
                }
                Box {
                    IconButton(onClick = { sortExpanded = true }) { Icon(Icons.Default.Sort, "Sort files", tint = AdobeInk) }
                    DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                        DropdownMenuItem(text = { Text("Sort by recent") }, onClick = { sortByName = false; sortExpanded = false })
                        DropdownMenuItem(text = { Text("Sort by name") }, onClick = { sortByName = true; sortExpanded = false })
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth().clickable { onPick() },
                colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF2FF)),
                shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.FolderOpen, null, tint = AdobeBlue, modifier = Modifier.size(25.dp))
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Browse files on this device", fontWeight = FontWeight.SemiBold, color = AdobeInk)
                        Text("Open PDFs from Downloads or any folder", color = AdobeMuted, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = AdobeBlue)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Recent", "Starred").forEach { filter ->
                    FilterChip(selected = selectedFilter == filter, onClick = { selectedFilter = filter },
                        label = { Text(filter) }, leadingIcon = {
                            Icon(if (filter == "Starred") Icons.Default.Star else Icons.Default.Schedule, null,
                                modifier = Modifier.size(16.dp))
                        })
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (selectedFilter == "Starred") "Starred documents" else "Recently opened",
                    fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = AdobeInk, modifier = Modifier.weight(1f))
                Text("${filtered.size} files", color = AdobeMuted, fontSize = 12.sp)
            }
        }
        if (filtered.isEmpty()) item {
            EmptyRecent(onPick, if (selectedFilter == "Starred") "No starred PDFs yet" else "No documents yet",
                if (selectedFilter == "Starred") "Star a document to keep it easy to find." else "PDFs you open will appear here.")
        } else if (gridMode) {
            items(filtered.chunked(2)) { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { doc ->
                        Card(Modifier.weight(1f).clickable { onOpen(doc.uri) }, shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFF3F3F3)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.PictureAsPdf, null, tint = Color(0xFFD32F2F), modifier = Modifier.size(42.dp))
                                }
                                Text(doc.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, minLines = 2)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("PDF", color = AdobeMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onToggleStar(doc) }, modifier = Modifier.size(30.dp)) {
                                        Icon(if (doc.starred) Icons.Default.Star else Icons.Default.StarBorder, "Toggle starred",
                                            tint = if (doc.starred) Color(0xFFE0A000) else AdobeMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            items(filtered, key = { it.uri.toString() }) { doc ->
                PdfDocumentRow(doc, { onOpen(doc.uri) }, { onToggleStar(doc) }, { onRemove(doc) })
            }
        }
    }
}

@Composable
private fun PdfDocumentRow(
    document: PdfHomeDocument, onOpen: () -> Unit, onToggleStar: () -> Unit, onRemove: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxWidth().clickable { onOpen() }.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFEEEE)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PictureAsPdf, null, tint = Color(0xFFD32F2F), modifier = Modifier.size(29.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(document.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, color = AdobeInk)
                Text("PDF document · On device", color = AdobeMuted, fontSize = 11.sp)
            }
            if (document.starred) Icon(Icons.Default.Star, null, tint = Color(0xFFE0A000), modifier = Modifier.size(17.dp))
            Box {
                IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, "Document options", tint = AdobeMuted) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text(if (document.starred) "Remove from starred" else "Add to starred") },
                        leadingIcon = { Icon(if (document.starred) Icons.Default.StarBorder else Icons.Default.Star, null) },
                        onClick = { expanded = false; onToggleStar() })
                    DropdownMenuItem(text = { Text("Remove from recent") }, leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                        onClick = { expanded = false; onRemove() })
                    DropdownMenuItem(text = { Text("Open PDF") }, leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                        onClick = { expanded = false; onOpen() })
                }
            }
        }
    }
}
@Composable
private fun PromoBanner(
    title: String,
    subtitle: String,
    background: Color,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFFE0E0E0)).padding(1.dp)
            .clip(RoundedCornerShape(11.dp)).background(Color.White).clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(112.dp).height(128.dp).background(background), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(54.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AdobeInk)
            Text(subtitle, fontSize = 14.sp, lineHeight = 20.sp, color = AdobeInk)
        }
    }
}

@Composable
private fun EmptyRecent(
    onPick: () -> Unit,
    title: String = "No recent PDFs",
    subtitle: String = "Choose a PDF from your device to get started."
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Default.FolderOpen, null, tint = Color(0xFF8A8A8A), modifier = Modifier.size(34.dp))
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = AdobeMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
        TextButton(onClick = onPick) { Text("Browse PDFs") }
    }
}

@Composable
private fun HomeShortcut(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.clickable { onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.88f).clip(RoundedCornerShape(8.dp)).background(tint),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 14.sp, color = AdobeInk, minLines = 2)
    }
}

@Composable
private fun CreateContent(
    modifier: Modifier,
    showQuickActions: Boolean,
    onToggleQuick: () -> Unit,
    category: String,
    onCategory: (String) -> Unit,
    categories: List<String>,
    query: String,
    onQuery: (String) -> Unit,
    onAction: () -> Unit,
    onCreatePdf: () -> Unit,
    onCreateTextPdf: (String) -> Unit
) {
    var showTextPdfDialog by remember { mutableStateOf(false) }
    var documentText by remember { mutableStateOf("") }
    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 32.dp)
    ) {
        item {
            Text("Create a PDF", fontSize = 29.sp, fontWeight = FontWeight.Bold, color = AdobeInk)
            Text("Turn your content into a PDF document.", color = AdobeMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Quick actions", fontWeight = FontWeight.SemiBold, color = AdobeInk)
                        Text("Keep your common create actions close at hand.", color = AdobeMuted, fontSize = 12.sp)
                    }
                    Switch(checked = showQuickActions, onCheckedChange = { onToggleQuick() })
                }
                if (showQuickActions) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = { showTextPdfDialog = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Description, null); Spacer(Modifier.width(6.dp)); Text("From text")
                        }
                        FilledTonalButton(onClick = onCreatePdf, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Collections, null); Spacer(Modifier.width(6.dp)); Text("From images")
                        }
                    }
                }
            }
        }
        item {
            Card(
                Modifier.fillMaxWidth().clickable { showTextPdfDialog = true },
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF7F7F7)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFFCEBED)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Description, null, tint = Color(0xFFD52D36), modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Create from text", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AdobeInk)
                        Text("Write or paste content and format it into a multi-page PDF.", fontSize = 12.sp, color = AdobeMuted, lineHeight = 17.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = AdobeMuted)
                }
            }
        }
        item {
            Card(
                Modifier.fillMaxWidth().clickable(onClick = onCreatePdf),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF7F7F7)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFEAF2FF)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Collections, null, tint = AdobeBlue, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Create from images", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AdobeInk)
                        Text("Select photos and combine them into a PDF.", fontSize = 12.sp, color = AdobeMuted, lineHeight = 17.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = AdobeMuted)
                }
            }
        }
        item {
            Text("Create workflow", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AdobeInk)
            Text("Your original files remain unchanged. Review the generated PDF in the reader and save a copy.", color = AdobeMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
    if (showTextPdfDialog) AlertDialog(
        onDismissRequest = { showTextPdfDialog = false },
        title = { Text("Create a PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Type or paste your content. It will be formatted into a paginated PDF on this device.")
                OutlinedTextField(
                    value = documentText,
                    onValueChange = { documentText = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                    placeholder = { Text("Start writing your document…") },
                    minLines = 5,
                    maxLines = 10
                )
            }
        },
        confirmButton = {
            TextButton(enabled = documentText.isNotBlank(), onClick = {
                val content = documentText.trim()
                showTextPdfDialog = false
                onCreateTextPdf(content)
            }) { Text("Create PDF") }
        },
        dismissButton = { TextButton(onClick = { showTextPdfDialog = false }) { Text("Cancel") } }
    )
}

@Composable
private fun TemplatePreview(title: String, type: String, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clickable { onClick() }) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(12.dp)).background(tint).padding(12.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Favorite, null, tint = Color(0xFFC47B87), modifier = Modifier.size(28.dp))
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9C6B3A), textAlign = TextAlign.Center)
                Box(Modifier.fillMaxWidth(0.7f).height(90.dp).clip(RoundedCornerShape(60.dp)).background(Color(0xFFD7D7D7)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Person, null, tint = Color.White, modifier = Modifier.size(44.dp))
                }
                Text("A special day to celebrate", fontSize = 11.sp, color = AdobeInk, textAlign = TextAlign.Center)
            }
        }
        Text(type, color = AdobeMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
    }
}

@Composable
private fun PdfSpacesContent(
    modifier: Modifier,
    spaces: List<PdfSpace>,
    onCreateSpace: (String) -> Unit,
    onAddDocument: (String) -> Unit,
    onRemoveDocument: (String, PdfHomeDocument) -> Unit,
    onOpenDocument: (Uri) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var newSpaceName by remember { mutableStateOf("") }
    var expandedSpace by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val visibleSpaces = spaces.filter { it.name.contains(search, true) || it.documents.any { doc -> doc.name.contains(search, true) } }
    LazyColumn(modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PDF Spaces", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = AdobeInk)
                    Text("Project workspaces for your PDFs", color = AdobeMuted, fontSize = 13.sp)
                }
                FilledTonalButton(onClick = { newSpaceName = ""; showCreateDialog = true },
                    shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(5.dp)); Text("New space")
                }
            }
        }
        item {
            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search spaces and documents") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true, shape = RoundedCornerShape(14.dp))
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SpaceSummaryCard("Spaces", spaces.size.toString(), Icons.Default.Folder, Modifier.weight(1f))
                SpaceSummaryCard("Documents", spaces.sumOf { it.documents.size }.toString(), Icons.Default.PictureAsPdf, Modifier.weight(1f))
            }
        }
        if (visibleSpaces.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Dashboard, null, tint = AdobeBlue, modifier = Modifier.size(48.dp))
                        Text(if (search.isBlank()) "Your spaces start here" else "No matching spaces",
                            fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text(if (search.isBlank()) "Create a workspace for a project, client, class or collection of PDFs."
                            else "Try another search or create a new space.", color = AdobeMuted, textAlign = TextAlign.Center)
                        Button(onClick = { newSpaceName = ""; showCreateDialog = true }) { Text("Create a space") }
                    }
                }
            }
        } else {
            items(visibleSpaces, key = { it.id }) { space ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFFEAF2FF)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Folder, null, tint = AdobeBlue, modifier = Modifier.size(26.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(space.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = AdobeInk)
                                Text("${space.documents.size} documents · Stored on this device", color = AdobeMuted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { expandedSpace = if (expandedSpace == space.id) null else space.id }) {
                                Icon(if (expandedSpace == space.id) Icons.Default.ExpandLess else Icons.Default.ExpandMore, "Show documents")
                            }
                            IconButton(onClick = { onAddDocument(space.id) }) { Icon(Icons.Default.Add, "Add PDF", tint = AdobeBlue) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            space.documents.take(4).forEach {
                                Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFFFEEEE)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.PictureAsPdf, null, tint = Color(0xFFD32F2F), modifier = Modifier.size(20.dp))
                                }
                            }
                            if (space.documents.size > 4) Text("+${space.documents.size - 4}", color = AdobeMuted,
                                modifier = Modifier.align(Alignment.CenterVertically), fontSize = 12.sp)
                            if (space.documents.isEmpty()) Text("Add PDFs to this space", color = AdobeMuted,
                                modifier = Modifier.align(Alignment.CenterVertically), fontSize = 12.sp)
                        }
                        if (expandedSpace == space.id) {
                            HorizontalDivider(color = Color(0xFFEAEAEA))
                            if (space.documents.isEmpty()) {
                                Text("No PDFs in this space yet. Use + to add a document.", color = AdobeMuted, fontSize = 13.sp)
                            } else {
                                space.documents.forEach { document ->
                                    Row(Modifier.fillMaxWidth().clickable { onOpenDocument(document.uri) },
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.PictureAsPdf, null, tint = Color(0xFFDA3B3B))
                                        Spacer(Modifier.width(9.dp))
                                        Text(document.name, Modifier.weight(1f), maxLines = 1, color = AdobeInk, fontSize = 13.sp)
                                        IconButton(onClick = { onRemoveDocument(space.id, document) }) {
                                            Icon(Icons.Default.Close, "Remove from space", tint = AdobeMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showCreateDialog) AlertDialog(
        onDismissRequest = { showCreateDialog = false },
        title = { Text("Create a PDF Space", fontWeight = FontWeight.SemiBold) },
        text = { OutlinedTextField(value = newSpaceName, onValueChange = { newSpaceName = it },
            label = { Text("Space name") }, placeholder = { Text("e.g. Project proposal") },
            singleLine = true, shape = RoundedCornerShape(12.dp)) },
        confirmButton = { Button(enabled = newSpaceName.isNotBlank(), onClick = {
            onCreateSpace(newSpaceName); showCreateDialog = false
        }) { Text("Create space") } },
        dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
    )
}

@Composable
private fun SpaceSummaryCard(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F7FA)), shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = AdobeBlue, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(9.dp))
            Column {
                Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = AdobeInk)
                Text(label, color = AdobeMuted, fontSize = 11.sp)
            }
        }
    }
}
@Composable
private fun SimpleWorkspaceContent(modifier: Modifier, title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = AdobeSurface)) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon, null, tint = AdobeBlue, modifier = Modifier.size(46.dp))
                Text(subtitle, color = AdobeMuted, textAlign = TextAlign.Center)
                Button(onClick = onClick) { Text("Open PDF workspace") }
            }
        }
    }
}

@Composable
private fun ToolsContent(modifier: Modifier, onClick: (String) -> Unit) {
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    data class PdfTool(val name: String, val detail: String, val category: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
    val tools = listOf(
        PdfTool("Edit PDF", "Add text, images, highlights, notes and links", "Edit", Icons.Default.Edit),
        PdfTool("Fill & Sign", "Complete forms and add signatures", "Edit", Icons.Default.Draw),
        PdfTool("Add form fields", "Inspect and fill interactive PDF forms", "Edit", Icons.Default.EditNote),
        PdfTool("Add comments", "Highlight, annotate and review pages", "Edit", Icons.Default.Comment),
        PdfTool("Organize pages", "Reorder, rotate, duplicate, extract or delete pages", "Organize", Icons.Default.Reorder),
        PdfTool("Batch PDF workflows", "Run operations across multiple local PDFs", "Organize", Icons.Default.FolderZip),
        PdfTool("Merge PDFs", "Combine multiple PDF documents", "Organize", Icons.Default.MergeType),
        PdfTool("Split PDF", "Save each page as an individual PDF inside a ZIP", "Organize", Icons.Default.ContentCut),
        PdfTool("Remove blank pages", "Detect and remove empty pages", "Organize", Icons.Default.AutoDelete),
        PdfTool("Compress PDF", "Reduce the size of image-heavy documents", "Optimize", Icons.Default.Compress),
        PdfTool("Crop PDF", "Trim page margins", "Optimize", Icons.Default.Crop),
        PdfTool("OCR PDF", "Create searchable text from scanned pages", "Convert", Icons.Default.Search),
        PdfTool("PDF to images", "Export pages as image files", "Convert", Icons.Default.Image),
        PdfTool("Images to PDF", "Create a PDF from selected photos", "Convert", Icons.Default.Collections),
        PdfTool("Protect PDF", "Add password protection", "Security", Icons.Default.Lock),
        PdfTool("Unlock PDF", "Remove protection with the correct password", "Security", Icons.Default.LockOpen),
        PdfTool("Redact PDF", "Permanently cover sensitive page content", "Security", Icons.Default.Block),
        PdfTool("Edit metadata", "Update title, author and document details", "Security", Icons.Default.Info)
    )
    val categories = listOf("All", "Edit", "Organize", "Optimize", "Convert", "Security")
    val filtered = tools.filter {
        (category == "All" || it.category == category) &&
            (search.isBlank() || it.name.contains(search, true) || it.detail.contains(search, true))
    }
    LazyColumn(
        modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        item { Text("Tools", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = AdobeInk) }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search all PDF tools") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { item ->
                    FilterChip(selected = category == item, onClick = { category = item }, label = { Text(item) })
                }
            }
        }
        item { Text("${filtered.size} tools", color = AdobeMuted, fontSize = 12.sp) }
        if (filtered.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Search, null, tint = AdobeMuted, modifier = Modifier.size(36.dp))
                    Text("No matching tools", fontWeight = FontWeight.SemiBold)
                    Text("Try another search or category.", color = AdobeMuted, fontSize = 12.sp)
                }
            }
        } else {
            items(filtered.chunked(2)) { toolRow ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    toolRow.forEach { tool ->
                        Card(
                            Modifier.weight(1f).heightIn(min = 142.dp).clickable { onClick(tool.name) },
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            shape = RoundedCornerShape(16.dp),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Box(
                                    Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEAF2FF)),
                                    contentAlignment = Alignment.Center
                                ) { Icon(tool.icon, null, tint = AdobeBlue, modifier = Modifier.size(22.dp)) }
                                Text(tool.name, fontWeight = FontWeight.SemiBold, color = AdobeInk, fontSize = 14.sp, maxLines = 2)
                                Text(tool.detail, color = AdobeMuted, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 3)
                            }
                        }
                    }
                    if (toolRow.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        item {
            Text(
                "Choose a PDF first to use document tools. Processing stays on your device.",
                color = AdobeMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
