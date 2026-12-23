package com.docscan.pro.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.PageEntity
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.ocr.OcrLayoutMode
import com.docscan.pro.pdf.DocxExportEngine
import com.docscan.pro.pdf.ReadingOrderMode
import com.docscan.pro.pdf.ShareHelper
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OcrBottomSheet(
    documentId: Long,
    documentTitle: String,
    currentPage: PageEntity,
    pageNumber: Int,
    totalPages: Int,
    repository: DocumentRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedMode by remember { mutableStateOf(repository.settingsRepository.current.defaultOcrMode) }
    var selectedLayout by remember { mutableStateOf(OcrLayoutMode.AUTO) }
    var preprocessForOcr by remember { mutableStateOf(false) }
    var showReferenceImage by remember { mutableStateOf(true) }
    var imgScale by remember(currentPage.id) { mutableFloatStateOf(1f) }
    var imgOffset by remember(currentPage.id) { mutableStateOf(Offset.Zero) }

    var textContent by remember(currentPage.id) { mutableStateOf(currentPage.ocrText) }
    var engineBadge by remember(currentPage.id) {
        mutableStateOf(currentPage.ocrResult()?.engineUsed.orEmpty())
    }
    var isRunning by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }

    // Auto-trigger OCR on first open if this page has no extracted text yet
    LaunchedEffect(currentPage.id) {
        if (currentPage.ocrText.isBlank() && currentPage.ocrResultJson.isNullOrBlank()) {
            isRunning = true
            progressLabel = "Đang nhận dạng văn bản trang $pageNumber..."
            try {
                val res = repository.runOcrOnPage(
                    pageId = currentPage.id,
                    mode = selectedMode,
                    layoutMode = selectedLayout,
                    preprocessForOcr = preprocessForOcr
                )
                if (res != null) {
                    textContent = res.fullText
                    engineBadge = res.engineUsed
                    dirty = false
                }
            } catch (t: Throwable) {
                Toast.makeText(context, "Lỗi OCR: ${t.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isRunning = false
                progressLabel = ""
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isRunning) onDismiss() },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Soát chữ & Nhận dạng (OCR)",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Trang $pageNumber / $totalPages • Chỉnh sửa đồng bộ vào PDF & Word",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (engineBadge.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = engineBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Reference Page Image Proofreading Toggle + Zoomable Preview
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Đối chiếu với ảnh trang (chụm/2 chạm để zoom)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                TextButton(onClick = { showReferenceImage = !showReferenceImage }) {
                    Text(if (showReferenceImage) "Thu gọn" else "Hiện ảnh")
                }
            }

            AnimatedVisibility(visible = showReferenceImage) {
                val pageFile = File(currentPage.processedPath)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF11151C))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .pointerInput(currentPage.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val next = (imgScale * zoom).coerceIn(1f, 3.8f)
                                imgScale = next
                                imgOffset = if (next > 1.05f) {
                                    Offset(
                                        (imgOffset.x + pan.x).coerceIn(-450f, 450f),
                                        (imgOffset.y + pan.y).coerceIn(-450f, 450f)
                                    )
                                } else Offset.Zero
                            }
                        }
                        .pointerInput(currentPage.id) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (imgScale > 1.2f) {
                                        imgScale = 1f
                                        imgOffset = Offset.Zero
                                    } else {
                                        imgScale = 2.4f
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(pageFile)
                            .memoryCacheKey("${pageFile.absolutePath}_${pageFile.lastModified()}_${currentPage.updatedAt}")
                            .build(),
                        contentDescription = "Ảnh đối chiếu OCR",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = imgScale,
                                scaleY = imgScale,
                                translationX = imgOffset.x,
                                translationY = imgOffset.y
                            )
                    )
                }
            }

            // OCR Language selector
            Text(
                text = "Ngôn ngữ nhận dạng",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                OcrLanguageMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { if (!isRunning) selectedMode = mode },
                        label = {
                            Text(
                                when (mode) {
                                    OcrLanguageMode.VIETNAMESE_ENGLISH -> "Việt + Anh"
                                    OcrLanguageMode.VIETNAMESE -> "Tiếng Việt"
                                    OcrLanguageMode.ENGLISH -> "Tiếng Anh"
                                    OcrLanguageMode.FAST_LATIN -> "Nhanh (ML Kit)"
                                },
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }

            // Layout segmentation mode (Tesseract PSM)
            if (selectedMode != OcrLanguageMode.FAST_LATIN) {
                Text(
                    text = "Bố cục trang (chống mất dấu tiếng Việt)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    OcrLayoutMode.entries.forEach { layout ->
                        FilterChip(
                            selected = selectedLayout == layout,
                            onClick = { if (!isRunning) selectedLayout = layout },
                            label = { Text(layout.displayNameVi, fontSize = 12.sp) }
                        )
                    }
                }
            }

            // Optional OCR Preprocessing switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tiền xử lý ảnh khi đọc chữ",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Căn thẳng chữ nghiêng nhẹ & tăng tương phản nét chữ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = preprocessForOcr,
                    onCheckedChange = { if (!isRunning) preprocessForOcr = it }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !isRunning,
                    onClick = {
                        scope.launch {
                            isRunning = true
                            progressLabel = "Đang đọc chữ trang $pageNumber..."
                            try {
                                val res = repository.runOcrOnPage(
                                    pageId = currentPage.id,
                                    mode = selectedMode,
                                    layoutMode = selectedLayout,
                                    preprocessForOcr = preprocessForOcr
                                )
                                if (res != null) {
                                    textContent = res.fullText
                                    engineBadge = res.engineUsed
                                    dirty = false
                                }
                            } catch (t: Throwable) {
                                Toast.makeText(context, "Lỗi OCR: ${t.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isRunning = false
                                progressLabel = ""
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Đọc lại trang này")
                }

                if (totalPages > 1) {
                    OutlinedButton(
                        enabled = !isRunning,
                        onClick = {
                            scope.launch {
                                isRunning = true
                                try {
                                    repository.runOcrOnDocument(
                                        documentId = documentId,
                                        mode = selectedMode,
                                        layoutMode = selectedLayout,
                                        preprocessForOcr = preprocessForOcr,
                                        onlyMissing = false
                                    ) { cur, tot ->
                                        progressLabel = "Đang đọc chữ trang $cur / $tot..."
                                    }
                                    val refreshed = repository.getPage(currentPage.id)
                                    if (refreshed != null) {
                                        textContent = refreshed.ocrText
                                        engineBadge = refreshed.ocrResult()?.engineUsed.orEmpty()
                                        dirty = false
                                    }
                                    Toast.makeText(
                                        context,
                                        "Đã hoàn tất OCR cho tất cả $totalPages trang!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } catch (t: Throwable) {
                                    Toast.makeText(context, "Lỗi OCR: ${t.message}", Toast.LENGTH_SHORT).show()
                                } finally {
                                    isRunning = false
                                    progressLabel = ""
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("OCR cả $totalPages trang")
                    }
                }
            }

            if (isRunning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(progressLabel.ifBlank { "Đang xử lý..." })
                }
            }

            OutlinedTextField(
                value = textContent,
                onValueChange = {
                    textContent = it
                    dirty = true
                },
                label = { Text("Nội dung văn bản (chạm để soát & sửa chính tả)") },
                placeholder = { Text("Chưa nhận dạng thấy chữ nào. Thử bật 'Tiền xử lý ảnh' hoặc chọn bố cục khác rồi đọc lại.") },
                enabled = !isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 280.dp)
            )

            val wordCount = remember(textContent) {
                textContent.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            }
            Text(
                text = "$wordCount từ • ${textContent.length} ký tự • Bản sửa tự động cập nhật vào PDF tìm kiếm & file Word.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    enabled = textContent.isNotBlank() && !isRunning,
                    onClick = {
                        ShareHelper.copyToClipboard(context, documentTitle, textContent)
                        Toast.makeText(context, "Đã sao chép văn bản OCR", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Sao chép", fontSize = 13.sp)
                }

                OutlinedButton(
                    enabled = textContent.isNotBlank() && !isRunning,
                    onClick = {
                        ShareHelper.sharePlainText(context, textContent, documentTitle)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Chia sẻ", fontSize = 13.sp)
                }

                if (dirty) {
                    Button(
                        enabled = !isRunning,
                        onClick = {
                            scope.launch {
                                isRunning = true
                                progressLabel = "Đang lưu & cập nhật Searchable PDF..."
                                try {
                                    repository.updateManualOcrText(currentPage.id, textContent)
                                    dirty = false
                                    Toast.makeText(context, "Đã lưu & đồng bộ PDF tìm kiếm", Toast.LENGTH_SHORT).show()
                                } finally {
                                    isRunning = false
                                    progressLabel = ""
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Lưu", fontSize = 13.sp)
                    }
                }
            }

            // 1-Tap Export directly to Editable Microsoft Word (.docx)
            Button(
                enabled = !isRunning,
                onClick = {
                    scope.launch {
                        isRunning = true
                        try {
                            if (dirty) {
                                progressLabel = "Đang lưu phần chữ bạn vừa sửa..."
                                repository.updateManualOcrText(currentPage.id, textContent)
                                dirty = false
                            }
                            val docx = repository.exportDocumentToDocx(
                                documentId = documentId,
                                fileName = documentTitle,
                                readingOrder = ReadingOrderMode.AUTO,
                                ocrModeForMissing = selectedMode,
                                preprocessForOcr = preprocessForOcr,
                                onStatus = { progressLabel = it }
                            )
                            DocxExportEngine.saveDocxToPublicDownloads(context, docx, documentTitle)
                            Toast.makeText(
                                context,
                                "Đã lưu Word (.docx) trong Downloads/DocScanPro",
                                Toast.LENGTH_LONG
                            ).show()
                            ShareHelper.shareDocx(context, docx, documentTitle)
                        } catch (t: Throwable) {
                            Toast.makeText(context, "Lỗi xuất Word: ${t.message}", Toast.LENGTH_LONG).show()
                        } finally {
                            isRunning = false
                            progressLabel = ""
                        }
                    }
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Xuất thành file Word (.docx) có thể chỉnh sửa", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
