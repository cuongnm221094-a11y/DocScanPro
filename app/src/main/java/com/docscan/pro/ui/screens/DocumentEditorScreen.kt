package com.docscan.pro.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.FilterChip
import com.docscan.pro.imaging.FilterIntensity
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.PageEntity
import com.docscan.pro.imaging.PerspectiveTransformer
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.pdf.ShareHelper
import com.docscan.pro.ui.components.ExportBottomSheet
import com.docscan.pro.ui.components.OcrBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentEditorScreen(
    documentId: Long,
    repository: DocumentRepository,
    onBack: () -> Unit,
    onAddPageFromCamera: (documentId: Long, useNativeCamera: Boolean) -> Unit,
    onOpenCrop: (pageId: Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val docWithPages by repository.observeDocument(documentId).collectAsState(initial = null)
    val folders by repository.observeFolders().collectAsState(initial = emptyList())

    val doc = docWithPages
    if (doc == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val pages = doc.orderedPages
    if (pages.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val currentIndex = pagerState.currentPage.coerceIn(0, pages.lastIndex)
    val currentPage = pages[currentIndex]

    var isBusy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("") }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showMoveFolderDialog by remember { mutableStateOf(false) }
    var showAddPageSheet by remember { mutableStateOf(false) }
    var showReorderSheet by remember { mutableStateOf(false) }
    var showFilterPanel by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showDeletePageConfirm by remember { mutableStateOf(false) }

    // Filter state synced with current page
    var selectedFilter by remember(currentPage.id, currentPage.filterName) {
        mutableStateOf(currentPage.filter())
    }
    var brightness by remember(currentPage.id, currentPage.brightness) {
        mutableFloatStateOf(currentPage.brightness)
    }
    var contrast by remember(currentPage.id, currentPage.contrast) {
        mutableFloatStateOf(currentPage.contrast)
    }
    var filterIntensity by remember(currentPage.id, currentPage.filterIntensity) {
        mutableFloatStateOf(currentPage.filterIntensity)
    }
    var sharpness by remember(currentPage.id, currentPage.sharpness) {
        mutableFloatStateOf(currentPage.sharpness)
    }
    var filterPreviews by remember { mutableStateOf<Map<ScanFilter, Bitmap>>(emptyMap()) }

    fun applyCurrentFilter(label: String) {
        scope.launch {
            isBusy = true
            busyLabel = label
            try {
                repository.updatePageFilter(
                    pageId = currentPage.id,
                    filter = selectedFilter,
                    brightness = brightness,
                    contrast = contrast,
                    filterIntensity = filterIntensity,
                    sharpness = sharpness
                )
            } finally {
                isBusy = false
            }
        }
    }

    LaunchedEffect(showFilterPanel, currentPage.id, currentPage.updatedAt) {
        if (showFilterPanel) {
            val generated = withContext(Dispatchers.Default) {
                runCatching {
                    PerspectiveTransformer.generateFilterPreviews(
                        originalFile = File(currentPage.originalPath),
                        quad = currentPage.quad(),
                        rotationDegrees = currentPage.rotationDegrees,
                        previewSize = 160
                    )
                }.getOrDefault(emptyMap())
            }
            val old = filterPreviews
            filterPreviews = generated
            old.values.forEach { it.recycle() }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            filterPreviews.values.forEach { it.recycle() }
        }
    }

    val addGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isBusy = true
                busyLabel = "Đang nhập ${uris.size} trang & cập nhật PDF..."
                try {
                    repository.importGalleryUris(uris, existingDocumentId = documentId)
                    Toast.makeText(context, "Đã thêm ${uris.size} trang mới", Toast.LENGTH_SHORT).show()
                } catch (t: Throwable) {
                    Toast.makeText(context, "Lỗi nhập ảnh: ${t.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    isBusy = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showRenameDialog = true }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = doc.document.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Đổi tên",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Trang ${currentIndex + 1} / ${pages.size} • ${currentPage.filter().displayNameVi}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showMoveFolderDialog = true }) {
                        Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Chuyển thư mục")
                    }
                    Button(
                        onClick = { showExportSheet = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Xuất tệp", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.navigationBarsPadding()
            ) {
                Column {
                    // Expandable Adobe Scan Filter + Intensity + Brightness/Contrast/Sharpness Panel
                    AnimatedVisibility(visible = showFilterPanel) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(top = 10.dp, bottom = 8.dp)
                        ) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(ScanFilter.entries) { filter ->
                                    val selected = selectedFilter == filter
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(72.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = !isBusy) {
                                                selectedFilter = filter
                                                applyCurrentFilter("Đang áp dụng bộ lọc ${filter.displayNameVi}...")
                                            }
                                            .padding(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 58.dp, height = 74.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(
                                                    width = if (selected) 2.5.dp else 1.dp,
                                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                    shape = RoundedCornerShape(8.dp)
                                                )
                                                .background(MaterialTheme.colorScheme.surface),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            val previewBmp = filterPreviews[filter]
                                            if (previewBmp != null && !previewBmp.isRecycled) {
                                                Image(
                                                    bitmap = previewBmp.asImageBitmap(),
                                                    contentDescription = filter.displayNameVi,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Default.PhotoFilter,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = filter.displayNameVi,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Filter Intensity selector (Nhẹ / Vừa / Mạnh)
                            if (selectedFilter != ScanFilter.ORIGINAL) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Cường độ", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(68.dp))
                                    val activeLevel = FilterIntensity.fromFactor(filterIntensity)
                                    FilterIntensity.entries.forEach { level ->
                                        FilterChip(
                                            selected = activeLevel == level,
                                            onClick = {
                                                if (!isBusy) {
                                                    filterIntensity = level.factor
                                                    applyCurrentFilter("Đang đặt cường độ ${level.displayNameVi}...")
                                                }
                                            },
                                            label = { Text(level.displayNameVi, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }

                            // Brightness, Contrast & Sharpness Sliders
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Độ sáng", fontSize = 12.sp, modifier = Modifier.width(74.dp))
                                    Slider(
                                        value = brightness,
                                        onValueChange = { brightness = it },
                                        valueRange = -0.30f..0.30f,
                                        onValueChangeFinished = { applyCurrentFilter("Đang chỉnh độ sáng...") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Tương phản", fontSize = 12.sp, modifier = Modifier.width(74.dp))
                                    Slider(
                                        value = contrast,
                                        onValueChange = { contrast = it },
                                        valueRange = 0.7f..1.6f,
                                        onValueChangeFinished = { applyCurrentFilter("Đang chỉnh tương phản...") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Chi tiết", fontSize = 12.sp, modifier = Modifier.width(74.dp))
                                    Slider(
                                        value = sharpness,
                                        onValueChange = { sharpness = it },
                                        valueRange = -0.4f..1.0f,
                                        onValueChangeFinished = { applyCurrentFilter("Đang chỉnh độ sắc nét...") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    enabled = !isBusy && (brightness != 0f || contrast != 1f || filterIntensity != 1f || sharpness != 0f),
                                    onClick = {
                                        brightness = 0f
                                        contrast = 1f
                                        filterIntensity = 1.0f
                                        sharpness = 0f
                                        applyCurrentFilter("Đang đặt lại tinh chỉnh ảnh...")
                                    }
                                ) {
                                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Đặt lại", fontSize = 12.sp)
                                }

                                if (pages.size > 1) {
                                    TextButton(
                                        enabled = !isBusy,
                                        onClick = {
                                            scope.launch {
                                                isBusy = true
                                                busyLabel = "Đang áp dụng bộ lọc cho cả ${pages.size} trang..."
                                                try {
                                                    repository.applyFilterToAllPages(
                                                        documentId = documentId,
                                                        filter = selectedFilter,
                                                        brightness = brightness,
                                                        contrast = contrast,
                                                        filterIntensity = filterIntensity,
                                                        sharpness = sharpness
                                                    )
                                                    Toast.makeText(
                                                        context,
                                                        "Đã áp dụng bộ lọc cho tất cả ${pages.size} trang",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                } finally {
                                                    isBusy = false
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Áp dụng tất cả ${pages.size} trang", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Main Adobe Scan Bottom Action Strip
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item {
                            EditorToolButton(
                                icon = Icons.Default.AddPhotoAlternate,
                                label = "Thêm trang",
                                onClick = { showAddPageSheet = true }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.Default.Reorder,
                                label = "Sắp xếp",
                                onClick = { showReorderSheet = true }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.Default.Crop,
                                label = "Cắt góc",
                                onClick = { onOpenCrop(currentPage.id) }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.Default.Straighten,
                                label = "Căn thẳng",
                                onClick = {
                                    if (!isBusy) {
                                        scope.launch {
                                            isBusy = true
                                            busyLabel = "Đang phân tích & căn thẳng chữ nghiêng..."
                                            try {
                                                val angle = repository.deskewPage(currentPage.id)
                                                val msg = if (kotlin.math.abs(angle) >= 0.7f) {
                                                    "Đã căn thẳng trang (${String.format("%+.1f°", angle)})"
                                                } else {
                                                    "Các dòng chữ trên trang đã thẳng sẵn"
                                                }
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.AutoMirrored.Filled.RotateRight,
                                label = "Xoay",
                                onClick = {
                                    if (!isBusy) {
                                        scope.launch {
                                            isBusy = true
                                            busyLabel = "Đang xoay trang..."
                                            try {
                                                repository.rotatePage90(currentPage.id)
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.Default.PhotoFilter,
                                label = "Bộ lọc",
                                highlighted = showFilterPanel,
                                onClick = { showFilterPanel = !showFilterPanel }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.Default.TextFields,
                                label = if (currentPage.ocrText.isNotBlank()) "Soát chữ ✓" else "Đọc chữ",
                                highlighted = currentPage.ocrText.isNotBlank(),
                                onClick = { showOcrSheet = true }
                            )
                        }
                        item {
                            EditorToolButton(
                                icon = Icons.Default.Delete,
                                label = "Xóa",
                                tint = MaterialTheme.colorScheme.error,
                                onClick = { showDeletePageConfirm = true }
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
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Auto-saved PDF Quick Status & Instant Open/Share Bar
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                tint = Color(0xFFDC2626),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            val sizeSuffix = if (doc.document.pdfSizeBytes > 0L) {
                                " (${formatFileSize(doc.document.pdfSizeBytes)})"
                            } else ""
                            Text(
                                text = "Đã lưu PDF$sizeSuffix • Downloads/DocScanPro",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                onClick = {
                                    scope.launch {
                                        val pdf = repository.ensureDocumentPdfReady(documentId)
                                        if (pdf != null) {
                                            val ok = ShareHelper.openPdfExternally(context, pdf)
                                            if (!ok) {
                                                Toast.makeText(
                                                    context,
                                                    "Không tìm thấy ứng dụng đọc PDF",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Mở PDF", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(
                                modifier = Modifier.size(32.dp),
                                onClick = {
                                    scope.launch {
                                        val pdf = repository.ensureDocumentPdfReady(documentId)
                                        if (pdf != null) {
                                            ShareHelper.sharePdf(context, pdf, doc.document.title)
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Default.Share,
                                    contentDescription = "Chia sẻ nhanh PDF",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Swipeable Zoomable Page Pager
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { pageIdx ->
                    val page = pages[pageIdx]
                    ZoomablePageViewer(page = page)
                }

                // Multi-page Filmstrip Indicator
                if (pages.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(pages, key = { _, p -> p.id }) { idx, p ->
                            val isSelected = idx == currentIndex
                            val thumbFile = File(p.thumbnailPath)
                            Box(
                                modifier = Modifier
                                    .size(width = 44.dp, height = 58.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(7.dp)
                                    )
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(idx) }
                                    }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(thumbFile)
                                        .memoryCacheKey("${thumbFile.absolutePath}_${thumbFile.lastModified()}_${p.updatedAt}")
                                        .diskCacheKey("${thumbFile.absolutePath}_${thumbFile.lastModified()}_${p.updatedAt}")
                                        .build(),
                                    contentDescription = "Trang ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(topStart = 5.dp),
                                    modifier = Modifier.align(Alignment.BottomEnd)
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isBusy) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(busyLabel.ifBlank { "Đang xử lý..." }, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    // Add Page Bottom Sheet (Camera or Gallery)
    if (showAddPageSheet) {
        ModalBottomSheet(onDismissRequest = { showAddPageSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Thêm trang mới",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            showAddPageSheet = false
                            onAddPageFromCamera(documentId, true)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Chụp bằng Camera gốc máy (Sắc nét 100%)", fontWeight = FontWeight.Bold)
                            Text(
                                "Dùng app Camera mặc định của điện thoại rồi kéo 4 góc & lưu PDF",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            showAddPageSheet = false
                            onAddPageFromCamera(documentId, false)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Quét trực tiếp (Camera HDR/Auto trong app)", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Nhận diện viền trực tiếp, đèn Torch, zoom 1.5x/2x",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            showAddPageSheet = false
                            addGalleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Chọn từ thư viện ảnh", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Nhập một hoặc nhiều ảnh có sẵn trong điện thoại",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // Reorder Pages Sheet
    if (showReorderSheet) {
        ReorderPagesSheet(
            pages = pages,
            onDismiss = { showReorderSheet = false },
            onSaveOrder = { orderedIds ->
                scope.launch {
                    repository.reorderPages(documentId, orderedIds)
                    showReorderSheet = false
                    Toast.makeText(context, "Đã cập nhật thứ tự trang", Toast.LENGTH_SHORT).show()
                }
            },
            onSelectPage = { idx ->
                showReorderSheet = false
                scope.launch { pagerState.scrollToPage(idx) }
            }
        )
    }

    if (showOcrSheet) {
        OcrBottomSheet(
            documentId = documentId,
            documentTitle = doc.document.title,
            currentPage = currentPage,
            pageNumber = currentIndex + 1,
            totalPages = pages.size,
            repository = repository,
            onDismiss = { showOcrSheet = false }
        )
    }

    if (showExportSheet) {
        ExportBottomSheet(
            document = doc,
            repository = repository,
            onDismiss = { showExportSheet = false }
        )
    }

    if (showRenameDialog) {
        RenameDocumentDialog(
            currentTitle = doc.document.title,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newTitle ->
                scope.launch { repository.renameDocument(documentId, newTitle) }
                showRenameDialog = false
            }
        )
    }

    if (showMoveFolderDialog) {
        MoveToFolderDialog(
            folders = folders,
            currentFolderId = doc.document.folderId,
            onDismiss = { showMoveFolderDialog = false },
            onSelectFolder = { fid ->
                scope.launch { repository.moveDocumentToFolder(documentId, fid) }
                showMoveFolderDialog = false
                Toast.makeText(context, "Đã cập nhật thư mục", Toast.LENGTH_SHORT).show()
            },
            onCreateNewFolder = {
                showMoveFolderDialog = false
                Toast.makeText(context, "Tạo thư mục mới ở màn hình Thư viện chính", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showDeletePageConfirm) {
        AlertDialog(
            onDismissRequest = { showDeletePageConfirm = false },
            title = { Text("Xóa trang ${currentIndex + 1}?") },
            text = {
                Text(
                    if (pages.size == 1) {
                        "Đây là trang cuối cùng. Xóa trang này sẽ xóa luôn cả tài liệu."
                    } else {
                        "Bạn có chắc muốn xóa trang ${currentIndex + 1} khỏi tài liệu này?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeletePageConfirm = false
                        scope.launch {
                            val docDeleted = repository.deletePage(currentPage.id)
                            if (docDeleted) onBack()
                        }
                    }
                ) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePageConfirm = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun ZoomablePageViewer(page: PageEntity) {
    val context = LocalContext.current
    var scale by remember(page.id, page.updatedAt) { mutableFloatStateOf(1f) }
    var offset by remember(page.id, page.updatedAt) { mutableStateOf(Offset.Zero) }
    var isComparingOriginal by remember(page.id, page.updatedAt) { mutableStateOf(false) }
    var originalPreviewBmp by remember(page.id, page.updatedAt) { mutableStateOf<Bitmap?>(null) }
    val file = File(page.processedPath)

    LaunchedEffect(isComparingOriginal, page.id, page.updatedAt) {
        if (isComparingOriginal && originalPreviewBmp == null) {
            val rendered = withContext(Dispatchers.Default) {
                runCatching {
                    PerspectiveTransformer.renderOriginalComparePreview(
                        originalFile = File(page.originalPath),
                        quad = page.quad(),
                        rotationDegrees = page.rotationDegrees,
                        maxDim = 1400
                    )
                }.getOrNull()
            }
            originalPreviewBmp = rendered
        }
    }

    DisposableEffect(page.id, page.updatedAt) {
        onDispose {
            originalPreviewBmp?.recycle()
            originalPreviewBmp = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .pointerInput(page.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    offset = if (nextScale > 1.02f) {
                        Offset(
                            x = (offset.x + pan.x).coerceIn(-600f, 600f),
                            y = (offset.y + pan.y).coerceIn(-800f, 800f)
                        )
                    } else {
                        Offset.Zero
                    }
                }
            }
            .pointerInput(page.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            shadowElevation = 4.dp,
            color = Color.White,
            modifier = Modifier.graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y
            )
        ) {
            val origBmp = originalPreviewBmp
            if (isComparingOriginal && origBmp != null && !origBmp.isRecycled) {
                Image(
                    bitmap = origBmp.asImageBitmap(),
                    contentDescription = "Ảnh gốc chưa lọc",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        .memoryCacheKey("${file.absolutePath}_${file.lastModified()}_${page.updatedAt}")
                        .diskCacheKey("${file.absolutePath}_${file.lastModified()}_${page.updatedAt}")
                        .crossfade(true)
                        .build(),
                    contentDescription = "Trang đã quét",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Top badge when comparing with original or zoomed
        if (isComparingOriginal) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            ) {
                Text(
                    text = "Ảnh gốc (chưa lọc)",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Floating Hold-to-Compare "So với ảnh gốc" Pill
        if (page.filter() != ScanFilter.ORIGINAL) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (isComparingOriginal) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.65f),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .pointerInput(page.id) {
                        detectTapGestures(
                            onPress = {
                                isComparingOriginal = true
                                tryAwaitRelease()
                                isComparingOriginal = false
                            }
                        )
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Compare,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isComparingOriginal) "Ảnh gốc" else "So với ảnh gốc",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorToolButton(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val effectiveColor = tint ?: if (highlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = effectiveColor, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = effectiveColor,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReorderPagesSheet(
    pages: List<PageEntity>,
    onDismiss: () -> Unit,
    onSaveOrder: (List<Long>) -> Unit,
    onSelectPage: (Int) -> Unit
) {
    val context = LocalContext.current
    var mutableList by remember(pages) { mutableStateOf(pages) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Sắp xếp thứ tự trang (${mutableList.size})",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Button(
                    onClick = { onSaveOrder(mutableList.map { it.id }) },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Lưu thứ tự")
                }
            }
            Spacer(Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
            ) {
                itemsIndexed(mutableList, key = { _, p -> p.id }) { idx, page ->
                    val thumb = File(page.thumbnailPath)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.75f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                .clickable { onSelectPage(idx) }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(thumb)
                                    .memoryCacheKey("${thumb.absolutePath}_${thumb.lastModified()}_${page.updatedAt}")
                                    .build(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .size(22.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "${idx + 1}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val copy = mutableList.toMutableList()
                                    val item = copy.removeAt(idx)
                                    copy.add(idx - 1, item)
                                    mutableList = copy
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Lên trước")
                            }
                            IconButton(
                                enabled = idx < mutableList.lastIndex,
                                onClick = {
                                    val copy = mutableList.toMutableList()
                                    val item = copy.removeAt(idx)
                                    copy.add(idx + 1, item)
                                    mutableList = copy
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Ra sau")
                            }
                        }
                    }
                }
            }
        }
    }
}
