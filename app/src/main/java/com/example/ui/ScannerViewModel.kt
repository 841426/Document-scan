package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppDatabase
import com.example.data.DocumentRepository
import com.example.data.PdfStorageManager
import com.example.data.ScannedDocumentEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class ScannerUiState(
    val recentScans: List<ScannedDocumentEntity> = emptyList(),
    val isLaunchingScanner: Boolean = false,
    val isSavingScan: Boolean = false,
    val renameTarget: ScannedDocumentEntity? = null,
    val deleteTarget: ScannedDocumentEntity? = null,
)

sealed interface ScannerUiEvent {
    data class NavigateToConfirmation(val documentId: Long) : ScannerUiEvent
    data class SharePdf(val fileProviderUri: Uri, val displayName: String) : ScannerUiEvent
    data class OpenPdfExternally(val fileProviderUri: Uri) : ScannerUiEvent
    data class ShowSnackbar(val messageResId: Int, val formatArg: String? = null) : ScannerUiEvent
}

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DocumentRepository by lazy {
        val database = AppDatabase.getInstance(application)
        val storageManager = PdfStorageManager(application)
        DocumentRepository(database.scannedDocumentDao(), storageManager)
    }

    private val isLaunchingScanner = MutableStateFlow(false)
    private val isSavingScan = MutableStateFlow(false)
    private val renameTarget = MutableStateFlow<ScannedDocumentEntity?>(null)
    private val deleteTarget = MutableStateFlow<ScannedDocumentEntity?>(null)

    private val _events = MutableSharedFlow<ScannerUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ScannerUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<ScannerUiState> = combine(
        repository.recentDocuments,
        isLaunchingScanner,
        isSavingScan,
        renameTarget,
        deleteTarget,
    ) { docs, launching, saving, renameDoc, deleteDoc ->
        ScannerUiState(
            recentScans = docs,
            isLaunchingScanner = launching,
            isSavingScan = saving,
            renameTarget = renameDoc,
            deleteTarget = deleteDoc,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ScannerUiState(),
    )

    init {
        refreshFromDownloads()
    }

    fun refreshFromDownloads() {
        viewModelScope.launch {
            repository.reconcileWithPublicDownloads()
        }
    }

    fun observeDocument(documentId: Long): Flow<ScannedDocumentEntity?> =
        repository.observeDocument(documentId)

    fun setLaunchingScanner(launching: Boolean) {
        isLaunchingScanner.value = launching
    }

    fun onScannerLaunchFailed() {
        isLaunchingScanner.value = false
        _events.tryEmit(ScannerUiEvent.ShowSnackbar(R.string.error_scanner_unavailable))
    }

    fun handleScanResult(pdfUri: Uri, pageCount: Int) {
        viewModelScope.launch {
            isLaunchingScanner.value = false
            isSavingScan.value = true
            val result = repository.saveScannedPdf(
                sourceUri = pdfUri,
                reportedPageCount = pageCount,
            )
            isSavingScan.value = false

            result.fold(
                onSuccess = { savedDoc ->
                    _events.emit(ScannerUiEvent.NavigateToConfirmation(savedDoc.id))
                },
                onFailure = {
                    _events.emit(ScannerUiEvent.ShowSnackbar(R.string.error_save_failed))
                },
            )
        }
    }

    fun requestShare(document: ScannedDocumentEntity) {
        viewModelScope.launch {
            val uri = repository.getShareableUri(document)
            if (uri != null) {
                _events.emit(ScannerUiEvent.SharePdf(uri, document.displayName))
            } else {
                _events.emit(ScannerUiEvent.ShowSnackbar(R.string.error_share_failed))
            }
        }
    }

    fun requestOpenExternally(document: ScannedDocumentEntity) {
        viewModelScope.launch {
            val uri = repository.getShareableUri(document)
            if (uri != null) {
                _events.emit(ScannerUiEvent.OpenPdfExternally(uri))
            } else {
                _events.emit(ScannerUiEvent.ShowSnackbar(R.string.error_pdf_load_failed))
            }
        }
    }

    fun openRenameDialog(document: ScannedDocumentEntity) {
        renameTarget.value = document
    }

    fun dismissRenameDialog() {
        renameTarget.value = null
    }

    fun confirmRename(rawNewName: String) {
        val target = renameTarget.value ?: return
        viewModelScope.launch {
            val result = repository.renameDocument(target, rawNewName)
            renameTarget.value = null
            result.fold(
                onSuccess = { renamed ->
                    _events.emit(
                        ScannerUiEvent.ShowSnackbar(
                            messageResId = R.string.toast_renamed,
                            formatArg = renamed.displayName,
                        ),
                    )
                },
                onFailure = {
                    _events.emit(ScannerUiEvent.ShowSnackbar(R.string.error_rename_failed))
                },
            )
        }
    }

    fun openDeleteDialog(document: ScannedDocumentEntity) {
        deleteTarget.value = document
    }

    fun dismissDeleteDialog() {
        deleteTarget.value = null
    }

    fun confirmDelete(onDeleted: (() -> Unit)? = null) {
        val target = deleteTarget.value ?: return
        viewModelScope.launch {
            val result = repository.deleteDocument(target)
            deleteTarget.value = null
            result.fold(
                onSuccess = {
                    _events.emit(ScannerUiEvent.ShowSnackbar(R.string.toast_deleted))
                    onDeleted?.invoke()
                },
                onFailure = {
                    _events.emit(ScannerUiEvent.ShowSnackbar(R.string.error_delete_failed))
                },
            )
        }
    }

    suspend fun loadThumbnailFile(document: ScannedDocumentEntity): File? =
        repository.getThumbnailFile(document)

    suspend fun loadReadablePdfFile(document: ScannedDocumentEntity): File? =
        repository.getReadablePdfFile(document)
}
