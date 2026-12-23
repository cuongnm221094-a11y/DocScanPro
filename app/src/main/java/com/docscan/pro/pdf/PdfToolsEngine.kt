package com.docscan.pro.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.docscan.pro.imaging.PerspectiveTransformer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfInspectInfo(
    val file: File,
    val displayName: String,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val hasDigitalSignature: Boolean,
    val isEncrypted: Boolean
)

data class PdfPageEditSpec(
    val sourcePageIndex: Int, // 0-based
    val extraRotationDegrees: Int = 0
)

/**
 * Lossless PDF Toolbox powered by Apache PDFBox-Android & Android native [PdfRenderer]:
 * - **Inspect PDF**: page count, size, and digital signature detection warning.
 * - **Merge PDFs**: combines multiple PDFs losslessly preserving original vector text & layout.
 * - **Split / Reorganize PDF**: extracts, reorders, deletes, and rotates pages losslessly.
 * - **Import PDF to Scanner**: renders pages into high-res JPEGs so users can whiten, deskew, or OCR old scans.
 */
class PdfToolsEngine(private val context: Context) {

    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBox() {
        if (!pdfBoxInitialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            pdfBoxInitialized = true
        }
    }

    private val workDir: File by lazy {
        File(context.cacheDir, "pdf_tools").apply { mkdirs() }
    }

    /**
     * Copies a picked [Uri] into a readable local cache file and inspects page count & digital signature.
     */
    suspend fun copyAndInspectPdfUri(uri: Uri): PdfInspectInfo = withContext(Dispatchers.IO) {
        ensurePdfBox()
        val displayName = queryDisplayName(uri) ?: "document_${UUID.randomUUID().toString().take(6)}.pdf"
        val cleanName = PdfExportEngine.sanitizeFileName(displayName.removeSuffix(".pdf"))
        val localFile = File(workDir, "${cleanName}_${UUID.randomUUID().toString().take(6)}.pdf")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(localFile).use { output -> input.copyTo(output) }
        } ?: error("Không đọc được tệp PDF đã chọn")

        inspectLocalPdf(localFile, displayName)
    }

    suspend fun inspectLocalPdf(pdfFile: File, displayName: String = pdfFile.name): PdfInspectInfo =
        withContext(Dispatchers.IO) {
            ensurePdfBox()
            require(pdfFile.exists() && pdfFile.length() > 0L) { "Tệp PDF không tồn tại" }
            PDDocument.load(pdfFile).use { doc ->
                val hasSig = runCatching { doc.signatureDictionaries.isNotEmpty() }.getOrDefault(false)
                PdfInspectInfo(
                    file = pdfFile,
                    displayName = displayName,
                    pageCount = doc.numberOfPages,
                    fileSizeBytes = pdfFile.length(),
                    hasDigitalSignature = hasSig,
                    isEncrypted = doc.isEncrypted
                )
            }
        }

    /**
     * Merges 2 or more PDF files in exact order while preserving 100% original vector text and layout.
     */
    suspend fun mergePdfs(
        sourceFiles: List<File>,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        require(sourceFiles.size >= 2) { "Cần ít nhất 2 tệp PDF để ghép" }
        ensurePdfBox()
        outputFile.parentFile?.mkdirs()

        val merger = PDFMergerUtility()
        merger.destinationFileName = outputFile.absolutePath
        for (src in sourceFiles) {
            if (src.exists() && src.length() > 0L) {
                merger.addSource(src)
            }
        }
        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
        outputFile
    }

    /**
     * Rebuilds a PDF keeping only the pages listed in [pageSpecs] (in exact order, with optional extra rotation),
     * preserving original vector/text content without rasterizing.
     */
    suspend fun rebuildPdfPages(
        sourcePdf: File,
        pageSpecs: List<PdfPageEditSpec>,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        require(pageSpecs.isNotEmpty()) { "Vui lòng chọn ít nhất 1 trang" }
        ensurePdfBox()
        outputFile.parentFile?.mkdirs()

        PDDocument.load(sourcePdf).use { srcDoc ->
            PDDocument().use { outDoc ->
                val total = srcDoc.numberOfPages
                for (spec in pageSpecs) {
                    if (spec.sourcePageIndex !in 0 until total) continue
                    val srcPage = srcDoc.getPage(spec.sourcePageIndex)
                    val imported = outDoc.importPage(srcPage)
                    val extraRot = ((spec.extraRotationDegrees % 360) + 360) % 360
                    if (extraRot != 0) {
                        imported.rotation = (imported.rotation + extraRot) % 360
                    }
                }
                require(outDoc.numberOfPages > 0) { "Không có trang hợp lệ để xuất" }
                outDoc.save(outputFile)
            }
        }
        outputFile
    }

    /**
     * Renders thumbnails of a PDF using Android's native hardware-accelerated [PdfRenderer].
     */
    suspend fun renderPdfThumbnails(
        pdfFile: File,
        maxThumbDim: Int = 220,
        maxPages: Int = 60
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val thumbs = mutableListOf<Bitmap>()
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = min(renderer.pageCount, maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = min(
                            1.5f,
                            maxThumbDim.toFloat() / max(page.width, page.height).toFloat().coerceAtLeast(1f)
                        )
                        val w = (page.width * scale).roundToInt().coerceAtLeast(48)
                        val h = (page.height * scale).roundToInt().coerceAtLeast(48)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bmp)
                        canvas.drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        thumbs.add(bmp)
                    }
                }
            }
        }
        thumbs
    }

    /**
     * Renders all pages of a PDF to high-resolution JPEG files so they can be imported into DocScan Pro
     * for whitening, contrast enhancement, cropping, OCR, or Word conversion.
     */
    suspend fun renderPdfToJpegs(
        pdfFile: File,
        destDir: File,
        maxPageDim: Int = 2400,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): List<File> = withContext(Dispatchers.IO) {
        destDir.mkdirs()
        val outFiles = mutableListOf<File>()
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val total = renderer.pageCount
                for (i in 0 until total) {
                    onProgress(i + 1, total)
                    renderer.openPage(i).use { page ->
                        val longest = max(page.width, page.height).coerceAtLeast(1)
                        val scale = (maxPageDim.toFloat() / longest.toFloat()).coerceIn(1f, 3.5f)
                        val w = (page.width * scale).roundToInt().coerceAtLeast(200)
                        val h = (page.height * scale).roundToInt().coerceAtLeast(200)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val jpg = File(destDir, "pdf_page_${i + 1}_${UUID.randomUUID().toString().take(6)}.jpg")
                            PerspectiveTransformer.saveBitmapJpeg(bmp, jpg, quality = 94)
                            outFiles.add(jpg)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
        }
        outFiles
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

    companion object {
        /**
         * Parses a human-friendly 1-based page range string such as `"1-3, 5, 8-7"` into 0-based indices.
         * Preserves user-specified order and clamps safely inside `[0, totalPages - 1]`.
         */
        fun parsePageRangeSpec(spec: String, totalPages: Int): List<Int> {
            if (totalPages <= 0 || spec.isBlank()) return emptyList()
            val result = mutableListOf<Int>()
            val tokens = spec.split(",", ";", " ").map { it.trim() }.filter { it.isNotEmpty() }
            for (token in tokens) {
                if (token.contains("-")) {
                    val parts = token.split("-", limit = 2)
                    val start = parts[0].trim().toIntOrNull() ?: continue
                    val end = parts[1].trim().toIntOrNull() ?: continue
                    val cStart = start.coerceIn(1, totalPages)
                    val cEnd = end.coerceIn(1, totalPages)
                    if (cStart <= cEnd) {
                        for (p in cStart..cEnd) result.add(p - 1)
                    } else {
                        for (p in cStart downTo cEnd) result.add(p - 1)
                    }
                } else {
                    val single = token.toIntOrNull() ?: continue
                    if (single in 1..totalPages) {
                        result.add(single - 1)
                    }
                }
            }
            return result.distinct()
        }
    }
}
