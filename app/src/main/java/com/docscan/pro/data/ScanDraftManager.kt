package com.docscan.pro.data

import android.content.Context
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.ScanFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class DraftCaptureRecord(
    val fileName: String,
    val quadJson: String? = null,
    val filterName: String = ScanFilter.AUTO_COLOR.name,
    val rotationDegrees: Int = 0,
    val filterIntensity: Float = 1.0f,
    val sharpness: Float = 0f
)

/**
 * Durable crash/exit recovery manager for in-progress scan sessions (Single or Batch).
 *
 * Photos accepted during a scanning session are copied into `filesDir/scan_drafts/` so even if
 * the OS kills the app or the user accidentally leaves before tapping "Lưu PDF", reopening the app
 * immediately offers `"Khôi phục N ảnh đang dở"`.
 */
class ScanDraftManager(context: Context) {

    private val appContext = context.applicationContext
    private val draftDir: File by lazy {
        File(appContext.filesDir, "scan_drafts").apply { mkdirs() }
    }
    private val manifestFile: File by lazy { File(draftDir, "draft_manifest.json") }
    private val json = Json { ignoreUnknownKeys = true }

    private val _draftCount = MutableStateFlow(countValidDraftPages())
    val draftCount: StateFlow<Int> = _draftCount.asStateFlow()

    @Synchronized
    fun saveDraftPages(captures: List<PendingCaptureInput>): List<PendingCaptureInput> {
        if (captures.isEmpty()) {
            clearDraft()
            return emptyList()
        }
        draftDir.mkdirs()

        val durableInputs = mutableListOf<PendingCaptureInput>()
        val records = mutableListOf<DraftCaptureRecord>()
        val activeNames = mutableSetOf<String>()

        for (cap in captures) {
            if (!cap.sourceFile.exists() || cap.sourceFile.length() == 0L) continue
            val durableFile = if (cap.sourceFile.parentFile?.absolutePath == draftDir.absolutePath) {
                cap.sourceFile
            } else {
                val target = File(draftDir, "draft_${UUID.randomUUID()}.jpg")
                runCatching { cap.sourceFile.copyTo(target, overwrite = true) }.getOrNull() ?: continue
            }
            activeNames.add(durableFile.name)
            durableInputs.add(cap.copy(sourceFile = durableFile))
            records.add(
                DraftCaptureRecord(
                    fileName = durableFile.name,
                    quadJson = cap.detectedQuad?.toJson(),
                    filterName = cap.filter.name,
                    rotationDegrees = cap.rotationDegrees,
                    filterIntensity = cap.filterIntensity,
                    sharpness = cap.sharpness
                )
            )
        }

        // Remove orphaned draft images no longer in the list
        draftDir.listFiles { f -> f.isFile && f.extension.equals("jpg", ignoreCase = true) }
            ?.filter { it.name !in activeNames }
            ?.forEach { it.delete() }

        manifestFile.writeText(json.encodeToString(records))
        _draftCount.value = records.size
        return durableInputs
    }

    @Synchronized
    fun loadDraftPages(): List<PendingCaptureInput> {
        if (!manifestFile.exists()) {
            _draftCount.value = 0
            return emptyList()
        }
        val records = runCatching {
            json.decodeFromString<List<DraftCaptureRecord>>(manifestFile.readText())
        }.getOrDefault(emptyList())

        val valid = records.mapNotNull { rec ->
            val file = File(draftDir, rec.fileName)
            if (file.exists() && file.length() > 0L) {
                PendingCaptureInput(
                    sourceFile = file,
                    detectedQuad = DocumentQuad.fromJsonOrNull(rec.quadJson),
                    filter = ScanFilter.fromNameOrDefault(rec.filterName),
                    rotationDegrees = rec.rotationDegrees,
                    filterIntensity = rec.filterIntensity,
                    sharpness = rec.sharpness
                )
            } else {
                null
            }
        }
        _draftCount.value = valid.size
        return valid
    }

    @Synchronized
    fun clearDraft() {
        if (manifestFile.exists()) manifestFile.delete()
        draftDir.listFiles()?.forEach { it.delete() }
        _draftCount.value = 0
    }

    private fun countValidDraftPages(): Int {
        if (!manifestFile.exists()) return 0
        val records = runCatching {
            json.decodeFromString<List<DraftCaptureRecord>>(manifestFile.readText())
        }.getOrDefault(emptyList())
        return records.count { rec ->
            val f = File(draftDir, rec.fileName)
            f.exists() && f.length() > 0L
        }
    }
}
