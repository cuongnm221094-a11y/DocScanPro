package com.docscan.pro.data

import android.content.Context
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.PdfExportEngine
import com.docscan.pro.pdf.PdfPageSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppThemeMode(val displayNameVi: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Giao diện Sáng"),
    DARK("Giao diện Tối");

    companion object {
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class FileNameDateFormat(val displayNameVi: String, val pattern: String?) {
    DD_MM_YYYY_HH_MM("Ngày-Tháng-Năm Giờ.Phút", "dd-MM-yyyy HH.mm"),
    YYYY_MM_DD_HH_MM("Năm-Tháng-Ngày Giờ.Phút", "yyyy-MM-dd HH.mm"),
    YYYYMMDD_HHMMSS("NămThángNgày_GiờPhútGiây", "yyyyMMdd_HHmmss"),
    YYYY_MM_DD_ONLY("Chỉ Năm-Tháng-Ngày", "yyyy-MM-dd"),
    COUNTER_ONLY("Đánh số thứ tự (001, 002...)", null);

    companion object {
        fun fromName(name: String?): FileNameDateFormat =
            entries.firstOrNull { it.name == name } ?: DD_MM_YYYY_HH_MM
    }
}

enum class FileNameSeparator(val displayNameVi: String, val symbol: String) {
    SPACE("Dấu cách", " "),
    UNDERSCORE("Gạch dưới (_)", "_"),
    DASH("Gạch ngang (-)", "-");

    companion object {
        fun fromName(name: String?): FileNameSeparator =
            entries.firstOrNull { it.name == name } ?: SPACE
    }
}

enum class DriveUploadMethod(val displayNameVi: String, val descriptionVi: String) {
    GOOGLE_DRIVE_APP(
        "Mở ứng dụng Google Drive (Khuyên dùng)",
        "Tự động mở hộp thoại \"Lưu vào Drive\" ngay sau khi tạo PDF, không cần cấu hình phức tạp."
    ),
    APPS_SCRIPT_WEBHOOK(
        "Tải ngầm tự động qua Apps Script",
        "Tự động tải thẳng PDF lên thư mục Google Drive của bạn ở chế độ nền không cần bấm thêm."
    );

    companion object {
        fun fromName(name: String?): DriveUploadMethod =
            entries.firstOrNull { it.name == name } ?: GOOGLE_DRIVE_APP
    }
}

data class AppSettings(
    // Basic scanning & app behavior
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val launchToCamera: Boolean = true,
    val defaultUseNativeCamera: Boolean = false,
    val defaultFilter: ScanFilter = ScanFilter.AUTO_COLOR,
    val defaultAutoCapture: Boolean = false,
    val defaultShowGrid: Boolean = false,
    val defaultPageSize: PdfPageSize = PdfPageSize.A4,
    val defaultQuality: ExportQuality = ExportQuality.HIGH,
    val defaultOcrMode: OcrLanguageMode = OcrLanguageMode.VIETNAMESE_ENGLISH,

    // Default filename pattern
    val fileNamePrefix: String = "Scan",
    val fileNameDateFormat: FileNameDateFormat = FileNameDateFormat.DD_MM_YYYY_HH_MM,
    val fileNameSeparator: FileNameSeparator = FileNameSeparator.SPACE,
    val nextFileCounter: Int = 1,

    // Default upload to Google Drive
    val autoUploadToGoogleDrive: Boolean = false,
    val driveUploadMethod: DriveUploadMethod = DriveUploadMethod.GOOGLE_DRIVE_APP,
    val driveWebhookUrl: String = "",
    val driveFolderName: String = "DocScanPro"
) {
    fun previewFileName(now: Date = Date()): String =
        formatDocumentTitle(this, now) + ".pdf"

    companion object {
        fun formatDocumentTitle(settings: AppSettings, now: Date = Date()): String {
            val cleanPrefix = PdfExportEngine.sanitizeFileName(settings.fileNamePrefix)
                .ifBlank { "Scan" }
            val sep = settings.fileNameSeparator.symbol
            val suffix = if (settings.fileNameDateFormat == FileNameDateFormat.COUNTER_ONLY) {
                String.format(Locale.US, "%03d", settings.nextFileCounter.coerceAtLeast(1))
            } else {
                val pattern = settings.fileNameDateFormat.pattern ?: "dd-MM-yyyy HH.mm"
                val rawDate = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
                if (sep != " ") rawDate.replace(" ", sep) else rawDate
            }
            return "$cleanPrefix$sep$suffix"
        }
    }
}

/**
 * SharedPreferences-backed reactive settings repository for DocScan Pro.
 */
class AppSettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(loadFromPrefs())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings
        get() = _settings.value

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        saveToPrefs(next)
    }

    /**
     * Builds the next default scan document title according to the user's filename settings,
     * incrementing the sequential counter when using `COUNTER_ONLY`.
     */
    @Synchronized
    fun generateNextDocumentTitle(now: Date = Date()): String {
        val snap = _settings.value
        val title = AppSettings.formatDocumentTitle(snap, now)
        if (snap.fileNameDateFormat == FileNameDateFormat.COUNTER_ONLY) {
            update { it.copy(nextFileCounter = it.nextFileCounter + 1) }
        }
        return title
    }

    private fun loadFromPrefs(): AppSettings {
        return AppSettings(
            themeMode = AppThemeMode.fromName(prefs.getString(KEY_THEME, null)),
            launchToCamera = prefs.getBoolean(KEY_LAUNCH_CAMERA, true),
            defaultUseNativeCamera = prefs.getBoolean(KEY_NATIVE_CAMERA, false),
            defaultFilter = ScanFilter.fromNameOrDefault(prefs.getString(KEY_FILTER, null)),
            defaultAutoCapture = prefs.getBoolean(KEY_AUTO_CAPTURE, false),
            defaultShowGrid = prefs.getBoolean(KEY_SHOW_GRID, false),
            defaultPageSize = PdfPageSize.entries.firstOrNull {
                it.name == prefs.getString(KEY_PAGE_SIZE, null)
            } ?: PdfPageSize.A4,
            defaultQuality = ExportQuality.entries.firstOrNull {
                it.name == prefs.getString(KEY_QUALITY, null)
            } ?: ExportQuality.HIGH,
            defaultOcrMode = OcrLanguageMode.entries.firstOrNull {
                it.name == prefs.getString(KEY_OCR_MODE, null)
            } ?: OcrLanguageMode.VIETNAMESE_ENGLISH,
            fileNamePrefix = prefs.getString(KEY_PREFIX, "Scan") ?: "Scan",
            fileNameDateFormat = FileNameDateFormat.fromName(prefs.getString(KEY_DATE_FORMAT, null)),
            fileNameSeparator = FileNameSeparator.fromName(prefs.getString(KEY_SEPARATOR, null)),
            nextFileCounter = prefs.getInt(KEY_COUNTER, 1).coerceAtLeast(1),
            autoUploadToGoogleDrive = prefs.getBoolean(KEY_AUTO_DRIVE, false),
            driveUploadMethod = DriveUploadMethod.fromName(prefs.getString(KEY_DRIVE_METHOD, null)),
            driveWebhookUrl = prefs.getString(KEY_DRIVE_WEBHOOK, "") ?: "",
            driveFolderName = prefs.getString(KEY_DRIVE_FOLDER, "DocScanPro") ?: "DocScanPro"
        )
    }

    private fun saveToPrefs(s: AppSettings) {
        prefs.edit()
            .putString(KEY_THEME, s.themeMode.name)
            .putBoolean(KEY_LAUNCH_CAMERA, s.launchToCamera)
            .putBoolean(KEY_NATIVE_CAMERA, s.defaultUseNativeCamera)
            .putString(KEY_FILTER, s.defaultFilter.name)
            .putBoolean(KEY_AUTO_CAPTURE, s.defaultAutoCapture)
            .putBoolean(KEY_SHOW_GRID, s.defaultShowGrid)
            .putString(KEY_PAGE_SIZE, s.defaultPageSize.name)
            .putString(KEY_QUALITY, s.defaultQuality.name)
            .putString(KEY_OCR_MODE, s.defaultOcrMode.name)
            .putString(KEY_PREFIX, s.fileNamePrefix)
            .putString(KEY_DATE_FORMAT, s.fileNameDateFormat.name)
            .putString(KEY_SEPARATOR, s.fileNameSeparator.name)
            .putInt(KEY_COUNTER, s.nextFileCounter)
            .putBoolean(KEY_AUTO_DRIVE, s.autoUploadToGoogleDrive)
            .putString(KEY_DRIVE_METHOD, s.driveUploadMethod.name)
            .putString(KEY_DRIVE_WEBHOOK, s.driveWebhookUrl)
            .putString(KEY_DRIVE_FOLDER, s.driveFolderName)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "docscan_pro_settings"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LAUNCH_CAMERA = "launch_to_camera"
        private const val KEY_NATIVE_CAMERA = "default_native_camera"
        private const val KEY_FILTER = "default_filter"
        private const val KEY_AUTO_CAPTURE = "default_auto_capture"
        private const val KEY_SHOW_GRID = "default_show_grid"
        private const val KEY_PAGE_SIZE = "default_page_size"
        private const val KEY_QUALITY = "default_quality"
        private const val KEY_OCR_MODE = "default_ocr_mode"
        private const val KEY_PREFIX = "filename_prefix"
        private const val KEY_DATE_FORMAT = "filename_date_format"
        private const val KEY_SEPARATOR = "filename_separator"
        private const val KEY_COUNTER = "filename_counter"
        private const val KEY_AUTO_DRIVE = "auto_upload_google_drive"
        private const val KEY_DRIVE_METHOD = "drive_upload_method"
        private const val KEY_DRIVE_WEBHOOK = "drive_webhook_url"
        private const val KEY_DRIVE_FOLDER = "drive_folder_name"
    }
}
