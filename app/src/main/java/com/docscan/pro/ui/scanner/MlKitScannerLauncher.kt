package com.docscan.pro.ui.scanner

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/**
 * Composable helper launching Google's native ML Kit AI Document Scanner (`SCANNER_MODE_FULL`):
 * - Uses Google's device-calibrated camera pipeline (same engine as Google Drive Scan)
 * - AI edge detection, perspective dewarp, shadow/finger/stain cleanup, and crisp multi-page scanning
 * - Gracefully invokes [onUnavailable] so the caller can fall back to the built-in CameraX Pro scanner
 *   on devices without Google Play Services.
 */
@Composable
fun rememberMlKitScannerLauncher(
    onPagesScanned: (List<Uri>) -> Unit,
    onUnavailable: (Throwable) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scanner = remember {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val uris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) {
                onPagesScanned(uris)
            }
        }
    }

    return remember(context, scanner) {
        {
            val activity = context.findActivity()
            if (activity == null) {
                onUnavailable(IllegalStateException("Không tìm thấy Activity để mở máy quét AI"))
            } else {
                scanner.getStartScanIntent(activity)
                    .addOnSuccessListener { intentSender ->
                        intentSenderLauncher.launch(
                            IntentSenderRequest.Builder(intentSender).build()
                        )
                    }
                    .addOnFailureListener { err ->
                        onUnavailable(err)
                    }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
