package com.docscan.pro.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.DocumentWithPages
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.pdf.DocxExportEngine
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.GoogleDriveUploader
import com.docscan.pro.pdf.PdfExportOptions
import com.docscan.pro.pdf.PdfPageSize
import com.docscan.pro.pdf.ReadingOrderMode
import com.docscan.pro.pdf.ShareHelper
import kotlinx.coroutines.launch
import java.io.File

private enum class ExportFormat { PDF, DOCX, JPG }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportBottomSheet(
    document: DocumentWithPages,
    repository: DocumentRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var format by remember { mutableStateOf(ExportFormat.PDF) }
    var fileName by remember { mutableStateOf(document.document.title) }
    var pageSize by remember { mutableStateOf(repository.settingsRepository.current.defaultPageSize) }
    var quality by remember { mutableStateOf(repository.settingsRepository.current.defaultQuality) }
    var searchablePdf by remember { mutableStateOf(true) }
    var protectWithPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    // Word (.docx) options
    var readingOrder by remember { mutableStateOf(ReadingOrderMode.AUTO) }
    var wordOcrMode by remember { mutableStateOf(repository.settingsRepository.current.defaultOcrMode) }
    var wordPreprocessOcr by remember { mutableStateOf(false) }

    var isExporting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun validateInputs(): Boolean {
        if (fileName.isBlank()) {
            errorText = "Vui lòng nhập tên tệp xuất"
            return false
        }
        if (format == ExportFormat.PDF && protectWithPassword) {
            if (password.length < 4) {
                errorText = "Mật khẩu PDF cần ít nhất 4 ký tự"
                return false
            }
            if (password != confirmPassword) {
                errorText = "Mật khẩu xác nhận không khớp"
                return false
            }
        }
        errorText = null
        return true
    }

    fun executeExport(shareImmediately: Boolean) {
        if (!validateInputs()) return
        scope.launch {
            isExporting = true
            errorText = null
            try {
                when (format) {
                    ExportFormat.PDF -> {
                        statusText = "Đang chuẩn bị tạo PDF..."
                        val pdfFile = repository.exportDocumentToPdf(
                            documentId = document.document.id,
                            options = PdfExportOptions(
                                fileName = fileName.trim(),
                                pageSize = pageSize,
                                quality = quality,
                                searchable = searchablePdf,
                                password = if (protectWithPassword) password else null
                            ),
                            ocrModeForMissing = repository.settingsRepository.current.defaultOcrMode,
                            onStatus = { statusText = it }
                        )

                        if (shareImmediately) {
                            ShareHelper.sharePdf(context, pdfFile, fileName.trim())
                            onDismiss()
                        } else {
                            statusText = "Đang lưu vào Downloads/DocScanPro..."
                            val savedUri = repository.pdfExportEngine.savePdfToPublicDownloads(
                                sourcePdf = pdfFile,
                                displayName = fileName.trim()
                            )
                            if (savedUri != null) {
                                Toast.makeText(
                                    context,
                                    "Đã lưu PDF vào Downloads/DocScanPro",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            } else {
                                errorText = "Không thể lưu vào thư mục Downloads"
                            }
                        }
                    }

                    ExportFormat.DOCX -> {
                        statusText = "Đang chuyển sang file Word (.docx)..."
                        val docxFile = repository.exportDocumentToDocx(
                            documentId = document.document.id,
                            fileName = fileName.trim(),
                            readingOrder = readingOrder,
                            ocrModeForMissing = wordOcrMode,
                            preprocessForOcr = wordPreprocessOcr,
                            onStatus = { statusText = it }
                        )
                        if (shareImmediately) {
                            ShareHelper.shareDocx(context, docxFile, fileName.trim())
                            onDismiss()
                        } else {
                            statusText = "Đang lưu Word vào Downloads/DocScanPro..."
                            val savedUri = DocxExportEngine.saveDocxToPublicDownloads(
                                context = context,
                                sourceDocx = docxFile,
                                displayName = fileName.trim()
                            )
                            if (savedUri != null) {
                                Toast.makeText(
                                    context,
                                    "Đã lưu file Word (.docx) vào Downloads/DocScanPro",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            } else {
                                errorText = "Không thể lưu file Word vào Downloads"
                            }
                        }
                    }

                    ExportFormat.JPG -> {
                        val pageFiles = document.orderedPages
                            .map { File(it.processedPath) }
                            .filter { it.exists() }
                        if (shareImmediately) {
                            ShareHelper.shareImages(context, pageFiles, fileName.trim())
                            onDismiss()
                        } else {
                            statusText = "Đang lưu ${pageFiles.size} ảnh JPG vào Thư viện..."
                            val count = repository.exportDocumentToGalleryJpg(
                                documentId = document.document.id,
                                quality = quality
                            )
                            Toast.makeText(
                                context,
                                "Đã lưu $count ảnh JPG vào Pictures/DocScanPro",
                                Toast.LENGTH_LONG
                            ).show()
                            onDismiss()
                        }
                    }
                }
            } catch (t: Throwable) {
                errorText = "Lỗi xuất tệp: ${t.message ?: "Không xác định"}"
            } finally {
                isExporting = false
                statusText = ""
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isExporting) onDismiss() },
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
            Text(
                text = "Xuất & Chia sẻ tài liệu",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = "${document.pages.size} trang • PDF tìm kiếm, Word (.docx) chỉnh sửa được hoặc Ảnh JPG",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 3-Way Format selector: PDF | Word (.docx) | JPG
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = format == ExportFormat.PDF,
                    onClick = { format = ExportFormat.PDF },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                    icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp)) }
                ) {
                    Text("PDF", fontSize = 12.sp, maxLines = 1)
                }
                SegmentedButton(
                    selected = format == ExportFormat.DOCX,
                    onClick = { format = ExportFormat.DOCX },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                    icon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) }
                ) {
                    Text("Word", fontSize = 12.sp, maxLines = 1)
                }
                SegmentedButton(
                    selected = format == ExportFormat.JPG,
                    onClick = { format = ExportFormat.JPG },
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                    icon = { Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp)) }
                ) {
                    Text("JPG", fontSize = 12.sp, maxLines = 1)
                }
            }

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("Tên tệp") },
                suffix = {
                    Text(
                        when (format) {
                            ExportFormat.PDF -> ".pdf"
                            ExportFormat.DOCX -> ".docx"
                            ExportFormat.JPG -> "_trang_1.jpg"
                        }
                    )
                },
                singleLine = true,
                enabled = !isExporting,
                modifier = Modifier.fillMaxWidth()
            )

            if (format == ExportFormat.PDF || format == ExportFormat.JPG) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Chất lượng & mật độ (PPI)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ExportQuality.entries.forEach { q ->
                            FilterChip(
                                selected = quality == q,
                                onClick = { if (!isExporting) quality = q },
                                label = { Text(q.displayNameVi, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }

            if (format == ExportFormat.DOCX) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Thứ tự đọc và bố cục xuất Word",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ReadingOrderMode.entries.forEach { order ->
                            FilterChip(
                                selected = readingOrder == order,
                                onClick = { if (!isExporting) readingOrder = order },
                                label = { Text(order.displayNameVi, fontSize = 12.sp) }
                            )
                        }
                    }

                    Text(
                        "Ngôn ngữ OCR cho trang chưa đọc chữ",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OcrLanguageMode.entries.forEach { mode ->
                            FilterChip(
                                selected = wordOcrMode == mode,
                                onClick = { if (!isExporting) wordOcrMode = mode },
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Đọc kỹ tiếng Việt (tiền xử lý chống mất dấu)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "Tự căn thẳng chữ nghiêng & tăng tương phản trước khi trích xuất chữ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = wordPreprocessOcr,
                            onCheckedChange = { if (!isExporting) wordPreprocessOcr = it }
                        )
                    }
                }
            }

            if (format == ExportFormat.PDF) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Khổ giấy PDF",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PdfPageSize.entries.forEach { size ->
                            FilterChip(
                                selected = pageSize == size,
                                onClick = { if (!isExporting) pageSize = size },
                                label = {
                                    Text(
                                        when (size) {
                                            PdfPageSize.AUTO -> "Giữ tỷ lệ ảnh"
                                            PdfPageSize.A4 -> "A4"
                                            PdfPageSize.LETTER -> "Letter"
                                        }
                                    )
                                }
                            )
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.TextFields,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "PDF tìm kiếm được (Searchable PDF)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Nhúng lớp chữ OCR Tiếng Việt/Anh ẩn để chọn và tìm kiếm trong PDF",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = searchablePdf,
                        onCheckedChange = { if (!isExporting) searchablePdf = it }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Đặt mật khẩu bảo vệ PDF",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Mã hóa AES-128, yêu cầu nhập mật khẩu khi mở file PDF",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = protectWithPassword,
                        onCheckedChange = { if (!isExporting) protectWithPassword = it }
                    )
                }

                AnimatedVisibility(visible = protectWithPassword) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Mật khẩu PDF (tối thiểu 4 ký tự)") },
                            singleLine = true,
                            enabled = !isExporting,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Hiện/ẩn mật khẩu"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            label = { Text("Nhập lại mật khẩu") },
                            singleLine = true,
                            enabled = !isExporting,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            errorText?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (isExporting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(statusText.ifBlank { "Đang xử lý..." }, fontWeight = FontWeight.Medium)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { executeExport(shareImmediately = false) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when (format) {
                                ExportFormat.PDF -> "Lưu về máy"
                                ExportFormat.DOCX -> "Lưu Word"
                                ExportFormat.JPG -> "Lưu Thư viện"
                            }
                        )
                    }
                    Button(
                        onClick = { executeExport(shareImmediately = true) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chia sẻ ngay")
                    }
                }
                if (format == ExportFormat.PDF) {
                    OutlinedButton(
                        onClick = {
                            if (!validateInputs()) return@OutlinedButton
                            scope.launch {
                                isExporting = true
                                errorText = null
                                try {
                                    statusText = "Đang chuẩn bị PDF tải lên Google Drive..."
                                    val pdfFile = repository.exportDocumentToPdf(
                                        documentId = document.document.id,
                                        options = PdfExportOptions(
                                            fileName = fileName.trim(),
                                            pageSize = pageSize,
                                            quality = quality,
                                            searchable = searchablePdf,
                                            password = if (protectWithPassword) password else null
                                        ),
                                        ocrModeForMissing = repository.settingsRepository.current.defaultOcrMode,
                                        onStatus = { statusText = it }
                                    )
                                    val result = GoogleDriveUploader.executeConfiguredDriveUpload(
                                        context = context,
                                        pdfFile = pdfFile,
                                        title = fileName.trim(),
                                        settings = repository.settingsRepository.current
                                    )
                                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                    if (result.success) onDismiss()
                                } catch (t: Throwable) {
                                    errorText = "Lỗi tải lên Google Drive: ${t.message}"
                                } finally {
                                    isExporting = false
                                    statusText = ""
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Tải trực tiếp lên Google Drive", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
