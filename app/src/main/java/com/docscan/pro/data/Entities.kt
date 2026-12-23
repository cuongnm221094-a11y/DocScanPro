package com.docscan.pro.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ocr.OcrPageResult

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val colorHex: Long = 0xFF1473E6L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("folderId"), Index("updatedAt")]
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val folderId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastExportedPasswordProtected: Boolean = false,
    val pdfPath: String? = null,
    val publicPdfUri: String? = null,
    val pdfSizeBytes: Long = 0L
)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("documentId"), Index("pageOrder")]
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val documentId: Long,
    val pageOrder: Int,
    val originalPath: String,
    val processedPath: String,
    val thumbnailPath: String,
    val cropQuadJson: String = DocumentQuad.DEFAULT_INSET.toJson(),
    val rotationDegrees: Int = 0,
    val filterName: String = ScanFilter.AUTO_COLOR.name,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val filterIntensity: Float = 1.0f,
    val sharpness: Float = 0f,
    val ocrText: String = "",
    val ocrResultJson: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun quad(): DocumentQuad = DocumentQuad.fromJsonOrNull(cropQuadJson) ?: DocumentQuad.FULL_IMAGE
    fun filter(): ScanFilter = ScanFilter.fromNameOrDefault(filterName)
    fun ocrResult(): OcrPageResult? = OcrPageResult.fromJsonOrNull(ocrResultJson)
}

data class DocumentWithPages(
    @Embedded val document: DocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId"
    )
    val pages: List<PageEntity>
) {
    val orderedPages: List<PageEntity>
        get() = pages.sortedBy { it.pageOrder }

    val coverThumbnailPath: String?
        get() = orderedPages.firstOrNull()?.thumbnailPath

    val combinedOcrText: String
        get() = orderedPages
            .mapNotNull { it.ocrText.takeIf { txt -> txt.isNotBlank() } }
            .joinToString("\n\n")

    val hasOcrText: Boolean
        get() = pages.any { it.ocrText.isNotBlank() }
}
