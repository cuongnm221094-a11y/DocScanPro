package com.docscan.pro.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.DocumentWithPages
import com.docscan.pro.data.FolderEntity
import com.docscan.pro.pdf.GoogleDriveUploader
import com.docscan.pro.pdf.ShareHelper
import com.docscan.pro.ui.components.ExportBottomSheet
import com.docscan.pro.ui.theme.FolderPalette
import com.docscan.pro.ui.viewmodel.DocumentSortOrder
import com.docscan.pro.ui.viewmodel.FilteredDocumentItem
import com.docscan.pro.ui.viewmodel.LibraryViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Clean Adobe Scan-inspired "Tất cả bản quét" Library Screen:
 * - Uncluttered top bar with Gallery Import, Grid/List toggle, and Sort menu
 * - Full-text search across document titles, folders, and extracted OCR text
 * - Every document card includes an Adobe Scan bottom quick-action strip:
 *   `Chia sẻ` | `Mở PDF` | `Chỉnh sửa` | `Thêm trang` | `⋮`
 * - Clean bottom-right floating scan dock (`Camera gốc` pill + primary `Quét mới` FAB)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: LibraryViewModel,
    repository: DocumentRepository,
    onOpenScanner: (folderId: Long?, startInNativeCamera: Boolean) -> Unit,
    onAddPagesToDocument: (documentId: Long) -> Unit,
    onOpenDocument: (documentId: Long) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenPdfTools: (initialTab: Int) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val toastMsg by viewModel.toastMessage.collectAsState()
    val savedDraftCount by repository.draftManager.draftCount.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun openSavedPdf(doc: DocumentWithPages) {
        scope.launch {
            val pdfFile = repository.ensureDocumentPdfReady(doc.document.id)
            if (pdfFile != null) {
                val opened = ShareHelper.openPdfExternally(context, pdfFile)
                if (!opened) {
                    Toast.makeText(context, "Không tìm thấy ứng dụng đọc PDF trên máy", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun quickShareSavedPdf(doc: DocumentWithPages) {
        scope.launch {
            val pdfFile = repository.ensureDocumentPdfReady(doc.document.id)
            if (pdfFile != null) {
                ShareHelper.sharePdf(context, pdfFile, doc.document.title)
            }
        }
    }

    fun uploadSavedPdfToDrive(doc: DocumentWithPages) {
        scope.launch {
            val pdfFile = repository.ensureDocumentPdfReady(doc.document.id)
            if (pdfFile != null) {
                val res = GoogleDriveUploader.executeConfiguredDriveUpload(
                    context = context,
                    pdfFile = pdfFile,
                    title = doc.document.title,
                    settings = repository.settingsRepository.current
                )
                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<FolderEntity?>(null) }
    var renamingDoc by remember { mutableStateOf<DocumentWithPages?>(null) }
    var movingDoc by remember { mutableStateOf<DocumentWithPages?>(null) }
    var deletingDoc by remember { mutableStateOf<DocumentWithPages?>(null) }
    var exportingDoc by remember { mutableStateOf<DocumentWithPages?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importGalleryImages(uris) { newDocId ->
                val settings = repository.settingsRepository.current
                if (settings.autoUploadToGoogleDrive) {
                    scope.launch {
                        val doc = repository.getDocument(newDocId)
                        val pdfFile = repository.ensureDocumentPdfReady(newDocId)
                        if (doc != null && pdfFile != null) {
                            val res = GoogleDriveUploader.executeConfiguredDriveUpload(
                                context = context,
                                pdfFile = pdfFile,
                                title = doc.document.title,
                                settings = settings
                            )
                            Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
                onOpenDocument(newDocId)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "DocScan Pro",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "${state.totalDocumentCount} file PDF • Downloads/DocScanPro",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "Nhập ảnh từ thư viện")
                    }
                    IconButton(onClick = { viewModel.toggleGridView() }) {
                        Icon(
                            imageVector = if (state.isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                            contentDescription = "Đổi kiểu hiển thị"
                        )
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sắp xếp"
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            DocumentSortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = order.displayNameVi,
                                            fontWeight = if (state.sortOrder == order) FontWeight.Bold else FontWeight.Normal,
                                            color = if (state.sortOrder == order) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    },
                                    onClick = {
                                        viewModel.setSortOrder(order)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Cài đặt")
                    }
                }
            )
        },
        floatingActionButton = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenScanner(state.selectedFolderId, true) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Camera gốc",
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }

                ExtendedFloatingActionButton(
                    onClick = { onOpenScanner(state.selectedFolderId, false) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.CameraAlt, contentDescription = null) },
                    text = { Text("Quét mới", fontWeight = FontWeight.SemiBold) }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Search Bar
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    placeholder = {
                        Text(
                            "Tìm tên tài liệu hoặc nội dung OCR...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Xóa tìm kiếm")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    )
                )

                // Draft Recovery Banner (if user exited or crashed mid-scan)
                if (savedDraftCount > 0) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Khôi phục $savedDraftCount ảnh đang dở",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Mở lại phiên chụp trước để tiếp tục lưu PDF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { onOpenScanner(state.selectedFolderId, false) }
                            ) {
                                Text("Tiếp tục", fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = {
                                    scope.launch { repository.draftManager.clearDraft() }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Bỏ bản nháp",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }

                // Quick Office PDF Tools Strip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        QuickPdfToolPill(
                            icon = Icons.Default.CallMerge,
                            label = "Ghép PDF",
                            accentColor = Color(0xFF1473E6),
                            onClick = { onOpenPdfTools(0) }
                        )
                    }
                    item {
                        QuickPdfToolPill(
                            icon = Icons.Default.ContentCut,
                            label = "Tách / Cắt ghép",
                            accentColor = Color(0xFF7C3AED),
                            onClick = { onOpenPdfTools(1) }
                        )
                    }
                    item {
                        QuickPdfToolPill(
                            icon = Icons.Default.UploadFile,
                            label = "Nhập PDF",
                            accentColor = Color(0xFF059669),
                            onClick = { onOpenPdfTools(2) }
                        )
                    }
                }

                // Folder Filter Strip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = state.selectedFolderId == null,
                            onClick = { viewModel.selectFolder(null) },
                            label = { Text("Tất cả (${state.totalDocumentCount})") }
                        )
                    }
                    items(state.folders, key = { it.id }) { folder ->
                        val count = state.folderCounts[folder.id] ?: 0
                        val selected = state.selectedFolderId == folder.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = { viewModel.selectFolder(folder.id) },
                                    onLongClick = { editingFolder = folder }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(folder.colorHex))
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = "${folder.name} ($count)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }
                    item {
                        FilterChip(
                            selected = false,
                            onClick = { showCreateFolderDialog = true },
                            label = { Text("Thư mục mới") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                        )
                    }
                }

                // Documents List / Grid
                if (state.documents.isEmpty()) {
                    EmptyLibraryView(
                        isSearching = state.searchQuery.isNotEmpty(),
                        hasFolderFilter = state.selectedFolderId != null,
                        onStartScan = { onOpenScanner(state.selectedFolderId, false) },
                        onImportGallery = {
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                } else if (state.isGridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.documents, key = { it.docWithPages.document.id }) { item ->
                            DocumentGridCard(
                                item = item,
                                onClick = { onOpenDocument(item.docWithPages.document.id) },
                                onOpenPdf = { openSavedPdf(item.docWithPages) },
                                onSharePdf = { quickShareSavedPdf(item.docWithPages) },
                                onUploadDrive = { uploadSavedPdfToDrive(item.docWithPages) },
                                onRename = { renamingDoc = item.docWithPages },
                                onMove = { movingDoc = item.docWithPages },
                                onExport = { exportingDoc = item.docWithPages },
                                onCopyOcr = {
                                    val txt = item.docWithPages.combinedOcrText
                                    if (txt.isNotBlank()) {
                                        ShareHelper.copyToClipboard(context, item.docWithPages.document.title, txt)
                                        Toast.makeText(context, "Đã sao chép văn bản OCR", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Tài liệu chưa chạy OCR", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDelete = { deletingDoc = item.docWithPages }
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.documents, key = { it.docWithPages.document.id }) { item ->
                            AdobeScanDocumentCard(
                                item = item,
                                onOpenEditor = { onOpenDocument(item.docWithPages.document.id) },
                                onOpenPdf = { openSavedPdf(item.docWithPages) },
                                onSharePdf = { quickShareSavedPdf(item.docWithPages) },
                                onUploadDrive = { uploadSavedPdfToDrive(item.docWithPages) },
                                onAddPages = { onAddPagesToDocument(item.docWithPages.document.id) },
                                onRename = { renamingDoc = item.docWithPages },
                                onMove = { movingDoc = item.docWithPages },
                                onExport = { exportingDoc = item.docWithPages },
                                onCopyOcr = {
                                    val txt = item.docWithPages.combinedOcrText
                                    if (txt.isNotBlank()) {
                                        ShareHelper.copyToClipboard(context, item.docWithPages.document.title, txt)
                                        Toast.makeText(context, "Đã sao chép văn bản OCR", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Tài liệu chưa chạy OCR", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDelete = { deletingDoc = item.docWithPages }
                            )
                        }
                    }
                }
            }

            if (state.isImporting) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(16.dp))
                            Text("Đang nhập ảnh & tạo file PDF...", fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        FolderEditorDialog(
            title = "Tạo thư mục mới",
            initialName = "",
            initialColor = FolderPalette.first(),
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name, color ->
                viewModel.createFolder(name, color)
                showCreateFolderDialog = false
            }
        )
    }

    editingFolder?.let { folder ->
        FolderEditorDialog(
            title = "Chỉnh sửa thư mục",
            initialName = folder.name,
            initialColor = folder.colorHex,
            showDelete = true,
            onDismiss = { editingFolder = null },
            onDelete = {
                viewModel.deleteFolder(folder)
                editingFolder = null
            },
            onConfirm = { name, _ ->
                viewModel.renameFolder(folder, name)
                editingFolder = null
            }
        )
    }

    renamingDoc?.let { doc ->
        RenameDocumentDialog(
            currentTitle = doc.document.title,
            onDismiss = { renamingDoc = null },
            onConfirm = { newTitle ->
                viewModel.renameDocument(doc.document.id, newTitle)
                renamingDoc = null
            }
        )
    }

    movingDoc?.let { doc ->
        MoveToFolderDialog(
            folders = state.folders,
            currentFolderId = doc.document.folderId,
            onDismiss = { movingDoc = null },
            onSelectFolder = { folderId ->
                viewModel.moveDocument(doc.document.id, folderId)
                movingDoc = null
            },
            onCreateNewFolder = {
                movingDoc = null
                showCreateFolderDialog = true
            }
        )
    }

    deletingDoc?.let { doc ->
        AlertDialog(
            onDismissRequest = { deletingDoc = null },
            title = { Text("Xóa tài liệu?") },
            text = {
                Text("Bạn có chắc muốn xóa \"${doc.document.title}\" (${doc.pages.size} trang)? File PDF đã lưu cũng sẽ bị xóa.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteDocument(doc.document.id)
                        deletingDoc = null
                    }
                ) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingDoc = null }) { Text("Hủy") }
            }
        )
    }

    exportingDoc?.let { doc ->
        ExportBottomSheet(
            document = doc,
            repository = repository,
            onDismiss = { exportingDoc = null }
        )
    }
}

/**
 * Adobe Scan-style document card with thumbnail, metadata, badges, and a direct 1-tap action strip
 * (`Chia sẻ` | `Mở PDF` | `Chỉnh sửa` | `Thêm trang` | `⋮`) right below every document!
 */
@Composable
private fun AdobeScanDocumentCard(
    item: FilteredDocumentItem,
    onOpenEditor: () -> Unit,
    onOpenPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onUploadDrive: () -> Unit,
    onAddPages: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onExport: () -> Unit,
    onCopyOcr: () -> Unit,
    onDelete: () -> Unit
) {
    val doc = item.docWithPages
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenEditor),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DocumentCoverThumb(
                    path = doc.coverThumbnailPath,
                    updatedAt = doc.document.updatedAt,
                    pageCount = doc.pages.size,
                    modifier = Modifier
                        .width(68.dp)
                        .height(92.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = doc.document.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${formatTimestamp(doc.document.updatedAt)} • ${doc.pages.size} trang",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(7.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val pdfLabel = if (doc.document.pdfSizeBytes > 0L) {
                            "PDF • ${formatFileSize(doc.document.pdfSizeBytes)}"
                        } else {
                            "PDF"
                        }
                        MiniBadge(text = pdfLabel, accentColor = Color(0xFFDC2626))
                        if (item.folderName != null) {
                            MiniBadge(
                                text = item.folderName,
                                dotColor = Color(item.folderColor ?: 0xFF1473E6L)
                            )
                        }
                        if (doc.hasOcrText) {
                            MiniBadge(text = "OCR", accentColor = MaterialTheme.colorScheme.primary)
                        }
                        if (doc.document.lastExportedPasswordProtected) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "PDF có mật khẩu",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    if (!item.matchedOcrSnippet.isNullOrBlank()) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = "OCR: ${item.matchedOcrSnippet}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                thickness = 0.7.dp
            )

            // Adobe Scan Quick Action Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CardQuickAction(
                    icon = Icons.Default.Share,
                    label = "Chia sẻ",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onSharePdf,
                    modifier = Modifier.weight(1f)
                )
                CardQuickAction(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = "Mở PDF",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onOpenPdf,
                    modifier = Modifier.weight(1f)
                )
                CardQuickAction(
                    icon = Icons.Default.Edit,
                    label = "Chỉnh sửa",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onOpenEditor,
                    modifier = Modifier.weight(1f)
                )
                CardQuickAction(
                    icon = Icons.Default.AddPhotoAlternate,
                    label = "Thêm trang",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onAddPages,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "Thêm tùy chọn",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DocumentOverflowMenu(
                        expanded = menuExpanded,
                        hasOcr = doc.hasOcrText,
                        onDismiss = { menuExpanded = false },
                        onOpenPdf = onOpenPdf,
                        onSharePdf = onSharePdf,
                        onUploadDrive = onUploadDrive,
                        onRename = onRename,
                        onMove = onMove,
                        onExport = onExport,
                        onCopyOcr = onCopyOcr,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

@Composable
private fun CardQuickAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DocumentGridCard(
    item: FilteredDocumentItem,
    onClick: () -> Unit,
    onOpenPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onUploadDrive: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onExport: () -> Unit,
    onCopyOcr: () -> Unit,
    onDelete: () -> Unit
) {
    val doc = item.docWithPages
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column {
            DocumentCoverThumb(
                path = doc.coverThumbnailPath,
                updatedAt = doc.document.updatedAt,
                pageCount = doc.pages.size,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.78f)
            )
            Column(modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = doc.document.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "Tùy chọn",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DocumentOverflowMenu(
                            expanded = menuExpanded,
                            hasOcr = doc.hasOcrText,
                            onDismiss = { menuExpanded = false },
                            onOpenPdf = onOpenPdf,
                            onSharePdf = onSharePdf,
                            onUploadDrive = onUploadDrive,
                            onRename = onRename,
                            onMove = onMove,
                            onExport = onExport,
                            onCopyOcr = onCopyOcr,
                            onDelete = onDelete
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniBadge(text = "PDF", accentColor = Color(0xFFDC2626))
                    Text(
                        text = formatTimestamp(doc.document.updatedAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DocumentCoverThumb(
    path: String?,
    updatedAt: Long,
    pageCount: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (path != null && File(path).exists()) {
            val file = File(path)
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(file)
                    .memoryCacheKey("${file.absolutePath}_${file.lastModified()}_$updatedAt")
                    .diskCacheKey("${file.absolutePath}_${file.lastModified()}_$updatedAt")
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.68f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(5.dp)
        ) {
            Text(
                text = "$pageCount tr",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun MiniBadge(
    text: String,
    dotColor: Color? = null,
    accentColor: Color? = null
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = (accentColor ?: MaterialTheme.colorScheme.surfaceVariant).copy(alpha = if (accentColor != null) 0.14f else 1f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DocumentOverflowMenu(
    expanded: Boolean,
    hasOcr: Boolean,
    onDismiss: () -> Unit,
    onOpenPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onUploadDrive: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onExport: () -> Unit,
    onCopyOcr: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Mở file PDF") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
            onClick = { onDismiss(); onOpenPdf() }
        )
        DropdownMenuItem(
            text = { Text("Chia sẻ nhanh PDF") },
            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
            onClick = { onDismiss(); onSharePdf() }
        )
        DropdownMenuItem(
            text = { Text("Tải lên Google Drive") },
            leadingIcon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
            onClick = { onDismiss(); onUploadDrive() }
        )
        DropdownMenuItem(
            text = { Text("Xuất PDF / Word (.docx) / JPG") },
            leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null) },
            onClick = { onDismiss(); onExport() }
        )
        DropdownMenuItem(
            text = { Text("Đổi tên") },
            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
            onClick = { onDismiss(); onRename() }
        )
        DropdownMenuItem(
            text = { Text("Di chuyển thư mục") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null) },
            onClick = { onDismiss(); onMove() }
        )
        if (hasOcr) {
            DropdownMenuItem(
                text = { Text("Sao chép chữ OCR") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = { onDismiss(); onCopyOcr() }
            )
        }
        DropdownMenuItem(
            text = { Text("Xóa tài liệu", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() }
        )
    }
}

@Composable
private fun QuickPdfToolPill(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accentColor.copy(alpha = 0.11f),
        modifier = Modifier
            .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accentColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun EmptyLibraryView(
    isSearching: Boolean,
    hasFolderFilter: Boolean,
    onStartScan: () -> Unit,
    onImportGallery: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isSearching) Icons.AutoMirrored.Filled.TextSnippet else Icons.Default.CameraAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = when {
                isSearching -> "Không tìm thấy tài liệu phù hợp"
                hasFolderFilter -> "Thư mục này chưa có tài liệu nào"
                else -> "Chưa có bản scan PDF nào"
            },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (isSearching) {
                "Thử từ khóa khác hoặc chạy OCR để tìm theo nội dung chữ bên trong."
            } else {
                "Nhấn \"Quét mới\" hoặc \"Camera gốc\" ở góc dưới để quét tài liệu sắc nét và tự động lưu PDF."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (!isSearching) {
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onImportGallery) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Nhập ảnh sẵn có")
                }
                TextButton(onClick = onStartScan) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Mở máy quét", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun FolderEditorDialog(
    title: String,
    initialName: String,
    initialColor: Long,
    showDelete: Boolean = false,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onConfirm: (String, Long) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var selectedColor by remember { mutableLongStateOf(initialColor) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên thư mục") },
                    placeholder = { Text("VD: Hóa đơn, Hợp đồng, Học tập...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!showDelete) {
                    Text("Màu đánh dấu", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FolderPalette.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .then(
                                        if (selectedColor == hex) {
                                            Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                        } else Modifier
                                    )
                                    .clickable { selectedColor = hex }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim(), selectedColor) }
            ) {
                Text("Lưu", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                if (showDelete && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Xóa", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Hủy") }
            }
        }
    )
}

@Composable
fun RenameDocumentDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đổi tên tài liệu", fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Tên tài liệu") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = { onConfirm(title.trim()) }
            ) {
                Text("Lưu", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
fun MoveToFolderDialog(
    folders: List<FolderEntity>,
    currentFolderId: Long?,
    onDismiss: () -> Unit,
    onSelectFolder: (Long?) -> Unit,
    onCreateNewFolder: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Di chuyển vào thư mục", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectFolder(null) }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Không thuộc thư mục nào",
                        fontWeight = if (currentFolderId == null) FontWeight.Bold else FontWeight.Normal,
                        color = if (currentFolderId == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                folders.forEach { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectFolder(folder.id) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = Color(folder.colorHex))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            folder.name,
                            fontWeight = if (currentFolderId == folder.id) FontWeight.Bold else FontWeight.Normal,
                            color = if (currentFolderId == folder.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                TextButton(onClick = onCreateNewFolder) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Tạo thư mục mới")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

private fun formatTimestamp(millis: Long): String {
    val fmt = SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale.getDefault())
    return fmt.format(Date(millis))
}

internal fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
