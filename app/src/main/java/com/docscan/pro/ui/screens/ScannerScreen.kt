package com.docscan.pro.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.PendingCaptureInput
import com.docscan.pro.imaging.DocumentEdgeDetector
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.QuadSmoother
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.pdf.GoogleDriveUploader
import com.docscan.pro.ui.components.QuickCaptureReviewOverlay
import com.docscan.pro.ui.theme.AdobeBlue
import com.docscan.pro.ui.theme.ScanCyan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private enum class ScannerLightMode(val labelVi: String) {
    AUTO("Flash tự động"),
    ON("Flash bật"),
    TORCH("Đèn chiếu sáng"),
    OFF("Tắt đèn")
}

private enum class CaptureEngineMode(val labelVi: String) {
    IN_APP_PRO("Quét trực tiếp"),
    NATIVE_CAMERA("Camera gốc máy")
}

private data class ReviewCandidate(
    val photoFile: File,
    val detectedQuad: DocumentQuad?,
    val fromNativeCamera: Boolean
)

/**
 * Adobe Scan-style Full-Screen Scanner:
 * - Launches directly into camera on app start (with 1-tap `Thư viện` button in top-left).
 * - Uses a **2-stream CameraX pipeline (`Preview` + `ImageCapture` ONLY, no 3rd YUV ImageAnalysis stream)**
 *   so mid/high-end Android phones keep OEM Vendor **AUTO / HDR Multi-Frame ISP** active at full 12MP+ quality!
 * - Samples lightweight preview frames off the UI bitmap at 220ms intervals for live blue edge detection
 *   without touching Camera2 hardware surface budgets.
 * - Includes 1-tap **`Camera gốc máy`** mode launching the phone's actual Stock Camera app (`ACTION_IMAGE_CAPTURE`)
 *   for 100% identical stock-camera quality (50MP/HDR/Macro/Telephoto), flowing straight into our instant
 *   Adobe Scan 4-corner loupe review & filter screen (`QuickCaptureReviewOverlay`)!
 */
@Composable
fun ScannerScreen(
    repository: DocumentRepository,
    isStartScreen: Boolean = false,
    appendToDocumentId: Long? = null,
    folderId: Long? = null,
    startInNativeCamera: Boolean = false,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onClose: () -> Unit,
    onCompleted: (documentId: Long) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val savedDocs by repository.observeAllDocuments().collectAsState(initial = emptyList())
    val appSettings by repository.settingsRepository.settings.collectAsState()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var captureMode by remember {
        mutableStateOf(
            if (startInNativeCamera) CaptureEngineMode.NATIVE_CAMERA else CaptureEngineMode.IN_APP_PRO
        )
    }
    var isBatchMode by remember { mutableStateOf(false) }
    var lightMode by remember { mutableStateOf(ScannerLightMode.AUTO) }
    var showGrid by remember { mutableStateOf(appSettings.defaultShowGrid) }
    var autoCaptureEnabled by remember { mutableStateOf(appSettings.defaultAutoCapture) }
    var defaultFilter by remember { mutableStateOf(appSettings.defaultFilter) }
    var vendorIspLabel by remember { mutableStateOf<String?>(null) }

    var currentZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var exposureIndex by remember { mutableIntStateOf(0) }
    var exposureRange by remember { mutableStateOf(0..0) }

    var liveQuad by remember { mutableStateOf<DocumentQuad?>(null) }
    var stabilityProgress by remember { mutableFloatStateOf(0f) }
    var shutterFlash by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var isProcessingBatch by remember { mutableStateOf(false) }
    var processingLabel by remember { mutableStateOf("Đang tạo file PDF sắc nét...") }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }

    // Instant post-capture Adobe Scan review state + crash-safe draft session recovery
    var pendingReview by remember { mutableStateOf<ReviewCandidate?>(null) }
    val acceptedPages = remember { mutableStateListOf<PendingCaptureInput>() }
    val savedDraftCount by repository.draftManager.draftCount.collectAsState()
    var draftBannerDismissed by remember { mutableStateOf(false) }
    val smoother = remember { QuadSmoother() }
    val captureInFlight = remember { AtomicBoolean(false) }
    var lastAutoCaptureMs by remember { mutableStateOf(0L) }

    fun persistAcceptedDraftAsync() {
        val snapshot = acceptedPages.toList()
        scope.launch(Dispatchers.IO) {
            val durable = repository.draftManager.saveDraftPages(snapshot)
            withContext(Dispatchers.Main) {
                if (acceptedPages.size == durable.size) {
                    acceptedPages.clear()
                    acceptedPages.addAll(durable)
                }
            }
        }
    }

    // Native Stock Camera launcher (ACTION_IMAGE_CAPTURE -> full 12MP-50MP stock camera JPEG!)
    var pendingNativePhotoFile by remember { mutableStateOf<File?>(null) }
    val nativeCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingNativePhotoFile
        pendingNativePhotoFile = null
        if (success && file != null && file.exists() && file.length() > 0L) {
            if (isBatchMode) {
                acceptedPages.add(
                    PendingCaptureInput(
                        sourceFile = file,
                        detectedQuad = null,
                        filter = defaultFilter
                    )
                )
                persistAcceptedDraftAsync()
                Toast.makeText(
                    context,
                    "Hàng loạt: Đã lưu tạm trang ${acceptedPages.size} • Nhấn chụp tiếp hoặc Lưu PDF",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                pendingReview = ReviewCandidate(
                    photoFile = file,
                    detectedQuad = null,
                    fromNativeCamera = true
                )
            }
        } else {
            file?.delete()
        }
    }

    fun launchNativeStockCamera() {
        runCatching {
            val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
            val photoFile = File(captureDir, "native_${UUID.randomUUID()}.jpg")
            pendingNativePhotoFile = photoFile
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile
            )
            nativeCameraLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(
                context,
                "Không mở được Camera mặc định: ${it.message}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    LaunchedEffect(startInNativeCamera) {
        if (startInNativeCamera) {
            delay(180)
            launchNativeStockCamera()
        }
    }

    // 2-stream high-resolution 4:3 ImageCapture (NO 3rd YUV stream -> preserves OEM HDR/Auto Multi-Frame ISP!)
    val imageCapture = remember {
        val captureResSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
            .build()

        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(97)
            .setResolutionSelector(captureResSelector)
            .setFlashMode(ImageCapture.FLASH_MODE_AUTO)
            .build()
    }

    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    // Apply flash / torch mode
    LaunchedEffect(lightMode, cameraRef) {
        val cam = cameraRef ?: return@LaunchedEffect
        val hasFlash = cam.cameraInfo.hasFlashUnit()
        when (lightMode) {
            ScannerLightMode.TORCH -> {
                imageCapture.flashMode = ImageCapture.FLASH_MODE_OFF
                if (hasFlash) cam.cameraControl.enableTorch(true)
            }
            ScannerLightMode.ON -> {
                if (hasFlash) cam.cameraControl.enableTorch(false)
                imageCapture.flashMode = ImageCapture.FLASH_MODE_ON
            }
            ScannerLightMode.AUTO -> {
                if (hasFlash) cam.cameraControl.enableTorch(false)
                imageCapture.flashMode = ImageCapture.FLASH_MODE_AUTO
            }
            ScannerLightMode.OFF -> {
                if (hasFlash) cam.cameraControl.enableTorch(false)
                imageCapture.flashMode = ImageCapture.FLASH_MODE_OFF
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraRef?.cameraControl?.enableTorch(false) }
        }
    }

    fun applyZoom(ratio: Float) {
        val cam = cameraRef ?: return
        val clamped = ratio.coerceIn(minZoom, maxZoom)
        currentZoom = clamped
        cam.cameraControl.setZoomRatio(clamped)
    }

    fun triggerInAppCapture(quadSnapshot: DocumentQuad?) {
        if (!captureInFlight.compareAndSet(false, true)) return
        isCapturing = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
        val photoFile = File(captureDir, "scan_${UUID.randomUUID()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    shutterFlash = true
                    smoother.reset()
                    stabilityProgress = 0f
                    lastAutoCaptureMs = SystemClock.elapsedRealtime()
                    isCapturing = false
                    captureInFlight.set(false)
                    scope.launch {
                        delay(100)
                        shutterFlash = false
                        if (isBatchMode) {
                            acceptedPages.add(
                                PendingCaptureInput(
                                    sourceFile = photoFile,
                                    detectedQuad = null,
                                    filter = defaultFilter
                                )
                            )
                            persistAcceptedDraftAsync()
                            Toast.makeText(
                                context,
                                "Hàng loạt: Đã chụp trang ${acceptedPages.size}",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            // Always run fresh AI corner detection directly on the saved full-res photo
                            pendingReview = ReviewCandidate(
                                photoFile = photoFile,
                                detectedQuad = quadSnapshot,
                                fromNativeCamera = false
                            )
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                    shutterFlash = false
                    captureInFlight.set(false)
                    Toast.makeText(
                        context,
                        "Lỗi chụp ảnh: ${exception.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    // Lightweight live edge detection via PreviewView.bitmap (ZERO 3rd Camera2 YUV stream!)
    LaunchedEffect(hasCameraPermission, pendingReview, isProcessingBatch, captureMode, autoCaptureEnabled) {
        if (!hasCameraPermission || pendingReview != null || isProcessingBatch ||
            captureMode != CaptureEngineMode.IN_APP_PRO
        ) {
            liveQuad = null
            stabilityProgress = 0f
            return@LaunchedEffect
        }
        while (isActive) {
            delay(220)
            if (captureInFlight.get() || pendingReview != null) continue
            val pv = previewViewRef ?: continue
            val frameBmp = runCatching { pv.bitmap }.getOrNull() ?: continue
            val detected = withContext(Dispatchers.Default) {
                try {
                    DocumentEdgeDetector.detectFromBitmap(frameBmp, allowFallback = false)
                } finally {
                    frameBmp.recycle()
                }
            }
            val now = SystemClock.elapsedRealtime()
            val validQuad = detected?.takeIf { !it.isFallback && it.confidence >= 0.44f }?.quad
            val liveState = smoother.update(validQuad, now)
            liveQuad = liveState.quad
            stabilityProgress = if (autoCaptureEnabled) liveState.stabilityProgress else 0f

            if (autoCaptureEnabled && liveState.shouldAutoCapture && liveState.quad != null &&
                (now - lastAutoCaptureMs > 2400L)
            ) {
                triggerInAppCapture(liveState.quad)
            }
        }
    }

    suspend fun maybeAutoUploadDrive(docId: Long) {
        val currentSettings = repository.settingsRepository.current
        if (!currentSettings.autoUploadToGoogleDrive) return
        val doc = repository.getDocument(docId) ?: return
        val pdfFile = repository.ensureDocumentPdfReady(docId) ?: return
        processingLabel = "Đang tải PDF lên Google Drive..."
        val result = GoogleDriveUploader.executeConfiguredDriveUpload(
            context = context,
            pdfFile = pdfFile,
            title = doc.document.title,
            settings = currentSettings
        )
        Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
    }

    fun saveAllPagesAsPdf(pagesToSave: List<PendingCaptureInput>) {
        if (pagesToSave.isEmpty() || isProcessingBatch) return
        scope.launch {
            isProcessingBatch = true
            processingLabel = "Đang xử lý ${pagesToSave.size} trang & lưu file PDF..."
            try {
                runCatching { cameraRef?.cameraControl?.enableTorch(false) }
                val docId = repository.saveCapturedPages(
                    captures = pagesToSave,
                    existingDocumentId = appendToDocumentId,
                    folderId = folderId
                )
                acceptedPages.clear()
                withContext(Dispatchers.IO) { repository.draftManager.clearDraft() }
                Toast.makeText(
                    context,
                    "Đã lưu file PDF trong Downloads/DocScanPro",
                    Toast.LENGTH_SHORT
                ).show()
                maybeAutoUploadDrive(docId)
                onCompleted(docId)
            } catch (t: Throwable) {
                Toast.makeText(context, "Lỗi tạo PDF: ${t.message}", Toast.LENGTH_LONG).show()
                isProcessingBatch = false
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.size == 1) {
            scope.launch {
                val captureDir = File(context.cacheDir, "captures").apply { mkdirs() }
                val tmp = File(captureDir, "gal_${UUID.randomUUID()}.jpg")
                val ok = withContext(Dispatchers.IO) {
                    com.docscan.pro.imaging.PerspectiveTransformer.importUriToJpeg(context, uris.first(), tmp)
                }
                if (ok) {
                    pendingReview = ReviewCandidate(
                        photoFile = tmp,
                        detectedQuad = null,
                        fromNativeCamera = false
                    )
                } else {
                    Toast.makeText(context, "Không đọc được ảnh đã chọn", Toast.LENGTH_SHORT).show()
                }
            }
        } else if (uris.size > 1) {
            scope.launch {
                isProcessingBatch = true
                processingLabel = "Đang nhập ${uris.size} ảnh & tạo file PDF..."
                try {
                    val docId = repository.importGalleryUris(
                        uris = uris,
                        existingDocumentId = appendToDocumentId,
                        folderId = folderId,
                        defaultFilter = defaultFilter
                    )
                    if (docId != null) {
                        Toast.makeText(
                            context,
                            "Đã lưu PDF trong Downloads/DocScanPro",
                            Toast.LENGTH_SHORT
                        ).show()
                        maybeAutoUploadDrive(docId)
                        onCompleted(docId)
                    } else {
                        isProcessingBatch = false
                        Toast.makeText(context, "Không thể nhập ảnh", Toast.LENGTH_SHORT).show()
                    }
                } catch (t: Throwable) {
                    isProcessingBatch = false
                    Toast.makeText(context, "Lỗi nhập ảnh: ${t.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Show Adobe Scan Instant Review immediately after capturing a photo!
    val review = pendingReview
    if (review != null) {
        QuickCaptureReviewOverlay(
            photoFile = review.photoFile,
            initialQuad = review.detectedQuad,
            initialFilter = defaultFilter,
            pageNumber = acceptedPages.size + 1,
            onRetake = {
                val wasNative = review.fromNativeCamera
                review.photoFile.delete()
                pendingReview = null
                if (wasNative) {
                    launchNativeStockCamera()
                }
            },
            onKeepAndContinue = { input ->
                defaultFilter = input.filter
                acceptedPages.add(input)
                persistAcceptedDraftAsync()
                val wasNative = review.fromNativeCamera
                pendingReview = null
                Toast.makeText(
                    context,
                    "Đã giữ trang ${acceptedPages.size} • Quét tiếp trang ${acceptedPages.size + 1}",
                    Toast.LENGTH_SHORT
                ).show()
                if (wasNative) {
                    launchNativeStockCamera()
                }
            },
            onKeepAndSavePdf = { input ->
                defaultFilter = input.filter
                val finalBatch = acceptedPages.toList() + input
                pendingReview = null
                saveAllPagesAsPdf(finalBatch)
            }
        )
        return
    }

    // Camera Permission Screen (with direct access to Library or Stock Camera!)
    if (!hasCameraPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E1117))
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    tint = ScanCyan,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Cấp quyền Camera để quét ngay",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "DocScan Pro mở thẳng máy quét như Adobe Scan. Bạn cũng có thể mở Thư viện tài liệu hoặc dùng Camera mặc định của máy.",
                    color = Color.White.copy(alpha = 0.78f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cấp quyền Camera")
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { launchNativeStockCamera() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Camera gốc", color = Color.White)
                    }
                    OutlinedButton(
                        onClick = { if (isStartScreen) onOpenLibrary() else onClose() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Thư viện (${savedDocs.size})", color = Color.White)
                    }
                }
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Adobe Scan Clean Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0B0E14))
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Home/Library pill when launched as start screen, or Close when adding pages
                if (isStartScreen) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenLibrary() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.FolderCopy,
                                contentDescription = "Thư viện PDF",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Thư viện (${savedDocs.size})",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color.White)
                    }
                }

                // Right Controls: Flash/Torch, Grid, EV, Auto-Capture
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            lightMode = when (lightMode) {
                                ScannerLightMode.AUTO -> ScannerLightMode.ON
                                ScannerLightMode.ON -> ScannerLightMode.TORCH
                                ScannerLightMode.TORCH -> ScannerLightMode.OFF
                                ScannerLightMode.OFF -> ScannerLightMode.AUTO
                            }
                            Toast.makeText(context, lightMode.labelVi, Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(
                            imageVector = when (lightMode) {
                                ScannerLightMode.ON -> Icons.Default.FlashOn
                                ScannerLightMode.AUTO -> Icons.Default.FlashAuto
                                ScannerLightMode.TORCH -> Icons.Default.FlashlightOn
                                ScannerLightMode.OFF -> Icons.Default.FlashOff
                            },
                            contentDescription = lightMode.labelVi,
                            tint = when (lightMode) {
                                ScannerLightMode.ON, ScannerLightMode.TORCH -> Color(0xFFFACC15)
                                else -> Color.White
                            }
                        )
                    }

                    IconButton(onClick = { showGrid = !showGrid }) {
                        Icon(
                            imageVector = if (showGrid) Icons.Default.GridOn else Icons.Default.GridOff,
                            contentDescription = "Lưới căn chỉnh",
                            tint = if (showGrid) ScanCyan else Color.White
                        )
                    }

                    if (exposureRange.first < exposureRange.last) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    val step = ((exposureRange.last - exposureRange.first) / 6).coerceAtLeast(1)
                                    val next = when {
                                        exposureIndex < 0 -> 0
                                        exposureIndex == 0 -> (step * 2).coerceAtMost(exposureRange.last)
                                        else -> (-step * 2).coerceAtLeast(exposureRange.first)
                                    }
                                    exposureIndex = next
                                    cameraRef?.cameraControl?.setExposureCompensationIndex(next)
                                }
                        ) {
                            Text(
                                text = when {
                                    exposureIndex > 0 -> "EV+"
                                    exposureIndex < 0 -> "EV-"
                                    else -> "EV"
                                },
                                color = if (exposureIndex != 0) ScanCyan else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (autoCaptureEnabled) AdobeBlue else Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                autoCaptureEnabled = !autoCaptureEnabled
                                smoother.reset()
                                stabilityProgress = 0f
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (autoCaptureEnabled) "Tự chụp" else "Thủ công",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Cài đặt",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }

            // Full-Sensor 3:4 Viewfinder (2-stream Vendor HDR/Auto ISP!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(4.dp))
                ) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { tapOffset ->
                                    focusPoint = tapOffset
                                    val pv = previewViewRef ?: return@detectTapGestures
                                    val cam = cameraRef ?: return@detectTapGestures
                                    val point = pv.meteringPointFactory.createPoint(tapOffset.x, tapOffset.y)
                                    val action = FocusMeteringAction.Builder(
                                        point,
                                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                    )
                                        .setAutoCancelDuration(4, TimeUnit.SECONDS)
                                        .build()
                                    cam.cameraControl.startFocusAndMetering(action)
                                    scope.launch {
                                        delay(950)
                                        focusPoint = null
                                    }
                                }
                            }
                            .pointerInput(minZoom, maxZoom) {
                                detectTransformGestures { _, _, zoomChange, _ ->
                                    if (zoomChange != 1f) {
                                        applyZoom(currentZoom * zoomChange)
                                    }
                                }
                            },
                        factory = { ctx ->
                            val pv = PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FIT_CENTER
                                implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                            }
                            previewViewRef = pv

                            val providerFuture = ProcessCameraProvider.getInstance(ctx)
                            providerFuture.addListener({
                                val cameraProvider = providerFuture.get()
                                val mainExec = ContextCompat.getMainExecutor(ctx)

                                val previewResSelector = ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                                    .build()

                                val preview = Preview.Builder()
                                    .setResolutionSelector(previewResSelector)
                                    .build().also {
                                        it.surfaceProvider = pv.surfaceProvider
                                    }

                                fun bind2Stream(selector: CameraSelector, ispName: String?) {
                                    try {
                                        cameraProvider.unbindAll()
                                        // 2-Stream ONLY (Preview + ImageCapture) -> unlocks full OEM Multi-Frame HDR/Auto ISP!
                                        val cam = cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            selector,
                                            preview,
                                            imageCapture
                                        )
                                        cameraRef = cam
                                        vendorIspLabel = ispName

                                        val zs = cam.cameraInfo.zoomState.value
                                        if (zs != null) {
                                            minZoom = zs.minZoomRatio.coerceAtLeast(1f)
                                            maxZoom = zs.maxZoomRatio.coerceAtMost(4f).coerceAtLeast(minZoom)
                                            currentZoom = zs.zoomRatio.coerceIn(minZoom, maxZoom)
                                        }
                                        val exp = cam.cameraInfo.exposureState
                                        if (exp.isExposureCompensationSupported) {
                                            exposureRange = exp.exposureCompensationRange.lower..exp.exposureCompensationRange.upper
                                            exposureIndex = exp.exposureCompensationIndex
                                        }
                                    } catch (e: Exception) {
                                        if (ispName != null) {
                                            bind2Stream(CameraSelector.DEFAULT_BACK_CAMERA, null)
                                        } else {
                                            Toast.makeText(ctx, "Không mở được camera: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }

                                // Enable OEM Vendor Extensions (AUTO / HDR) — supported on 2-stream across mid/high-end devices!
                                val extFuture = ExtensionsManager.getInstanceAsync(ctx, cameraProvider)
                                extFuture.addListener({
                                    val base = CameraSelector.DEFAULT_BACK_CAMERA
                                    val selected = runCatching {
                                        val ext = extFuture.get()
                                        when {
                                            ext.isExtensionAvailable(base, ExtensionMode.AUTO) ->
                                                Pair(ext.getExtensionEnabledCameraSelector(base, ExtensionMode.AUTO), "ISP Auto")

                                            ext.isExtensionAvailable(base, ExtensionMode.HDR) ->
                                                Pair(ext.getExtensionEnabledCameraSelector(base, ExtensionMode.HDR), "ISP HDR")

                                            else -> Pair(base, null)
                                        }
                                    }.getOrDefault(Pair(base, null))

                                    bind2Stream(selected.first, selected.second)
                                }, mainExec)
                            }, ContextCompat.getMainExecutor(ctx))

                            pv
                        }
                    )

                    // Grid + Live Document Edge Overlay + Focus Ring
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (showGrid) {
                            val gridColor = Color.White.copy(alpha = 0.28f)
                            val thirdW = size.width / 3f
                            val thirdH = size.height / 3f
                            drawLine(gridColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = 1.5f)
                            drawLine(gridColor, Offset(thirdW * 2, 0f), Offset(thirdW * 2, size.height), strokeWidth = 1.5f)
                            drawLine(gridColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = 1.5f)
                            drawLine(gridColor, Offset(0f, thirdH * 2), Offset(size.width, thirdH * 2), strokeWidth = 1.5f)
                        }

                        liveQuad?.let { quad ->
                            val pts = quad.asList().map { Offset(it.x * size.width, it.y * size.height) }
                            val path = Path().apply {
                                moveTo(pts[0].x, pts[0].y)
                                lineTo(pts[1].x, pts[1].y)
                                lineTo(pts[2].x, pts[2].y)
                                lineTo(pts[3].x, pts[3].y)
                                close()
                            }
                            val lockColor = if (stabilityProgress > 0.2f) ScanCyan else AdobeBlue
                            drawPath(path = path, color = lockColor.copy(alpha = 0.16f))
                            drawPath(
                                path = path,
                                color = lockColor,
                                style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            pts.forEach { corner ->
                                drawCircle(color = Color.White, radius = 11f, center = corner)
                                drawCircle(color = lockColor, radius = 7.5f, center = corner)
                            }
                        }

                        focusPoint?.let { fp ->
                            drawCircle(
                                color = ScanCyan,
                                radius = 44f,
                                center = fp,
                                style = Stroke(width = 3f)
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = shutterFlash,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = 0.72f))
                        )
                    }

                    // Top Viewfinder Status Pill
                    Surface(
                        color = Color.Black.copy(alpha = 0.60f),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (captureMode == CaptureEngineMode.NATIVE_CAMERA) {
                                Text(
                                    text = "Chế độ Camera gốc • Nhấn nút chụp để mở Camera mặc định siêu nét",
                                    color = ScanCyan,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else if (stabilityProgress > 0.05f && autoCaptureEnabled) {
                                CircularProgressIndicator(
                                    progress = { stabilityProgress },
                                    color = ScanCyan,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Giữ yên máy để tự chụp...",
                                    color = ScanCyan,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                val prefix = vendorIspLabel?.let { "$it • " }.orEmpty()
                                Text(
                                    text = if (liveQuad != null) {
                                        "${prefix}Đã nhận diện tài liệu • Nhấn chụp"
                                    } else {
                                        "${prefix}Chạm lấy nét rồi nhấn chụp"
                                    },
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    // Crash/Exit Draft Recovery Banner ("Khôi phục N ảnh đang dở")
                    if (acceptedPages.isEmpty() && savedDraftCount > 0 && !draftBannerDismissed && appendToDocumentId == null) {
                        Surface(
                            color = Color(0xFF1D4ED8).copy(alpha = 0.94f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 12.dp, vertical = 52.dp)
                                .fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Khôi phục $savedDraftCount ảnh đang dở",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            scope.launch {
                                                val restored = withContext(Dispatchers.IO) {
                                                    repository.draftManager.loadDraftPages()
                                                }
                                                acceptedPages.clear()
                                                acceptedPages.addAll(restored)
                                                Toast.makeText(
                                                    context,
                                                    "Đã khôi phục ${restored.size} trang • Chụp tiếp hoặc nhấn Lưu PDF",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                ) {
                                    Text(
                                        text = "Khôi phục",
                                        color = AdobeBlue,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Bỏ",
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            draftBannerDismissed = true
                                            scope.launch(Dispatchers.IO) { repository.draftManager.clearDraft() }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    // Zoom Pills (1x / 1.5x / 2x)
                    if (maxZoom > 1.2f && captureMode == CaptureEngineMode.IN_APP_PRO) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.56f))
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val presets = listOf(1.0f, 1.5f, 2.0f).filter { it <= maxZoom + 0.05f }
                            presets.forEach { preset ->
                                val isSelected = kotlin.math.abs(currentZoom - preset) < 0.22f
                                Surface(
                                    shape = CircleShape,
                                    color = if (isSelected) AdobeBlue else Color.Transparent,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { applyZoom(preset) }
                                ) {
                                    Text(
                                        text = if (preset == 1.5f) "1.5x" else "${preset.toInt()}x",
                                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.78f),
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Adobe Scan Bottom Mode Bar & Shutter Dock
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0B0E14))
                    .navigationBarsPadding()
                    .padding(top = 10.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Mode Row: Camera Engine (Quét trực tiếp / Camera gốc) + Single / Batch toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        CaptureEngineMode.entries.forEach { mode ->
                            val active = captureMode == mode
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (active) AdobeBlue else Color.Transparent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        captureMode = mode
                                        if (mode == CaptureEngineMode.NATIVE_CAMERA) {
                                            launchNativeStockCamera()
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (mode == CaptureEngineMode.NATIVE_CAMERA) {
                                        Icon(
                                            Icons.Default.PhotoCamera,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(
                                        text = if (mode == CaptureEngineMode.NATIVE_CAMERA) "Camera gốc" else "Trực tiếp",
                                        color = if (active) Color.White else Color.White.copy(alpha = 0.75f),
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    // Single vs Continuous Batch Mode Pill ("Đơn" | "Hàng loạt")
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (!isBatchMode) Color(0xFF283142) else Color.Transparent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { isBatchMode = false }
                        ) {
                            Text(
                                text = "Đơn",
                                color = if (!isBatchMode) Color.White else Color.White.copy(alpha = 0.68f),
                                fontSize = 11.sp,
                                fontWeight = if (!isBatchMode) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (isBatchMode) ScanCyan.copy(alpha = 0.85f) else Color.Transparent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable {
                                    isBatchMode = true
                                    Toast.makeText(
                                        context,
                                        "Chế độ Hàng loạt: chụp liên tiếp nhiều trang không cần dừng xem lại",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                        ) {
                            Text(
                                text = "Hàng loạt",
                                color = if (isBatchMode) Color(0xFF06202B) else Color.White.copy(alpha = 0.68f),
                                fontSize = 11.sp,
                                fontWeight = if (isBatchMode) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Shutter Dock: Gallery | Big Shutter | Accepted Pages -> Lưu PDF
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Gallery Import
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .padding(8.dp)
                    ) {
                        Icon(
                            Icons.Default.PhotoLibrary,
                            contentDescription = "Nhập từ thư viện ảnh",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text("Ảnh sẵn có", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                    }

                    // Main Shutter Button
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .border(4.dp, Color.White, CircleShape)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isCapturing -> ScanCyan
                                    captureMode == CaptureEngineMode.NATIVE_CAMERA -> AdobeBlue
                                    else -> Color.White
                                }
                            )
                            .clickable(enabled = !isCapturing) {
                                if (captureMode == CaptureEngineMode.NATIVE_CAMERA) {
                                    launchNativeStockCamera()
                                } else {
                                    triggerInAppCapture(liveQuad)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isCapturing) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        } else if (captureMode == CaptureEngineMode.NATIVE_CAMERA) {
                            Icon(
                                Icons.Default.PhotoCamera,
                                contentDescription = "Mở Camera gốc",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    // Accepted Pages Thumbnail Stack -> Save PDF
                    if (acceptedPages.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(AdobeBlue)
                                .clickable { saveAllPagesAsPdf(acceptedPages.toList()) }
                                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                        ) {
                            Box(modifier = Modifier.size(40.dp)) {
                                AsyncImage(
                                    model = acceptedPages.last().sourceFile,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.5.dp, Color.White, RoundedCornerShape(8.dp))
                                )
                                Surface(
                                    color = Color(0xFFEF4444),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(18.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${acceptedPages.size}",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(7.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Default.PictureAsPdf,
                                    contentDescription = "Lưu PDF",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text("Lưu PDF", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Spacer(Modifier.width(80.dp))
                    }
                }
            }
        }

        // Processing PDF Overlay
        if (isProcessingBatch) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = processingLabel,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
