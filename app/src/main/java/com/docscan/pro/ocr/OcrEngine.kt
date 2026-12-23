package com.docscan.pro.ocr

import android.content.Context
import android.graphics.Bitmap
import com.docscan.pro.imaging.PerspectiveTransformer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

enum class OcrLanguageMode(val displayNameVi: String, val tessLang: String?) {
    VIETNAMESE_ENGLISH("Tiếng Việt + Anh (Tesseract)", "vie+eng"),
    VIETNAMESE("Tiếng Việt (Tesseract)", "vie"),
    ENGLISH("Tiếng Anh (Tesseract)", "eng"),
    FAST_LATIN("Nhanh - Latin (ML Kit)", null)
}

enum class OcrLayoutMode(val displayNameVi: String, val psm: Int) {
    AUTO("Tự nhận bố cục", TessBaseAPI.PageSegMode.PSM_AUTO),
    SINGLE_BLOCK("Một khối văn bản", TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK),
    SPARSE_TEXT("Chữ rời trên ảnh", TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
}

@Serializable
data class OcrTextLine(
    val text: String,
    val left: Float,   // normalized [0..1]
    val top: Float,    // normalized [0..1]
    val right: Float,  // normalized [0..1]
    val bottom: Float  // normalized [0..1]
)

@Serializable
data class OcrPageResult(
    val fullText: String,
    val lines: List<OcrTextLine> = emptyList(),
    val engineUsed: String = "Tesseract"
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJsonOrNull(raw: String?): OcrPageResult? {
            if (raw.isNullOrBlank()) return null
            return runCatching { json.decodeFromString<OcrPageResult>(raw) }.getOrNull()
        }
    }
}

/**
 * Dual-engine 100% offline OCR service:
 * - Primary: Tesseract 5 LSTM (bundled vie.traineddata + eng.traineddata) for accurate Vietnamese diacritics
 *   with selectable layout segmentation (PSM) and optional anti-skew / illumination preprocessing.
 * - Secondary / Fallback: Google ML Kit Text Recognition (bundled on-device Latin recognizer).
 */
class OcrEngine(private val context: Context) {

    private val tessMutex = Mutex()
    private val tessRootDir: File by lazy { File(context.filesDir, "tesseract") }

    suspend fun recognizeFile(
        imageFile: File,
        mode: OcrLanguageMode = OcrLanguageMode.VIETNAMESE_ENGLISH,
        layoutMode: OcrLayoutMode = OcrLayoutMode.AUTO,
        preprocessForOcr: Boolean = false
    ): OcrPageResult = withContext(Dispatchers.Default) {
        val bitmap = PerspectiveTransformer.decodeNormalizedBitmap(imageFile, maxDim = 2200)
        try {
            recognizeBitmap(bitmap, mode, layoutMode, preprocessForOcr)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun recognizeBitmap(
        bitmap: Bitmap,
        mode: OcrLanguageMode = OcrLanguageMode.VIETNAMESE_ENGLISH,
        layoutMode: OcrLayoutMode = OcrLayoutMode.AUTO,
        preprocessForOcr: Boolean = false
    ): OcrPageResult = withContext(Dispatchers.Default) {
        var prepared: Bitmap = bitmap
        var ownsPrepared = false
        if (preprocessForOcr) {
            val (deskewed, _) = PerspectiveTransformer.estimateAndApplySoftDeskew(bitmap)
            val enhanced = try {
                com.docscan.pro.imaging.DocumentFilterEngine.applyFilter(
                    source = deskewed,
                    filter = com.docscan.pro.imaging.ScanFilter.GRAYSCALE,
                    filterIntensity = 1.15f,
                    sharpness = 0.35f
                )
            } finally {
                if (deskewed !== bitmap) deskewed.recycle()
            }
            prepared = enhanced
            ownsPrepared = true
        }

        try {
            if (mode == OcrLanguageMode.FAST_LATIN || mode.tessLang == null) {
                return@withContext recognizeWithMlKit(prepared)
            }

            // Try Tesseract first for accurate Vietnamese diacritics; gracefully fall back to ML Kit if unavailable
            val tessResult = runCatching {
                recognizeWithTesseract(prepared, mode.tessLang, layoutMode)
            }.getOrNull()

            if (tessResult != null) {
                tessResult
            } else {
                recognizeWithMlKit(prepared)
            }
        } finally {
            if (ownsPrepared && prepared !== bitmap) prepared.recycle()
        }
    }

    private suspend fun recognizeWithTesseract(
        bitmap: Bitmap,
        lang: String,
        layoutMode: OcrLayoutMode
    ): OcrPageResult =
        tessMutex.withLock {
            ensureTessDataInstalled()
            val tess = TessBaseAPI()
            try {
                val ok = tess.init(tessRootDir.absolutePath, lang)
                if (!ok) {
                    error("Không thể khởi tạo Tesseract cho ngôn ngữ: $lang")
                }
                tess.pageSegMode = layoutMode.psm
                tess.setImage(bitmap)

                val fullText = tess.utF8Text?.trim().orEmpty()
                val lines = mutableListOf<OcrTextLine>()
                val w = bitmap.width.toFloat().coerceAtLeast(1f)
                val h = bitmap.height.toFloat().coerceAtLeast(1f)

                val iterator = tess.resultIterator
                if (iterator != null) {
                    try {
                        iterator.begin()
                        do {
                            val lineText = iterator
                                .getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)
                                ?.replace("\n", " ")
                                ?.replace("\r", "")
                                ?.trim()
                                .orEmpty()
                            val box = iterator.getBoundingBox(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)
                            if (lineText.isNotEmpty() && box != null && box.size == 4) {
                                val left = (box[0] / w).coerceIn(0f, 1f)
                                val top = (box[1] / h).coerceIn(0f, 1f)
                                val right = (box[2] / w).coerceIn(left, 1f)
                                val bottom = (box[3] / h).coerceIn(top, 1f)
                                if (right > left && bottom > top) {
                                    lines.add(OcrTextLine(lineText, left, top, right, bottom))
                                }
                            }
                        } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE))
                    } finally {
                        iterator.delete()
                    }
                }

                OcrPageResult(
                    fullText = if (fullText.isNotBlank()) fullText else lines.joinToString("\n") { it.text },
                    lines = lines,
                    engineUsed = "Tesseract ($lang)"
                )
            } finally {
                tess.recycle()
            }
        }

    private suspend fun recognizeWithMlKit(bitmap: Bitmap): OcrPageResult {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = recognizer.process(image).await()
            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val h = bitmap.height.toFloat().coerceAtLeast(1f)
            val lines = mutableListOf<OcrTextLine>()

            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val text = line.text.trim()
                    val rect = line.boundingBox
                    if (text.isNotEmpty() && rect != null) {
                        val left = (rect.left / w).coerceIn(0f, 1f)
                        val top = (rect.top / h).coerceIn(0f, 1f)
                        val right = (rect.right / w).coerceIn(left, 1f)
                        val bottom = (rect.bottom / h).coerceIn(top, 1f)
                        if (right > left && bottom > top) {
                            lines.add(OcrTextLine(text, left, top, right, bottom))
                        }
                    }
                }
            }

            OcrPageResult(
                fullText = result.text.trim(),
                lines = lines,
                engineUsed = "ML Kit"
            )
        } finally {
            recognizer.close()
        }
    }

    private fun ensureTessDataInstalled() {
        val tessdataDir = File(tessRootDir, "tessdata")
        if (!tessdataDir.exists()) tessdataDir.mkdirs()

        val assetFiles = listOf("vie.traineddata", "eng.traineddata")
        for (name in assetFiles) {
            val target = File(tessdataDir, name)
            if (target.exists() && target.length() > 10_000L) continue
            val tmp = File(tessdataDir, "$name.tmp")
            context.assets.open("tessdata/$name").use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }
}
