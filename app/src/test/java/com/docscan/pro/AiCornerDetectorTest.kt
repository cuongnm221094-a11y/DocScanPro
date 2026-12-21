package com.docscan.pro

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.docscan.pro.imaging.AiDocumentCornerDetector
import com.docscan.pro.imaging.DocumentEdgeDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.exp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiCornerDetectorTest {

    @Test
    fun decodesSubPixelGaussianHeatmapsAndIgnoresFaintDistractors() {
        val w = 128
        val h = 128
        val heatmaps = FloatArray(4 * w * h)

        val targets = listOf(
            Pair(0.14f, 0.12f), // TL
            Pair(0.82f, 0.16f), // TR
            Pair(0.84f, 0.86f), // BR
            Pair(0.11f, 0.88f)  // BL
        )

        for (c in 0 until 4) {
            val tx = targets[c].first * (w - 1)
            val ty = targets[c].second * (h - 1)
            val offset = c * w * h
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val dx = x - tx
                    val dy = y - ty
                    val g = 0.92f * exp(-(dx * dx + dy * dy) / (2f * 3.0f * 3.0f))
                    heatmaps[offset + y * w + x] = g
                }
            }
            // Inject a faint distractor peak far away on TR channel (must be ignored by local peak window!)
            if (c == 1) {
                heatmaps[offset + 4 * w + 120] = 0.42f
            }
        }

        val res = AiDocumentCornerDetector.decodeHeatmapsToResult(heatmaps, w, h, 1000f, 1400f)
        assertNotNull("Valid 4-corner heatmaps must decode cleanly", res)
        res!!
        assertFalse(res.isFallback)
        assertTrue("Confidence should be high (${res.confidence})", res.confidence > 0.85f)

        assertTrue(
            "TL accurate: ${res.quad.topLeft}",
            abs(res.quad.topLeft.x - 0.14f) < 0.015f && abs(res.quad.topLeft.y - 0.12f) < 0.015f
        )
        assertTrue(
            "TR accurate: ${res.quad.topRight}",
            abs(res.quad.topRight.x - 0.82f) < 0.015f && abs(res.quad.topRight.y - 0.16f) < 0.015f
        )
        assertTrue(
            "BR accurate: ${res.quad.bottomRight}",
            abs(res.quad.bottomRight.x - 0.84f) < 0.015f && abs(res.quad.bottomRight.y - 0.86f) < 0.015f
        )
        assertTrue(
            "BL accurate: ${res.quad.bottomLeft}",
            abs(res.quad.bottomLeft.x - 0.11f) < 0.015f && abs(res.quad.bottomLeft.y - 0.88f) < 0.015f
        )
    }

    @Test
    fun rejectsLowConfidenceBlankHeatmaps() {
        val blank = FloatArray(4 * 128 * 128) { 0.05f }
        val res = AiDocumentCornerDetector.decodeHeatmapsToResult(blank, 128, 128, 800f, 1000f)
        assertNull("Low-confidence heatmaps must return null", res)
    }

    @Test
    fun onnxAiDetectorRejectsEmptyWoodDeskWithoutFalsePositives() {
        val app = ApplicationProvider.getApplicationContext<DocScanApp>()
        AiDocumentCornerDetector.init(app)
        assertTrue("ONNX Runtime DocAligner model must load cleanly", AiDocumentCornerDetector.isAvailable())

        val w = 256
        val h = 256
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val grain = (x * 5 + y * 2) % 14
            Color.rgb(74 + grain, 58 + grain / 2, 42)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        val aiRes = AiDocumentCornerDetector.detect(bmp)
        bmp.recycle()
        assertNull("Empty desk must not produce false document corners", aiRes)
    }

    @Test
    fun onnxAiDetectorFindsDocumentOnClutteredDeskWithLaptopAndEarbud() {
        val app = ApplicationProvider.getApplicationContext<DocScanApp>()
        AiDocumentCornerDetector.init(app)
        assertTrue("ONNX Runtime DocAligner model must load cleanly", AiDocumentCornerDetector.isAvailable())

        val w = 360
        val h = 480
        val pixels = IntArray(w * h)

        val gtTL = Pair(0.12f * w, 0.12f * h)
        val gtTR = Pair(0.76f * w, 0.15f * h)
        val gtBR = Pair(0.76f * w, 0.78f * h)
        val gtBL = Pair(0.11f * w, 0.80f * h)

        fun pointInQuad(px: Float, py: Float): Boolean {
            val pts = listOf(gtTL, gtTR, gtBR, gtBL)
            var pos = 0
            var neg = 0
            for (i in 0 until 4) {
                val (ax, ay) = pts[i]
                val (bx, by) = pts[(i + 1) % 4]
                val cross = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
                if (cross >= 0f) pos++ else neg++
            }
            return pos == 4 || neg == 4
        }

        // Precompute realistic varied-length paragraph rows
        val lineYs = (0 until 18).map { row ->
            val y0 = ((0.20f + row * 0.028f) * h).toInt()
            val xEnd = ((if (row % 4 != 3) 0.68f else 0.48f) * w).toInt()
            Triple(y0, y0 + 2, xEnd)
        }
        val lineXStart = (0.18f * w).toInt()

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                val px = when {
                    pointInQuad(x.toFloat(), y.toFloat()) -> {
                        val isText = x >= lineXStart && lineYs.any { (y0, y1, xEnd) -> y in y0 until y1 && x < xEnd }
                        if (isText) Color.rgb(70, 70, 74) else Color.rgb(228, 230, 232)
                    }
                    // Adjacent silver laptop right next to paper
                    nx >= 0.80f && ny in 0.20f..0.88f -> Color.rgb(122, 124, 126)
                    // Dark earbud case near top-right corner
                    ((nx - 0.86f) * (nx - 0.86f) / 0.0064f + (ny - 0.08f) * (ny - 0.08f) / 0.0030f) <= 1f ->
                        Color.rgb(24, 24, 26)
                    // Textured brown wooden desk
                    else -> {
                        val grain = ((x * 5 + y * 2) % 16)
                        Color.rgb(92 + grain, 78 + grain / 2, 58)
                    }
                }
                pixels[y * w + x] = px
            }
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)

        val result = DocumentEdgeDetector.detectFromBitmap(bmp, allowFallback = false)
        bmp.recycle()

        assertNotNull("AI detector must find the paper sheet despite laptop/earbud clutter", result)
        result!!
        assertFalse("Must be genuine AI detection, not fallback", result.isFallback)
        assertTrue("Confidence should be high (${result.confidence})", result.confidence >= 0.65f)

        // Crucially: Top-Right & Bottom-Right corners MUST stay locked onto paper (0.76, 0.15) & (0.76, 0.78),
        // NOT pulled toward the adjacent laptop or top-right earbud!
        assertTrue(
            "TL near (0.12, 0.12), got ${result.quad.topLeft}",
            abs(result.quad.topLeft.x - 0.12f) < 0.07f && abs(result.quad.topLeft.y - 0.12f) < 0.07f
        )
        assertTrue(
            "TR tightly locked near (0.76, 0.15), NOT pulled to earbud! got ${result.quad.topRight}",
            abs(result.quad.topRight.x - 0.76f) < 0.05f && abs(result.quad.topRight.y - 0.15f) < 0.05f
        )
        assertTrue(
            "BR tightly locked near (0.76, 0.78), got ${result.quad.bottomRight}",
            abs(result.quad.bottomRight.x - 0.76f) < 0.05f && abs(result.quad.bottomRight.y - 0.78f) < 0.05f
        )
        assertTrue(
            "BL near (0.11, 0.80), got ${result.quad.bottomLeft}",
            abs(result.quad.bottomLeft.x - 0.11f) < 0.06f && abs(result.quad.bottomLeft.y - 0.80f) < 0.06f
        )
    }
}
