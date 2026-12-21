package com.docscan.pro.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.data.DocumentWithPages
import com.docscan.pro.data.FolderEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DocumentSortOrder(val displayNameVi: String) {
    NEWEST("Mới nhất"),
    TITLE_ASC("Tên A → Z"),
    MOST_PAGES("Nhiều trang nhất")
}

data class FilteredDocumentItem(
    val docWithPages: DocumentWithPages,
    val folderName: String?,
    val folderColor: Long?,
    val matchedOcrSnippet: String?
)

data class LibraryUiState(
    val searchQuery: String = "",
    val selectedFolderId: Long? = null,
    val sortOrder: DocumentSortOrder = DocumentSortOrder.NEWEST,
    val isGridView: Boolean = false,
    val folders: List<FolderEntity> = emptyList(),
    val folderCounts: Map<Long, Int> = emptyMap(),
    val totalDocumentCount: Int = 0,
    val documents: List<FilteredDocumentItem> = emptyList(),
    val isImporting: Boolean = false
)

class LibraryViewModel(private val repository: DocumentRepository) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedFolderId = MutableStateFlow<Long?>(null)
    private val sortOrder = MutableStateFlow(DocumentSortOrder.NEWEST)
    private val isGridView = MutableStateFlow(false)
    private val isImporting = MutableStateFlow(false)

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    val uiState: StateFlow<LibraryUiState> = combine(
        repository.observeAllDocuments(),
        repository.observeFolders(),
        searchQuery,
        selectedFolderId,
        sortOrder,
        isGridView,
        isImporting
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val allDocs = values[0] as List<DocumentWithPages>
        @Suppress("UNCHECKED_CAST")
        val folders = values[1] as List<FolderEntity>
        val query = (values[2] as String).trim()
        val folderId = values[3] as Long?
        val sort = values[4] as DocumentSortOrder
        val grid = values[5] as Boolean
        val importing = values[6] as Boolean

        val folderMap = folders.associateBy { it.id }
        val counts = allDocs.mapNotNull { it.document.folderId }.groupingBy { it }.eachCount()

        val filtered = allDocs
            .filter { doc -> folderId == null || doc.document.folderId == folderId }
            .mapNotNull { doc ->
                val folder = doc.document.folderId?.let { folderMap[it] }
                if (query.isEmpty()) {
                    FilteredDocumentItem(doc, folder?.name, folder?.colorHex, null)
                } else {
                    val titleMatch = doc.document.title.contains(query, ignoreCase = true)
                    val folderMatch = folder?.name?.contains(query, ignoreCase = true) == true
                    val ocrSnippet = extractMatchingSnippet(doc.combinedOcrText, query)
                    if (titleMatch || folderMatch || ocrSnippet != null) {
                        FilteredDocumentItem(doc, folder?.name, folder?.colorHex, ocrSnippet)
                    } else {
                        null
                    }
                }
            }
            .let { list ->
                when (sort) {
                    DocumentSortOrder.NEWEST -> list.sortedByDescending { it.docWithPages.document.updatedAt }
                    DocumentSortOrder.TITLE_ASC -> list.sortedBy { it.docWithPages.document.title.lowercase() }
                    DocumentSortOrder.MOST_PAGES -> list.sortedByDescending { it.docWithPages.pages.size }
                }
            }

        LibraryUiState(
            searchQuery = query,
            selectedFolderId = folderId,
            sortOrder = sort,
            isGridView = grid,
            folders = folders,
            folderCounts = counts,
            totalDocumentCount = allDocs.size,
            documents = filtered,
            isImporting = importing
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState())

    fun setSearchQuery(q: String) {
        searchQuery.value = q
    }

    fun selectFolder(folderId: Long?) {
        selectedFolderId.value = folderId
    }

    fun setSortOrder(order: DocumentSortOrder) {
        sortOrder.value = order
    }

    fun toggleGridView() {
        isGridView.value = !isGridView.value
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun createFolder(name: String, colorHex: Long) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createFolder(name, colorHex)
            _toastMessage.value = "Đã tạo thư mục \"$name\""
        }
    }

    fun renameFolder(folder: FolderEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            repository.renameFolder(folder, newName)
            _toastMessage.value = "Đã đổi tên thư mục"
        }
    }

    fun deleteFolder(folder: FolderEntity) {
        viewModelScope.launch {
            if (selectedFolderId.value == folder.id) selectedFolderId.value = null
            repository.deleteFolder(folder)
            _toastMessage.value = "Đã xóa thư mục \"${folder.name}\""
        }
    }

    fun renameDocument(documentId: Long, newTitle: String) {
        viewModelScope.launch {
            repository.renameDocument(documentId, newTitle)
        }
    }

    fun moveDocument(documentId: Long, folderId: Long?) {
        viewModelScope.launch {
            repository.moveDocumentToFolder(documentId, folderId)
            _toastMessage.value = if (folderId == null) "Đã bỏ khỏi thư mục" else "Đã di chuyển vào thư mục"
        }
    }

    fun deleteDocument(documentId: Long) {
        viewModelScope.launch {
            repository.deleteDocument(documentId)
            _toastMessage.value = "Đã xóa tài liệu"
        }
    }

    fun importMlKitScans(uris: List<Uri>, onDocumentCreated: (Long) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            isImporting.value = true
            try {
                val docId = repository.importMlKitScannedUris(
                    pageUris = uris,
                    existingDocumentId = null,
                    folderId = selectedFolderId.value
                )
                if (docId != null) {
                    _toastMessage.value = "Đã lưu PDF sắc nét trong Downloads/DocScanPro"
                    onDocumentCreated(docId)
                } else {
                    _toastMessage.value = "Không thể lưu trang đã quét"
                }
            } catch (t: Throwable) {
                _toastMessage.value = "Lỗi lưu PDF: ${t.message}"
            } finally {
                isImporting.value = false
            }
        }
    }

    fun importGalleryImages(uris: List<Uri>, onDocumentCreated: (Long) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            isImporting.value = true
            try {
                val docId = repository.importGalleryUris(
                    uris = uris,
                    existingDocumentId = null,
                    folderId = selectedFolderId.value
                )
                if (docId != null) {
                    _toastMessage.value = "Đã lưu PDF trong Downloads/DocScanPro"
                    onDocumentCreated(docId)
                } else {
                    _toastMessage.value = "Không thể nhập ảnh đã chọn"
                }
            } catch (t: Throwable) {
                _toastMessage.value = "Lỗi nhập ảnh: ${t.message}"
            } finally {
                isImporting.value = false
            }
        }
    }

    private fun extractMatchingSnippet(fullText: String, query: String): String? {
        if (fullText.isBlank() || query.isBlank()) return null
        val idx = fullText.indexOf(query, ignoreCase = true)
        if (idx < 0) return null
        val start = (idx - 28).coerceAtLeast(0)
        val end = (idx + query.length + 42).coerceAtMost(fullText.length)
        val raw = fullText.substring(start, end).replace(Regex("\\s+"), " ").trim()
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < fullText.length) "…" else ""
        return "$prefix$raw$suffix"
    }

    companion object {
        fun factory(repository: DocumentRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LibraryViewModel(repository) as T
                }
            }
    }
}
