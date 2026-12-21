package com.docscan.pro.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docscan.pro.BuildConfig
import com.docscan.pro.data.AppSettingsRepository
import com.docscan.pro.data.AppThemeMode
import com.docscan.pro.data.DriveUploadMethod
import com.docscan.pro.data.FileNameDateFormat
import com.docscan.pro.data.FileNameSeparator
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.GoogleDriveUploader
import com.docscan.pro.pdf.PdfPageSize
import com.docscan.pro.pdf.ShareHelper

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settingsRepository: AppSettingsRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val settings by settingsRepository.settings.collectAsState()
    var showAppsScriptGuide by remember { mutableStateOf(false) }

    val driveAppInstalled = remember { GoogleDriveUploader.isGoogleDriveInstalled(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Text(
                        text = "Cài đặt & Thông tin",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // =========================================================================
            // 1. DEFAULT FILENAME SETTINGS
            // =========================================================================
            SettingsSectionCard(
                icon = Icons.Default.DriveFileRenameOutline,
                title = "Quy tắc đặt tên file mặc định"
            ) {
                // Live filename preview banner
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = "Tên file mẫu sẽ tạo:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = settings.previewFileName(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = settings.fileNamePrefix,
                    onValueChange = { prefix ->
                        settingsRepository.update { it.copy(fileNamePrefix = prefix.take(40)) }
                    },
                    label = { Text("Tiền tố tên file") },
                    placeholder = { Text("VD: Scan, TaiLieu, HoaDon...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Ký tự ngăn cách",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FileNameSeparator.entries.forEach { sep ->
                        FilterChip(
                            selected = settings.fileNameSeparator == sep,
                            onClick = {
                                settingsRepository.update { it.copy(fileNameSeparator = sep) }
                            },
                            label = { Text(sep.displayNameVi) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Định dạng ngày / số thứ tự",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                FileNameDateFormat.entries.forEach { fmt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                settingsRepository.update { it.copy(fileNameDateFormat = fmt) }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.fileNameDateFormat == fmt,
                            onClick = {
                                settingsRepository.update { it.copy(fileNameDateFormat = fmt) }
                            }
                        )
                        Text(
                            text = fmt.displayNameVi,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                if (settings.fileNameDateFormat == FileNameDateFormat.COUNTER_ONLY) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Số thứ tự kế tiếp: ${String.format("%03d", settings.nextFileCounter)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = {
                                settingsRepository.update { it.copy(nextFileCounter = 1) }
                                Toast.makeText(context, "Đã đặt lại số thứ tự về 001", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Đặt lại về 001")
                        }
                    }
                }
            }

            // =========================================================================
            // 2. DEFAULT GOOGLE DRIVE UPLOAD SETTINGS
            // =========================================================================
            SettingsSectionCard(
                icon = Icons.Default.CloudUpload,
                title = "Mặc định tải lên Google Drive"
            ) {
                SettingsSwitchRow(
                    title = "Tự động tải PDF lên Google Drive",
                    subtitle = "Sau khi lưu file PDF mới, tự động đưa lên Google Drive thay vì chỉ lưu trên máy",
                    checked = settings.autoUploadToGoogleDrive,
                    onCheckedChange = { enabled ->
                        settingsRepository.update { it.copy(autoUploadToGoogleDrive = enabled) }
                    }
                )

                AnimatedVisibility(visible = settings.autoUploadToGoogleDrive) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider()
                        Text(
                            text = "Phương thức tải lên Drive",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )

                        DriveUploadMethod.entries.forEach { method ->
                            val selected = settings.driveUploadMethod == method
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(
                                        width = if (selected) 1.5.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        settingsRepository.update { it.copy(driveUploadMethod = method) }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = {
                                            settingsRepository.update { it.copy(driveUploadMethod = method) }
                                        }
                                    )
                                    Column(modifier = Modifier.padding(top = 8.dp, end = 6.dp)) {
                                        Text(
                                            text = method.displayNameVi,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = method.descriptionVi,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (settings.driveUploadMethod == DriveUploadMethod.GOOGLE_DRIVE_APP) {
                            Text(
                                text = if (driveAppInstalled) {
                                    "✓ Đã phát hiện ứng dụng Google Drive trên máy — sẵn sàng lưu 1 chạm."
                                } else {
                                    "Chưa cài ứng dụng Google Drive — app sẽ mở menu chia sẻ để bạn chọn nơi lưu."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (driveAppInstalled) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            OutlinedTextField(
                                value = settings.driveFolderName,
                                onValueChange = { folder ->
                                    settingsRepository.update { it.copy(driveFolderName = folder.take(60)) }
                                },
                                label = { Text("Tên thư mục trên Google Drive") },
                                placeholder = { Text("DocScanPro") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = settings.driveWebhookUrl,
                                onValueChange = { url ->
                                    settingsRepository.update { it.copy(driveWebhookUrl = url.trim()) }
                                },
                                label = { Text("URL Google Apps Script Web App") },
                                placeholder = { Text("https://script.google.com/macros/s/.../exec") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = { showAppsScriptGuide = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Hướng dẫn tạo & sao chép mã Apps Script (30 giây)")
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // 3. BASIC SCANNING, PDF, OCR & THEME SETTINGS
            // =========================================================================
            SettingsSectionCard(
                icon = Icons.Default.Tune,
                title = "Cài đặt tính năng cơ bản"
            ) {
                SettingsSwitchRow(
                    title = "Mở ứng dụng vào thẳng Camera",
                    subtitle = "Bật để quét ngay lập tức giống Adobe Scan; tắt để mở Thư viện trước",
                    checked = settings.launchToCamera,
                    onCheckedChange = { v -> settingsRepository.update { it.copy(launchToCamera = v) } }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    title = "Ưu tiên Camera gốc của máy",
                    subtitle = "Mở thẳng app Camera mặc định của điện thoại (độ nét 100%) khi vào màn hình quét",
                    checked = settings.defaultUseNativeCamera,
                    onCheckedChange = { v -> settingsRepository.update { it.copy(defaultUseNativeCamera = v) } }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    title = "Tự động chụp khi giữ yên máy",
                    subtitle = "Tự chụp khi khung xanh nhận diện tài liệu ổn định hơn 1 giây",
                    checked = settings.defaultAutoCapture,
                    onCheckedChange = { v -> settingsRepository.update { it.copy(defaultAutoCapture = v) } }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    title = "Hiển thị lưới căn chỉnh 3×3",
                    subtitle = "Giúp canh thẳng mép giấy dễ dàng hơn trên màn hình quét",
                    checked = settings.defaultShowGrid,
                    onCheckedChange = { v -> settingsRepository.update { it.copy(defaultShowGrid = v) } }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                // Default Filter
                Text("Bộ lọc ảnh mặc định", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ScanFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = settings.defaultFilter == filter,
                            onClick = { settingsRepository.update { it.copy(defaultFilter = filter) } },
                            label = { Text(filter.displayNameVi) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Default PDF Page Size
                Text("Khổ giấy PDF mặc định", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PdfPageSize.entries.forEach { size ->
                        FilterChip(
                            selected = settings.defaultPageSize == size,
                            onClick = { settingsRepository.update { it.copy(defaultPageSize = size) } },
                            label = { Text(size.displayNameVi) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Default PDF Quality
                Text("Chất lượng PDF mặc định", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ExportQuality.entries.forEach { q ->
                        FilterChip(
                            selected = settings.defaultQuality == q,
                            onClick = { settingsRepository.update { it.copy(defaultQuality = q) } },
                            label = {
                                Text(
                                    when (q) {
                                        ExportQuality.HIGH -> "Cao (nét nhất)"
                                        ExportQuality.MEDIUM -> "Cân bằng"
                                        ExportQuality.COMPACT -> "Nhỏ gọn"
                                    }
                                )
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Default OCR Mode
                Text("Ngôn ngữ OCR mặc định", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OcrLanguageMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.defaultOcrMode == mode,
                            onClick = { settingsRepository.update { it.copy(defaultOcrMode = mode) } },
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

                Spacer(Modifier.height(10.dp))

                // Theme Mode
                Text("Giao diện ứng dụng", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { settingsRepository.update { it.copy(themeMode = mode) } },
                            label = { Text(mode.displayNameVi) }
                        )
                    }
                }
            }

            // =========================================================================
            // 4. AUTHOR INFORMATION FROM cuongpbm.com
            // =========================================================================
            AuthorInfoCard(
                onOpenUrl = { url -> openExternalUrl(context, url) }
            )

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showAppsScriptGuide) {
        AlertDialog(
            onDismissRequest = { showAppsScriptGuide = false },
            title = { Text("Tải ngầm lên Google Drive (Apps Script)", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "1. Truy cập script.google.com → Dự án mới.\n" +
                            "2. Dán đoạn mã bên dưới vào trình soạn thảo.\n" +
                            "3. Chọn Triển khai (Deploy) → Triển khai mới → Loại: Ứng dụng web (Web app) → Quyền truy cập: Bất kỳ ai (Anyone).\n" +
                            "4. Sao chép URL kết thúc bằng /exec dán vào ô URL trong cài đặt.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = GoogleDriveUploader.APPS_SCRIPT_TEMPLATE,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        ShareHelper.copyToClipboard(
                            context,
                            "DocScanPro Drive Apps Script",
                            GoogleDriveUploader.APPS_SCRIPT_TEMPLATE
                        )
                        Toast.makeText(context, "Đã sao chép mã Google Apps Script", Toast.LENGTH_SHORT).show()
                        showAppsScriptGuide = false
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Sao chép mã", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAppsScriptGuide = false }) { Text("Đóng") }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Author profile card faithfully reflecting official information from https://cuongpbm.com
 */
@Composable
private fun AuthorInfoCard(
    onOpenUrl: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0E111B)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Signature cuongpbm.com "C" gradient avatar badge
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF6366F1), Color(0xFF34D399))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "C",
                        color = Color(0xFF07080D),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Surface(
                        color = Color.White.copy(alpha = 0.09f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34D399))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "CườngPBM · Phiên Bản Mới",
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "Nguyễn Mạnh Cường",
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Người làm nội dung · Chia sẻ sách & công nghệ",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Xin chào, mình là Cường. Mình làm nội dung chia sẻ sách và kiến thức trên YouTube, TikTok, và thỉnh thoảng viết vài phần mềm nhỏ để chia sẻ miễn phí.",
                color = Color(0xFFCBD5E1),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp)
            )

            Spacer(Modifier.height(14.dp))

            // Official cuongpbm.com channels & links
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AuthorLinkRow(
                    icon = Icons.Default.Language,
                    iconTint = Color(0xFF818CF8),
                    title = "Website chính thức",
                    subtitle = "cuongpbm.com",
                    onClick = { onOpenUrl("https://cuongpbm.com") }
                )
                AuthorLinkRow(
                    icon = Icons.Default.PlayCircle,
                    iconTint = Color(0xFFF87171),
                    title = "YouTube · Mỗi ngày một cuốn sách",
                    subtitle = "Chia sẻ và review sách hay mỗi ngày",
                    onClick = { onOpenUrl("https://www.youtube.com/@moingaymotcuonsach-s9v") }
                )
                AuthorLinkRow(
                    icon = Icons.Default.SmartDisplay,
                    iconTint = Color(0xFF22D3EE),
                    title = "TikTok · @cuongpbm",
                    subtitle = "Video ngắn về sách, công nghệ & làm phần mềm",
                    onClick = { onOpenUrl("https://tiktok.com/@cuongpbm") }
                )
                AuthorLinkRow(
                    icon = Icons.Default.Code,
                    iconTint = Color(0xFFE2E8F0),
                    title = "GitHub · Phần mềm miễn phí",
                    subtitle = "github.com/cuongnm221094-a11y",
                    onClick = { onOpenUrl("https://github.com/cuongnm221094-a11y") }
                )
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "© 2026 Nguyễn Mạnh Cường · CườngPBM",
                    color = Color(0xFF64748B),
                    fontSize = 11.sp
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    color = Color(0xFF818CF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AuthorLinkRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.05f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Mở liên kết",
                tint = Color(0xFF64748B),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Không thể mở liên kết: $url", Toast.LENGTH_SHORT).show()
    }
}
