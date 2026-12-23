package com.docscan.pro.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.DocumentWithPages
import com.docscan.pro.pdf.GoogleDriveUploader
import com.docscan.pro.pdf.PdfExportEngine
import com.docscan.pro.pdf.PdfInspectInfo
import com.docscan.pro.pdf.PdfPageEditSpec
import com.docscan.pro.pdf.PdfToolsEngine
import com.docscan.pro.pdf.ShareHelper
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PdfPageUiItem(
    val sourceIndex: Int,
    val selected: Boolean = true,
    val extraRotation: Int = 0
)

private data class PdfToolOutput(
    val file: File,
    val title: String,
    val pageCount: Int
)

/**
 * Lossless Office PDF Toolbox:
 * - Tab 0: **Ghép PDF** (Merge multiple PDFs from device storage or DocScan Pro library)
 * - Tab 1: **Tách / Cắt ghép** (Split by range or visually toggle, reorder, and rotate pages losslessly)
 * - Tab 2: **Nhập PDF** (Import an existing PDF into DocScan Pro for whitening, deskew, OCR, or Word export)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToolsScreen(
    repository: DocumentRepository,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onOpenDocument: (Long) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    val savedDocs by repository.observeAllDocuments().collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Công cụ PDF",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Ghép • Tách / Cắt ghép • Nhập PDF vào máy quét",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Ghép PDF", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.Default.CallMerge, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Tách / Cắt", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Nhập PDF", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            when (selectedTab) {
                0 -> MergePdfTab(repository = repository, savedDocs = savedDocs)
                1 -> SplitOrganizePdfTab(repository = repository, savedDocs = savedDocs)
                else -> ImportPdfTab(
                    repository = repository,
                    onOpenDocument = onOpenDocument
                )
            }
        }
    }
}

@Composable
private fun MergePdfTab(
    repository: DocumentRepository,
    savedDocs: List<DocumentWithPages>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pdfItems by remember { mutableStateOf<List<PdfInspectInfo>>(emptyList()) }
    var outputName by remember {
        mutableStateOf(
            "Ghep_PDF_" + SimpleDateFormat("dd-MM_HHmm", Locale.getDefault()).format(Date())
        )
    }
    var isWorking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var resultOutput by remember { mutableStateOf<PdfToolOutput?>(null) }
    var showLibraryPicker by remember { mutableStateOf(false) }

    val multiPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            statusText = "Đang kiểm tra ${uris.size} tệp PDF..."
            val added = mutableListOf<PdfInspectInfo>()
            var failCount = 0
            for (uri in uris) {
                runCatching { repository.pdfToolsEngine.copyAndInspectPdfUri(uri) }
                    .onSuccess { info -> added.add(info) }
                    .onFailure { failCount++ }
            }
            pdfItems = pdfItems + added
            resultOutput = null
            isWorking = false
            statusText = ""
            if (failCount > 0) {
                Toast.makeText(
                    context,
                    "Có $failCount tệp PDF không đọc được (có thể đang khóa mật khẩu)",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val hasAnySigned = pdfItems.any { it.hasDigitalSignature }
    val totalPages = pdfItems.sumOf { it.pageCount }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ToolInfoBanner(
                text = "Ghép nhiều file PDF thành 1 file duy nhất theo thứ tự bạn chọn, giữ nguyên 100% chất lượng chữ gốc và bố cục vector."
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) },
                    enabled = !isWorking,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Chọn PDF từ máy", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { showLibraryPicker = true },
                    enabled = !isWorking && savedDocs.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Từ thư viện app", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (hasAnySigned) {
            item {
                DigitalSignatureWarningCard(
                    message = "Phát hiện file PDF có chữ ký số. Khi ghép thành file mới, chữ ký số gốc sẽ không còn hiệu lực xác thực trên file kết quả."
                )
            }
        }

        if (pdfItems.isEmpty()) {
            item {
                EmptyPdfSelectionCard(
                    title = "Chưa chọn tệp PDF nào",
                    subtitle = "Thêm ít nhất 2 tệp PDF từ máy hoặc từ thư viện DocScan Pro để ghép lại thành một tài liệu hoàn chỉnh."
                )
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Danh sách ghép (${pdfItems.size} tệp • $totalPages trang)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(
                        onClick = {
                            pdfItems = emptyList()
                            resultOutput = null
                        },
                        enabled = !isWorking
                    ) {
                        Text("Xóa hết")
                    }
                }
            }

            itemsIndexed(pdfItems, key = { idx, item -> "${item.file.absolutePath}_$idx" }) { idx, item ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "#${idx + 1}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${item.pageCount} trang • ${formatFileSize(item.fileSizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (item.hasDigitalSignature) {
                                    Text(
                                        text = "Chữ ký số",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color(0xFFB45309)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                if (idx > 0) {
                                    val mutable = pdfItems.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx - 1, moved)
                                    pdfItems = mutable
                                    resultOutput = null
                                }
                            },
                            enabled = idx > 0 && !isWorking,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Lên trên")
                        }
                        IconButton(
                            onClick = {
                                if (idx < pdfItems.lastIndex) {
                                    val mutable = pdfItems.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx + 1, moved)
                                    pdfItems = mutable
                                    resultOutput = null
                                }
                            },
                            enabled = idx < pdfItems.lastIndex && !isWorking,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Xuống dưới")
                        }
                        IconButton(
                            onClick = {
                                pdfItems = pdfItems.toMutableList().apply { removeAt(idx) }
                                resultOutput = null
                            },
                            enabled = !isWorking,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Bỏ tệp",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("Tên file PDF sau khi ghép") },
                    suffix = { Text(".pdf") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Button(
                    onClick = {
                        scope.launch {
                            isWorking = true
                            statusText = "Đang ghép ${pdfItems.size} tệp PDF ($totalPages trang)..."
                            try {
                                val safeName = PdfExportEngine.sanitizeFileName(
                                    outputName.ifBlank { "Ghep_PDF" }
                                )
                                val outFile = repository.getExportFile("$safeName.pdf")
                                repository.pdfToolsEngine.mergePdfs(
                                    sourceFiles = pdfItems.map { it.file },
                                    outputFile = outFile
                                )
                                runCatching {
                                    repository.pdfExportEngine.savePdfToPublicDownloads(outFile, "$safeName.pdf")
                                }
                                resultOutput = PdfToolOutput(
                                    file = outFile,
                                    title = safeName,
                                    pageCount = totalPages
                                )
                                Toast.makeText(
                                    context,
                                    "Đã ghép xong và lưu vào Downloads/DocScanPro/$safeName.pdf",
                                    Toast.LENGTH_LONG
                                ).show()
                            } catch (t: Throwable) {
                                Toast.makeText(
                                    context,
                                    "Lỗi ghép PDF: ${t.localizedMessage}",
                                    Toast.LENGTH_LONG
                                ).show()
                            } finally {
                                isWorking = false
                                statusText = ""
                            }
                        }
                    },
                    enabled = pdfItems.size >= 2 && !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(statusText.ifBlank { "Đang xử lý..." })
                    } else {
                        Icon(Icons.Default.CallMerge, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (pdfItems.size < 2) "Chọn thêm ít nhất 1 tệp nữa" else "Ghép ${pdfItems.size} file PDF ($totalPages trang)",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        resultOutput?.let { out ->
            item {
                PdfOutputResultCard(
                    output = out,
                    repository = repository
                )
            }
        }
    }

    if (showLibraryPicker) {
        PickLibraryPdfDialog(
            docs = savedDocs,
            onDismiss = { showLibraryPicker = false },
            onPick = { doc ->
                showLibraryPicker = false
                scope.launch {
                    isWorking = true
                    statusText = "Đang chuẩn bị \"${doc.document.title}\"..."
                    runCatching {
                        val pdfFile = repository.ensureDocumentPdfReady(doc.document.id)
                            ?: error("Không tạo được file PDF")
                        repository.pdfToolsEngine.inspectLocalPdf(pdfFile, "${doc.document.title}.pdf")
                    }.onSuccess { info ->
                        pdfItems = pdfItems + info
                        resultOutput = null
                    }.onFailure { t ->
                        Toast.makeText(context, "Không thêm được PDF: ${t.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                    isWorking = false
                    statusText = ""
                }
            }
        )
    }
}

@Composable
private fun SplitOrganizePdfTab(
    repository: DocumentRepository,
    savedDocs: List<DocumentWithPages>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceInfo by remember { mutableStateOf<PdfInspectInfo?>(null) }
    var pageItems by remember { mutableStateOf<List<PdfPageUiItem>>(emptyList()) }
    var thumbnails by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var rangeInput by remember { mutableStateOf("") }
    var outputName by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var resultOutput by remember { mutableStateOf<PdfToolOutput?>(null) }
    var showLibraryPicker by remember { mutableStateOf(false) }

    // Cleanly recycle preview thumbnails whenever source PDF changes or tab leaves composition.
    DisposableEffect(thumbnails) {
        val current = thumbnails
        onDispose {
            current.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    fun loadSourcePdf(info: PdfInspectInfo) {
        sourceInfo = info
        pageItems = List(info.pageCount) { idx -> PdfPageUiItem(sourceIndex = idx) }
        rangeInput = if (info.pageCount > 1) "1-${info.pageCount}" else "1"
        outputName = "${info.displayName.removeSuffix(".pdf")}_tach"
        resultOutput = null
        scope.launch {
            val rendered = runCatching {
                repository.pdfToolsEngine.renderPdfThumbnails(info.file, maxThumbDim = 200, maxPages = 60)
            }.getOrDefault(emptyList())
            thumbnails = rendered
        }
    }

    val singlePdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            statusText = "Đang mở và phân tích PDF..."
            runCatching { repository.pdfToolsEngine.copyAndInspectPdfUri(uri) }
                .onSuccess { info -> loadSourcePdf(info) }
                .onFailure { t ->
                    Toast.makeText(
                        context,
                        "Không đọc được PDF (file có thể bị mã hóa): ${t.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            isWorking = false
            statusText = ""
        }
    }

    val selectedCount = pageItems.count { it.selected }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ToolInfoBanner(
                text = "Tách trang theo dãy số, chọn/bỏ trang, đổi thứ tự hoặc xoay trang 90° trực quan mà không làm mờ chữ gốc."
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                    enabled = !isWorking,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Chọn PDF từ máy", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { showLibraryPicker = true },
                    enabled = !isWorking && savedDocs.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Từ thư viện app", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        val info = sourceInfo
        if (info == null) {
            item {
                EmptyPdfSelectionCard(
                    title = "Chọn 1 tệp PDF để tách hoặc cắt ghép",
                    subtitle = "Hỗ trợ nhập nhanh dãy trang (VD: 1-3, 5, 8-7) hoặc đánh dấu, đảo thứ tự và xoay từng trang."
                )
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = info.displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${info.pageCount} trang • ${formatFileSize(info.fileSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (info.hasDigitalSignature) {
                item {
                    DigitalSignatureWarningCard(
                        message = "Tệp PDF này chứa chữ ký số. Lưu bản tách/chỉnh sửa sẽ tạo tệp PDF mới không giữ hiệu lực chữ ký số gốc."
                    )
                }
            }

            // Quick page range selector
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = rangeInput,
                            onValueChange = { rangeInput = it },
                            label = { Text("Dãy trang nhanh (VD: 1-3, 5)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = {
                                val parsed = PdfToolsEngine.parsePageRangeSpec(rangeInput, info.pageCount)
                                if (parsed.isEmpty()) {
                                    Toast.makeText(
                                        context,
                                        "Dãy trang chưa hợp lệ (phạm vi 1-${info.pageCount})",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    val rotationMap = pageItems.associate { it.sourceIndex to it.extraRotation }
                                    val selectedSet = parsed.toSet()
                                    val orderedSelected = parsed.map { idx ->
                                        PdfPageUiItem(
                                            sourceIndex = idx,
                                            selected = true,
                                            extraRotation = rotationMap[idx] ?: 0
                                        )
                                    }
                                    val remainingUnselected = (0 until info.pageCount)
                                        .filter { it !in selectedSet }
                                        .map { idx ->
                                            PdfPageUiItem(
                                                sourceIndex = idx,
                                                selected = false,
                                                extraRotation = rotationMap[idx] ?: 0
                                            )
                                        }
                                    pageItems = orderedSelected + remainingUnselected
                                    resultOutput = null
                                    Toast.makeText(
                                        context,
                                        "Đã chọn ${parsed.size} trang theo thứ tự mới",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        ) {
                            Text("Áp dụng")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = {
                                val selectAll = selectedCount < pageItems.size
                                pageItems = pageItems.map { it.copy(selected = selectAll) }
                                resultOutput = null
                            }
                        ) {
                            Text(if (selectedCount < pageItems.size) "Chọn tất cả" else "Bỏ chọn hết")
                        }
                        TextButton(
                            onClick = {
                                pageItems = pageItems.reversed()
                                resultOutput = null
                            }
                        ) {
                            Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Đảo ngược")
                        }
                        TextButton(
                            onClick = {
                                pageItems = List(info.pageCount) { idx -> PdfPageUiItem(sourceIndex = idx) }
                                rangeInput = if (info.pageCount > 1) "1-${info.pageCount}" else "1"
                                resultOutput = null
                            }
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Đặt lại")
                        }
                    }
                }
            }

            itemsIndexed(pageItems, key = { _, item -> item.sourceIndex }) { idx, item ->
                val thumb = thumbnails.getOrNull(item.sourceIndex)?.takeIf { !it.isRecycled }
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (item.selected) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                pageItems = pageItems.toMutableList().apply {
                                    this[idx] = item.copy(selected = !item.selected)
                                }
                                resultOutput = null
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = item.selected,
                            onCheckedChange = { checked ->
                                pageItems = pageItems.toMutableList().apply {
                                    this[idx] = item.copy(selected = checked)
                                }
                                resultOutput = null
                            }
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 44.dp, height = 58.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White)
                                .border(0.7.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = "Trang ${item.sourceIndex + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { rotationZ = item.extraRotation.toFloat() }
                                )
                            } else {
                                Text(
                                    text = "${item.sourceIndex + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.DarkGray
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Trang gốc ${item.sourceIndex + 1}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = buildString {
                                    append("Vị trí #${idx + 1}")
                                    if (item.extraRotation != 0) append(" • Xoay +${item.extraRotation}°")
                                    if (!item.selected) append(" • Bỏ qua")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.selected) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                        IconButton(
                            onClick = {
                                pageItems = pageItems.toMutableList().apply {
                                    this[idx] = item.copy(extraRotation = (item.extraRotation + 90) % 360)
                                }
                                resultOutput = null
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.RotateRight, contentDescription = "Xoay 90 độ")
                        }
                        IconButton(
                            onClick = {
                                if (idx > 0) {
                                    val mutable = pageItems.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx - 1, moved)
                                    pageItems = mutable
                                    resultOutput = null
                                }
                            },
                            enabled = idx > 0,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Lên trên")
                        }
                        IconButton(
                            onClick = {
                                if (idx < pageItems.lastIndex) {
                                    val mutable = pageItems.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx + 1, moved)
                                    pageItems = mutable
                                    resultOutput = null
                                }
                            },
                            enabled = idx < pageItems.lastIndex,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Xuống dưới")
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("Tên file PDF kết quả") },
                    suffix = { Text(".pdf") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Button(
                    onClick = {
                        val specs = pageItems
                            .filter { it.selected }
                            .map { PdfPageEditSpec(it.sourceIndex, it.extraRotation) }
                        if (specs.isEmpty()) return@Button
                        scope.launch {
                            isWorking = true
                            statusText = "Đang xuất ${specs.size} trang PDF..."
                            try {
                                val safeName = PdfExportEngine.sanitizeFileName(
                                    outputName.ifBlank { "PDF_tach" }
                                )
                                val outFile = repository.getExportFile("$safeName.pdf")
                                repository.pdfToolsEngine.rebuildPdfPages(
                                    sourcePdf = info.file,
                                    pageSpecs = specs,
                                    outputFile = outFile
                                )
                                runCatching {
                                    repository.pdfExportEngine.savePdfToPublicDownloads(outFile, "$safeName.pdf")
                                }
                                resultOutput = PdfToolOutput(
                                    file = outFile,
                                    title = safeName,
                                    pageCount = specs.size
                                )
                                Toast.makeText(
                                    context,
                                    "Đã lưu vào Downloads/DocScanPro/$safeName.pdf",
                                    Toast.LENGTH_LONG
                                ).show()
                            } catch (t: Throwable) {
                                Toast.makeText(
                                    context,
                                    "Lỗi tách PDF: ${t.localizedMessage}",
                                    Toast.LENGTH_LONG
                                ).show()
                            } finally {
                                isWorking = false
                                statusText = ""
                            }
                        }
                    },
                    enabled = selectedCount > 0 && !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(statusText.ifBlank { "Đang xử lý..." })
                    } else {
                        Icon(Icons.Default.ContentCut, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Xuất PDF ($selectedCount trang)", fontWeight = FontWeight.Bold)
                    }
                }
            }

            resultOutput?.let { out ->
                item {
                    PdfOutputResultCard(
                        output = out,
                        repository = repository
                    )
                }
            }
        }
    }

    if (showLibraryPicker) {
        PickLibraryPdfDialog(
            docs = savedDocs,
            onDismiss = { showLibraryPicker = false },
            onPick = { doc ->
                showLibraryPicker = false
                scope.launch {
                    isWorking = true
                    statusText = "Đang mở \"${doc.document.title}\"..."
                    runCatching {
                        val pdfFile = repository.ensureDocumentPdfReady(doc.document.id)
                            ?: error("Không tạo được file PDF")
                        repository.pdfToolsEngine.inspectLocalPdf(pdfFile, "${doc.document.title}.pdf")
                    }.onSuccess { inspected ->
                        loadSourcePdf(inspected)
                    }.onFailure { t ->
                        Toast.makeText(context, "Lỗi mở PDF: ${t.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                    isWorking = false
                    statusText = ""
                }
            }
        )
    }
}

@Composable
private fun ImportPdfTab(
    repository: DocumentRepository,
    onOpenDocument: (Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceInfo by remember { mutableStateOf<PdfInspectInfo?>(null) }
    var docTitle by remember { mutableStateOf("") }
    var optimizeScan by remember { mutableStateOf(true) }
    var isWorking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            statusText = "Đang đọc thông tin tệp PDF..."
            runCatching { repository.pdfToolsEngine.copyAndInspectPdfUri(uri) }
                .onSuccess { info ->
                    sourceInfo = info
                    docTitle = info.displayName.removeSuffix(".pdf")
                }
                .onFailure { t ->
                    Toast.makeText(
                        context,
                        "Không đọc được tệp PDF: ${t.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            isWorking = false
            statusText = ""
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ToolInfoBanner(
                text = "Nhập file PDF sẵn có vào DocScan Pro để làm trắng nền cho bản scan cũ, căn thẳng chữ nghiêng, chạy OCR tiếng Việt hoặc chuyển sang Word (.docx)."
            )
        }

        item {
            FilledTonalButton(
                onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                enabled = !isWorking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (sourceInfo == null) "Chọn file PDF từ thiết bị" else "Đổi file PDF khác",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        val info = sourceInfo
        if (info == null) {
            item {
                EmptyPdfSelectionCard(
                    title = "Nhập tài liệu PDF vào máy quét",
                    subtitle = "Tệp PDF gốc của bạn vẫn được giữ nguyên. DocScan Pro sẽ tạo một bản sao có thể chỉnh bộ lọc, soát chữ OCR và xuất Word."
                )
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = info.displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${info.pageCount} trang • ${formatFileSize(info.fileSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (info.hasDigitalSignature) {
                item {
                    DigitalSignatureWarningCard(
                        message = "Tệp này có chữ ký số. Khi nhập vào máy quét để chỉnh sửa sẽ tạo bản sao mới dạng ảnh trang; tệp gốc trên máy không bị ảnh hưởng."
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = docTitle,
                    onValueChange = { docTitle = it },
                    label = { Text("Tên tài liệu trong DocScan Pro") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tự động tối ưu trang scan",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Làm trắng nền tối & tăng nét chữ cho bản scan cũ. Tắt nếu muốn giữ nguyên màu trang PDF gốc.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = optimizeScan,
                            onCheckedChange = { optimizeScan = it },
                            enabled = !isWorking
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        scope.launch {
                            isWorking = true
                            statusText = "Đang chuyển đổi trang 1/${info.pageCount}..."
                            try {
                                val newDocId = repository.importPdfFileToDocument(
                                    pdfFile = info.file,
                                    customTitle = docTitle.trim().ifBlank { info.displayName.removeSuffix(".pdf") },
                                    optimizeScan = optimizeScan
                                ) { cur, tot ->
                                    statusText = "Đang chuyển đổi trang $cur/$tot..."
                                }
                                if (newDocId != null) {
                                    Toast.makeText(
                                        context,
                                        "Đã nhập ${info.pageCount} trang vào thư viện",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    onOpenDocument(newDocId)
                                } else {
                                    Toast.makeText(context, "Không có trang nào được nhập", Toast.LENGTH_SHORT).show()
                                }
                            } catch (t: Throwable) {
                                Toast.makeText(
                                    context,
                                    "Lỗi nhập PDF: ${t.localizedMessage}",
                                    Toast.LENGTH_LONG
                                ).show()
                            } finally {
                                isWorking = false
                                statusText = ""
                            }
                        }
                    },
                    enabled = !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(statusText.ifBlank { "Đang nhập PDF..." })
                    } else {
                        Icon(Icons.Default.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Nhập ${info.pageCount} trang vào thư viện", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfOutputResultCard(
    output: PdfToolOutput,
    repository: DocumentRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${output.title}.pdf",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${output.pageCount} trang • ${formatFileSize(output.file.length())} • Đã lưu vào Downloads/DocScanPro",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        val ok = ShareHelper.openPdfExternally(context, output.file)
                        if (!ok) {
                            Toast.makeText(context, "Không tìm thấy ứng dụng đọc PDF", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mở PDF", fontSize = 12.sp, maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { ShareHelper.sharePdf(context, output.file, output.title) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chia sẻ", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val res = GoogleDriveUploader.executeConfiguredDriveUpload(
                                context = context,
                                pdfFile = output.file,
                                title = output.title,
                                settings = repository.settingsRepository.current
                            )
                            Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Drive", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ToolInfoBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        )
    }
}

@Composable
private fun DigitalSignatureWarningCard(message: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFFEF3C7),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFFF59E0B), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = Color(0xFFB45309),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF78350F)
            )
        }
    }
}

@Composable
private fun EmptyPdfSelectionCard(
    title: String,
    subtitle: String
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.PictureAsPdf,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun PickLibraryPdfDialog(
    docs: List<DocumentWithPages>,
    onDismiss: () -> Unit,
    onPick: (DocumentWithPages) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chọn tài liệu từ thư viện", fontWeight = FontWeight.Bold) },
        text = {
            if (docs.isEmpty()) {
                Text("Thư viện chưa có tài liệu nào.")
            } else {
                LazyColumn(
                    modifier = Modifier.height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(docs, key = { _, d -> d.document.id }) { _, doc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(doc) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = doc.document.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${doc.pages.size} trang",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}
