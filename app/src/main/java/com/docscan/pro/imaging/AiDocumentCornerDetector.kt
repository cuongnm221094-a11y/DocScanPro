package com.docscan.pro.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.nio.FloatBuffer
import java.util.Collections
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * On-device Neural Network Document Corner Detector powered by **DocAligner (PP-LCNet-100 + BiFPN)**
 * running offline via ONNX Runtime (`assets/models/docaligner_lcnet100.onnx`, Apache 2.0, ~4.6 MB).
 *
 * Unlike purely heuristic edge/contour detectors that get confused by laptops, cables, earbuds,
 * uneven shadows, or textured wooden desks, DocAligner predicts 4 dedicated 128×128 corner
 * probability heatmaps (`TL`, `TR`, `BR`, `BL`) directly from semantic document structure.
 */
object AiDocumentCornerDetector {

    private const val TAG = "AiDocCornerDetector"
    private const val MODEL_ASSET_PATH = "models/docaligner_lcnet100.onnx"
    private const val INPUT_SIZE = 256
    private const val HEATMAP_THRESHOLD = 0.30f
    private const val MIN_CORNER_CONFIDENCE = 0.32f
    private const val MIN_AVERAGE_CONFIDENCE = 0.44f
    private const val PEAK_WINDOW_RADIUS = 12

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    @Volatile
    private var initFailed: Boolean = false

    private val sessionLock = Any()

    /**
     * Stores [Context] for lazy on-demand ONNX session loading (never blocks Application.onCreate).
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        initFailed = false
    }

    /**
     * Returns true if the ONNX Runtime session is initialized or can be initialized.
     */
    fun isAvailable(): Boolean = ensureSession() != null

    /**
     * Runs DocAligner LCNet-100 inference on [bitmap] and returns a validated [DocumentEdgeDetector.DetectionResult],
     * or `null` if no clear 4-corner document is found or the AI runtime is unavailable.
     */
    fun detect(bitmap: Bitmap): DocumentEdgeDetector.DetectionResult? {
        if (bitmap.isRecycled || bitmap.width < 24 || bitmap.height < 24) return null
        val session = ensureSession() ?: return null
        val env = ortEnv ?: return null

        val scaled = if (bitmap.width != INPUT_SIZE || bitmap.height != INPUT_SIZE) {
            Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)
        } else {
            bitmap
        }

        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        try {
            scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }

        val planeSize = INPUT_SIZE * INPUT_SIZE
        val inputData = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        val gOffset = planeSize
        val rOffset = planeSize * 2

        // DocAligner expects BGR channel order in NCHW [1, 3, 256, 256], normalized to [0..1]
        for (i in 0 until planeSize) {
            val px = pixels[i]
            inputData[i] = (px and 0xFF) * inv255                 // B
            inputData[gOffset + i] = ((px shr 8) and 0xFF) * inv255  // G
            inputData[rOffset + i] = ((px shr 16) and 0xFF) * inv255 // R
        }

        val inputName = session.inputNames.firstOrNull() ?: "img"
        val shape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())

        return try {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
                session.run(Collections.singletonMap(inputName, inputTensor)).use { results ->
                    val outTensor = results[0] as? OnnxTensor ?: return null
                    val outShape = outTensor.info.shape
                    if (outShape.size != 4 || outShape[1] < 4L) return null
                    val hmH = outShape[2].toInt()
                    val hmW = outShape[3].toInt()
                    val buf = outTensor.floatBuffer
                    val hmSize = hmH * hmW
                    val raw = FloatArray(4 * hmSize)
                    buf.rewind()
                    buf.get(raw)

                    decodeHeatmapsToResult(raw, hmW, hmH, bitmap.width.toFloat(), bitmap.height.toFloat())
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "ONNX inference failed; falling back to CV detector", t)
            null
        }
    }

    internal fun decodeHeatmapsToResult(
        heatmaps: FloatArray,
        hmW: Int,
        hmH: Int,
        origWidth: Float,
        origHeight: Float
    ): DocumentEdgeDetector.DetectionResult? {
        val hmSize = hmW * hmH
        if (heatmaps.size < 4 * hmSize || hmW < 8 || hmH < 8) return null

        val points = ArrayList<NormalizedPoint>(4)
        var confSum = 0f
        var minConf = Float.MAX_VALUE

        for (c in 0 until 4) {
            val offset = c * hmSize
            var peakVal = -1f
            var peakX = 0
            var peakY = 0

            for (y in 0 until hmH) {
                val row = offset + y * hmW
                for (x in 0 until hmW) {
                    val v = heatmaps[row + x]
                    if (v > peakVal) {
                        peakVal = v
                        peakX = x
                        peakY = y
                    }
                }
            }

            if (peakVal < MIN_CORNER_CONFIDENCE) return null
            confSum += peakVal
            if (peakVal < minConf) minConf = peakVal

            // Sub-pixel weighted centroid within local peak neighborhood (ignores secondary faint blobs)
            val cutoff = max(HEATMAP_THRESHOLD, peakVal * 0.45f)
            val x0 = max(0, peakX - PEAK_WINDOW_RADIUS)
            val x1 = min(hmW - 1, peakX + PEAK_WINDOW_RADIUS)
            val y0 = max(0, peakY - PEAK_WINDOW_RADIUS)
            val y1 = min(hmH - 1, peakY + PEAK_WINDOW_RADIUS)

            var sumW = 0.0
            var sumXW = 0.0
            var sumYW = 0.0
            for (y in y0..y1) {
                val row = offset + y * hmW
                for (x in x0..x1) {
                    val v = heatmaps[row + x]
                    if (v >= cutoff) {
                        val w = v.toDouble()
                        sumW += w
                        sumXW += x * w
                        sumYW += y * w
                    }
                }
            }

            if (sumW <= 0.0) return null
            val nx = (sumXW / sumW / (hmW - 1).toDouble()).toFloat().coerceIn(0f, 1f)
            val ny = (sumYW / sumW / (hmH - 1).toDouble()).toFloat().coerceIn(0f, 1f)
            points.add(NormalizedPoint(nx, ny))
        }

        val avgConf = confSum / 4f
        if (avgConf < MIN_AVERAGE_CONFIDENCE) return null

        val quad = DocumentQuad.fromUnorderedPoints(points)
        if (!quad.isConvex()) return null

        val area = quad.area()
        if (area < 0.04f || area > 0.995f) return null

        val angles = quad.interiorAnglesDegrees(origWidth, origHeight)
        if (angles.any { it < 28f || it > 152f }) return null

        val corners = quad.asList()
        for (i in 0 until 4) {
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            if (hypot(b.x - a.x, b.y - a.y) < 0.08f) return null
        }

        // Confidence combines minimum corner peak and average heatmap certainty
        val confidence = (0.45f * minConf + 0.55f * avgConf).coerceIn(0f, 1f)
        return DocumentEdgeDetector.DetectionResult(
            quad = quad,
            confidence = confidence,
            isFallback = false
        )
    }

    private fun ensureSession(): OrtSession? {
        ortSession?.let { return it }
        if (initFailed) return null
        val ctx = appContext ?: return null

        synchronized(sessionLock) {
            ortSession?.let { return it }
            if (initFailed) return null

            return try {
                val modelBytes = ctx.assets.open(MODEL_ASSET_PATH).use { it.readBytes() }
                val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                val session = env.createSession(modelBytes, opts)
                ortSession = session
                Log.i(TAG, "Loaded DocAligner LCNet-100 ONNX (${modelBytes.size / 1024} KB)")
                session
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to initialize ONNX Runtime; using classical CV detector", t)
                initFailed = true
                null
            }
        }
    }
}
