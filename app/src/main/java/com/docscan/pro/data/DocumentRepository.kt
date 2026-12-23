package com.docscan.pro.data

import android.content.Context
import android.net.Uri
import com.docscan.pro.imaging.DocumentEdgeDetector
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.PerspectiveTransformer
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ocr.OcrEngine
import com.docscan.pro.ocr.OcrLanguageMode
import com.docscan.pro.ocr.OcrLayoutMode
import com.docscan.pro.ocr.OcrPageResult
import com.docscan.pro.ocr.OcrTextLine
import com.docscan.pro.pdf.DocxExportEngine
import com.docscan.pro.pdf.DocxPageContent
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.PdfExportEngine
import com.docscan.pro.pdf.PdfExportOptions
import com.docscan.pro.pdf.PdfPageInput
import com.docscan.pro.pdf.PdfPageSize
import com.docscan.pro.pdf.PdfToolsEngine
import com.docscan.pro.pdf.ReadingOrderMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class PendingCaptureInput(
    val sourceFile: File,
    val detectedQuad: DocumentQuad?,
    val filter: ScanFilter = ScanFilter.AUTO_COLOR,
    val rotationDegrees: Int = 0,
    val filterIntensity: Float = 1.0f,
    val sharpness: Float = 0f
)

/**
 * Single source of truth managing documents, folders, non-destructive scanned pages,
 * automatic PDF creation & MediaStore sync (`Downloads/DocScanPro`), offline OCR caching,
 * Word (.docx) export, lossless PDF tools, draft session recovery, and custom PDF/JPG exports.
 */
class DocumentRepository(
    private val context: Context,
    private val dao: DocScanDao,
    val ocrEngine: OcrEngine,
    val pdfExportEngine: PdfExportEngine,
    val settingsRepository: AppSettingsRepository = AppSettingsRepository(context),
    val draftManager: ScanDraftManager = ScanDraftManager(context),
    val pdfToolsEngine: PdfToolsEngine = PdfToolsEngine(context)
) {
    private val documentsRootDir: File by lazy {
        File(context.filesDir, "documents").apply { mkdirs() }
    }
    private val exportsDir: File by lazy {
        File(context.filesDir, "exports").apply { mkdirs() }
    }

    fun observeFolders(): Flow<List<FolderEntity>> = dao.observeFolders()
    fun observeAllDocuments(): Flow<List<DocumentWithPages>> = dao.observeAllDocumentsWithPages()
    fun observeDocument(documentId: Long): Flow<DocumentWithPages?> = dao.observeDocumentWithPages(documentId)
    suspend fun getDocument(documentId: Long): DocumentWithPages? = dao.getDocumentWithPages(documentId)
    suspend fun getPage(pageId: Long): PageEntity? = dao.getPageById(pageId)

    // Folder management
    suspend fun createFolder(name: String, colorHex: Long = 0xFF1473E6L): Long =
        dao.insertFolder(FolderEntity(name = name.trim(), colorHex = colorHex))

    suspend fun renameFolder(folder: FolderEntity, newName: String) {
        dao.updateFolder(folder.copy(name = newName.trim()))
    }

    suspend fun deleteFolder(folder: FolderEntity) {
        dao.deleteFolder(folder)
    }

    // Document metadata
    suspend fun renameDocument(documentId: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val cleaned = newTitle.trim()
        if (cleaned.isNotEmpty()) {
            dao.renameDocument(documentId, cleaned)
            syncDocumentPdf(documentId)
        }
    }

    suspend fun moveDocumentToFolder(documentId: Long, folderId: Long?) {
        dao.moveDocumentToFolder(documentId, folderId)
    }

    suspend fun deleteDocument(documentId: Long) = withContext(Dispatchers.IO) {
        val existing = dao.getDocumentWithPages(documentId)
        pdfExportEngine.deletePublicPdf(existing?.document?.publicPdfUri)
        dao.deleteDocumentById(documentId)
        val docDir = File(documentsRootDir, "doc_$documentId")
        if (docDir.exists()) docDir.deleteRecursively()
    }

    /**
     * Generates/updates the live PDF file for [documentId] both inside app storage
     * (`files/documents/doc_<id>/<Title>.pdf`) and in the public `Downloads/DocScanPro` folder.
     */
    suspend fun syncDocumentPdf(documentId: Long): File? = withContext(Dispatchers.IO) {
        val docWithPages = dao.getDocumentWithPages(documentId) ?: return@withContext null
        val orderedPages = docWithPages.orderedPages
        if (orderedPages.isEmpty()) return@withContext null

        val docDir = File(documentsRootDir, "doc_$documentId").apply { mkdirs() }
        val safeName = PdfExportEngine.sanitizeFileName(docWithPages.document.title)
        val targetPdf = File(docDir, "$safeName.pdf")

        // Remove any previous internal PDF with an outdated title
        docDir.listFiles { f -> f.isFile && f.extension.equals("pdf", ignoreCase = true) }
            ?.filter { it.absolutePath != targetPdf.absolutePath }
            ?.forEach { it.delete() }

        val inputs = orderedPages
            .filter { File(it.processedPath).exists() }
            .map { page ->
                PdfPageInput(
                    imageFile = File(page.processedPath),
                    ocrLines = page.ocrResult()?.lines.orEmpty()
                )
            }
        if (inputs.isEmpty()) return@withContext null

        val prefs = settingsRepository.current
        pdfExportEngine.generatePdf(
            pages = inputs,
            options = PdfExportOptions(
                fileName = safeName,
                pageSize = prefs.defaultPageSize,
                quality = prefs.defaultQuality,
                searchable = inputs.any { it.ocrLines.isNotEmpty() },
                password = null
            ),
            outputFile = targetPdf
        )

        val publicUri = pdfExportEngine.upsertPdfToPublicDownloads(
            sourcePdf = targetPdf,
            displayName = safeName,
            existingUriString = docWithPages.document.publicPdfUri
        )

        dao.updateDocumentPdfInfo(
            documentId = documentId,
            pdfPath = targetPdf.absolutePath,
            publicPdfUri = publicUri?.toString() ?: docWithPages.document.publicPdfUri,
            pdfSizeBytes = targetPdf.length()
        )
        targetPdf
    }

    /**
     * Returns the up-to-date local PDF file for [documentId], building it immediately if missing.
     */
    suspend fun ensureDocumentPdfReady(documentId: Long): File? = withContext(Dispatchers.IO) {
        val doc = dao.getDocumentWithPages(documentId) ?: return@withContext null
        val existingPath = doc.document.pdfPath
        if (!existingPath.isNullOrBlank()) {
            val f = File(existingPath)
            if (f.exists() && f.length() > 0L) return@withContext f
        }
        syncDocumentPdf(documentId)
    }

    /**
     * Creates a new scanned document (or appends to [existingDocumentId]) from camera captures,
     * running auto edge detection, perspective dewarp, filter rendering, AND immediately saving as PDF.
     */
    suspend fun saveCapturedPages(
        captures: List<PendingCaptureInput>,
        existingDocumentId: Long? = null,
        folderId: Long? = null,
        customTitle: String? = null
    ): Long = withContext(Dispatchers.IO) {
        require(captures.isNotEmpty()) { "Không có trang nào để lưu" }

        val docId = existingDocumentId ?: dao.insertDocument(
            DocumentEntity(
                title = customTitle?.takeIf { it.isNotBlank() } ?: settingsRepository.generateNextDocumentTitle(),
                folderId = folderId
            )
        )

        val docDir = File(documentsRootDir, "doc_$docId").apply { mkdirs() }
        var nextOrder = dao.getMaxPageOrder(docId) + 1

        for (capture in captures) {
            val token = UUID.randomUUID().toString().take(8)
            val origFile = File(docDir, "orig_$token.jpg")
            val procFile = File(docDir, "proc_$token.jpg")
            val thumbFile = File(docDir, "thumb_$token.jpg")

            val normalizedOrig = PerspectiveTransformer.decodeNormalizedBitmap(capture.sourceFile)
            val quad: DocumentQuad = try {
                PerspectiveTransformer.saveBitmapJpeg(normalizedOrig, origFile, quality = 97)
                if (capture.detectedQuad != null) {
                    capture.detectedQuad
                } else {
                    val detected = DocumentEdgeDetector.detectFromBitmap(
                        normalizedOrig,
                        allowFallback = false
                    )
                    if (detected != null && !detected.isFallback && detected.confidence >= 0.48f) {
                        detected.quad
                    } else {
                        DocumentQuad.FULL_IMAGE
                    }
                }
            } finally {
                normalizedOrig.recycle()
            }

            if (capture.sourceFile.absolutePath.startsWith(context.cacheDir.absolutePath)) {
                capture.sourceFile.delete()
            }

            val normRot = ((capture.rotationDegrees % 360) + 360) % 360
            PerspectiveTransformer.renderPage(
                originalFile = origFile,
                processedFile = procFile,
                thumbnailFile = thumbFile,
                quad = quad,
                rotationDegrees = normRot,
                filter = capture.filter,
                filterIntensity = capture.filterIntensity,
                sharpness = capture.sharpness
            )

            dao.insertPage(
                PageEntity(
                    documentId = docId,
                    pageOrder = nextOrder++,
                    originalPath = origFile.absolutePath,
                    processedPath = procFile.absolutePath,
                    thumbnailPath = thumbFile.absolutePath,
                    cropQuadJson = quad.toJson(),
                    rotationDegrees = normRot,
                    filterName = capture.filter.name,
                    filterIntensity = capture.filterIntensity,
                    sharpness = capture.sharpness
                )
            )
        }

        // Immediately build & save the PDF file (internal + Downloads/DocScanPro)
        syncDocumentPdf(docId)
        docId
    }

    /**
     * Imports pristine AI-cropped & AI-enhanced pages directly from Google ML Kit Document Scanner
     * without re-cropping or double-filtering, preserving 100% sharpness bit-for-bit into the saved PDF!
     */
    suspend fun importMlKitScannedUris(
        pageUris: List<Uri>,
        existingDocumentId: Long? = null,
        folderId: Long? = null,
        customTitle: String? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (pageUris.isEmpty()) return@withContext null

        val docId = existingDocumentId ?: dao.insertDocument(
            DocumentEntity(
                title = customTitle?.takeIf { it.isNotBlank() } ?: settingsRepository.generateNextDocumentTitle(),
                folderId = folderId
            )
        )

        val docDir = File(documentsRootDir, "doc_$docId").apply { mkdirs() }
        var nextOrder = dao.getMaxPageOrder(docId) + 1
        var addedCount = 0

        for (uri in pageUris) {
            val token = UUID.randomUUID().toString().take(8)
            val origFile = File(docDir, "orig_$token.jpg")
            val procFile = File(docDir, "proc_$token.jpg")
            val thumbFile = File(docDir, "thumb_$token.jpg")

            // Copy ML Kit's high-resolution JPEG stream directly with zero decode/re-encode loss!
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    origFile.outputStream().use { output -> input.copyTo(output) }
                    true
                } ?: false
            }.getOrDefault(false)

            if (!copied || !origFile.exists() || origFile.length() == 0L) continue

            // Normalize only if EXIF rotation exists; otherwise renderPage performs a bit-exact pass-through copy
            PerspectiveTransformer.renderPage(
                originalFile = origFile,
                processedFile = procFile,
                thumbnailFile = thumbFile,
                quad = DocumentQuad.FULL_IMAGE,
                rotationDegrees = 0,
                filter = ScanFilter.ORIGINAL
            )

            dao.insertPage(
                PageEntity(
                    documentId = docId,
                    pageOrder = nextOrder++,
                    originalPath = origFile.absolutePath,
                    processedPath = procFile.absolutePath,
                    thumbnailPath = thumbFile.absolutePath,
                    cropQuadJson = DocumentQuad.FULL_IMAGE.toJson(),
                    rotationDegrees = 0,
                    filterName = ScanFilter.ORIGINAL.name
                )
            )
            addedCount++
        }

        if (addedCount == 0) {
            if (existingDocumentId == null) deleteDocument(docId)
            return@withContext null
        }

        // Immediately generate lossless PDF (internal + Downloads/DocScanPro)
        syncDocumentPdf(docId)
        docId
    }

    /**
     * Imports one or more images from the Android Gallery / Photo Picker,
     * auto-detects document corners, perspective-crops, applies [defaultFilter], and saves directly as PDF.
     */
    suspend fun importGalleryUris(
        uris: List<Uri>,
        existingDocumentId: Long? = null,
        folderId: Long? = null,
        defaultFilter: ScanFilter = settingsRepository.current.defaultFilter
    ): Long? = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext null

        val tempFiles = mutableListOf<PendingCaptureInput>()
        val cacheDir = File(context.cacheDir, "captures").apply { mkdirs() }
        for (uri in uris) {
            val tmp = File(cacheDir, "import_${UUID.randomUUID()}.jpg")
            if (PerspectiveTransformer.importUriToJpeg(context, uri, tmp)) {
                tempFiles.add(
                    PendingCaptureInput(
                        sourceFile = tmp,
                        detectedQuad = null,
                        filter = defaultFilter
                    )
                )
            }
        }
        if (tempFiles.isEmpty()) return@withContext null
        saveCapturedPages(
            captures = tempFiles,
            existingDocumentId = existingDocumentId,
            folderId = folderId
        )
    }

    // Non-destructive page edits (automatically keep the saved PDF synchronized)
    suspend fun updatePageCrop(pageId: Long, newQuad: DocumentQuad, newRotationDegrees: Int? = null) =
        withContext(Dispatchers.IO) {
            val page = dao.getPageById(pageId) ?: return@withContext
            val rot = newRotationDegrees ?: page.rotationDegrees
            reRenderPage(
                page.copy(
                    cropQuadJson = newQuad.toJson(),
                    rotationDegrees = ((rot % 360) + 360) % 360,
                    ocrText = "",
                    ocrResultJson = null,
                    updatedAt = System.currentTimeMillis()
                )
            )
            syncDocumentPdf(page.documentId)
        }

    suspend fun rotatePage90(pageId: Long) = withContext(Dispatchers.IO) {
        val page = dao.getPageById(pageId) ?: return@withContext
        val newRot = (page.rotationDegrees + 90) % 360
        reRenderPage(
            page.copy(
                rotationDegrees = newRot,
                ocrText = "",
                ocrResultJson = null,
                updatedAt = System.currentTimeMillis()
            )
        )
        syncDocumentPdf(page.documentId)
    }

    suspend fun updatePageFilter(
        pageId: Long,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
        filterIntensity: Float = 1.0f,
        sharpness: Float = 0f
    ) = withContext(Dispatchers.IO) {
        val page = dao.getPageById(pageId) ?: return@withContext
        reRenderPage(
            page.copy(
                filterName = filter.name,
                brightness = brightness,
                contrast = contrast,
                filterIntensity = filterIntensity,
                sharpness = sharpness,
                updatedAt = System.currentTimeMillis()
            )
        )
        syncDocumentPdf(page.documentId)
    }

    suspend fun applyFilterToAllPages(
        documentId: Long,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
        filterIntensity: Float = 1.0f,
        sharpness: Float = 0f
    ) = withContext(Dispatchers.IO) {
        val pages = dao.getPagesForDocument(documentId)
        for (page in pages) {
            reRenderPage(
                page.copy(
                    filterName = filter.name,
                    brightness = brightness,
                    contrast = contrast,
                    filterIntensity = filterIntensity,
                    sharpness = sharpness,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        syncDocumentPdf(documentId)
    }

    /**
     * Automatically detects mild text-line skew (`-4°..+4°`) on [pageId] and straightens the processed image.
     * Returns the applied rotation correction angle in degrees (`0f` if page was already straight).
     */
    suspend fun deskewPage(pageId: Long): Float = withContext(Dispatchers.IO) {
        val page = dao.getPageById(pageId) ?: return@withContext 0f
        val procFile = File(page.processedPath)
        if (!procFile.exists()) return@withContext 0f
        val current = PerspectiveTransformer.decodeNormalizedBitmap(procFile)
        val (deskewed, angle) = try {
            PerspectiveTransformer.estimateAndApplySoftDeskew(current)
        } catch (t: Throwable) {
            current.recycle()
            throw t
        }
        if (deskewed === current || kotlin.math.abs(angle) < 0.7f) {
            current.recycle()
            return@withContext 0f
        }
        try {
            PerspectiveTransformer.saveBitmapJpeg(deskewed, procFile, quality = 95)
            // Also refresh thumbnail
            val scale = minOf(1f, 480f / maxOf(deskewed.width, deskewed.height).toFloat())
            val thumb = android.graphics.Bitmap.createScaledBitmap(
                deskewed,
                (deskewed.width * scale).toInt().coerceAtLeast(1),
                (deskewed.height * scale).toInt().coerceAtLeast(1),
                true
            )
            try {
                PerspectiveTransformer.saveBitmapJpeg(thumb, File(page.thumbnailPath), quality = 86)
            } finally {
                if (thumb !== deskewed) thumb.recycle()
            }
            dao.updatePage(page.copy(updatedAt = System.currentTimeMillis()))
            dao.touchDocument(page.documentId)
            syncDocumentPdf(page.documentId)
        } finally {
            current.recycle()
            deskewed.recycle()
        }
        angle
    }

    private suspend fun reRenderPage(updated: PageEntity) {
        PerspectiveTransformer.renderPage(
            originalFile = File(updated.originalPath),
            processedFile = File(updated.processedPath),
            thumbnailFile = File(updated.thumbnailPath),
            quad = updated.quad(),
            rotationDegrees = updated.rotationDegrees,
            filter = updated.filter(),
            brightness = updated.brightness,
            contrast = updated.contrast,
            filterIntensity = updated.filterIntensity,
            sharpness = updated.sharpness
        )
        dao.updatePage(updated)
        dao.touchDocument(updated.documentId)
    }

    suspend fun reorderPages(documentId: Long, orderedPageIds: List<Long>) = withContext(Dispatchers.IO) {
        dao.updatePageOrders(documentId, orderedPageIds)
        syncDocumentPdf(documentId)
    }

    suspend fun deletePage(pageId: Long): Boolean = withContext(Dispatchers.IO) {
        val page = dao.getPageById(pageId) ?: return@withContext false
        val docId = page.documentId
        val allPages = dao.getPagesForDocument(docId)
        dao.deletePageById(pageId)
        File(page.originalPath).delete()
        File(page.processedPath).delete()
        File(page.thumbnailPath).delete()

        val remaining = allPages.filter { it.id != pageId }.sortedBy { it.pageOrder }
        if (remaining.isEmpty()) {
            deleteDocument(docId)
            return@withContext true
        } else {
            dao.updatePageOrders(docId, remaining.map { it.id })
            syncDocumentPdf(docId)
            return@withContext false
        }
    }

    // OCR
    suspend fun runOcrOnPage(
        pageId: Long,
        mode: OcrLanguageMode = OcrLanguageMode.VIETNAMESE_ENGLISH,
        layoutMode: OcrLayoutMode = OcrLayoutMode.AUTO,
        preprocessForOcr: Boolean = false,
        syncPdfAfter: Boolean = true
    ): OcrPageResult? = withContext(Dispatchers.IO) {
        val page = dao.getPageById(pageId) ?: return@withContext null
        val result = ocrEngine.recognizeFile(
            imageFile = File(page.processedPath),
            mode = mode,
            layoutMode = layoutMode,
            preprocessForOcr = preprocessForOcr
        )
        dao.updatePage(
            page.copy(
                ocrText = result.fullText,
                ocrResultJson = result.toJson(),
                updatedAt = System.currentTimeMillis()
            )
        )
        dao.touchDocument(page.documentId)
        if (syncPdfAfter) {
            syncDocumentPdf(page.documentId)
        }
        result
    }

    /**
     * Saves user-proofread OCR text and updates line-level OCR entries + Searchable PDF automatically.
     */
    suspend fun updateManualOcrText(pageId: Long, editedText: String) = withContext(Dispatchers.IO) {
        val page = dao.getPageById(pageId) ?: return@withContext
        val existingResult = page.ocrResult()
        val editedLines = editedText
            .replace("\r\n", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val updatedLines: List<OcrTextLine> = when {
            existingResult != null && existingResult.lines.size == editedLines.size -> {
                existingResult.lines.mapIndexed { idx, oldLine ->
                    oldLine.copy(text = editedLines[idx])
                }
            }
            editedLines.isNotEmpty() -> {
                val n = editedLines.size
                val band = (0.86f / n).coerceIn(0.018f, 0.06f)
                editedLines.mapIndexed { idx, txt ->
                    val top = (0.06f + idx * band).coerceIn(0f, 0.94f)
                    val bottom = (top + band * 0.78f).coerceIn(top + 0.01f, 0.98f)
                    OcrTextLine(txt, left = 0.06f, top = top, right = 0.94f, bottom = bottom)
                }
            }
            else -> emptyList()
        }

        val updatedResult = OcrPageResult(
            fullText = editedText,
            lines = updatedLines,
            engineUsed = existingResult?.engineUsed?.let { "$it (Đã soát)" } ?: "Thủ công"
        )
        dao.updatePage(
            page.copy(
                ocrText = editedText,
                ocrResultJson = updatedResult.toJson(),
                updatedAt = System.currentTimeMillis()
            )
        )
        dao.touchDocument(page.documentId)
        syncDocumentPdf(page.documentId)
    }

    suspend fun runOcrOnDocument(
        documentId: Long,
        mode: OcrLanguageMode = OcrLanguageMode.VIETNAMESE_ENGLISH,
        layoutMode: OcrLayoutMode = OcrLayoutMode.AUTO,
        preprocessForOcr: Boolean = false,
        onlyMissing: Boolean = false,
        syncPdfAfter: Boolean = true,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        val pages = dao.getPagesForDocument(documentId)
        val targets = if (onlyMissing) {
            pages.filter { it.ocrResultJson.isNullOrBlank() }
        } else {
            pages
        }
        targets.forEachIndexed { idx, page ->
            onProgress(idx + 1, targets.size)
            runOcrOnPage(
                pageId = page.id,
                mode = mode,
                layoutMode = layoutMode,
                preprocessForOcr = preprocessForOcr,
                syncPdfAfter = false
            )
        }
        if (syncPdfAfter && targets.isNotEmpty()) {
            syncDocumentPdf(documentId)
        }
    }

    // Custom PDF, Word (.docx) & JPG Export
    suspend fun exportDocumentToPdf(
        documentId: Long,
        options: PdfExportOptions,
        ocrModeForMissing: OcrLanguageMode = OcrLanguageMode.VIETNAMESE_ENGLISH,
        onStatus: (String) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        if (options.searchable) {
            val initialPages = dao.getPagesForDocument(documentId)
            val missingCount = initialPages.count { it.ocrResultJson.isNullOrBlank() }
            if (missingCount > 0) {
                runOcrOnDocument(
                    documentId = documentId,
                    mode = ocrModeForMissing,
                    onlyMissing = true,
                    syncPdfAfter = false
                ) { cur, tot ->
                    onStatus("Đang nhận dạng văn bản (OCR) trang $cur/$tot...")
                }
            }
        }

        val docWithPages = dao.getDocumentWithPages(documentId)
            ?: error("Không tìm thấy tài liệu")
        val pages = docWithPages.orderedPages
        val inputs = pages.map { page ->
            PdfPageInput(
                imageFile = File(page.processedPath),
                ocrLines = page.ocrResult()?.lines.orEmpty()
            )
        }

        val safeName = PdfExportEngine.sanitizeFileName(options.fileName)
        val outFile = File(exportsDir, "$safeName.pdf")
        pdfExportEngine.generatePdf(
            pages = inputs,
            options = options,
            outputFile = outFile
        ) { cur, tot ->
            onStatus("Đang tạo trang PDF $cur/$tot...")
        }

        if (!options.password.isNullOrEmpty()) {
            dao.setPasswordProtectedFlag(documentId, true)
        }
        outFile
    }

    /**
     * Exports a scanned document into an editable Microsoft Word (`.docx`) file,
     * automatically running offline OCR on any pages that have not been recognized yet.
     */
    suspend fun exportDocumentToDocx(
        documentId: Long,
        fileName: String,
        readingOrder: ReadingOrderMode = ReadingOrderMode.AUTO,
        ocrModeForMissing: OcrLanguageMode = settingsRepository.current.defaultOcrMode,
        preprocessForOcr: Boolean = false,
        onStatus: (String) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val initialPages = dao.getPagesForDocument(documentId)
        val missingCount = initialPages.count { it.ocrText.isBlank() && it.ocrResultJson.isNullOrBlank() }
        if (missingCount > 0) {
            runOcrOnDocument(
                documentId = documentId,
                mode = ocrModeForMissing,
                preprocessForOcr = preprocessForOcr,
                onlyMissing = true,
                syncPdfAfter = false
            ) { cur, tot ->
                onStatus("Đang đọc chữ OCR trang $cur/$tot để tạo Word...")
            }
        }

        val docWithPages = dao.getDocumentWithPages(documentId)
            ?: error("Không tìm thấy tài liệu")
        val docxPages = docWithPages.orderedPages.map { page ->
            DocxPageContent(
                fullText = page.ocrText,
                lines = page.ocrResult()?.lines.orEmpty()
            )
        }

        onStatus("Đang đóng gói file Word (.docx)...")
        val safeName = PdfExportEngine.sanitizeFileName(fileName)
        val outFile = File(exportsDir, "$safeName.docx")
        DocxExportEngine.generateDocx(
            pages = docxPages,
            documentTitle = docWithPages.document.title,
            readingOrder = readingOrder,
            outputFile = outFile
        )
    }

    /**
     * Imports an existing PDF file into the DocScan Pro library as editable scanned pages
     * (either keeping original page rendering or applying automatic whitening/enhancement).
     */
    suspend fun importPdfFileToDocument(
        pdfFile: File,
        customTitle: String? = null,
        optimizeScan: Boolean = true,
        filter: ScanFilter = if (optimizeScan) settingsRepository.current.defaultFilter else ScanFilter.ORIGINAL,
        folderId: Long? = null,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Long? = withContext(Dispatchers.IO) {
        val renderDir = File(context.cacheDir, "pdf_import_${UUID.randomUUID().toString().take(8)}")
        val jpegs = try {
            pdfToolsEngine.renderPdfToJpegs(pdfFile, renderDir, maxPageDim = 2400, onProgress = onProgress)
        } catch (t: Throwable) {
            renderDir.deleteRecursively()
            throw t
        }
        if (jpegs.isEmpty()) {
            renderDir.deleteRecursively()
            return@withContext null
        }

        val captures = jpegs.map { jpg ->
            PendingCaptureInput(
                sourceFile = jpg,
                detectedQuad = DocumentQuad.FULL_IMAGE,
                filter = filter
            )
        }
        try {
            saveCapturedPages(
                captures = captures,
                folderId = folderId,
                customTitle = customTitle
            )
        } finally {
            renderDir.deleteRecursively()
        }
    }

    suspend fun exportDocumentToGalleryJpg(
        documentId: Long,
        quality: ExportQuality
    ): Int = withContext(Dispatchers.IO) {
        val docWithPages = dao.getDocumentWithPages(documentId) ?: return@withContext 0
        val files = docWithPages.orderedPages.map { File(it.processedPath) }.filter { it.exists() }
        pdfExportEngine.exportPagesToGalleryJpg(files, docWithPages.document.title, quality).size
    }

    fun getExportFile(name: String): File = File(exportsDir, name)

    companion object {
        fun defaultScanTitle(): String {
            val fmt = SimpleDateFormat("dd-MM-yyyy HH.mm", Locale.getDefault())
            return "Scan ${fmt.format(Date())}"
        }
    }
}
