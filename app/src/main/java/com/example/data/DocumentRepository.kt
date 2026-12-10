package com.example.data

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import java.io.File

class DocumentRepository(
    private val dao: ScannedDocumentDao,
    private val storageManager: PdfStorageManager,
) {
    val recentDocuments: Flow<List<ScannedDocumentEntity>> = dao.observeAll()

    fun observeDocument(id: Long): Flow<ScannedDocumentEntity?> = dao.observeById(id)

    suspend fun getDocumentById(id: Long): ScannedDocumentEntity? = dao.getById(id)

    suspend fun saveScannedPdf(
        sourceUri: Uri,
        reportedPageCount: Int,
    ): Result<ScannedDocumentEntity> = runCatching {
        val saved = storageManager.saveScannedPdf(
            sourceUri = sourceUri,
            reportedPageCount = reportedPageCount,
        )
        val entity = ScannedDocumentEntity(
            displayName = saved.displayName,
            mediaStoreUri = saved.mediaStoreUri,
            localFileName = saved.localFileName,
            thumbnailFileName = saved.thumbnailFileName,
            pageCount = saved.pageCount,
            fileSizeBytes = saved.fileSizeBytes,
            createdAtMillis = saved.createdAtMillis,
        )
        val insertedId = dao.insert(entity)
        entity.copy(id = insertedId)
    }

    suspend fun renameDocument(
        document: ScannedDocumentEntity,
        rawNewName: String,
    ): Result<ScannedDocumentEntity> = runCatching {
        val renamed = storageManager.renamePdf(document, rawNewName)
        val updated = document.copy(
            displayName = renamed.displayName,
            mediaStoreUri = renamed.mediaStoreUri,
            localFileName = renamed.localFileName,
        )
        dao.update(updated)
        updated
    }

    suspend fun deleteDocument(document: ScannedDocumentEntity): Result<Unit> = runCatching {
        storageManager.deletePdf(document)
        dao.deleteById(document.id)
    }

    suspend fun getShareableUri(document: ScannedDocumentEntity): Uri? =
        storageManager.getShareableFileProviderUri(document)

    suspend fun getReadablePdfFile(document: ScannedDocumentEntity): File? =
        storageManager.getReadablePdfFile(document)

    suspend fun getThumbnailFile(document: ScannedDocumentEntity): File? =
        storageManager.getThumbnailFile(document)

    suspend fun reconcileWithPublicDownloads() {
        runCatching {
            val currentDocs = dao.getAllOnce()
            val result = storageManager.reconcileExistingScans(currentDocs)
            result.missingIds.forEach { missingId ->
                dao.deleteById(missingId)
            }
            result.newlyDiscovered.forEach { discovered ->
                dao.insert(discovered)
            }
        }
    }
}
