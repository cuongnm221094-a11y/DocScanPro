package com.docscan.pro.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class ScanFilter(val displayNameVi: String) {
    ORIGINAL("Gốc"),
    AUTO_COLOR("Tự nhiên"),
    BRIGHTEN("Làm sáng"),
    SOFT_COLOR("Màu dịu"),
    LIGHT_COLOR("Tài liệu màu"),
    INK_CRISP("Nét mực"),
    GRAYSCALE("Thang xám"),
    BLACK_AND_WHITE("Đen trắng"),
    WHITEBOARD("Bảng trắng");

    companion object {
        fun fromNameOrDefault(name: String?): ScanFilter =
            entries.firstOrNull { it.name == name } ?: AUTO_COLOR
    }
}

enum class FilterIntensity(val displayNameVi: String, val factor: Float) {
    LIGHT("Nhẹ", 0.65f),
    MEDIUM("Vừa", 1.0f),
    STRONG("Mạnh", 1.35f);

    companion object {
        fun fromFactor(value: Float): FilterIntensity = when {
            value < 0.82f -> LIGHT
            value > 1.18f -> STRONG
            else -> MEDIUM
        }
    }
}

/**
 * Adobe Scan–grade document enhancement engine using:
 * 1. **Multi-Scale Morphological Closing Illumination Normalization**:
 *    Tight morphological closing (`dilate + erode`) follows uneven edge shadows and vignetting
 *    right up to the paper border without bleeding bright center paper into shadowed margins,
 *    while seamlessly falling back to wide-scale dilation only inside large solid dark logos/photos
 *    (zero hollowing, zero gray margin haze).
 * 2. **Adaptive Histogram Tone Curve + Adjustable Intensity (`Nhẹ / Vừa / Mạnh`)**:
 *    Auto-calibrates paper white-point and dark-ink black-point from the inner 90% of the page,
 *    lifting dim/cloudy smartphone paper to pure white (`255`) and deepening hazy gray ink to crisp
 *    jet black (`~20–35`) while keeping thin table borders continuous.
 * 3. **Dark-Biased Micro-Sharpening (`Chi tiết`) & Chroma Preservation**:
 *    Sharpens fine Vietnamese diacritics (`ắ, ệ, ộ, ư, Đ`) without white-halo erosion and preserves
 *    vivid red stamps, blue signatures, yellow highlighters, and colored logos on pure neutral white.
 */
object DocumentFilterEngine {

    private class BackgroundSurface(
        val gw: Int,
        val gh: Int,
        val bgR: FloatArray,
        val bgG: FloatArray,
        val bgB: FloatArray
    )

    fun applyFilter(
        source: Bitmap,
        filter: ScanFilter,
        brightness: Float = 0f,
        contrast: Float = 1f,
        filterIntensity: Float = 1.0f,
        sharpness: Float = 0f
    ): Bitmap {
        if (filter == ScanFilter.ORIGINAL && brightness == 0f && contrast == 1f && sharpness == 0f) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val processed = applyFilterToPixels(
            src = pixels,
            width = w,
            height = h,
            filter = filter,
            brightness = brightness,
            contrast = contrast,
            filterIntensity = filterIntensity,
            sharpness = sharpness
        )
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(processed, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Pure-Kotlin pixel processing pipeline (directly unit-testable on JVM).
     */
    fun applyFilterToPixels(
        src: IntArray,
        width: Int,
        height: Int,
        filter: ScanFilter,
        brightness: Float = 0f,
        contrast: Float = 1f,
        filterIntensity: Float = 1.0f,
        sharpness: Float = 0f
    ): IntArray {
        val intensity = filterIntensity.coerceIn(0.45f, 1.50f)
        val sharpDelta = sharpness.coerceIn(-0.5f, 1.0f)

        val base = when (filter) {
            ScanFilter.ORIGINAL -> {
                val copy = src.copyOf()
                if (sharpDelta > 0.04f) {
                    applyUnsharpMaskInPlace(copy, width, height, amount = sharpDelta * 0.65f)
                }
                copy
            }

            // Adobe Scan Auto Color (Default): snow-white paper, deep jet-black crisp text, vivid stamps/colors
            ScanFilter.AUTO_COLOR -> applyAdobeGradeColor(
                src = src,
                width = width,
                height = height,
                whitePointFactor = (0.945f - (intensity - 1f) * 0.045f).coerceIn(0.87f, 0.97f),
                whitePointMin = 0.87f,
                whitePointMax = 0.96f,
                blackPointScale = (0.84f * (0.86f + 0.14f * intensity)).coerceIn(0.65f, 0.96f),
                blackPointMin = 0.14f,
                blackPointMax = 0.46f,
                inkGamma = (1.38f * (0.80f + 0.20f * intensity)).coerceIn(1.08f, 1.75f),
                saturationBoost = (1.25f * (0.88f + 0.12f * intensity)).coerceIn(1.05f, 1.48f),
                darkSharpen = (0.55f + sharpDelta * 0.55f).coerceIn(0.10f, 1.25f),
                lightSharpen = (0.25f + sharpDelta * 0.22f).coerceIn(0.0f, 0.55f),
                blendOriginal = if (intensity < 1f) ((1f - intensity) * 0.45f).coerceIn(0f, 0.28f) else 0f
            )

            // Brighten: gently lifts shadows & dark indoor photos while preserving natural paper softness
            ScanFilter.BRIGHTEN -> applyAdobeGradeColor(
                src = src,
                width = width,
                height = height,
                whitePointFactor = (0.97f - (intensity - 1f) * 0.035f).coerceIn(0.91f, 0.985f),
                whitePointMin = 0.90f,
                whitePointMax = 0.98f,
                blackPointScale = (0.52f * intensity).coerceIn(0.32f, 0.72f),
                blackPointMin = 0.06f,
                blackPointMax = 0.28f,
                inkGamma = (1.12f * (0.88f + 0.12f * intensity)).coerceIn(0.98f, 1.32f),
                saturationBoost = 1.08f,
                darkSharpen = (0.32f + sharpDelta * 0.45f).coerceIn(0.05f, 0.95f),
                lightSharpen = (0.14f + sharpDelta * 0.18f).coerceIn(0.0f, 0.40f),
                blendOriginal = (0.20f * (1.2f - intensity * 0.5f)).coerceIn(0.05f, 0.30f)
            )

            // Soft Color: natural balanced look for magazines, brochures, colored charts & photos
            ScanFilter.SOFT_COLOR -> applyAdobeGradeColor(
                src = src,
                width = width,
                height = height,
                whitePointFactor = (0.96f - (intensity - 1f) * 0.03f).coerceIn(0.90f, 0.975f),
                whitePointMin = 0.90f,
                whitePointMax = 0.97f,
                blackPointScale = (0.64f * intensity).coerceIn(0.42f, 0.80f),
                blackPointMin = 0.08f,
                blackPointMax = 0.32f,
                inkGamma = (1.18f * (0.85f + 0.15f * intensity)).coerceIn(1.02f, 1.42f),
                saturationBoost = 1.12f,
                darkSharpen = (0.38f + sharpDelta * 0.45f).coerceIn(0.05f, 1.0f),
                lightSharpen = (0.16f + sharpDelta * 0.18f).coerceIn(0.0f, 0.42f),
                blendOriginal = if (intensity < 1f) ((1f - intensity) * 0.55f).coerceIn(0f, 0.32f) else 0.08f
            )

            // Vivid Color Document: extra contrast & rich ink/colors for faded prints or dim light
            ScanFilter.LIGHT_COLOR -> applyAdobeGradeColor(
                src = src,
                width = width,
                height = height,
                whitePointFactor = (0.925f - (intensity - 1f) * 0.045f).coerceIn(0.85f, 0.95f),
                whitePointMin = 0.85f,
                whitePointMax = 0.94f,
                blackPointScale = (0.88f * (0.86f + 0.14f * intensity)).coerceIn(0.70f, 0.98f),
                blackPointMin = 0.18f,
                blackPointMax = 0.48f,
                inkGamma = (1.48f * (0.82f + 0.18f * intensity)).coerceIn(1.18f, 1.85f),
                saturationBoost = (1.40f * (0.88f + 0.12f * intensity)).coerceIn(1.15f, 1.65f),
                darkSharpen = (0.65f + sharpDelta * 0.55f).coerceIn(0.15f, 1.35f),
                lightSharpen = (0.25f + sharpDelta * 0.22f).coerceIn(0.0f, 0.55f),
                blendOriginal = if (intensity < 1f) ((1f - intensity) * 0.35f).coerceIn(0f, 0.22f) else 0f
            )

            // Ink Crisp: laser-printed look for Vietnamese forms, invoices, contracts & receipts
            ScanFilter.INK_CRISP -> applyAdobeGradeColor(
                src = src,
                width = width,
                height = height,
                whitePointFactor = (0.91f - (intensity - 1f) * 0.045f).coerceIn(0.84f, 0.935f),
                whitePointMin = 0.83f,
                whitePointMax = 0.93f,
                blackPointScale = (0.92f * (0.88f + 0.12f * intensity)).coerceIn(0.75f, 1.0f),
                blackPointMin = 0.22f,
                blackPointMax = 0.52f,
                inkGamma = (1.62f * (0.84f + 0.16f * intensity)).coerceIn(1.30f, 2.0f),
                saturationBoost = 1.28f,
                darkSharpen = (0.82f + sharpDelta * 0.55f).coerceIn(0.25f, 1.45f),
                lightSharpen = (0.28f + sharpDelta * 0.20f).coerceIn(0.0f, 0.55f),
                blendOriginal = 0f
            )

            ScanFilter.GRAYSCALE -> applyAdobeGradeGrayscale(
                src = src,
                width = width,
                height = height,
                intensity = intensity,
                sharpDelta = sharpDelta
            )

            ScanFilter.BLACK_AND_WHITE -> applyAdobeGradeBlackAndWhite(
                src = src,
                width = width,
                height = height,
                intensity = intensity
            )

            ScanFilter.WHITEBOARD -> applyAdobeGradeColor(
                src = src,
                width = width,
                height = height,
                whitePointFactor = (0.90f - (intensity - 1f) * 0.04f).coerceIn(0.83f, 0.93f),
                whitePointMin = 0.82f,
                whitePointMax = 0.92f,
                blackPointScale = (0.85f * (0.86f + 0.14f * intensity)).coerceIn(0.68f, 0.96f),
                blackPointMin = 0.16f,
                blackPointMax = 0.44f,
                inkGamma = (1.45f * (0.84f + 0.16f * intensity)).coerceIn(1.15f, 1.80f),
                saturationBoost = (1.55f * (0.88f + 0.12f * intensity)).coerceIn(1.25f, 1.80f),
                darkSharpen = (0.60f + sharpDelta * 0.50f).coerceIn(0.15f, 1.25f),
                lightSharpen = (0.25f + sharpDelta * 0.20f).coerceIn(0.0f, 0.55f),
                blendOriginal = 0f
            )
        }

        if (brightness != 0f || contrast != 1f) {
            applyBrightnessContrastInPlace(base, brightness, contrast)
        }
        return base
    }

    /**
     * Estimates the smooth local paper illumination surface using 85th-percentile cell sampling +
     * Multi-Scale Morphological Closing (`dilate + erode`) fused with wide dilation only inside
     * solid dark blocks/photos so shadowed margins are lifted cleanly to pure white.
     */
    private fun estimateBackgroundSurface(src: IntArray, width: Int, height: Int): BackgroundSurface {
        val maxGrid = 128
        val scale = min(1f, maxGrid.toFloat() / max(width, height).toFloat())
        val gw = (width * scale).roundToInt().coerceAtLeast(12)
        val gh = (height * scale).roundToInt().coerceAtLeast(12)

        val cellR = FloatArray(gw * gh)
        val cellG = FloatArray(gw * gh)
        val cellB = FloatArray(gw * gh)

        val lumaBuf = IntArray(64)
        val pxBuf = IntArray(64)

        for (gy in 0 until gh) {
            val y0 = (gy * height) / gh
            val y1 = max(y0 + 1, ((gy + 1) * height) / gh)
            val stepY = max(1, (y1 - y0) / 8)
            for (gx in 0 until gw) {
                val x0 = (gx * width) / gw
                val x1 = max(x0 + 1, ((gx + 1) * width) / gw)
                val stepX = max(1, (x1 - x0) / 8)

                var count = 0
                var y = y0
                while (y < y1 && count < 64) {
                    val row = y * width
                    var x = x0
                    while (x < x1 && count < 64) {
                        val px = src[row + x]
                        val r = (px shr 16) and 0xFF
                        val g = (px shr 8) and 0xFF
                        val b = px and 0xFF
                        lumaBuf[count] = (77 * r + 150 * g + 29 * b) shr 8
                        pxBuf[count] = px
                        count++
                        x += stepX
                    }
                    y += stepY
                }

                val idx = gy * gw + gx
                if (count > 0) {
                    // 85th-percentile brightness inside cell (rejects dark text + single specular spikes)
                    val sortedL = lumaBuf.copyOf(count)
                    sortedL.sort()
                    val p85 = sortedL[((count - 1) * 85) / 100]
                    var sumR = 0L
                    var sumG = 0L
                    var sumB = 0L
                    var kept = 0
                    for (i in 0 until count) {
                        if (lumaBuf[i] >= p85) {
                            val px = pxBuf[i]
                            sumR += (px shr 16) and 0xFF
                            sumG += (px shr 8) and 0xFF
                            sumB += px and 0xFF
                            kept++
                        }
                    }
                    if (kept > 0) {
                        cellR[idx] = (sumR.toFloat() / kept).coerceAtLeast(48f)
                        cellG[idx] = (sumG.toFloat() / kept).coerceAtLeast(48f)
                        cellB[idx] = (sumB.toFloat() / kept).coerceAtLeast(48f)
                    } else {
                        cellR[idx] = 210f
                        cellG[idx] = 210f
                        cellB[idx] = 210f
                    }
                } else {
                    cellR[idx] = 210f
                    cellG[idx] = 210f
                    cellB[idx] = 210f
                }
            }
        }

        val rTight = max(3, min(gw, gh) / 24)
        val rWide = max(6, min(gw, gh) / 9)

        val bgR = buildMultiScaleChannelBg(cellR, gw, gh, rTight, rWide)
        val bgG = buildMultiScaleChannelBg(cellG, gw, gh, rTight, rWide)
        val bgB = buildMultiScaleChannelBg(cellB, gw, gh, rTight, rWide)

        return BackgroundSurface(gw, gh, bgR, bgG, bgB)
    }

    private fun buildMultiScaleChannelBg(
        cell: FloatArray,
        gw: Int,
        gh: Int,
        rTight: Int,
        rWide: Int
    ): FloatArray {
        val tight = erodeSeparable(dilateSeparable(cell, gw, gh, rTight), gw, gh, rTight)
        val wide = blurSeparable(dilateSeparable(cell, gw, gh, rWide), gw, gh, max(2, rWide / 2))

        val sorted = tight.copyOf()
        sorted.sort()
        val median = sorted[sorted.size / 2].coerceAtLeast(60f)
        val lowGate = median * 0.68f
        val transition = max(10f, median * 0.18f)

        val fused = FloatArray(cell.size)
        for (i in cell.indices) {
            val t = tight[i]
            val blend = ((lowGate - t) / transition).coerceIn(0f, 1f)
            val fallbackVal = max(t, wide[i])
            fused[i] = t * (1f - blend) + fallbackVal * blend
        }
        return blurSeparable(blurSeparable(fused, gw, gh, 2), gw, gh, 2)
    }

    private fun computeAdaptiveToneEndpoints(
        rl: FloatArray,
        width: Int,
        height: Int,
        whitePointFactor: Float,
        whitePointMin: Float,
        whitePointMax: Float,
        blackPointScale: Float,
        blackPointMin: Float,
        blackPointMax: Float
    ): Pair<Float, Float> {
        val hist = IntArray(256)
        val y0 = (height * 0.05f).toInt().coerceIn(0, max(0, height - 1))
        val y1 = (height * 0.95f).toInt().coerceIn(y0 + 1, height)
        val x0 = (width * 0.05f).toInt().coerceIn(0, max(0, width - 1))
        val x1 = (width * 0.95f).toInt().coerceIn(x0 + 1, width)
        val step = max(1, min(width, height) / 360)

        var total = 0
        var y = y0
        while (y < y1) {
            val row = y * width
            var x = x0
            while (x < x1) {
                val bin = (rl[row + x] * 220f).roundToInt().coerceIn(0, 255)
                hist[bin]++
                total++
                x += step
            }
            y += step
        }

        if (total == 0) return Pair(0.24f, 0.93f)

        fun percentile(p: Float): Float {
            val target = (total * p).toInt().coerceIn(1, total)
            var acc = 0
            for (b in 0..255) {
                acc += hist[b]
                if (acc >= target) return b / 220f
            }
            return 1f
        }

        val paperP50 = percentile(0.50f)
        val inkP08 = percentile(0.008f)
        val inkP02 = percentile(0.002f)

        val whitePt = (paperP50 * whitePointFactor).coerceIn(whitePointMin, whitePointMax)
        val effectiveInk = if (inkP08 > 0.72f) min(inkP02, 0.30f) else inkP08
        var blackPt = (effectiveInk * blackPointScale).coerceIn(blackPointMin, blackPointMax)
        if (whitePt - blackPt < 0.30f) {
            blackPt = (whitePt - 0.35f).coerceAtLeast(0.10f)
        }
        return Pair(blackPt, whitePt)
    }

    private fun applyAdobeGradeColor(
        src: IntArray,
        width: Int,
        height: Int,
        whitePointFactor: Float,
        whitePointMin: Float,
        whitePointMax: Float,
        blackPointScale: Float,
        blackPointMin: Float,
        blackPointMax: Float,
        inkGamma: Float,
        saturationBoost: Float,
        darkSharpen: Float,
        lightSharpen: Float,
        blendOriginal: Float = 0f
    ): IntArray {
        val surface = estimateBackgroundSurface(src, width, height)
        val gw = surface.gw
        val gh = surface.gh
        val bgR = surface.bgR
        val bgG = surface.bgG
        val bgB = surface.bgB

        val n = width * height
        val rrArr = FloatArray(n)
        val rgArr = FloatArray(n)
        val rbArr = FloatArray(n)
        val rlArr = FloatArray(n)

        val invW = if (width > 1) (gw - 1).toFloat() / (width - 1).toFloat() else 0f
        val invH = if (height > 1) (gh - 1).toFloat() / (height - 1).toFloat() else 0f

        for (y in 0 until height) {
            val fy = y * invH
            val y0 = fy.toInt().coerceIn(0, gh - 1)
            val y1 = min(gh - 1, y0 + 1)
            val wy = fy - y0
            val row0 = y0 * gw
            val row1 = y1 * gw
            val dstRow = y * width

            for (x in 0 until width) {
                val fx = x * invW
                val x0 = fx.toInt().coerceIn(0, gw - 1)
                val x1 = min(gw - 1, x0 + 1)
                val wx = fx - x0

                val w00 = (1f - wx) * (1f - wy)
                val w10 = wx * (1f - wy)
                val w01 = (1f - wx) * wy
                val w11 = wx * wy

                val i00 = row0 + x0
                val i10 = row0 + x1
                val i01 = row1 + x0
                val i11 = row1 + x1

                val locR = max(48f, bgR[i00] * w00 + bgR[i10] * w10 + bgR[i01] * w01 + bgR[i11] * w11)
                val locG = max(48f, bgG[i00] * w00 + bgG[i10] * w10 + bgG[i01] * w01 + bgG[i11] * w11)
                val locB = max(48f, bgB[i00] * w00 + bgB[i10] * w10 + bgB[i01] * w01 + bgB[i11] * w11)

                val px = src[dstRow + x]
                val sr = ((px shr 16) and 0xFF).toFloat()
                val sg = ((px shr 8) and 0xFF).toFloat()
                val sb = (px and 0xFF).toFloat()

                val rr = (sr / locR).coerceIn(0f, 1.15f)
                val rg = (sg / locG).coerceIn(0f, 1.15f)
                val rb = (sb / locB).coerceIn(0f, 1.15f)
                val idx = dstRow + x
                rrArr[idx] = rr
                rgArr[idx] = rg
                rbArr[idx] = rb
                rlArr[idx] = 0.299f * rr + 0.587f * rg + 0.114f * rb
            }
        }

        val (blackPt, whitePt) = computeAdaptiveToneEndpoints(
            rl = rlArr,
            width = width,
            height = height,
            whitePointFactor = whitePointFactor,
            whitePointMin = whitePointMin,
            whitePointMax = whitePointMax,
            blackPointScale = blackPointScale,
            blackPointMin = blackPointMin,
            blackPointMax = blackPointMax
        )
        val invSpan = 1f / (whitePt - blackPt).coerceAtLeast(0.25f)

        val lut = FloatArray(1025) { i ->
            val t = i / 1024f
            (t.toDouble().pow(inkGamma.toDouble()).toFloat() * 255f).coerceIn(0f, 255f)
        }

        val keepBlend = blendOriginal.coerceIn(0f, 0.35f)
        val mainBlend = 1f - keepBlend

        val dst = IntArray(n)
        for (y in 0 until height) {
            val row = y * width
            val hasY = y > 0 && y < height - 1
            for (x in 0 until width) {
                val idx = row + x
                val rl = rlArr[idx]

                val sharpRl = if (hasY && x > 0 && x < width - 1) {
                    val avg = (
                        rlArr[idx - width - 1] + rlArr[idx - width] + rlArr[idx - width + 1] +
                            rlArr[idx - 1] + rl + rlArr[idx + 1] +
                            rlArr[idx + width - 1] + rlArr[idx + width] + rlArr[idx + width + 1]
                        ) * (1f / 9f)
                    val detail = rl - avg
                    when {
                        detail < -0.015f -> rl + detail * darkSharpen
                        detail > 0.025f -> rl + detail * lightSharpen
                        else -> rl
                    }
                } else {
                    rl
                }

                val t = ((sharpRl - blackPt) * invSpan).coerceIn(0f, 1f)
                val outL = lut[(t * 1024f).roundToInt()]

                val rr = rrArr[idx]
                val rg = rgArr[idx]
                val rb = rbArr[idx]

                val maxC = max(rr, max(rg, rb))
                val minC = min(rr, min(rg, rb))
                val chromaMag = maxC - minC
                val darkGate = ((whitePt - rl) / 0.14f).coerceIn(0f, 1f)
                val colorGate = ((chromaMag - 0.10f) / 0.14f).coerceIn(0f, 1f)
                val chromaWeight = max(darkGate, colorGate) * saturationBoost * 255f

                var outR = (outL + (rr - rl) * chromaWeight).coerceIn(0f, 255f)
                var outG = (outL + (rg - rl) * chromaWeight).coerceIn(0f, 255f)
                var outB = (outL + (rb - rl) * chromaWeight).coerceIn(0f, 255f)

                if (keepBlend > 0f) {
                    val natR = (rr * 246f).coerceIn(0f, 255f)
                    val natG = (rg * 246f).coerceIn(0f, 255f)
                    val natB = (rb * 246f).coerceIn(0f, 255f)
                    outR = (outR * mainBlend + natR * keepBlend).coerceIn(0f, 255f)
                    outG = (outG * mainBlend + natG * keepBlend).coerceIn(0f, 255f)
                    outB = (outB * mainBlend + natB * keepBlend).coerceIn(0f, 255f)
                }

                dst[idx] = (0xFF shl 24) or
                    (outR.roundToInt() shl 16) or
                    (outG.roundToInt() shl 8) or
                    outB.roundToInt()
            }
        }
        return dst
    }

    private fun applyAdobeGradeGrayscale(
        src: IntArray,
        width: Int,
        height: Int,
        intensity: Float,
        sharpDelta: Float
    ): IntArray {
        val surface = estimateBackgroundSurface(src, width, height)
        val gw = surface.gw
        val gh = surface.gh
        val bgLuma = FloatArray(gw * gh) { i ->
            max(48f, 0.299f * surface.bgR[i] + 0.587f * surface.bgG[i] + 0.114f * surface.bgB[i])
        }

        val n = width * height
        val rlArr = FloatArray(n)
        val invW = if (width > 1) (gw - 1).toFloat() / (width - 1).toFloat() else 0f
        val invH = if (height > 1) (gh - 1).toFloat() / (height - 1).toFloat() else 0f

        for (y in 0 until height) {
            val fy = y * invH
            val y0 = fy.toInt().coerceIn(0, gh - 1)
            val y1 = min(gh - 1, y0 + 1)
            val wy = fy - y0
            val row0 = y0 * gw
            val row1 = y1 * gw
            val dstRow = y * width

            for (x in 0 until width) {
                val fx = x * invW
                val x0 = fx.toInt().coerceIn(0, gw - 1)
                val x1 = min(gw - 1, x0 + 1)
                val wx = fx - x0

                val locL = max(
                    48f,
                    bgLuma[row0 + x0] * (1f - wx) * (1f - wy) +
                        bgLuma[row0 + x1] * wx * (1f - wy) +
                        bgLuma[row1 + x0] * (1f - wx) * wy +
                        bgLuma[row1 + x1] * wx * wy
                )
                val px = src[dstRow + x]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val luma = (77 * r + 150 * g + 29 * b) shr 8
                rlArr[dstRow + x] = (luma / locL).coerceIn(0f, 1.15f)
            }
        }

        val (blackPt, whitePt) = computeAdaptiveToneEndpoints(
            rl = rlArr,
            width = width,
            height = height,
            whitePointFactor = (0.94f - (intensity - 1f) * 0.045f).coerceIn(0.86f, 0.96f),
            whitePointMin = 0.86f,
            whitePointMax = 0.955f,
            blackPointScale = (0.85f * (0.86f + 0.14f * intensity)).coerceIn(0.68f, 0.96f),
            blackPointMin = 0.14f,
            blackPointMax = 0.46f
        )
        val invSpan = 1f / (whitePt - blackPt).coerceAtLeast(0.25f)
        val gamma = (1.40 * (0.82 + 0.18 * intensity)).coerceIn(1.10, 1.80)
        val lut = IntArray(1025) { i ->
            val t = i / 1024f
            (t.toDouble().pow(gamma).toFloat() * 255f).roundToInt().coerceIn(0, 255)
        }
        val darkSharp = (0.60f + sharpDelta * 0.55f).coerceIn(0.10f, 1.30f)
        val lightSharp = (0.25f + sharpDelta * 0.22f).coerceIn(0.0f, 0.55f)

        val dst = IntArray(n)
        for (y in 0 until height) {
            val row = y * width
            val hasY = y > 0 && y < height - 1
            for (x in 0 until width) {
                val idx = row + x
                val rl = rlArr[idx]
                val sharpRl = if (hasY && x > 0 && x < width - 1) {
                    val avg = (
                        rlArr[idx - width - 1] + rlArr[idx - width] + rlArr[idx - width + 1] +
                            rlArr[idx - 1] + rl + rlArr[idx + 1] +
                            rlArr[idx + width - 1] + rlArr[idx + width] + rlArr[idx + width + 1]
                        ) * (1f / 9f)
                    val detail = rl - avg
                    when {
                        detail < -0.015f -> rl + detail * darkSharp
                        detail > 0.025f -> rl + detail * lightSharp
                        else -> rl
                    }
                } else {
                    rl
                }
                val t = ((sharpRl - blackPt) * invSpan).coerceIn(0f, 1f)
                val v = lut[(t * 1024f).roundToInt()]
                dst[idx] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        return dst
    }

    private fun applyAdobeGradeBlackAndWhite(
        src: IntArray,
        width: Int,
        height: Int,
        intensity: Float
    ): IntArray {
        val surface = estimateBackgroundSurface(src, width, height)
        val gw = surface.gw
        val gh = surface.gh
        val bgLuma = FloatArray(gw * gh) { i ->
            max(48f, 0.299f * surface.bgR[i] + 0.587f * surface.bgG[i] + 0.114f * surface.bgB[i])
        }

        val n = width * height
        val rlArr = FloatArray(n)
        val invW = if (width > 1) (gw - 1).toFloat() / (width - 1).toFloat() else 0f
        val invH = if (height > 1) (gh - 1).toFloat() / (height - 1).toFloat() else 0f

        for (y in 0 until height) {
            val fy = y * invH
            val y0 = fy.toInt().coerceIn(0, gh - 1)
            val y1 = min(gh - 1, y0 + 1)
            val wy = fy - y0
            val row0 = y0 * gw
            val row1 = y1 * gw
            val dstRow = y * width

            for (x in 0 until width) {
                val fx = x * invW
                val x0 = fx.toInt().coerceIn(0, gw - 1)
                val x1 = min(gw - 1, x0 + 1)
                val wx = fx - x0

                val locL = max(
                    48f,
                    bgLuma[row0 + x0] * (1f - wx) * (1f - wy) +
                        bgLuma[row0 + x1] * wx * (1f - wy) +
                        bgLuma[row1 + x0] * (1f - wx) * wy +
                        bgLuma[row1 + x1] * wx * wy
                )
                val px = src[dstRow + x]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val luma = (77 * r + 150 * g + 29 * b) shr 8
                rlArr[dstRow + x] = (luma / locL).coerceIn(0f, 1.15f)
            }
        }

        val (blackPt, whitePt) = computeAdaptiveToneEndpoints(
            rl = rlArr,
            width = width,
            height = height,
            whitePointFactor = 0.90f,
            whitePointMin = 0.82f,
            whitePointMax = 0.90f,
            blackPointScale = 0.92f,
            blackPointMin = 0.25f,
            blackPointMax = 0.52f
        )
        // Intensity shifts B&W midpoint slightly higher (darker ink) or lower (lighter stroke)
        val midBias = (0.62f + (intensity - 1f) * 0.14f).coerceIn(0.48f, 0.76f)
        val mid = blackPt + (whitePt - blackPt) * midBias
        val halfBand = (0.11f / intensity.coerceIn(0.75f, 1.35f)).coerceIn(0.06f, 0.15f)
        val lo = (mid - halfBand).coerceIn(0.28f, 0.74f)
        val hi = (mid + halfBand).coerceIn(lo + 0.10f, 0.91f)
        val invBand = 1f / (hi - lo)

        val dst = IntArray(n)
        for (i in 0 until n) {
            val ratio = rlArr[i]
            val out = when {
                ratio <= lo -> 0
                ratio >= hi -> 255
                else -> (((ratio - lo) * invBand) * 255f).roundToInt().coerceIn(0, 255)
            }
            dst[i] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
        }
        return dst
    }

    private fun applyUnsharpMaskInPlace(pixels: IntArray, width: Int, height: Int, amount: Float) {
        if (width < 3 || height < 3 || amount <= 0f) return
        val copy = pixels.copyOf()
        val k = (amount * 256f).roundToInt()
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val c = copy[row + x]
                val u = copy[row - width + x]
                val d = copy[row + width + x]
                val l = copy[row + x - 1]
                val r = copy[row + x + 1]
                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF
                val br = (((u shr 16) and 0xFF) + ((d shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) shr 2
                val bg = (((u shr 8) and 0xFF) + ((d shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) shr 2
                val bb = ((u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) shr 2
                val dr = cr - br
                val dg = cg - bg
                val db = cb - bb
                val nr = if (abs(dr) > 8) (cr + ((dr * k) shr 8)).coerceIn(0, 255) else cr
                val ng = if (abs(dg) > 8) (cg + ((dg * k) shr 8)).coerceIn(0, 255) else cg
                val nb = if (abs(db) > 8) (cb + ((db * k) shr 8)).coerceIn(0, 255) else cb
                pixels[row + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    private fun dilateSeparable(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                var m = src[row + x0]
                for (k in x0 + 1..x1) {
                    val v = src[row + k]
                    if (v > m) m = v
                }
                tmp[row + x] = m
            }
        }
        val dst = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                var m = tmp[y0 * w + x]
                for (k in y0 + 1..y1) {
                    val v = tmp[k * w + x]
                    if (v > m) m = v
                }
                dst[row + x] = m
            }
        }
        return dst
    }

    private fun erodeSeparable(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                var m = src[row + x0]
                for (k in x0 + 1..x1) {
                    val v = src[row + k]
                    if (v < m) m = v
                }
                tmp[row + x] = m
            }
        }
        val dst = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                var m = tmp[y0 * w + x]
                for (k in y0 + 1..y1) {
                    val v = tmp[k * w + x]
                    if (v < m) m = v
                }
                dst[row + x] = m
            }
        }
        return dst
    }

    private fun blurSeparable(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                var sum = 0f
                for (k in x0..x1) sum += src[row + k]
                tmp[row + x] = sum / (x1 - x0 + 1)
            }
        }
        val dst = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            val count = (y1 - y0 + 1).toFloat()
            for (x in 0 until w) {
                var sum = 0f
                for (k in y0..y1) sum += tmp[k * w + x]
                dst[row + x] = sum / count
            }
        }
        return dst
    }

    private fun applyBrightnessContrastInPlace(
        pixels: IntArray,
        brightness: Float,
        contrast: Float
    ) {
        val bShift = brightness * 255f
        val lut = IntArray(256) { v ->
            (((v - 128f) * contrast + 128f) + bShift).roundToInt().coerceIn(0, 255)
        }
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = lut[(px shr 16) and 0xFF]
            val g = lut[(px shr 8) and 0xFF]
            val b = lut[px and 0xFF]
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
