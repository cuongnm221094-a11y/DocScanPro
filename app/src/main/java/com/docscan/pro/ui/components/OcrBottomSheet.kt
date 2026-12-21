package com.docscan.pro.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.DocumentScanner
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.PageEntity
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.pdf.ShareHelper
import kotlinx.coroutines.launch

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
                val res = repository.runOcrOnPage(currentPage.id, selectedMode)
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Nhận dạng chữ viết (OCR)",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Trang $pageNumber / $totalPages • Chạy hoàn toàn offline trên máy",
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

            // OCR Engine / Language selector
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
                                }
                            )
                        }
                    )
                }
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
                            progressLabel = "Đang nhận dạng trang $pageNumber..."
                            try {
                                val res = repository.runOcrOnPage(currentPage.id, selectedMode)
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
                    Text("Quét lại trang này")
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
                                        onlyMissing = false
                                    ) { cur, tot ->
                                        progressLabel = "Đang nhận dạng trang $cur / $tot..."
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
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(progressLabel.ifBlank { "Đang nhận dạng văn bản..." })
                }
            }

            OutlinedTextField(
                value = textContent,
                onValueChange = {
                    textContent = it
                    dirty = true
                },
                label = { Text("Nội dung văn bản (có thể chỉnh sửa hoặc sao chép)") },
                placeholder = { Text("Chưa nhận dạng thấy chữ nào. Thử chuyển bộ lọc sang 'Tự động' hoặc 'Đen trắng' rồi quét lại.") },
                enabled = !isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 320.dp)
            )

            val wordCount = remember(textContent) {
                textContent.trim().split(Regex("\\s+")).count { it.isNotBlank() }
            }
            Text(
                text = "$wordCount từ • ${textContent.length} ký tự • Văn bản này cũng được dùng để tìm kiếm trong thư viện và tạo PDF tìm kiếm được.",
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
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sao chép")
                }

                OutlinedButton(
                    enabled = textContent.isNotBlank() && !isRunning,
                    onClick = {
                        ShareHelper.sharePlainText(context, textContent, documentTitle)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Chia sẻ")
                }

                if (dirty) {
                    Button(
                        enabled = !isRunning,
                        onClick = {
                            scope.launch {
                                repository.updateManualOcrText(currentPage.id, textContent)
                                dirty = false
                                Toast.makeText(context, "Đã lưu chỉnh sửa văn bản", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Lưu")
                    }
                }
            }
        }
    }
}
