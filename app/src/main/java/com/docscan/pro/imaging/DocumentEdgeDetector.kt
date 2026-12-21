package com.docscan.pro.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin high-speed document edge & quadrilateral detector.
 *
 * Uses a two-pass detection pipeline:
 * 1. Bright-paper segmentation (Otsu + low-saturation luminance mask -> morphological close ->
 *    largest connected component -> Convex Hull -> 4-corner polygon approximation).
 * 2. Gradient-edge hull (Gaussian blur -> Sobel gradient magnitude -> adaptive edge threshold ->
 *    morphological dilation -> largest connected edge component -> Convex Hull -> 4-corner quad).
 *
 * Candidates are scored by Sobel gradient support along all 4 sides, interior/exterior contrast,
 * geometric regularity (angles, convexity, area), and the highest-scoring valid quad wins.
 */
object DocumentEdgeDetector {

    private const val ANALYSIS_MAX_DIM = 320

    data class DetectionResult(
        val quad: DocumentQuad,
        val confidence: Float,
        val isFallback: Boolean
    )

    /**
     * Detects document corners from an Android [Bitmap].
     * Uses **DocAligner LCNet-100 ONNX AI** first for Adobe Scan–grade accuracy on cluttered desks,
     * seamlessly falling back to our upgraded pure-Kotlin CV detector if needed.
     */
    fun detectFromBitmap(bitmap: Bitmap, allowFallback: Boolean = true): DetectionResult? {
        // Primary: On-device Neural Network (DocAligner LCNet-100 ONNX)
        AiDocumentCornerDetector.detect(bitmap)?.let { aiResult ->
            return aiResult
        }

        // Fallback: Classical CV multi-path detector
        val scale = min(1f, ANALYSIS_MAX_DIM.toFloat() / max(bitmap.width, bitmap.height).toFloat())
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(32)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(32)

        val small = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }

        val pixels = IntArray(targetW * targetH)
        small.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (small !== bitmap) small.recycle()

        return detectFromArgbPixels(pixels, targetW, targetH, allowFallback)
    }

    /**
     * Fast live-camera detection directly from an 8-bit grayscale luminance plane
     * (e.g., CameraX ImageProxy Y-plane), avoiding RGB conversion overhead.
     */
    fun detectFromLumaPlane(
        luma: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotationDegrees: Int
    ): DetectionResult? {
        val maxSide = max(width, height)
        val step = max(1, maxSide / ANALYSIS_MAX_DIM)

        val rotated = rotationDegrees == 90 || rotationDegrees == 270
        val outW = if (rotated) height / step else width / step
        val outH = if (rotated) width / step else height / step
        if (outW < 32 || outH < 32) return null

        val gray = IntArray(outW * outH)
        for (oy in 0 until outH) {
            for (ox in 0 until outW) {
                val (sx, sy) = when (rotationDegrees) {
                    90 -> Pair(oy * step, (height - 1 - ox * step).coerceIn(0, height - 1))
                    180 -> Pair(
                        (width - 1 - ox * step).coerceIn(0, width - 1),
                        (height - 1 - oy * step).coerceIn(0, height - 1)
                    )
                    270 -> Pair((width - 1 - oy * step).coerceIn(0, width - 1), ox * step)
                    else -> Pair(ox * step, oy * step)
                }
                val idx = sy * rowStride + sx
                gray[oy * outW + ox] = if (idx in luma.indices) luma[idx].toInt() and 0xFF else 0
            }
        }
        return detectFromGrayscale(gray, saturation = null, width = outW, height = outH, allowFallback = false)
    }

    /**
     * Pure-Kotlin entrypoint suitable for unit tests and desktop/JVM verification.
     */
    fun detectFromArgbPixels(
        argb: IntArray,
        width: Int,
        height: Int,
        allowFallback: Boolean = true
    ): DetectionResult? {
        if (width < 24 || height < 24 || argb.size < width * height) {
            return if (allowFallback) DetectionResult(DocumentQuad.DEFAULT_INSET, 0f, true) else null
        }

        val gray = IntArray(width * height)
        val sat = IntArray(width * height)
        for (i in 0 until width * height) {
            val c = argb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            gray[i] = (77 * r + 150 * g + 29 * b) shr 8
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            sat[i] = maxC - minC
        }

        return detectFromGrayscale(gray, sat, width, height, allowFallback)
    }

    private fun detectFromGrayscale(
        gray: IntArray,
        saturation: IntArray?,
        width: Int,
        height: Int,
        allowFallback: Boolean
    ): DetectionResult? {
        val blurred = gaussianBlur3x3(gray, width, height)
        val grad = computeSobelMagnitude(blurred, width, height)

        val candidates = mutableListOf<DocumentQuad>()

        // Path 1: Bright paper region segmentation (Otsu + low-saturation boost + opening to break desk bridges)
        detectPaperRegionQuad(blurred, saturation, width, height)?.let { candidates.add(it) }

        // Path 2: Edge/Gradient contour hull detection (works even for dark documents on light desk)
        detectEdgeHullQuad(grad, width, height)?.let { candidates.add(it) }

        var bestQuad: DocumentQuad? = null
        var bestScore = 0f

        for (candidate in candidates) {
            val score = scoreQuad(candidate, blurred, grad, width, height)
            if (score > bestScore) {
                bestScore = score
                bestQuad = candidate
            }
        }

        val minConfidence = 0.28f
        return if (bestQuad != null && bestScore >= minConfidence) {
            DetectionResult(bestQuad, bestScore.coerceIn(0f, 1f), isFallback = false)
        } else if (allowFallback) {
            DetectionResult(DocumentQuad.DEFAULT_INSET, bestScore.coerceIn(0f, 1f), isFallback = true)
        } else {
            null
        }
    }

    private fun detectPaperRegionQuad(
        blurred: IntArray,
        saturation: IntArray?,
        width: Int,
        height: Int
    ): DocumentQuad? {
        val n = width * height
        // Compute a paper-likeness score: high brightness, penalized for warm/colored desk saturation
        val paperScore = IntArray(n)
        for (i in 0 until n) {
            val luma = blurred[i]
            val satPenalty = if (saturation != null) (saturation[i] * 2) / 3 else 0
            paperScore[i] = (luma - satPenalty).coerceIn(0, 255)
        }

        val threshold = computeOtsuThreshold(paperScore)
        // Avoid triggering on completely flat/uniform frames
        val minMeanGap = checkBimodalSeparation(paperScore, threshold)
        if (minMeanGap < 18f) return null

        val mask = BooleanArray(n) { paperScore[it] >= threshold }
        // Morphological close (fill text holes) then open (sever thin bright glare bridges to adjacent objects)
        val closed = erode3x3(dilate3x3(mask, width, height), width, height)
        val cleaned = dilate3x3(erode3x3(closed, width, height), width, height)
        return extractLargestComponentQuad(cleaned, width, height)
    }

    private fun detectEdgeHullQuad(
        grad: IntArray,
        width: Int,
        height: Int
    ): DocumentQuad? {
        val n = width * height
        // Compute adaptive high-percentile gradient threshold (~top 10% strongest edges)
        val hist = IntArray(256)
        for (v in grad) {
            hist[v.coerceIn(0, 255)]++
        }
        val targetCount = (n * 0.10f).toInt().coerceAtLeast(16)
        var acc = 0
        var edgeThresh = 36
        for (t in 255 downTo 18) {
            acc += hist[t]
            if (acc >= targetCount) {
                edgeThresh = t
                break
            }
        }
        edgeThresh = max(edgeThresh, 26)

        val edgeMask = BooleanArray(n) { grad[it] >= edgeThresh }
        // Clear 2px frame border so viewfinder vignette/edge artifacts don't dominate
        for (x in 0 until width) {
            for (b in 0..1) {
                edgeMask[b * width + x] = false
                edgeMask[(height - 1 - b) * width + x] = false
            }
        }
        for (y in 0 until height) {
            for (b in 0..1) {
                edgeMask[y * width + b] = false
                edgeMask[y * width + (width - 1 - b)] = false
            }
        }

        // Dilate twice to connect broken document border segments
        val bridged = dilate3x3(dilate3x3(edgeMask, width, height), width, height)
        return extractLargestComponentQuad(bridged, width, height)
    }

    private fun extractLargestComponentQuad(
        mask: BooleanArray,
        width: Int,
        height: Int
    ): DocumentQuad? {
        val n = width * height
        val visited = BooleanArray(n)
        val queue = IntArray(n)

        var bestCount = 0
        var bestBoundary = IntArray(0)
        val minPixels = (n * 0.04f).toInt()

        for (start in 0 until n) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true

            var count = 0
            val boundary = ArrayList<Int>(256)

            while (head < tail) {
                val idx = queue[head++]
                count++
                val x = idx % width
                val y = idx / width

                var isBoundary = (x == 0 || y == 0 || x == width - 1 || y == height - 1)
                if (x > 0) {
                    val ni = idx - 1
                    if (mask[ni]) {
                        if (!visited[ni]) {
                            visited[ni] = true
                            queue[tail++] = ni
                        }
                    } else isBoundary = true
                }
                if (x < width - 1) {
                    val ni = idx + 1
                    if (mask[ni]) {
                        if (!visited[ni]) {
                            visited[ni] = true
                            queue[tail++] = ni
                        }
                    } else isBoundary = true
                }
                if (y > 0) {
                    val ni = idx - width
                    if (mask[ni]) {
                        if (!visited[ni]) {
                            visited[ni] = true
                            queue[tail++] = ni
                        }
                    } else isBoundary = true
                }
                if (y < height - 1) {
                    val ni = idx + width
                    if (mask[ni]) {
                        if (!visited[ni]) {
                            visited[ni] = true
                            queue[tail++] = ni
                        }
                    } else isBoundary = true
                }
                if (isBoundary) {
                    boundary.add(idx)
                }
            }

            if (count > bestCount && count >= minPixels) {
                bestCount = count
                bestBoundary = IntArray(boundary.size) { boundary[it] }
            }
        }

        if (bestBoundary.size < 12) return null

        val pts = bestBoundary.map { idx ->
            Pt((idx % width).toFloat(), (idx / width).toFloat())
        }
        val hull = convexHull(pts)
        if (hull.size < 4) return null

        val quadPts = simplifyConvexHullToQuad(hull)
        if (quadPts.size != 4) return null

        val normalized = quadPts.map {
            NormalizedPoint(
                x = (it.x / (width - 1).toFloat()).coerceIn(0f, 1f),
                y = (it.y / (height - 1).toFloat()).coerceIn(0f, 1f)
            )
        }
        return DocumentQuad.fromUnorderedPoints(normalized)
    }

    /**
     * Scores a candidate quad on geometry + actual Sobel edge gradient support along all 4 sides.
     */
    private fun scoreQuad(
        quad: DocumentQuad,
        blurred: IntArray,
        grad: IntArray,
        width: Int,
        height: Int
    ): Float {
        if (!quad.isConvex()) return 0f

        val area = quad.area()
        if (area < 0.08f || area > 0.96f) return 0f

        val angles = quad.interiorAnglesDegrees(width.toFloat(), height.toFloat())
        if (angles.any { it < 42f || it > 138f }) return 0f

        // Sample Sobel gradient magnitude + inward/outward paper contrast along all 4 edges
        val corners = quad.asList()
        val quadCx = (corners.sumOf { it.x.toDouble() } / 4.0 * (width - 1)).toFloat()
        val quadCy = (corners.sumOf { it.y.toDouble() } / 4.0 * (height - 1)).toFloat()
        var totalEdgeStrength = 0f
        var strongSides = 0
        var contrastSides = 0
        val samplesPerEdge = 28

        for (e in 0 until 4) {
            val a = corners[e]
            val b = corners[(e + 1) % 4]
            val ax = a.x * (width - 1)
            val ay = a.y * (height - 1)
            val bx = b.x * (width - 1)
            val by = b.y * (height - 1)
            val len = hypot(bx - ax, by - ay)
            if (len < min(width, height) * 0.14f) return 0f

            // Unit perpendicular normal oriented toward the interior of the quad
            var nx = -(by - ay) / len
            var ny = (bx - ax) / len
            val midX = (ax + bx) * 0.5f
            val midY = (ay + by) * 0.5f
            if (nx * (quadCx - midX) + ny * (quadCy - midY) < 0f) {
                nx = -nx
                ny = -ny
            }

            var edgeSum = 0f
            var inOutDiffSum = 0f
            for (s in 1 until samplesPerEdge) {
                val t = s.toFloat() / samplesPerEdge
                val px = ax + (bx - ax) * t
                val py = ay + (by - ay) * t
                var localMax = 0
                for (offset in -2..2) {
                    val sx = (px + nx * offset).roundToInt().coerceIn(0, width - 1)
                    val sy = (py + ny * offset).roundToInt().coerceIn(0, height - 1)
                    val g = grad[sy * width + sx]
                    if (g > localMax) localMax = g
                }
                edgeSum += localMax

                val inX = (px + nx * 5f).roundToInt().coerceIn(0, width - 1)
                val inY = (py + ny * 5f).roundToInt().coerceIn(0, height - 1)
                val outX = (px - nx * 5f).roundToInt().coerceIn(0, width - 1)
                val outY = (py - ny * 5f).roundToInt().coerceIn(0, height - 1)
                inOutDiffSum += (blurred[inY * width + inX] - blurred[outY * width + outX])
            }
            val sideMean = edgeSum / (samplesPerEdge - 1)
            val sideContrast = abs(inOutDiffSum / (samplesPerEdge - 1))
            totalEdgeStrength += sideMean
            if (sideMean >= 22f) strongSides++
            if (sideContrast >= 14f) contrastSides++
        }

        if (strongSides < 3 || contrastSides < 3) return 0f

        val avgEdgeSupport = (totalEdgeStrength / 4f / 110f).coerceIn(0f, 1f)
        // Prefer angles close to 90 degrees
        val angleDeviation = angles.map { abs(it - 90f) }.average().toFloat()
        val angleScore = (1f - angleDeviation / 55f).coerceIn(0f, 1f)
        // Prefer realistic document sizes (18%..85% of viewport)
        val areaScore = when {
            area in 0.18f..0.85f -> 1f
            area < 0.18f -> (area / 0.18f)
            else -> ((0.97f - area) / 0.12f).coerceIn(0.2f, 1f)
        }

        // Check luminance contrast between interior center and outside margin + corner purity
        val cx = quadCx.roundToInt().coerceIn(0, width - 1)
        val cy = quadCy.roundToInt().coerceIn(0, height - 1)
        val centerLuma = blurred[cy * width + cx]
        // Verify all 4 interior corner regions match paper brightness (penalizes dark wood leaks!)
        var badCorners = 0
        for (c in corners) {
            val ix = ((c.x * 0.84f + (quadCx / (width - 1)) * 0.16f) * (width - 1)).roundToInt().coerceIn(0, width - 1)
            val iy = ((c.y * 0.84f + (quadCy / (height - 1)) * 0.16f) * (height - 1)).roundToInt().coerceIn(0, height - 1)
            if (abs(blurred[iy * width + ix] - centerLuma) > 65) badCorners++
        }
        val cornerPurity = (1f - badCorners * 0.18f).coerceAtLeast(0.28f)

        val cornerBorderLuma = (
            blurred[2 * width + 2] +
                blurred[2 * width + (width - 3)] +
                blurred[(height - 3) * width + 2] +
                blurred[(height - 3) * width + (width - 3)]
            ) / 4
        val contrastBonus = (abs(centerLuma - cornerBorderLuma) / 140f).coerceIn(0f, 0.2f)

        return ((0.55f * avgEdgeSupport + 0.20f * angleScore + 0.15f * areaScore + contrastBonus) * cornerPurity)
            .coerceIn(0f, 1f)
    }

    private data class Pt(val x: Float, val y: Float)

    private fun cross(o: Pt, a: Pt, b: Pt): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    /**
     * Andrew's Monotone Chain O(N log N) convex hull.
     */
    private fun convexHull(points: List<Pt>): List<Pt> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy<Pt> { it.x }.thenBy { it.y })
        val lower = ArrayList<Pt>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.lastIndex)
            }
            lower.add(p)
        }
        val upper = ArrayList<Pt>()
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.lastIndex)
            }
            upper.add(p)
        }
        lower.removeAt(lower.lastIndex)
        upper.removeAt(upper.lastIndex)
        lower.addAll(upper)
        return lower
    }

    /**
     * Iteratively removes the convex hull vertex whose removal changes the polygon area the least
     * (Visvalingam-Whyatt simplification) until exactly 4 vertices remain.
     */
    private fun simplifyConvexHullToQuad(hull: List<Pt>): List<Pt> {
        val poly = hull.toMutableList()
        while (poly.size > 4) {
            var minArea = Float.MAX_VALUE
            var removeIdx = 0
            val n = poly.size
            for (i in 0 until n) {
                val prev = poly[(i - 1 + n) % n]
                val cur = poly[i]
                val next = poly[(i + 1) % n]
                val triArea = abs(cross(prev, cur, next)) * 0.5f
                if (triArea < minArea) {
                    minArea = triArea
                    removeIdx = i
                }
            }
            poly.removeAt(removeIdx)
        }
        return poly
    }

    private fun gaussianBlur3x3(src: IntArray, width: Int, height: Int): IntArray {
        val dst = IntArray(src.size)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val sum =
                    src[row - width + x - 1] + 2 * src[row - width + x] + src[row - width + x + 1] +
                        2 * src[row + x - 1] + 4 * src[row + x] + 2 * src[row + x + 1] +
                        src[row + width + x - 1] + 2 * src[row + width + x] + src[row + width + x + 1]
                dst[row + x] = sum shr 4
            }
        }
        // Copy edges
        for (x in 0 until width) {
            dst[x] = src[x]
            dst[(height - 1) * width + x] = src[(height - 1) * width + x]
        }
        for (y in 0 until height) {
            dst[y * width] = src[y * width]
            dst[y * width + width - 1] = src[y * width + width - 1]
        }
        return dst
    }

    private fun computeSobelMagnitude(src: IntArray, width: Int, height: Int): IntArray {
        val grad = IntArray(src.size)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val tl = src[row - width + x - 1]
                val tc = src[row - width + x]
                val tr = src[row - width + x + 1]
                val ml = src[row + x - 1]
                val mr = src[row + x + 1]
                val bl = src[row + width + x - 1]
                val bc = src[row + width + x]
                val br = src[row + width + x + 1]

                val gx = -tl + tr - 2 * ml + 2 * mr - bl + br
                val gy = -tl - 2 * tc - tr + bl + 2 * bc + br
                val mag = (abs(gx) + abs(gy)) shr 2
                grad[row + x] = mag.coerceAtMost(255)
            }
        }
        return grad
    }

    private fun computeOtsuThreshold(values: IntArray): Int {
        val hist = IntArray(256)
        for (v in values) hist[v.coerceIn(0, 255)]++
        val total = values.size.toDouble()
        var sumAll = 0.0
        for (i in 0..255) sumAll += i * hist[i]

        var sumB = 0.0
        var wB = 0.0
        var maxVar = -1.0
        var threshold = 128

        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val diff = mB - mF
            val betweenVar = wB * wF * diff * diff
            if (betweenVar > maxVar) {
                maxVar = betweenVar
                threshold = t
            }
        }
        return threshold
    }

    private fun checkBimodalSeparation(values: IntArray, threshold: Int): Float {
        var sumLow = 0L
        var countLow = 0L
        var sumHigh = 0L
        var countHigh = 0L
        for (v in values) {
            if (v < threshold) {
                sumLow += v
                countLow++
            } else {
                sumHigh += v
                countHigh++
            }
        }
        if (countLow == 0L || countHigh == 0L) return 0f
        return abs(sumHigh.toFloat() / countHigh - sumLow.toFloat() / countLow)
    }

    private fun dilate3x3(src: BooleanArray, width: Int, height: Int): BooleanArray {
        val dst = BooleanArray(src.size)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                if (src[row + x] ||
                    src[row - width + x - 1] || src[row - width + x] || src[row - width + x + 1] ||
                    src[row + x - 1] || src[row + x + 1] ||
                    src[row + width + x - 1] || src[row + width + x] || src[row + width + x + 1]
                ) {
                    dst[row + x] = true
                }
            }
        }
        return dst
    }

    private fun erode3x3(src: BooleanArray, width: Int, height: Int): BooleanArray {
        val dst = BooleanArray(src.size)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                if (src[row + x] &&
                    src[row - width + x - 1] && src[row - width + x] && src[row - width + x + 1] &&
                    src[row + x - 1] && src[row + x + 1] &&
                    src[row + width + x - 1] && src[row + width + x] && src[row + width + x + 1]
                ) {
                    dst[row + x] = true
                }
            }
        }
        return dst
    }
}
