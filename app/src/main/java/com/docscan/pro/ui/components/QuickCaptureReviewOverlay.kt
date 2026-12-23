package com.docscan.pro.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docscan.pro.data.PendingCaptureInput
import com.docscan.pro.imaging.DocumentEdgeDetector
import com.docscan.pro.imaging.DocumentFilterEngine
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.FilterIntensity
import com.docscan.pro.imaging.NormalizedPoint
import com.docscan.pro.imaging.PerspectiveTransformer
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ui.theme.AdobeBlue
import com.docscan.pro.ui.theme.ScanCyan
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.filled.Compare
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Adobe Scan-style instant post-capture review overlay:
 * Immediately lets the user verify/drag the 4 document corners (with 2.2x magnifying loupe),
 * preview live filters + intensity (`Nhẹ / Vừa / Mạnh`), pinch-to-zoom, hold-to-compare
 * (`So với ảnh gốc`), rotate 90°, and choose: `Chụp lại`, `+ Quét tiếp`, or `Lưu PDF`.
 */
@Composable
fun QuickCaptureReviewOverlay(
    photoFile: File,
    initialQuad: DocumentQuad?,
    initialFilter: ScanFilter,
    pageNumber: Int,
    onRetake: () -> Unit,
    onKeepAndContinue: (PendingCaptureInput) -> Unit,
    onKeepAndSavePdf: (PendingCaptureInput) -> Unit
) {
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember(photoFile) { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember(photoFile) { mutableStateOf<Bitmap?>(null) }
    var warpedOriginalBitmap by remember(photoFile) { mutableStateOf<Bitmap?>(null) }
    var quad by remember(photoFile) { mutableStateOf(initialQuad ?: DocumentQuad.FULL_IMAGE) }
    var rotationDegrees by remember(photoFile) { mutableIntStateOf(0) }
    var selectedFilter by remember(photoFile) { mutableStateOf(initialFilter) }
    var selectedIntensity by remember(photoFile) { mutableStateOf(FilterIntensity.MEDIUM) }
    var isPreviewMode by remember(photoFile) { mutableStateOf(false) }
    var isComparingOriginal by remember(photoFile) { mutableStateOf(false) }
    var previewScale by remember(photoFile) { mutableFloatStateOf(1f) }
    var previewOffset by remember(photoFile) { mutableStateOf(Offset.Zero) }
    var isLoading by remember(photoFile) { mutableStateOf(true) }
    var isRenderingPreview by remember(photoFile) { mutableStateOf(false) }
    var activeHandle by remember { mutableIntStateOf(-1) }

    // Always run AI-powered corner detection directly on the actual captured full-res photo
    // (never rely on a stale pre-shutter preview quad that may have shifted during HDR capture!)
    LaunchedEffect(photoFile) {
        isLoading = true
        val (bmp, detectedQuad) = withContext(Dispatchers.Default) {
            val decoded = runCatching {
                PerspectiveTransformer.decodeNormalizedBitmap(photoFile, maxDim = 1600)
            }.getOrNull()
            val q = if (decoded != null) {
                val res = DocumentEdgeDetector.detectFromBitmap(decoded, allowFallback = false)
                if (res != null && !res.isFallback && res.confidence >= 0.40f) {
                    res.quad
                } else if (initialQuad != null) {
                    initialQuad
                } else {
                    DocumentQuad(
                        NormalizedPoint(0.04f, 0.04f),
                        NormalizedPoint(0.96f, 0.04f),
                        NormalizedPoint(0.96f, 0.96f),
                        NormalizedPoint(0.04f, 0.96f)
                    )
                }
            } else {
                initialQuad ?: DocumentQuad.FULL_IMAGE
            }
            Pair(decoded, q)
        }
        sourceBitmap = bmp
        quad = detectedQuad
        isLoading = false
    }

    // Re-render live preview + aligned original comparison whenever user switches into Preview mode or edits filter/intensity
    LaunchedEffect(isPreviewMode, selectedFilter, selectedIntensity, rotationDegrees, quad, sourceBitmap) {
        val bmp = sourceBitmap
        if (!isPreviewMode || bmp == null) return@LaunchedEffect
        isRenderingPreview = true
        val pair = withContext(Dispatchers.Default) {
            runCatching {
                val warped = if (quad == DocumentQuad.FULL_IMAGE) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    PerspectiveTransformer.warpPerspective(bmp, quad, maxDimension = 1400)
                }
                val rotated = try {
                    val r = PerspectiveTransformer.rotateBitmap(warped, rotationDegrees)
                    if (r !== warped) warped.recycle()
                    r
                } catch (t: Throwable) {
                    warped.recycle()
                    throw t
                }
                val filtered = DocumentFilterEngine.applyFilter(
                    source = rotated,
                    filter = selectedFilter,
                    filterIntensity = selectedIntensity.factor
                )
                Pair(rotated, filtered)
            }.getOrNull()
        }
        if (pair != null) {
            val oldOrig = warpedOriginalBitmap
            val oldPrev = previewBitmap
            warpedOriginalBitmap = pair.first
            previewBitmap = pair.second
            oldOrig?.recycle()
            oldPrev?.recycle()
        }
        isRenderingPreview = false
    }

    DisposableEffect(photoFile) {
        onDispose {
            sourceBitmap?.recycle()
            previewBitmap?.recycle()
            warpedOriginalBitmap?.recycle()
        }
    }

    fun buildResult(): PendingCaptureInput = PendingCaptureInput(
        sourceFile = photoFile,
        detectedQuad = quad,
        filter = selectedFilter,
        rotationDegrees = rotationDegrees,
        filterIntensity = selectedIntensity.factor
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C0F14))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar: Page badge + Crop/Preview mode switch (weight(1f) prevents pill squeeze!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Xem lại Trang $pageNumber",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Text(
                    text = if (isPreviewMode) {
                        if (isComparingOriginal) "Đang xem Ảnh gốc chưa lọc"
                        else "Xem trước (${selectedFilter.displayNameVi} • ${selectedIntensity.displayNameVi})"
                    } else "AI tự căn 4 góc • Kéo để chỉnh",
                    color = if (isComparingOriginal) ScanCyan else Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }

            // Toggle between Căn góc & Xem trước
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (!isPreviewMode) AdobeBlue else Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            isPreviewMode = false
                            previewScale = 1f
                            previewOffset = Offset.Zero
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Crop, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Căn góc",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isPreviewMode) AdobeBlue else Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { isPreviewMode = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Xem trước",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // Main Interactive Crop or Zoomable Live Preview Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = sourceBitmap
            if (isLoading || bmp == null) {
                CircularProgressIndicator(color = ScanCyan)
            } else if (isPreviewMode) {
                val activeBmp = if (isComparingOriginal) warpedOriginalBitmap else previewBitmap
                if (activeBmp != null && !activeBmp.isRecycled) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(photoFile) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (previewScale * zoom).coerceIn(1f, 4f)
                                    previewScale = nextScale
                                    previewOffset = if (nextScale > 1.02f) {
                                        Offset(
                                            (previewOffset.x + pan.x).coerceIn(-550f, 550f),
                                            (previewOffset.y + pan.y).coerceIn(-750f, 750f)
                                        )
                                    } else Offset.Zero
                                }
                            }
                            .pointerInput(photoFile) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (previewScale > 1.2f) {
                                            previewScale = 1f
                                            previewOffset = Offset.Zero
                                        } else {
                                            previewScale = 2.4f
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White,
                            shadowElevation = 6.dp,
                            modifier = Modifier.graphicsLayer(
                                scaleX = previewScale,
                                scaleY = previewScale,
                                translationX = previewOffset.x,
                                translationY = previewOffset.y
                            )
                        ) {
                            Image(
                                bitmap = activeBmp.asImageBitmap(),
                                contentDescription = "Xem trước trang đã scan",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Hold-to-Compare "So với ảnh gốc" Pill
                        if (selectedFilter != ScanFilter.ORIGINAL && warpedOriginalBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (isComparingOriginal) AdobeBlue else Color.Black.copy(alpha = 0.68f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onPress = {
                                                isComparingOriginal = true
                                                tryAwaitRelease()
                                                isComparingOriginal = false
                                            }
                                        )
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Compare,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (isComparingOriginal) "Ảnh gốc" else "Giữ so ảnh gốc",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
                if (isRenderingPreview) {
                    CircularProgressIndicator(color = ScanCyan)
                }
            } else {
                val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                var imageRect by remember { mutableStateOf(Rect.Zero) }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(bmp) {
                            detectDragGestures(
                                onDragStart = { down ->
                                    val r = imageRect
                                    if (r.width <= 1f || r.height <= 1f) return@detectDragGestures
                                    val corners = quad.asList().map {
                                        Offset(r.left + it.x * r.width, r.top + it.y * r.height)
                                    }
                                    val midpoints = List(4) { i ->
                                        val a = corners[i]
                                        val b = corners[(i + 1) % 4]
                                        Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                                    }
                                    var bestIdx = -1
                                    var bestDist = 92f
                                    corners.forEachIndexed { idx, pt ->
                                        val d = hypot(down.x - pt.x, down.y - pt.y)
                                        if (d < bestDist) {
                                            bestDist = d
                                            bestIdx = idx
                                        }
                                    }
                                    if (bestIdx == -1) {
                                        midpoints.forEachIndexed { idx, pt ->
                                            val d = hypot(down.x - pt.x, down.y - pt.y)
                                            if (d < bestDist) {
                                                bestDist = d
                                                bestIdx = 4 + idx
                                            }
                                        }
                                    }
                                    activeHandle = bestIdx
                                },
                                onDragEnd = { activeHandle = -1 },
                                onDragCancel = { activeHandle = -1 },
                                onDrag = { change, dragAmount ->
                                    val h = activeHandle
                                    val r = imageRect
                                    if (h < 0 || r.width <= 1f || r.height <= 1f) return@detectDragGestures
                                    change.consume()

                                    val dx = dragAmount.x / r.width
                                    val dy = dragAmount.y / r.height
                                    val pts = quad.asList().toMutableList()
                                    if (h in 0..3) {
                                        pts[h] = NormalizedPoint(
                                            (pts[h].x + dx).coerceIn(0f, 1f),
                                            (pts[h].y + dy).coerceIn(0f, 1f)
                                        )
                                    } else if (h in 4..7) {
                                        val i1 = h - 4
                                        val i2 = (i1 + 1) % 4
                                        pts[i1] = NormalizedPoint(
                                            (pts[i1].x + dx).coerceIn(0f, 1f),
                                            (pts[i1].y + dy).coerceIn(0f, 1f)
                                        )
                                        pts[i2] = NormalizedPoint(
                                            (pts[i2].x + dx).coerceIn(0f, 1f),
                                            (pts[i2].y + dy).coerceIn(0f, 1f)
                                        )
                                    }
                                    val candidate = DocumentQuad(pts[0], pts[1], pts[2], pts[3])
                                    if (candidate.isConvex() && candidate.area() > 0.02f) {
                                        quad = candidate
                                    }
                                }
                            )
                        }
                ) {
                    val scale = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val left = (size.width - drawW) * 0.5f
                    val top = (size.height - drawH) * 0.5f
                    imageRect = Rect(left, top, left + drawW, top + drawH)

                    drawImage(
                        image = imageBitmap,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())
                    )

                    val corners = quad.asList().map {
                        Offset(left + it.x * drawW, top + it.y * drawH)
                    }
                    val quadPath = Path().apply {
                        moveTo(corners[0].x, corners[0].y)
                        lineTo(corners[1].x, corners[1].y)
                        lineTo(corners[2].x, corners[2].y)
                        lineTo(corners[3].x, corners[3].y)
                        close()
                    }

                    clipPath(quadPath, clipOp = ClipOp.Difference) {
                        drawRect(
                            color = Color.Black.copy(alpha = 0.50f),
                            topLeft = Offset(left, top),
                            size = androidx.compose.ui.geometry.Size(drawW, drawH)
                        )
                    }

                    drawPath(path = quadPath, color = ScanCyan, style = Stroke(width = 5f))

                    for (i in 0 until 4) {
                        val a = corners[i]
                        val b = corners[(i + 1) % 4]
                        val mid = Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                        drawCircle(color = Color.White, radius = 9f, center = mid)
                        drawCircle(color = AdobeBlue, radius = 5.5f, center = mid)
                    }

                    corners.forEachIndexed { idx, pt ->
                        val active = activeHandle == idx
                        drawCircle(
                            color = if (active) ScanCyan.copy(alpha = 0.35f) else AdobeBlue.copy(alpha = 0.25f),
                            radius = if (active) 38f else 28f,
                            center = pt
                        )
                        drawCircle(color = Color.White, radius = 16f, center = pt)
                        drawCircle(color = if (active) ScanCyan else AdobeBlue, radius = 10.5f, center = pt)
                    }

                    // 2.2x Circular Magnifier Loupe when dragging any corner
                    if (activeHandle in 0..3) {
                        val targetNorm = quad.asList()[activeHandle]
                        val loupeRadius = 112f
                        val placeRight = targetNorm.x < 0.5f
                        val loupeCenter = Offset(
                            x = if (placeRight) size.width - loupeRadius - 16f else loupeRadius + 16f,
                            y = loupeRadius + 16f
                        )
                        val loupePath = Path().apply {
                            addOval(
                                Rect(
                                    loupeCenter.x - loupeRadius,
                                    loupeCenter.y - loupeRadius,
                                    loupeCenter.x + loupeRadius,
                                    loupeCenter.y + loupeRadius
                                )
                            )
                        }
                        val srcHalf = (min(bmp.width, bmp.height) * 0.10f).roundToInt().coerceAtLeast(32)
                        val cx = (targetNorm.x * bmp.width).roundToInt()
                        val cy = (targetNorm.y * bmp.height).roundToInt()
                        val srcLeft = (cx - srcHalf).coerceIn(0, (bmp.width - 2).coerceAtLeast(0))
                        val srcTop = (cy - srcHalf).coerceIn(0, (bmp.height - 2).coerceAtLeast(0))
                        val srcRight = (cx + srcHalf).coerceIn(srcLeft + 1, bmp.width)
                        val srcBottom = (cy + srcHalf).coerceIn(srcTop + 1, bmp.height)

                        clipPath(loupePath) {
                            drawCircle(Color.Black, radius = loupeRadius, center = loupeCenter)
                            drawImage(
                                image = imageBitmap,
                                srcOffset = IntOffset(srcLeft, srcTop),
                                srcSize = IntSize(srcRight - srcLeft, srcBottom - srcTop),
                                dstOffset = IntOffset(
                                    (loupeCenter.x - loupeRadius).roundToInt(),
                                    (loupeCenter.y - loupeRadius).roundToInt()
                                ),
                                dstSize = IntSize(
                                    (loupeRadius * 2).roundToInt(),
                                    (loupeRadius * 2).roundToInt()
                                )
                            )
                            drawLine(
                                color = ScanCyan,
                                start = Offset(loupeCenter.x - 22f, loupeCenter.y),
                                end = Offset(loupeCenter.x + 22f, loupeCenter.y),
                                strokeWidth = 3f
                            )
                            drawLine(
                                color = ScanCyan,
                                start = Offset(loupeCenter.x, loupeCenter.y - 22f),
                                end = Offset(loupeCenter.x, loupeCenter.y + 22f),
                                strokeWidth = 3f
                            )
                        }
                        drawCircle(
                            color = Color.White,
                            radius = loupeRadius,
                            center = loupeCenter,
                            style = Stroke(width = 4.5f)
                        )
                    }
                }
            }
        }

        // Quick Geometry Helpers + Filter Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF141821))
                .padding(top = 6.dp, bottom = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(
                    enabled = sourceBitmap != null,
                    onClick = {
                        val bmp = sourceBitmap ?: return@TextButton
                        scope.launch {
                            val detected = withContext(Dispatchers.Default) {
                                DocumentEdgeDetector.detectFromBitmap(bmp, allowFallback = true)
                            }
                            if (detected != null) {
                                quad = detected.quad
                                isPreviewMode = false
                            }
                        }
                    }
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = ScanCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Tự bắt viền", color = Color.White, fontSize = 12.sp)
                }

                TextButton(onClick = { quad = DocumentQuad.FULL_IMAGE; isPreviewMode = false }) {
                    Icon(Icons.Default.CropFree, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Toàn ảnh", color = Color.White, fontSize = 12.sp)
                }

                TextButton(
                    onClick = {
                        rotationDegrees = (rotationDegrees + 90) % 360
                        isPreviewMode = true
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Xoay (${rotationDegrees}°)", color = Color.White, fontSize = 12.sp)
                }
            }

            // Quick Filter Chips (tapping any filter immediately previews the result!)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ScanFilter.entries) { filter ->
                    val active = selectedFilter == filter
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (active) AdobeBlue else Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = if (active) 1.5.dp else 0.dp,
                                color = if (active) ScanCyan else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                selectedFilter = filter
                                isPreviewMode = true
                            }
                    ) {
                        Text(
                            text = filter.displayNameVi,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (selectedFilter != ScanFilter.ORIGINAL && isPreviewMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Cường độ:",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp
                    )
                    FilterIntensity.entries.forEach { level ->
                        val active = selectedIntensity == level
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) ScanCyan.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    width = if (active) 1.dp else 0.dp,
                                    color = if (active) ScanCyan else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedIntensity = level }
                        ) {
                            Text(
                                text = level.displayNameVi,
                                color = if (active) ScanCyan else Color.White.copy(alpha = 0.8f),
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Adobe Scan Action Row: Chụp lại | + Quét tiếp | Lưu PDF
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRetake,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(0.95f)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chụp lại", color = Color.White, fontSize = 13.sp)
                }

                Button(
                    onClick = { onKeepAndContinue(buildResult()) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF283142)),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1.05f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Quét tiếp", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = { onKeepAndSavePdf(buildResult()) },
                    colors = ButtonDefaults.buttonColors(containerColor = AdobeBlue),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1.1f)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Lưu PDF", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
