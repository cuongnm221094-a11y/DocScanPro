package com.docscan.pro

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.docscan.pro.data.AppSettings
import com.docscan.pro.data.AppSettingsRepository
import com.docscan.pro.data.AppThemeMode
import com.docscan.pro.data.DriveUploadMethod
import com.docscan.pro.data.FileNameDateFormat
import com.docscan.pro.data.FileNameSeparator
import com.docscan.pro.data.PendingCaptureInput
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.PdfPageSize
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSettingsTest {

    @Test
    fun formatsFileNameAcrossSeparatorsDateFormatsAndCounters() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 20, 9, 5, 42)
        }
        val fixedDate = cal.time

        val defaultFormatted = AppSettings.formatDocumentTitle(
            AppSettings(
                fileNamePrefix = "HopDong",
                fileNameDateFormat = FileNameDateFormat.DD_MM_YYYY_HH_MM,
                fileNameSeparator = FileNameSeparator.SPACE
            ),
            now = fixedDate
        )
        assertEquals("HopDong 20-12-2026 09.05", defaultFormatted)

        val underscoreFormatted = AppSettings.formatDocumentTitle(
            AppSettings(
                fileNamePrefix = "HoaDon",
                fileNameDateFormat = FileNameDateFormat.YYYY_MM_DD_HH_MM,
                fileNameSeparator = FileNameSeparator.UNDERSCORE
            ),
            now = fixedDate
        )
        assertEquals("HoaDon_2026-12-20_09.05", underscoreFormatted)

        val dashDateOnly = AppSettings.formatDocumentTitle(
            AppSettings(
                fileNamePrefix = "TaiLieu/2026*",
                fileNameDateFormat = FileNameDateFormat.YYYY_MM_DD_ONLY,
                fileNameSeparator = FileNameSeparator.DASH
            ),
            now = fixedDate
        )
        assertEquals("TaiLieu_2026_-2026-12-20", dashDateOnly)

        val counterPreview = AppSettings(
            fileNamePrefix = "BienLai",
            fileNameDateFormat = FileNameDateFormat.COUNTER_ONLY,
            fileNameSeparator = FileNameSeparator.UNDERSCORE,
            nextFileCounter = 7
        ).previewFileName(fixedDate)
        assertEquals("BienLai_007.pdf", counterPreview)
    }

    @Test
    fun persistsAllSettingsAndIncrementsSequentialCounterAcrossInstances() {
        val app = ApplicationProvider.getApplicationContext<DocScanApp>()
        val repo1 = AppSettingsRepository(app)

        repo1.update {
            it.copy(
                themeMode = AppThemeMode.DARK,
                launchToCamera = false,
                defaultUseNativeCamera = true,
                defaultFilter = ScanFilter.LIGHT_COLOR,
                defaultAutoCapture = true,
                defaultShowGrid = true,
                defaultPageSize = PdfPageSize.LETTER,
                defaultQuality = ExportQuality.MEDIUM,
                defaultOcrMode = OcrLanguageMode.FAST_LATIN,
                fileNamePrefix = "KeToan",
                fileNameDateFormat = FileNameDateFormat.COUNTER_ONLY,
                fileNameSeparator = FileNameSeparator.DASH,
                nextFileCounter = 1,
                autoUploadToGoogleDrive = true,
                driveUploadMethod = DriveUploadMethod.APPS_SCRIPT_WEBHOOK,
                driveWebhookUrl = "https://script.google.com/macros/s/demo/exec",
                driveFolderName = "HoaDon2026"
            )
        }

        assertEquals("KeToan-001", repo1.generateNextDocumentTitle())
        assertEquals("KeToan-002", repo1.generateNextDocumentTitle())

        // Fresh repository instance reading from SharedPreferences must preserve all values & counter
        val repo2 = AppSettingsRepository(app)
        val loaded = repo2.current
        assertEquals(AppThemeMode.DARK, loaded.themeMode)
        assertEquals(false, loaded.launchToCamera)
        assertEquals(true, loaded.defaultUseNativeCamera)
        assertEquals(ScanFilter.LIGHT_COLOR, loaded.defaultFilter)
        assertEquals(true, loaded.defaultAutoCapture)
        assertEquals(true, loaded.defaultShowGrid)
        assertEquals(PdfPageSize.LETTER, loaded.defaultPageSize)
        assertEquals(ExportQuality.MEDIUM, loaded.defaultQuality)
        assertEquals(OcrLanguageMode.FAST_LATIN, loaded.defaultOcrMode)
        assertEquals("KeToan", loaded.fileNamePrefix)
        assertEquals(FileNameDateFormat.COUNTER_ONLY, loaded.fileNameDateFormat)
        assertEquals(FileNameSeparator.DASH, loaded.fileNameSeparator)
        assertEquals(3, loaded.nextFileCounter)
        assertEquals(true, loaded.autoUploadToGoogleDrive)
        assertEquals(DriveUploadMethod.APPS_SCRIPT_WEBHOOK, loaded.driveUploadMethod)
        assertEquals("https://script.google.com/macros/s/demo/exec", loaded.driveWebhookUrl)
        assertEquals("HoaDon2026", loaded.driveFolderName)
        assertEquals("KeToan-003", repo2.generateNextDocumentTitle())
    }

    @Test
    fun repositoryUsesConfiguredDefaultFileNameForNewScans() = runTest {
        val app = ApplicationProvider.getApplicationContext<DocScanApp>()
        app.settingsRepository.update {
            it.copy(
                fileNamePrefix = "HoSo",
                fileNameDateFormat = FileNameDateFormat.COUNTER_ONLY,
                fileNameSeparator = FileNameSeparator.UNDERSCORE,
                nextFileCounter = 12,
                defaultPageSize = PdfPageSize.A4,
                defaultQuality = ExportQuality.HIGH
            )
        }

        val tempDir = File(app.cacheDir, "settings_scan_test").apply { mkdirs() }
        val pageFile = File(tempDir, "sample.jpg")
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        FileOutputStream(pageFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()

        val docId = app.repository.saveCapturedPages(
            captures = listOf(
                PendingCaptureInput(
                    sourceFile = pageFile,
                    detectedQuad = DocumentQuad.FULL_IMAGE,
                    filter = ScanFilter.AUTO_COLOR
                )
            ),
            customTitle = null
        )

        val saved = app.repository.getDocument(docId)
        assertTrue(saved != null)
        assertEquals("HoSo_012", saved!!.document.title)
        val pdfFile = File(saved.document.pdfPath!!)
        assertTrue("PDF should exist on disk", pdfFile.exists())
        assertEquals("HoSo_012.pdf", pdfFile.name)
        assertEquals(13, app.settingsRepository.current.nextFileCounter)
    }
}
