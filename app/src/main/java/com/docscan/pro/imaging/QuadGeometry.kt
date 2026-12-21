package com.docscan.pro.imaging

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Serializable
data class NormalizedPoint(
    val x: Float,
    val y: Float
) {
    fun clamped(): NormalizedPoint = NormalizedPoint(
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f)
    )

    fun distanceTo(other: NormalizedPoint): Float = hypot(x - other.x, y - other.y)
}

/**
 * 4-corner quadrilateral stored in normalized [0..1] image coordinates,
 * always ordered clockwise: topLeft, topRight, bottomRight, bottomLeft.
 */
@Serializable
data class DocumentQuad(
    val topLeft: NormalizedPoint,
    val topRight: NormalizedPoint,
    val bottomRight: NormalizedPoint,
    val bottomLeft: NormalizedPoint
) {
    fun asList(): List<NormalizedPoint> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun toJson(): String = json.encodeToString(this)

    /**
     * Shoelace polygon area in normalized [0..1] space.
     */
    fun area(): Float {
        val pts = asList()
        var sum = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            sum += a.x * b.y - b.x * a.y
        }
        return abs(sum) * 0.5f
    }

    /**
     * Checks strict convexity and non-self-intersection in clockwise image coordinates (y down).
     */
    fun isConvex(): Boolean {
        val pts = asList()
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-6f) return false
            val cur = if (cross > 0f) 1 else -1
            if (sign == 0) sign = cur else if (sign != cur) return false
        }
        return true
    }

    /**
     * Returns the four interior corner angles in degrees, accounting for pixel aspect ratio.
     */
    fun interiorAnglesDegrees(imageWidth: Float = 1f, imageHeight: Float = 1f): List<Float> {
        val pts = asList().map { NormalizedPoint(it.x * imageWidth, it.y * imageHeight) }
        return List(4) { i ->
            val prev = pts[(i + 3) % 4]
            val cur = pts[i]
            val next = pts[(i + 1) % 4]
            val v1x = prev.x - cur.x
            val v1y = prev.y - cur.y
            val v2x = next.x - cur.x
            val v2y = next.y - cur.y
            val mag = hypot(v1x, v1y) * hypot(v2x, v2y)
            if (mag < 1e-6f) 0f
            else {
                val cosVal = ((v1x * v2x + v1y * v2y) / mag).coerceIn(-1f, 1f)
                Math.toDegrees(acos(cosVal.toDouble())).toFloat()
            }
        }
    }

    /**
     * Computes realistic rectangular output dimensions for perspective dewarping,
     * capped at [maxDimension] to keep memory usage safe on mobile devices.
     */
    fun computeOutputDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxDimension: Int = 2400
    ): Pair<Int, Int> {
        val tlx = topLeft.x * srcWidth
        val tly = topLeft.y * srcHeight
        val trx = topRight.x * srcWidth
        val tryY = topRight.y * srcHeight
        val brx = bottomRight.x * srcWidth
        val bry = bottomRight.y * srcHeight
        val blx = bottomLeft.x * srcWidth
        val bly = bottomLeft.y * srcHeight

        val topWidth = hypot(trx - tlx, tryY - tly)
        val bottomWidth = hypot(brx - blx, bry - bly)
        val leftHeight = hypot(blx - tlx, bly - tly)
        val rightHeight = hypot(brx - trx, bry - tryY)

        var outW = max(topWidth, bottomWidth).coerceAtLeast(64f)
        var outH = max(leftHeight, rightHeight).coerceAtLeast(64f)

        val longest = max(outW, outH)
        if (longest > maxDimension) {
            val scale = maxDimension / longest
            outW *= scale
            outH *= scale
        }
        return Pair(outW.roundToInt().coerceAtLeast(64), outH.roundToInt().coerceAtLeast(64))
    }

    fun maxCornerDelta(other: DocumentQuad): Float {
        return max(
            max(topLeft.distanceTo(other.topLeft), topRight.distanceTo(other.topRight)),
            max(bottomRight.distanceTo(other.bottomRight), bottomLeft.distanceTo(other.bottomLeft))
        )
    }

    fun lerp(target: DocumentQuad, alpha: Float): DocumentQuad {
        val t = alpha.coerceIn(0f, 1f)
        fun mix(a: NormalizedPoint, b: NormalizedPoint) = NormalizedPoint(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t
        )
        return DocumentQuad(
            topLeft = mix(topLeft, target.topLeft),
            topRight = mix(topRight, target.topRight),
            bottomRight = mix(bottomRight, target.bottomRight),
            bottomLeft = mix(bottomLeft, target.bottomLeft)
        )
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        val FULL_IMAGE = DocumentQuad(
            topLeft = NormalizedPoint(0f, 0f),
            topRight = NormalizedPoint(1f, 0f),
            bottomRight = NormalizedPoint(1f, 1f),
            bottomLeft = NormalizedPoint(0f, 1f)
        )

        val DEFAULT_INSET = DocumentQuad(
            topLeft = NormalizedPoint(0.08f, 0.08f),
            topRight = NormalizedPoint(0.92f, 0.08f),
            bottomRight = NormalizedPoint(0.92f, 0.92f),
            bottomLeft = NormalizedPoint(0.08f, 0.92f)
        )

        fun fromJsonOrNull(raw: String?): DocumentQuad? {
            if (raw.isNullOrBlank()) return null
            return runCatching { json.decodeFromString<DocumentQuad>(raw) }.getOrNull()
        }

        /**
         * Orders any 4 arbitrary points into clockwise [TL, TR, BR, BL].
         */
        fun fromUnorderedPoints(points: List<NormalizedPoint>): DocumentQuad {
            require(points.size == 4) { "DocumentQuad requires exactly 4 points" }
            val clamped = points.map { it.clamped() }
            val cx = clamped.sumOf { it.x.toDouble() }.toFloat() / 4f
            val cy = clamped.sumOf { it.y.toDouble() }.toFloat() / 4f

            // Sort clockwise around centroid in screen coordinates (y points downward)
            val sorted = clamped.sortedBy {
                kotlin.math.atan2((it.y - cy).toDouble(), (it.x - cx).toDouble())
            }
            // Find the top-left corner (smallest x + y) and rotate list so TL is index 0
            val tlIndex = sorted.indices.minBy { sorted[it].x + sorted[it].y }
            val ordered = List(4) { i -> sorted[(tlIndex + i) % 4] }

            // Ensure orientation is clockwise (positive signed area in y-down screen coords)
            val candidate = DocumentQuad(ordered[0], ordered[1], ordered[2], ordered[3])
            val signedArea = (candidate.topRight.x - candidate.topLeft.x) *
                (candidate.bottomRight.y - candidate.topLeft.y) -
                (candidate.topRight.y - candidate.topLeft.y) *
                (candidate.bottomRight.x - candidate.topLeft.x)
            return if (signedArea >= 0f) {
                candidate
            } else {
                DocumentQuad(ordered[0], ordered[3], ordered[2], ordered[1])
            }
        }
    }
}

/**
 * Temporal EMA smoother + stability detector for live CameraX auto-capture,
 * emulating Adobe Scan's smooth blue border lock-on and "Hold steady" timer.
 */
class QuadSmoother(
    private val smoothingAlpha: Float = 0.35f,
    private val stabilityDeltaThreshold: Float = 0.025f,
    private val holdDurationMs: Long = 1100L,
    private val maxMissedFrames: Int = 5
) {
    private var currentQuad: DocumentQuad? = null
    private var stableStartMs: Long? = null
    private var missedFrames: Int = 0

    data class LiveState(
        val quad: DocumentQuad?,
        val stabilityProgress: Float, // 0f..1f
        val shouldAutoCapture: Boolean
    )

    fun reset() {
        currentQuad = null
        stableStartMs = null
        missedFrames = 0
    }

    fun update(detected: DocumentQuad?, nowMs: Long): LiveState {
        if (detected == null) {
            missedFrames++
            if (missedFrames > maxMissedFrames) {
                currentQuad = null
                stableStartMs = null
                return LiveState(null, 0f, false)
            }
            stableStartMs = null
            return LiveState(currentQuad, 0f, false)
        }

        missedFrames = 0
        val prev = currentQuad
        if (prev == null) {
            currentQuad = detected
            stableStartMs = nowMs
            return LiveState(detected, 0f, false)
        }

        val delta = prev.maxCornerDelta(detected)
        val smoothed = if (delta > 0.25f) {
            // Large jump: snap immediately so moving to a new document feels responsive
            stableStartMs = nowMs
            detected
        } else {
            prev.lerp(detected, smoothingAlpha)
        }
        currentQuad = smoothed

        if (delta <= stabilityDeltaThreshold) {
            val start = stableStartMs ?: nowMs.also { stableStartMs = it }
            val elapsed = (nowMs - start).coerceAtLeast(0L)
            val progress = min(1f, elapsed.toFloat() / holdDurationMs.toFloat())
            return LiveState(
                quad = smoothed,
                stabilityProgress = progress,
                shouldAutoCapture = progress >= 1f
            )
        } else {
            stableStartMs = nowMs
            return LiveState(smoothed, 0f, false)
        }
    }
}
