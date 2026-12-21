package com.docscan.pro.pdf

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Base64
import androidx.core.content.FileProvider
import com.docscan.pro.data.AppSettings
import com.docscan.pro.data.DriveUploadMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Handles uploading scanned PDF files to Google Drive via two seamless mechanisms:
 * 1. Direct Google Drive Android App (`com.google.android.apps.docs`) "Save to Drive" intent —
 *    zero OAuth configuration needed, works reliably with every Gmail & Workspace account.
 * 2. Optional silent background upload via the user's personal Google Apps Script Web App URL —
 *    uploads directly into a chosen Drive folder with zero extra taps.
 */
object GoogleDriveUploader {

    private const val GOOGLE_DRIVE_PACKAGE = "com.google.android.apps.docs"

    data class UploadResult(
        val success: Boolean,
        val message: String,
        val openedDriveApp: Boolean = false
    )

    fun isGoogleDriveInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(GOOGLE_DRIVE_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            true
        }.getOrElse {
            @Suppress("DEPRECATION")
            runCatching {
                context.packageManager.getPackageInfo(GOOGLE_DRIVE_PACKAGE, 0)
                true
            }.getOrDefault(false)
        }
    }

    /**
     * Opens the official Google Drive Android app directly to its "Save to Drive" screen
     * pre-populated with [pdfFile]. Gracefully falls back to Android ShareSheet if Drive isn't installed.
     */
    fun launchSaveToGoogleDriveApp(context: Context, pdfFile: File, title: String): Boolean {
        if (!pdfFile.exists()) return false
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val displayTitle = if (title.endsWith(".pdf", ignoreCase = true)) title else "$title.pdf"

        if (isGoogleDriveInstalled(context)) {
            val driveIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                setPackage(GOOGLE_DRIVE_PACKAGE)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, displayTitle)
                putExtra(Intent.EXTRA_TITLE, displayTitle)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri(displayTitle, uri)
            }
            val started = runCatching {
                context.startActivity(driveIntent)
                true
            }.getOrDefault(false)
            if (started) return true
        }

        // Fallback to system ShareSheet so the user can still choose Google Drive
        ShareHelper.sharePdf(context, pdfFile, title)
        return false
    }

    /**
     * Dispatches auto-upload according to [settings].
     * - In `APPS_SCRIPT_WEBHOOK` mode (with valid https URL): uploads silently over HTTPS in background.
     * - Otherwise: launches Google Drive app directly on the main flow.
     */
    suspend fun executeConfiguredDriveUpload(
        context: Context,
        pdfFile: File,
        title: String,
        settings: AppSettings
    ): UploadResult {
        val cleanUrl = settings.driveWebhookUrl.trim()
        if (settings.driveUploadMethod == DriveUploadMethod.APPS_SCRIPT_WEBHOOK &&
            cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return uploadViaAppsScriptWebhook(
                pdfFile = pdfFile,
                fileName = if (title.endsWith(".pdf", ignoreCase = true)) title else "$title.pdf",
                folderName = settings.driveFolderName.trim().ifBlank { "DocScanPro" },
                webhookUrl = cleanUrl
            )
        }

        val direct = withContext(Dispatchers.Main) {
            launchSaveToGoogleDriveApp(context, pdfFile, title)
        }
        return UploadResult(
            success = true,
            message = if (direct) "Đã mở Google Drive để lưu PDF" else "Đã mở menu chia sẻ lên Google Drive",
            openedDriveApp = true
        )
    }

    /**
     * Uploads [pdfFile] silently to a user's personal Google Apps Script Web App endpoint.
     */
    suspend fun uploadViaAppsScriptWebhook(
        pdfFile: File,
        fileName: String,
        folderName: String,
        webhookUrl: String
    ): UploadResult = withContext(Dispatchers.IO) {
        if (!webhookUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext UploadResult(false, "URL Apps Script phải bắt đầu bằng https://")
        }
        runCatching {
            val rawBytes = pdfFile.readBytes()
            val base64Data = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
            val payload = JSONObject().apply {
                put("fileName", fileName)
                put("folderName", folderName)
                put("mimeType", "application/pdf")
                put("data", base64Data)
            }.toString()

            val conn = (URL(webhookUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            conn.outputStream.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val body = runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
            }.getOrDefault("")
            conn.disconnect()

            if (code in 200..299) {
                UploadResult(true, "Đã tự động tải \"$fileName\" lên Google Drive ($folderName)")
            } else {
                UploadResult(false, "Google Drive trả về mã lỗi HTTP $code ${body.take(80)}")
            }
        }.getOrElse { err ->
            UploadResult(false, "Không thể tải lên Google Drive: ${err.message}")
        }
    }

    /**
     * Minimal ready-to-copy Google Apps Script users can deploy in 30 seconds for 100% zero-tap background Drive sync.
     */
    const val APPS_SCRIPT_TEMPLATE: String = """function doPost(e) {
  var body = JSON.parse(e.postData.contents);
  var folderName = body.folderName || "DocScanPro";
  var folders = DriveApp.getFoldersByName(folderName);
  var folder = folders.hasNext() ? folders.next() : DriveApp.createFolder(folderName);
  var bytes = Utilities.base64Decode(body.data);
  var blob = Utilities.newBlob(bytes, body.mimeType || "application/pdf", body.fileName || "Scan.pdf");
  var file = folder.createFile(blob);
  return ContentService
    .createTextOutput(JSON.stringify({ ok: true, id: file.getId(), url: file.getUrl() }))
    .setMimeType(ContentService.MimeType.JSON);
}"""
}
