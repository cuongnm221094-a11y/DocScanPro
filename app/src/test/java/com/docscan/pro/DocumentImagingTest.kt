package com.docscan.pro

import com.docscan.pro.imaging.DocumentEdgeDetector
import com.docscan.pro.imaging.DocumentFilterEngine
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.NormalizedPoint
import com.docscan.pro.imaging.QuadSmoother
import com.docscan.pro.imaging.ScanFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DocumentImagingTest {

    @Test
    fun quadOrderingAndGeometryAreConsistent() {
        val shuffled = listOf(
            NormalizedPoint(0.85f, 0.80f), // BR
            NormalizedPoint(0.15f, 0.12f), // TL
            NormalizedPoint(0.12f, 0.82f), // BL
            NormalizedPoint(0.82f, 0.15f)  // TR
        )
        val quad = DocumentQuad.fromUnorderedPoints(shuffled)
        assertTrue(quad.isConvex())
        assertTrue(quad.topLeft.x < 0.2f && quad.topLeft.y < 0.2f)
        assertTrue(quad.topRight.x > 0.7f && quad.topRight.y < 0.2f)
        assertTrue(quad.bottomRight.x > 0.7f && quad.bottomRight.y > 0.7f)
        assertTrue(quad.bottomLeft.x < 0.2f && quad.bottomLeft.y > 0.7f)
        assertTrue(quad.area() in 0.40f..0.55f)

        val (outW, outH) = quad.computeOutputDimensions(2000, 3000, maxDimension = 2400)
        assertTrue("Output width reasonable", outW in 1100..1600)
        assertTrue("Output height reasonable", outH in 1800..2400)
    }

    @Test
    fun edgeDetectorAccuratelyFindsPerspectiveSkewedDocument() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        // Perspective-skewed white paper quad on a dark wooden desk background
        val gtTL = Pair(0.18f * w, 0.14f * h)
        val gtTR = Pair(0.84f * w, 0.19f * h)
        val gtBR = Pair(0.90f * w, 0.86f * h)
        val gtBL = Pair(0.12f * w, 0.82f * h)

        fun pointInQuad(px: Float, py: Float): Boolean {
            val pts = listOf(gtTL, gtTR, gtBR, gtBL)
            var positive = 0
            var negative = 0
            for (i in 0 until 4) {
                val (ax, ay) = pts[i]
                val (bx, by) = pts[(i + 1) % 4]
                val cross = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
                if (cross >= 0f) positive++ else negative++
            }
            return positive == 4 || negative == 4
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                val inside = pointInQuad(x.toFloat(), y.toFloat())
                val color = if (inside) {
                    // Add simulated dark text lines inside the paper so detector ignores internal text!
                    val isTextLine = (y in 80..220) && (y % 18 in 0..3) && (x in 65..175)
                    if (isTextLine) 0xFF282828.toInt() else 0xFFF2F0EA.toInt()
                } else {
                    // Warm dark brown desk texture
                    val grain = ((x * 7 + y * 3) % 14)
                    val r = 62 + grain
                    val g = 46 + grain / 2
                    val b = 34
                    (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                pixels[y * w + x] = color
            }
        }

        val result = DocumentEdgeDetector.detectFromArgbPixels(pixels, w, h, allowFallback = false)
        assertNotNull("Detector should detect clear paper sheet", result)
        result!!
        assertFalse("Should not be fallback", result.isFallback)
        assertTrue("Confidence should be solid (${result.confidence})", result.confidence >= 0.35f)

        val tol = 0.07f
        assertTrue("TL close: ${result.quad.topLeft}", abs(result.quad.topLeft.x - 0.18f) < tol && abs(result.quad.topLeft.y - 0.14f) < tol)
        assertTrue("TR close: ${result.quad.topRight}", abs(result.quad.topRight.x - 0.84f) < tol && abs(result.quad.topRight.y - 0.19f) < tol)
        assertTrue("BR close: ${result.quad.bottomRight}", abs(result.quad.bottomRight.x - 0.90f) < tol && abs(result.quad.bottomRight.y - 0.86f) < tol)
        assertTrue("BL close: ${result.quad.bottomLeft}", abs(result.quad.bottomLeft.x - 0.12f) < tol && abs(result.quad.bottomLeft.y - 0.82f) < tol)
    }

    @Test
    fun edgeDetectorReturnsNullOnBlankUniformFrame() {
        val w = 160
        val h = 160
        val uniform = IntArray(w * h) { 0xFF808080.toInt() }
        val result = DocumentEdgeDetector.detectFromArgbPixels(uniform, w, h, allowFallback = false)
        assertNull("Uniform blank frame should not trigger false detection", result)
    }

    @Test
    fun autoColorAndAdaptiveBwNormalizeUnevenShadowAndPreserveInk() {
        val w = 120
        val h = 120
        val src = IntArray(w * h)

        // Paper with strong horizontal shadow gradient (bright left 230 -> dim right 115) + dark text stripe in center
        for (y in 0 until h) {
            for (x in 0 until w) {
                val bg = (230 - (x * 115) / w).coerceIn(100, 240)
                val isInk = (y in 54..60) && (x in 20..100)
                val v = if (isInk) (bg * 0.25f).toInt() else bg
                src[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }

        val autoColored = DocumentFilterEngine.applyFilterToPixels(src, w, h, ScanFilter.AUTO_COLOR)
        val leftPaperLuma = (autoColored[20 * w + 15] shr 16) and 0xFF
        val shadowedPaperLuma = (autoColored[20 * w + 105] shr 16) and 0xFF
        val inkLuma = (autoColored[57 * w + 60] shr 16) and 0xFF

        assertTrue("Bright paper should become near-white ($leftPaperLuma)", leftPaperLuma >= 235)
        assertTrue("Shadowed paper should be lifted bright ($shadowedPaperLuma)", shadowedPaperLuma >= 210)
        assertTrue("Ink text must remain dark and legible ($inkLuma)", inkLuma < 110)

        val bw = DocumentFilterEngine.applyFilterToPixels(src, w, h, ScanFilter.BLACK_AND_WHITE)
        val bwShadowBg = bw[20 * w + 105] and 0xFF
        val bwInk = bw[57 * w + 60] and 0xFF
        assertEquals("B&W background even in shadow should be pure white", 255, bwShadowBg)
        assertTrue("B&W ink should be dark black ($bwInk)", bwInk < 40)
    }

    @Test
    fun quadSmootherTriggersAutoCaptureOnlyAfterHoldingSteady() {
        val smoother = QuadSmoother(holdDurationMs = 1000L)
        val q1 = DocumentQuad.DEFAULT_INSET
        val qSlightJitter = DocumentQuad(
            NormalizedPoint(0.085f, 0.082f),
            NormalizedPoint(0.918f, 0.081f),
            NormalizedPoint(0.921f, 0.919f),
            NormalizedPoint(0.079f, 0.922f)
        )

        val s0 = smoother.update(q1, 0L)
        assertFalse(s0.shouldAutoCapture)

        val s500 = smoother.update(qSlightJitter, 500L)
        assertFalse(s500.shouldAutoCapture)
        assertTrue("Halfway progress expected", s500.stabilityProgress in 0.45f..0.55f)

        val s1100 = smoother.update(qSlightJitter, 1100L)
        assertTrue("Should trigger auto capture after holding steady", s1100.shouldAutoCapture)
    }

    @Test
    fun morphologicalFilterPreservesSolidBoldBlocksAndRedStampsWithoutWashout() {
        val w = 240
        val h = 240
        val src = IntArray(w * h)

        // Warm indoor-lit paper with shadow gradient + large solid dark block (logo/bold title) + red stamp
        for (y in 0 until h) {
            for (x in 0 until w) {
                val rBg = (210 - (x * 65) / w).coerceIn(120, 220)
                val gBg = (200 - (x * 65) / w).coerceIn(110, 210)
                val bBg = (182 - (x * 60) / w).coerceIn(95, 195)

                val inSolidBlock = (x in 40..72) && (y in 40..72)
                val inRedStamp = (x in 150..180) && (y in 140..170)

                val px = when {
                    inSolidBlock -> (0xFF shl 24) or (28 shl 16) or (28 shl 8) or 28
                    inRedStamp -> (0xFF shl 24) or (165 shl 16) or (28 shl 8) or 28
                    else -> (0xFF shl 24) or (rBg shl 16) or (gBg shl 8) or bBg
                }
                src[y * w + x] = px
            }
        }

        val enhanced = DocumentFilterEngine.applyFilterToPixels(src, w, h, ScanFilter.AUTO_COLOR)
        val centerBlock = enhanced[56 * w + 56]
        val blockR = (centerBlock shr 16) and 0xFF
        val blockG = (centerBlock shr 8) and 0xFF
        val blockB = centerBlock and 0xFF
        assertTrue("Solid dark block center must stay solid dark, not hollowed ($blockR,$blockG,$blockB)", blockR < 65 && blockG < 65 && blockB < 65)

        val stamp = enhanced[155 * w + 165]
        val stampR = (stamp shr 16) and 0xFF
        val stampG = (stamp shr 8) and 0xFF
        val stampB = stamp and 0xFF
        assertTrue("Red stamp must stay vivid red ($stampR,$stampG,$stampB)", stampR > 180 && stampG < 90 && stampB < 90)

        val shadowedPaper = enhanced[200 * w + 215]
        val paperR = (shadowedPaper shr 16) and 0xFF
        val paperB = shadowedPaper and 0xFF
        assertTrue("Warm shadowed paper must turn neutral clean white ($paperR,$paperB)", paperR >= 235 && paperB >= 235)

        val bw = DocumentFilterEngine.applyFilterToPixels(src, w, h, ScanFilter.BLACK_AND_WHITE)
        val bwBlockCenter = bw[56 * w + 56] and 0xFF
        assertEquals("B&W solid block center must be pure black 0 (zero hollowing!)", 0, bwBlockCenter)
    }

    @Test
    fun adobeScanGradeFilterLiftsEdgeShadowToPureWhiteDeepensHazyInkAndKeepsThinTableLines() {
        val w = 240
        val h = 240
        val src = IntArray(w * h)

        // Mimic real indoor smartphone photo: paper center ~175, left edge shadow ~145,
        // hazy printed text ~80 (ratio 0.45), thin gray table line ~138 (ratio 0.79)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val edgeShadow = if (x < 42) 144 + (x * 30) / 42 else 174
                val isTextStroke = (y in 80..92 && x in 70..170 && ((x / 4) % 2 == 0)) ||
                    (y in 120..128 && x in 70..170)
                val isThinTableLine = (y == 160 && x in 50..200)
                val isYellowHighlight = (y in 190..205 && x in 70..140)

                val px = when {
                    isTextStroke -> (0xFF shl 24) or (78 shl 16) or (80 shl 8) or 82
                    isThinTableLine -> (0xFF shl 24) or (136 shl 16) or (138 shl 8) or 140
                    isYellowHighlight -> (0xFF shl 24) or (176 shl 16) or (172 shl 8) or 65
                    else -> (0xFF shl 24) or (edgeShadow shl 16) or ((edgeShadow + 2) shl 8) or (edgeShadow + 4)
                }
                src[y * w + x] = px
            }
        }

        val out = DocumentFilterEngine.applyFilterToPixels(src, w, h, ScanFilter.AUTO_COLOR)

        // 1) Left shadowed margin MUST become pure crisp white (>= 250, zero left-side gray haze!)
        val leftMargin = out[40 * w + 12]
        val leftMarginLuma = ((leftMargin shr 16) and 0xFF)
        assertTrue("Left shadowed paper margin must lift to pure white ($leftMarginLuma)", leftMarginLuma >= 250)

        // 2) Hazy gray printed text (raw luma ~80) MUST deepen to crisp jet-black (<= 48, not gray 127!)
        val textPx = out[124 * w + 110]
        val textLuma = (textPx shr 16) and 0xFF
        assertTrue("Hazy smartphone text must deepen to crisp jet black ($textLuma)", textLuma <= 48)

        // 3) Thin gray table border (ratio 0.79) MUST stay clearly visible (NOT clipped to white 255!)
        val tableLinePx = out[160 * w + 120]
        val tableLineLuma = (tableLinePx shr 16) and 0xFF
        assertTrue("Thin gray table line must stay continuous & visible ($tableLineLuma)", tableLineLuma <= 195)

        // 4) Yellow highlighter must preserve strong yellow chroma
        val hiPx = out[198 * w + 100]
        val hiR = (hiPx shr 16) and 0xFF
        val hiG = (hiPx shr 8) and 0xFF
        val hiB = hiPx and 0xFF
        assertTrue("Yellow highlighter must remain clearly yellow ($hiR,$hiG,$hiB)", hiR > 210 && hiG > 200 && hiB < 140)
    }
}
