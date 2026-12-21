package com.docscan.pro.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.DocumentWithPages
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.PdfExportOptions
import com.docscan.pro.pdf.PdfPageSize
import com.docscan.pro.pdf.ShareHelper
import kotlinx.coroutines.launch
import java.io.File

private enum class ExportFormat { PDF, JPG }

@OptIn(ExperimentalMaterial3Api::class)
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
                if (format == ExportFormat.PDF) {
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
                        ocrModeForMissing = OcrLanguageMode.VIETNAMESE_ENGLISH,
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
                } else {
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Xuất & Chia sẻ tài liệu",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = "${document.pages.size} trang • Hỗ trợ chia sẻ Google Drive, Zalo, Email",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Format selector: PDF vs JPG
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = format == ExportFormat.PDF,
                    onClick = { format = ExportFormat.PDF },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp)) }
                ) {
                    Text("File PDF")
                }
                SegmentedButton(
                    selected = format == ExportFormat.JPG,
                    onClick = { format = ExportFormat.JPG },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = { Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp)) }
                ) {
                    Text("Ảnh JPG")
                }
            }

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("Tên tệp") },
                suffix = { Text(if (format == ExportFormat.PDF) ".pdf" else "_trang_1.jpg") },
                singleLine = true,
                enabled = !isExporting,
                modifier = Modifier.fillMaxWidth()
            )

            // Quality selection
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Chất lượng ảnh",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExportQuality.entries.forEach { q ->
                        FilterChip(
                            selected = quality == q,
                            onClick = { if (!isExporting) quality = q },
                            label = {
                                Text(
                                    when (q) {
                                        ExportQuality.HIGH -> "Cao"
                                        ExportQuality.MEDIUM -> "Cân bằng"
                                        ExportQuality.COMPACT -> "Nhỏ gọn"
                                    }
                                )
                            }
                        )
                    }
                }
            }

            if (format == ExportFormat.PDF) {
                // Page size selection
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
                                            PdfPageSize.AUTO -> "Tự động"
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

                // Searchable PDF switch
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

                // Password protection switch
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
                        Text(if (format == ExportFormat.PDF) "Lưu về máy" else "Lưu Thư viện")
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
                                    val result = com.docscan.pro.pdf.GoogleDriveUploader.executeConfiguredDriveUpload(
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
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Tải trực tiếp lên Google Drive", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
