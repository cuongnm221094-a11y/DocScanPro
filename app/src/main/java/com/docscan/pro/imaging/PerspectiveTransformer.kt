package com.docscan.pro.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Perspective unwarping, EXIF-aware decoding, rotation, and full non-destructive page rendering pipeline.
 */
object PerspectiveTransformer {

    private const val MAX_DECODE_DIM = 4096
    private const val MAX_OUTPUT_DIM = 3400
    private const val THUMBNAIL_MAX_DIM = 480

    /**
     * Decodes a JPEG/PNG file applying EXIF rotation and safe downsampling to avoid OOM on 50MP cameras.
     */
    fun decodeNormalizedBitmap(file: File, maxDim: Int = MAX_DECODE_DIM): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: error("Không thể giải mã ảnh: ${file.name}")

        val exifRotation = readExifRotation(file)
        return if (exifRotation != 0) {
            val rotated = rotateBitmap(raw, exifRotation)
            if (rotated !== raw) raw.recycle()
            rotated
        } else {
            raw
        }
    }

    /**
     * Copies a gallery URI into [destFile] as a clean, EXIF-normalized JPEG so future non-destructive
     * crop/filter edits never depend on temporary gallery URI permissions.
     */
    fun importUriToJpeg(context: Context, uri: Uri, destFile: File, maxDim: Int = MAX_DECODE_DIM): Boolean {
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            val bytes = stream.readBytes()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            val decoded = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            ) ?: return false

            val exifRot = runCatching {
                ExifInterface(bytes.inputStream()).rotationDegrees
            }.getOrDefault(0)
            if (exifRot != 0) {
                val r = rotateBitmap(decoded, exifRot)
                if (r !== decoded) decoded.recycle()
                r
            } else {
                decoded
            }
        } ?: return false

        return try {
            saveBitmapJpeg(rawBitmap, destFile, quality = 94)
            true
        } finally {
            rawBitmap.recycle()
        }
    }

    /**
     * Warps the 4-corner quadrilateral region of [source] into a flat rectangular bitmap
     * using Skia's projective 3x3 homography (`Matrix.setPolyToPoly`).
     */
    fun warpPerspective(
        source: Bitmap,
        quad: DocumentQuad,
        maxDimension: Int = MAX_OUTPUT_DIM
    ): Bitmap {
        val srcW = source.width
        val srcH = source.height
        val (outW, outH) = quad.computeOutputDimensions(srcW, srcH, maxDimension)

        val srcPoints = floatArrayOf(
            quad.topLeft.x * srcW, quad.topLeft.y * srcH,
            quad.topRight.x * srcW, quad.topRight.y * srcH,
            quad.bottomRight.x * srcW, quad.bottomRight.y * srcH,
            quad.bottomLeft.x * srcW, quad.bottomLeft.y * srcH
        )
        val dstPoints = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPoints, 0, dstPoints, 0, 4)

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        if (ok) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            val fallback = Bitmap.createScaledBitmap(source, outW, outH, true)
            canvas.drawBitmap(fallback, 0f, 0f, paint)
            if (fallback !== source) fallback.recycle()
        }
        return output
    }

    fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val norm = ((degrees % 360) + 360) % 360
        if (norm == 0) return source
        val matrix = Matrix().apply { postRotate(norm.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Full non-destructive rendering pipeline:
     * originalFile -> perspective crop -> rotate -> enhance filter -> save processed JPEG + thumbnail.
     */
    fun renderPage(
        originalFile: File,
        processedFile: File,
        thumbnailFile: File,
        quad: DocumentQuad,
        rotationDegrees: Int,
        filter: ScanFilter,
        brightness: Float = 0f,
        contrast: Float = 1f
    ) {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        val isIdentityFullFrame = quad == DocumentQuad.FULL_IMAGE &&
            normRot == 0 &&
            filter == ScanFilter.ORIGINAL &&
            brightness == 0f &&
            contrast == 1f

        if (isIdentityFullFrame && readExifRotation(originalFile) == 0) {
            // Bit-exact zero-loss copy: preserves 100% original sharpness (crucial for ML Kit AI scans!)
            processedFile.parentFile?.mkdirs()
            originalFile.copyTo(processedFile, overwrite = true)
            val decoded = decodeNormalizedBitmap(originalFile, maxDim = THUMBNAIL_MAX_DIM * 2)
            try {
                val thumb = createThumbnail(decoded, THUMBNAIL_MAX_DIM)
                try {
                    saveBitmapJpeg(thumb, thumbnailFile, quality = 86)
                } finally {
                    if (thumb !== decoded) thumb.recycle()
                }
            } finally {
                decoded.recycle()
            }
            return
        }

        val original = decodeNormalizedBitmap(originalFile)
        val warped = try {
            if (quad == DocumentQuad.FULL_IMAGE) {
                original
            } else {
                warpPerspective(original, quad, MAX_OUTPUT_DIM).also {
                    if (it !== original) original.recycle()
                }
            }
        } catch (t: Throwable) {
            original.recycle()
            throw t
        }

        val rotated = try {
            val r = rotateBitmap(warped, normRot)
            if (r !== warped) warped.recycle()
            r
        } catch (t: Throwable) {
            warped.recycle()
            throw t
        }

        val filtered = try {
            DocumentFilterEngine.applyFilter(rotated, filter, brightness, contrast)
        } finally {
            rotated.recycle()
        }

        try {
            saveBitmapJpeg(filtered, processedFile, quality = 95)
            val thumb = createThumbnail(filtered, THUMBNAIL_MAX_DIM)
            try {
                saveBitmapJpeg(thumb, thumbnailFile, quality = 86)
            } finally {
                if (thumb !== filtered) thumb.recycle()
            }
        } finally {
            filtered.recycle()
        }
    }

    /**
     * Generates small preview bitmaps for each [ScanFilter] to display in the Adobe Scan filter bar.
     */
    fun generateFilterPreviews(
        originalFile: File,
        quad: DocumentQuad,
        rotationDegrees: Int,
        previewSize: Int = 180
    ): Map<ScanFilter, Bitmap> {
        val original = decodeNormalizedBitmap(originalFile, maxDim = 640)
        val warped = try {
            warpPerspective(original, quad, maxDimension = previewSize)
        } finally {
            original.recycle()
        }
        val base = try {
            val r = rotateBitmap(warped, rotationDegrees)
            if (r !== warped) warped.recycle()
            r
        } catch (t: Throwable) {
            warped.recycle()
            throw t
        }

        val results = LinkedHashMap<ScanFilter, Bitmap>()
        try {
            for (filter in ScanFilter.entries) {
                results[filter] = DocumentFilterEngine.applyFilter(base, filter)
            }
        } finally {
            base.recycle()
        }
        return results
    }

    fun saveBitmapJpeg(bitmap: Bitmap, dest: File, quality: Int = 90) {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 100), out)
        }
    }

    private fun createThumbnail(source: Bitmap, maxDim: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxDim) return source
        val scale = maxDim.toFloat() / longest.toFloat()
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    private fun readExifRotation(file: File): Int = runCatching {
        ExifInterface(file.absolutePath).rotationDegrees
    }.getOrDefault(0)

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / sample > maxDim * 2) {
            sample *= 2
        }
        return sample
    }
}
