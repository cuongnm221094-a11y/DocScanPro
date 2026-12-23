package com.docscan.pro.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocScanDao {

    // Folders
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FolderEntity): Long

    @Update
    suspend fun updateFolder(folder: FolderEntity)

    @Delete
    suspend fun deleteFolder(folder: FolderEntity)

    @Query("SELECT * FROM folders WHERE id = :folderId")
    suspend fun getFolderById(folderId: Long): FolderEntity?

    // Documents
    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocumentsWithPages(): Flow<List<DocumentWithPages>>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages?>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    suspend fun getDocumentWithPages(documentId: Long): DocumentWithPages?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: DocumentEntity): Long

    @Update
    suspend fun updateDocument(doc: DocumentEntity)

    @Query("UPDATE documents SET title = :title, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun renameDocument(documentId: Long, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET folderId = :folderId, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun moveDocumentToFolder(documentId: Long, folderId: Long?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun touchDocument(documentId: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET lastExportedPasswordProtected = :protectedFlag, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun setPasswordProtectedFlag(
        documentId: Long,
        protectedFlag: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE documents SET pdfPath = :pdfPath, publicPdfUri = :publicPdfUri, pdfSizeBytes = :pdfSizeBytes, updatedAt = :updatedAt WHERE id = :documentId"
    )
    suspend fun updateDocumentPdfInfo(
        documentId: Long,
        pdfPath: String,
        publicPdfUri: String?,
        pdfSizeBytes: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: Long)

    // Pages
    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageOrder ASC")
    suspend fun getPagesForDocument(documentId: Long): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :pageId")
    suspend fun getPageById(pageId: Long): PageEntity?

    @Query("SELECT COALESCE(MAX(pageOrder), -1) FROM pages WHERE documentId = :documentId")
    suspend fun getMaxPageOrder(documentId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: PageEntity): Long

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: Long)

    @Transaction
    suspend fun updatePageOrders(documentId: Long, orderedPageIds: List<Long>) {
        orderedPageIds.forEachIndexed { idx, pageId ->
            updateSinglePageOrder(pageId, idx)
        }
        touchDocument(documentId)
    }

    @Query("UPDATE pages SET pageOrder = :order WHERE id = :pageId")
    suspend fun updateSinglePageOrder(pageId: Long, order: Int)
}

@Database(
    entities = [FolderEntity::class, DocumentEntity::class, PageEntity::class],
    version = 3,
    exportSchema = false
)
abstract class DocScanDatabase : RoomDatabase() {
    abstract fun dao(): DocScanDao

    companion object {
        @Volatile
        private var INSTANCE: DocScanDatabase? = null

        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN pdfPath TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN publicPdfUri TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN pdfSizeBytes INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pages ADD COLUMN filterIntensity REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE pages ADD COLUMN sharpness REAL NOT NULL DEFAULT 0.0")
            }
        }

        fun getInstance(context: Context): DocScanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DocScanDatabase::class.java,
                    "docscan_pro.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
