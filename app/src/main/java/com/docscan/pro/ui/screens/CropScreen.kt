package com.docscan.pro.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.imaging.DocumentEdgeDetector
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.NormalizedPoint
import com.docscan.pro.imaging.PerspectiveTransformer
import com.docscan.pro.ui.theme.AdobeBlue
import com.docscan.pro.ui.theme.ScanCyan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive 4-corner perspective crop editor with draggable corners, edge-midpoint handles,
 * convexity guard, and an Adobe Scan-style circular magnifying loupe during corner dragging.
 */
@Composable
fun CropScreen(
    pageId: Long,
    repository: DocumentRepository,
    onCancel: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf(DocumentQuad.DEFAULT_INSET) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }

    // Drag state: 0..3 = TL/TR/BR/BL corners; 4..7 = Top/Right/Bottom/Left edge midpoints
    var activeHandle by remember { mutableIntStateOf(-1) }

    LaunchedEffect(pageId) {
        isLoading = true
        val page = repository.getPage(pageId)
        if (page == null) {
            onCancel()
            return@LaunchedEffect
        }
        quad = page.quad()
        rotationDegrees = page.rotationDegrees
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                PerspectiveTransformer.decodeNormalizedBitmap(File(page.originalPath), maxDim = 1600)
            }.getOrNull()
        }
        sourceBitmap = bmp
        isLoading = false
    }

    DisposableEffect(Unit) {
        onDispose {
            sourceBitmap?.recycle()
            sourceBitmap = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1117))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onCancel, enabled = !isSaving) {
                Icon(Icons.Default.Close, contentDescription = "Hủy", tint = Color.White)
            }
            Text(
                text = "Căn chỉnh viền & góc nghiêng",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp
            )
            Button(
                enabled = !isLoading && !isSaving && sourceBitmap != null,
                onClick = {
                    scope.launch {
                        isSaving = true
                        try {
                            repository.updatePageCrop(pageId, quad, rotationDegrees)
                            onSaved()
                        } catch (t: Throwable) {
                            Toast.makeText(context, "Lỗi lưu cắt ảnh: ${t.message}", Toast.LENGTH_LONG).show()
                            isSaving = false
                        }
                    }
                },
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Áp dụng")
            }
        }

        // Interactive Crop Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val bmp = sourceBitmap
            if (isLoading || bmp == null) {
                CircularProgressIndicator(color = ScanCyan)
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
                                    val touchRadius = 86f

                                    // Prefer nearest corner first
                                    var bestIdx = -1
                                    var bestDist = touchRadius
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

                    // 1. Draw full original photo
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

                    // 2. Dim outside of selected document quad
                    clipPath(quadPath, clipOp = ClipOp.Difference) {
                        drawRect(
                            color = Color.Black.copy(alpha = 0.52f),
                            topLeft = Offset(left, top),
                            size = androidx.compose.ui.geometry.Size(drawW, drawH)
                        )
                    }

                    // 3. Draw blue perspective border
                    drawPath(
                        path = quadPath,
                        color = ScanCyan,
                        style = Stroke(width = 5f)
                    )

                    // 4. Draw edge midpoint grab bars
                    for (i in 0 until 4) {
                        val a = corners[i]
                        val b = corners[(i + 1) % 4]
                        val mid = Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                        val active = activeHandle == 4 + i
                        drawCircle(
                            color = if (active) ScanCyan else Color.White,
                            radius = if (active) 13f else 10f,
                            center = mid
                        )
                        drawCircle(
                            color = AdobeBlue,
                            radius = 6f,
                            center = mid
                        )
                    }

                    // 5. Draw 4 corner handles
                    corners.forEachIndexed { idx, pt ->
                        val active = activeHandle == idx
                        drawCircle(
                            color = if (active) ScanCyan.copy(alpha = 0.35f) else AdobeBlue.copy(alpha = 0.25f),
                            radius = if (active) 38f else 28f,
                            center = pt
                        )
                        drawCircle(color = Color.White, radius = 17f, center = pt)
                        drawCircle(color = if (active) ScanCyan else AdobeBlue, radius = 11f, center = pt)
                    }

                    // 6. Adobe Scan Magnifier Loupe when dragging a corner!
                    if (activeHandle in 0..3) {
                        val targetNorm = quad.asList()[activeHandle]
                        val loupeRadius = 116f
                        val placeRight = targetNorm.x < 0.5f
                        val loupeCenter = Offset(
                            x = if (placeRight) size.width - loupeRadius - 18f else loupeRadius + 18f,
                            y = loupeRadius + 18f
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

                        // Crop patch around corner in original bitmap coordinates (2.2x zoom)
                        val srcHalf = (min(bmp.width, bmp.height) * 0.11f).roundToInt().coerceAtLeast(32)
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
                            // Crosshair inside loupe
                            drawLine(
                                color = ScanCyan,
                                start = Offset(loupeCenter.x - 24f, loupeCenter.y),
                                end = Offset(loupeCenter.x + 24f, loupeCenter.y),
                                strokeWidth = 3f
                            )
                            drawLine(
                                color = ScanCyan,
                                start = Offset(loupeCenter.x, loupeCenter.y - 24f),
                                end = Offset(loupeCenter.x, loupeCenter.y + 24f),
                                strokeWidth = 3f
                            )
                        }
                        drawCircle(
                            color = Color.White,
                            radius = loupeRadius,
                            center = loupeCenter,
                            style = Stroke(width = 5f)
                        )
                    }
                }
            }

            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF1E2430)) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(color = ScanCyan, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Đang căn chỉnh phối cảnh...", color = Color.White)
                        }
                    }
                }
            }
        }

        // Bottom Helper Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF151922))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TextButton(
                enabled = sourceBitmap != null && !isSaving,
                onClick = {
                    val bmp = sourceBitmap ?: return@TextButton
                    scope.launch {
                        val detected = withContext(Dispatchers.Default) {
                            DocumentEdgeDetector.detectFromBitmap(bmp, allowFallback = true)
                        }
                        if (detected != null) {
                            quad = detected.quad
                            Toast.makeText(
                                context,
                                if (detected.isFallback) "Dùng khung mặc định, bạn có thể kéo chỉnh tay"
                                else "Đã tự động nhận diện viền tài liệu",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = ScanCyan)
                Spacer(Modifier.width(6.dp))
                Text("Tự nhận diện", color = Color.White)
            }

            TextButton(
                enabled = !isSaving,
                onClick = { quad = DocumentQuad.FULL_IMAGE }
            ) {
                Icon(Icons.Default.CropFree, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("Toàn ảnh", color = Color.White)
            }

            TextButton(
                enabled = !isSaving,
                onClick = {
                    rotationDegrees = (rotationDegrees + 90) % 360
                    Toast.makeText(context, "Góc xoay sau khi cắt: ${rotationDegrees}°", Toast.LENGTH_SHORT).show()
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("Xoay (${rotationDegrees}°)", color = Color.White)
            }
        }
    }
}
