package com.docscan.pro.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.docscan.pro.ocr.OcrTextLine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PdfPageSize(val displayNameVi: String) {
    AUTO("Tự động khớp ảnh"),
    A4("Khổ A4"),
    LETTER("Khổ Letter")
}

enum class ExportQuality(val displayNameVi: String, val jpegQuality: Int, val maxDimension: Int) {
    HIGH("MAX · Giữ nét gốc", 95, 4096),
    ULTRA_HD("Ultra HD · 300 PPI", 92, 3200),
    MEDIUM("HD · 225 PPI", 86, 2400),
    COMPACT("Tiết kiệm · 150 PPI", 72, 1600)
}

data class PdfPageInput(
    val imageFile: File,
    val ocrLines: List<OcrTextLine> = emptyList()
)

data class PdfExportOptions(
    val fileName: String,
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val quality: ExportQuality = ExportQuality.MEDIUM,
    val searchable: Boolean = true,
    val password: String? = null
)

/**
 * Generates standards-compliant multi-page PDFs using Apache PDFBox-Android:
 * - High-clarity JPEG page rendering with AUTO, A4, or Letter sizing
 * - True Searchable PDF with embedded Unicode font (`DejaVuSans.ttf`, full Vietnamese support)
 *   drawn using PDF `RenderingMode.NEITHER` (invisible selectable/searchable text layer!)
 * - Real AES-128 PDF password protection (`StandardProtectionPolicy`)
 */
class PdfExportEngine(private val context: Context) {

    @Volatile
    private var initialized = false

    private fun ensurePdfBoxInit() {
        if (!initialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialized = true
        }
    }

    suspend fun generatePdf(
        pages: List<PdfPageInput>,
        options: PdfExportOptions,
        outputFile: File,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Tài liệu chưa có trang nào để xuất PDF" }
        ensurePdfBoxInit()
        outputFile.parentFile?.mkdirs()

        PDDocument().use { document ->
            val unicodeFont: PDType0Font? = if (options.searchable && pages.any { it.ocrLines.isNotEmpty() }) {
                loadBundledUnicodeFont(document)
            } else {
                null
            }

            pages.forEachIndexed { index, pageInput ->
                onProgress(index + 1, pages.size)
                val (imgWidth, imgHeight, jpegBytes) = loadOrCompressPageJpeg(
                    imageFile = pageInput.imageFile,
                    quality = options.quality
                )
                val (pageRect, drawRect) = computePageLayout(
                    imgWidth = imgWidth,
                    imgHeight = imgHeight,
                    pageSize = options.pageSize
                )
                val page = PDPage(pageRect)
                document.addPage(page)

                val pdImage = JPEGFactory.createFromByteArray(document, jpegBytes)

                PDPageContentStream(document, page).use { stream ->
                    // 1. Draw invisible Unicode OCR text layer so viewers select & search cleanly
                    if (options.searchable && unicodeFont != null && pageInput.ocrLines.isNotEmpty()) {
                        drawInvisibleOcrLayer(
                            stream = stream,
                            font = unicodeFont,
                            lines = pageInput.ocrLines,
                            drawRect = drawRect
                        )
                    }

                    // 2. Draw scanned document page image at full native crispness
                    stream.drawImage(
                        pdImage,
                        drawRect.lowerLeftX,
                        drawRect.lowerLeftY,
                        drawRect.width,
                        drawRect.height
                    )
                }
            }

            val cleanPassword = options.password?.takeIf { it.isNotEmpty() }
            if (cleanPassword != null) {
                val permission = AccessPermission().apply {
                    setCanPrint(true)
                    setCanExtractContent(true)
                    setCanModify(false)
                }
                val policy = StandardProtectionPolicy(cleanPassword, cleanPassword, permission).apply {
                    encryptionKeyLength = 128
                    permissions = permission
                }
                document.protect(policy)
            }

            document.save(outputFile)
        }
        outputFile
    }

    private fun loadBundledUnicodeFont(document: PDDocument): PDType0Font? = runCatching {
        context.assets.open("fonts/DejaVuSans.ttf").use { fontStream ->
            PDType0Font.load(document, fontStream, true)
        }
    }.getOrNull()

    private fun drawInvisibleOcrLayer(
        stream: PDPageContentStream,
        font: PDType0Font,
        lines: List<OcrTextLine>,
        drawRect: PDRectangle
    ) {
        for (line in lines) {
            val safeText = sanitizeTextForFont(line.text, font)
            if (safeText.isBlank()) continue

            val boxWidthPt = ((line.right - line.left) * drawRect.width).coerceAtLeast(4f)
            val boxHeightPt = ((line.bottom - line.top) * drawRect.height).coerceAtLeast(4f)

            // Convert top-down normalized image coordinates into bottom-up PDF coordinates
            val pdfX = drawRect.lowerLeftX + line.left * drawRect.width
            val pdfBaselineY = drawRect.lowerLeftY + (1f - line.bottom) * drawRect.height + boxHeightPt * 0.15f

            val fontSize = (boxHeightPt * 0.85f).coerceIn(4f, 72f)
            val naturalWidth = runCatching { font.getStringWidth(safeText) / 1000f * fontSize }
                .getOrDefault(boxWidthPt)
                .coerceAtLeast(1f)
            val hScale = ((boxWidthPt / naturalWidth) * 100f).coerceIn(25f, 300f)

            runCatching {
                stream.beginText()
                stream.setRenderingMode(RenderingMode.NEITHER)
                stream.setFont(font, fontSize)
                stream.setHorizontalScaling(hScale)
                stream.newLineAtOffset(pdfX, pdfBaselineY)
                stream.showText(safeText)
                stream.endText()
            }
        }
    }

    /**
     * Filters out control characters and any unencodable glyphs so PDFBox never fails on unusual symbols.
     */
    private fun sanitizeTextForFont(raw: String, font: PDType0Font): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if (ch < ' ') continue
            val canEncode = runCatching {
                font.encode(ch.toString())
                true
            }.getOrDefault(false)
            if (canEncode) sb.append(ch) else sb.append(' ')
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Saves a generated PDF into the public `Downloads/DocScanPro` folder using MediaStore (Android 10+)
     * or legacy external Downloads folder (Android 8-9).
     */
    suspend fun savePdfToPublicDownloads(sourcePdf: File, displayName: String): Uri? =
        withContext(Dispatchers.IO) {
            val safeName = sanitizeFileName(displayName).let {
                if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DocScanPro")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourcePdf).use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    uri
                } catch (e: Throwable) {
                    resolver.delete(uri, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "DocScanPro"
                )
                dir.mkdirs()
                val dest = uniqueFile(dir, safeName)
                FileInputStream(sourcePdf).use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out) }
                }
                Uri.fromFile(dest)
            }
        }

    /**
     * Creates or updates in-place the public PDF in `Downloads/DocScanPro` so edits, page additions,
     * and renames keep a single clean `.pdf` file without cluttering Downloads with duplicates.
     */
    suspend fun upsertPdfToPublicDownloads(
        sourcePdf: File,
        displayName: String,
        existingUriString: String?
    ): Uri? = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(displayName).let {
            if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf"
        }

        if (!existingUriString.isNullOrBlank()) {
            val existingUri = runCatching { Uri.parse(existingUriString) }.getOrNull()
            if (existingUri != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && existingUri.scheme == "content") {
                    val updated = runCatching {
                        val resolver = context.contentResolver
                        val nameValues = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        }
                        resolver.update(existingUri, nameValues, null, null)
                        resolver.openOutputStream(existingUri, "wt")?.use { out ->
                            FileInputStream(sourcePdf).use { input -> input.copyTo(out) }
                        } ?: error("Cannot open existing MediaStore stream")
                        true
                    }.getOrDefault(false)
                    if (updated) return@withContext existingUri
                } else if (existingUri.scheme == "file") {
                    val updatedFileUri = runCatching {
                        val oldFile = File(existingUri.path ?: return@runCatching null)
                        val parent = oldFile.parentFile ?: return@runCatching null
                        parent.mkdirs()
                        val target = File(parent, safeName)
                        if (oldFile.exists() && oldFile.absolutePath != target.absolutePath) {
                            oldFile.delete()
                        }
                        FileInputStream(sourcePdf).use { input ->
                            FileOutputStream(target).use { out -> input.copyTo(out) }
                        }
                        Uri.fromFile(target)
                    }.getOrNull()
                    if (updatedFileUri != null) return@withContext updatedFileUri
                }
            }
        }

        runCatching { savePdfToPublicDownloads(sourcePdf, safeName) }.getOrNull()
    }

    suspend fun deletePublicPdf(uriString: String?) = withContext(Dispatchers.IO) {
        if (uriString.isNullOrBlank()) return@withContext
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null)
            } else if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            }
        }
    }

    /**
     * Exports scanned document pages as JPG images to the device Gallery (`Pictures/DocScanPro/<docName>`).
     */
    suspend fun exportPagesToGalleryJpg(
        pageFiles: List<File>,
        documentTitle: String,
        quality: ExportQuality = ExportQuality.HIGH
    ): List<Uri> = withContext(Dispatchers.IO) {
        val folderSafe = sanitizeFileName(documentTitle)
        val savedUris = mutableListOf<Uri>()

        pageFiles.forEachIndexed { idx, srcFile ->
            val bitmap = decodeScaledBitmap(srcFile, quality.maxDimension)
            val fileName = "${folderSafe}_trang_${idx + 1}.jpg"
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "${Environment.DIRECTORY_PICTURES}/DocScanPro/$folderSafe"
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out)
                        }
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        savedUris.add(uri)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "DocScanPro/$folderSafe"
                    )
                    dir.mkdirs()
                    val dest = uniqueFile(dir, fileName)
                    FileOutputStream(dest).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out)
                    }
                    savedUris.add(Uri.fromFile(dest))
                }
            } finally {
                bitmap.recycle()
            }
        }
        savedUris
    }

    /**
     * Zero-loss JPEG pass-through: when [imageFile] is already a normalized JPEG within the target
     * resolution at HIGH quality, embeds its raw bytes straight into the PDF with zero re-compression!
     */
    private fun loadOrCompressPageJpeg(
        imageFile: File,
        quality: ExportQuality
    ): Triple<Int, Int, ByteArray> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight

        if (w > 0 && h > 0 && quality == ExportQuality.HIGH && max(w, h) <= quality.maxDimension) {
            val raw = imageFile.readBytes()
            val isJpeg = raw.size > 4 && (raw[0].toInt() and 0xFF) == 0xFF && (raw[1].toInt() and 0xFF) == 0xD8
            if (isJpeg) {
                return Triple(w, h, raw)
            }
        }

        val bitmap = decodeScaledBitmap(imageFile, quality.maxDimension)
        return try {
            Triple(bitmap.width, bitmap.height, compressJpeg(bitmap, quality.jpegQuality))
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeScaledBitmap(file: File, maxDimension: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        val longest = max(bounds.outWidth, bounds.outHeight)
        while (longest / sample > maxDimension * 2) sample *= 2

        val raw = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("Không đọc được ảnh trang: ${file.name}")

        val curMax = max(raw.width, raw.height)
        if (curMax <= maxDimension) return raw
        val scale = maxDimension.toFloat() / curMax.toFloat()
        val scaled = Bitmap.createScaledBitmap(
            raw,
            (raw.width * scale).roundToInt().coerceAtLeast(1),
            (raw.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(45, 98), baos)
        return baos.toByteArray()
    }

    companion object {
        /**
         * Computes PDF page size and aspect-fit image draw rectangle (in 72-DPI PDF points).
         */
        fun computePageLayout(
            imgWidth: Int,
            imgHeight: Int,
            pageSize: PdfPageSize
        ): Pair<PDRectangle, PDRectangle> {
            val w = imgWidth.toFloat().coerceAtLeast(1f)
            val h = imgHeight.toFloat().coerceAtLeast(1f)
            val isLandscape = w > h

            if (pageSize == PdfPageSize.AUTO) {
                // Target ~595pt short edge so PDF renders at natural A4-equivalent viewing zoom
                val scale = 595f / min(w, h)
                val pw = (w * scale).coerceIn(200f, 1600f)
                val ph = (h * scale).coerceIn(200f, 1600f)
                val rect = PDRectangle(pw, ph)
                return Pair(rect, PDRectangle(0f, 0f, pw, ph))
            }

            val base = when (pageSize) {
                PdfPageSize.A4 -> PDRectangle.A4
                PdfPageSize.LETTER -> PDRectangle.LETTER
                PdfPageSize.AUTO -> PDRectangle.A4
            }
            val pageRect = if (isLandscape) {
                PDRectangle(base.height, base.width)
            } else {
                PDRectangle(base.width, base.height)
            }

            val margin = 18f
            val availW = pageRect.width - margin * 2f
            val availH = pageRect.height - margin * 2f
            val fitScale = min(availW / w, availH / h)
            val drawW = w * fitScale
            val drawH = h * fitScale
            val drawX = (pageRect.width - drawW) * 0.5f
            val drawY = (pageRect.height - drawH) * 0.5f
            return Pair(pageRect, PDRectangle(drawX, drawY, drawW, drawH))
        }

        fun sanitizeFileName(raw: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .replace(Regex("\\s+"), " ")
                .take(80)
            return cleaned.ifBlank { "DocScan_${System.currentTimeMillis()}" }
        }

        private fun uniqueFile(dir: File, name: String): File {
            var candidate = File(dir, name)
            if (!candidate.exists()) return candidate
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var i = 1
            while (candidate.exists()) {
                candidate = File(dir, "${base}_($i)$ext")
                i++
            }
            return candidate
        }
    }
}
