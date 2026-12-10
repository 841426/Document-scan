package com.example.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedPdfMetadata(
    val displayName: String,
    val mediaStoreUri: String,
    val localFileName: String,
    val thumbnailFileName: String?,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val createdAtMillis: Long,
)

data class RenamedPdfMetadata(
    val displayName: String,
    val mediaStoreUri: String,
    val localFileName: String,
)

class PdfStorageManager(private val context: Context) {

    private val scansDir: File
        get() = File(context.filesDir, SCANS_SUBDIR).apply { if (!exists()) mkdirs() }

    private val thumbnailsDir: File
        get() = File(context.filesDir, THUMBNAILS_SUBDIR).apply { if (!exists()) mkdirs() }

    private val fileProviderAuthority: String
        get() = "${context.packageName}.fileprovider"

    suspend fun saveScannedPdf(
        sourceUri: Uri,
        reportedPageCount: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): SavedPdfMetadata = withContext(Dispatchers.IO) {
        val initialFileName = generateUniqueFileName(nowMillis)
        val localFile = File(scansDir, initialFileName)

        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(localFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open scanned PDF stream from ML Kit result URI")

        val (mediaStoreUri, finalDisplayName) = copyToPublicDownloads(localFile, initialFileName)

        // Keep local FileProvider mirror filename matched to the final MediaStore filename
        val finalLocalFile = if (finalDisplayName != initialFileName) {
            val target = resolveNonCollidingLocalFile(finalDisplayName)
            if (localFile.renameTo(target)) target else localFile
        } else {
            localFile
        }

        val (verifiedPageCount, thumbnailName) = inspectAndRenderThumbnail(
            pdfFile = finalLocalFile,
            fallbackPageCount = reportedPageCount,
            idSeed = nowMillis,
        )

        SavedPdfMetadata(
            displayName = finalDisplayName,
            mediaStoreUri = mediaStoreUri.toString(),
            localFileName = finalLocalFile.name,
            thumbnailFileName = thumbnailName,
            pageCount = verifiedPageCount.coerceAtLeast(1),
            fileSizeBytes = finalLocalFile.length(),
            createdAtMillis = nowMillis,
        )
    }

    suspend fun renamePdf(
        document: ScannedDocumentEntity,
        rawNewName: String,
    ): RenamedPdfMetadata = withContext(Dispatchers.IO) {
        val sanitizedName = sanitizePdfFileName(rawNewName)
        require(sanitizedName.isNotBlank()) { "Document name cannot be empty" }

        if (sanitizedName == document.displayName) {
            return@withContext RenamedPdfMetadata(
                displayName = document.displayName,
                mediaStoreUri = document.mediaStoreUri,
                localFileName = document.localFileName,
            )
        }

        val currentUri = Uri.parse(document.mediaStoreUri)
        val updatedUriString: String
        val finalDisplayName: String

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && currentUri.scheme == "content") {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, sanitizedName)
            }
            val rowsUpdated = try {
                context.contentResolver.update(currentUri, values, null, null)
            } catch (_: Exception) {
                0
            }
            if (rowsUpdated > 0) {
                updatedUriString = currentUri.toString()
                finalDisplayName = queryDisplayName(currentUri) ?: sanitizedName
            } else {
                // Re-insert into public Downloads/MyScans if the previous MediaStore row was moved
                val localSource = getOrRestoreLocalFile(document)
                    ?: error("Source PDF file could not be found")
                val (newUri, actualName) = copyToPublicDownloads(localSource, sanitizedName)
                updatedUriString = newUri.toString()
                finalDisplayName = actualName
            }
        } else {
            val currentPublicFile = currentUri.path?.let { File(it) }
            if (currentPublicFile != null && currentPublicFile.exists() && currentPublicFile.parentFile != null) {
                val targetPublicFile = resolveNonCollidingFile(currentPublicFile.parentFile!!, sanitizedName)
                if (currentPublicFile.renameTo(targetPublicFile)) {
                    updatedUriString = Uri.fromFile(targetPublicFile).toString()
                    finalDisplayName = targetPublicFile.name
                } else {
                    updatedUriString = document.mediaStoreUri
                    finalDisplayName = sanitizedName
                }
            } else {
                updatedUriString = document.mediaStoreUri
                finalDisplayName = sanitizedName
            }
        }

        // Rename local FileProvider mirror so Share sheets display the updated filename
        val currentLocal = File(scansDir, document.localFileName)
        val finalLocalName = if (currentLocal.exists()) {
            val desiredLocal = resolveNonCollidingLocalFile(finalDisplayName, excluding = currentLocal)
            if (currentLocal.renameTo(desiredLocal)) desiredLocal.name else currentLocal.name
        } else {
            document.localFileName
        }

        RenamedPdfMetadata(
            displayName = finalDisplayName,
            mediaStoreUri = updatedUriString,
            localFileName = finalLocalName,
        )
    }

    suspend fun deletePdf(document: ScannedDocumentEntity) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(document.mediaStoreUri)
        runCatching {
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null)
            } else {
                uri.path?.let { File(it).delete() }
            }
        }
        runCatching { File(scansDir, document.localFileName).delete() }
        document.thumbnailFileName?.let { thumb ->
            runCatching { File(thumbnailsDir, thumb).delete() }
        }
    }

    suspend fun getShareableFileProviderUri(document: ScannedDocumentEntity): Uri? =
        withContext(Dispatchers.IO) {
            val localFile = getOrRestoreLocalFile(document) ?: return@withContext null
            runCatching {
                FileProvider.getUriForFile(context, fileProviderAuthority, localFile)
            }.getOrNull()
        }

    suspend fun getReadablePdfFile(document: ScannedDocumentEntity): File? =
        withContext(Dispatchers.IO) {
            getOrRestoreLocalFile(document)
        }

    suspend fun getThumbnailFile(document: ScannedDocumentEntity): File? =
        withContext(Dispatchers.IO) {
            val existing = document.thumbnailFileName?.let { File(thumbnailsDir, it) }
            if (existing != null && existing.exists() && existing.length() > 0L) {
                return@withContext existing
            }
            val localFile = getOrRestoreLocalFile(document) ?: return@withContext null
            val (_, regeneratedName) = inspectAndRenderThumbnail(
                pdfFile = localFile,
                fallbackPageCount = document.pageCount,
                idSeed = document.createdAtMillis,
            )
            regeneratedName?.let { File(thumbnailsDir, it) }?.takeIf { it.exists() }
        }

    suspend fun reconcileExistingScans(
        currentDocs: List<ScannedDocumentEntity>,
    ): ReconcileResult = withContext(Dispatchers.IO) {
        val missingIds = mutableListOf<Long>()
        val knownMediaUris = mutableSetOf<String>()

        for (doc in currentDocs) {
            knownMediaUris.add(doc.mediaStoreUri)
            val hasLocal = File(scansDir, doc.localFileName).exists()
            val hasPublic = existsAtUri(Uri.parse(doc.mediaStoreUri))
            if (!hasLocal && !hasPublic) {
                missingIds.add(doc.id)
            }
        }

        val discovered = mutableListOf<ScannedDocumentEntity>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.DATE_ADDED,
                MediaStore.Downloads.RELATIVE_PATH,
            )
            val selection =
                "${MediaStore.Downloads.MIME_TYPE} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf(PDF_MIME_TYPE, "%$MY_SCANS_FOLDER%")
            val sortOrder = "${MediaStore.Downloads.DATE_ADDED} DESC"

            runCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val mediaId = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            mediaId,
                        )
                        val uriStr = contentUri.toString()
                        if (uriStr in knownMediaUris) continue

                        val displayName = cursor.getString(nameCol) ?: continue
                        val size = cursor.getLong(sizeCol)
                        val addedMillis = cursor.getLong(dateCol) * 1000L

                        val mirrorFile = resolveNonCollidingLocalFile(displayName)
                        val copied = copyUriToFile(contentUri, mirrorFile)
                        if (copied) {
                            val (pages, thumb) = inspectAndRenderThumbnail(
                                pdfFile = mirrorFile,
                                fallbackPageCount = 1,
                                idSeed = addedMillis,
                            )
                            discovered.add(
                                ScannedDocumentEntity(
                                    displayName = displayName,
                                    mediaStoreUri = uriStr,
                                    localFileName = mirrorFile.name,
                                    thumbnailFileName = thumb,
                                    pageCount = pages.coerceAtLeast(1),
                                    fileSizeBytes = if (size > 0L) size else mirrorFile.length(),
                                    createdAtMillis = if (addedMillis > 0L) addedMillis else System.currentTimeMillis(),
                                ),
                            )
                        }
                    }
                }
            }
        }

        ReconcileResult(missingIds = missingIds, newlyDiscovered = discovered)
    }

    private fun copyToPublicDownloads(
        sourceFile: File,
        desiredFileName: String,
    ): Pair<Uri, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, desiredFileName)
                put(MediaStore.Downloads.MIME_TYPE, PDF_MIME_TYPE)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$MY_SCANS_FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore failed to create Downloads/$MY_SCANS_FOLDER entry")

            try {
                resolver.openOutputStream(insertedUri)?.use { output ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(output)
                    }
                } ?: error("MediaStore failed to open output stream")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(insertedUri, doneValues, null, null)
                val actualName = queryDisplayName(insertedUri) ?: desiredFileName
                return insertedUri to actualName
            } catch (e: Exception) {
                runCatching { resolver.delete(insertedUri, null, null) }
                throw e
            }
        } else {
            val hasLegacyWrite = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED

            val targetDir = if (hasLegacyWrite) {
                @Suppress("DEPRECATION")
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    MY_SCANS_FOLDER,
                )
            } else {
                File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                    MY_SCANS_FOLDER,
                )
            }
            if (!targetDir.exists()) targetDir.mkdirs()

            val targetFile = resolveNonCollidingFile(targetDir, desiredFileName)
            sourceFile.copyTo(targetFile, overwrite = true)
            return Uri.fromFile(targetFile) to targetFile.name
        }
    }

    private fun getOrRestoreLocalFile(document: ScannedDocumentEntity): File? {
        val localFile = File(scansDir, document.localFileName)
        if (localFile.exists() && localFile.length() > 0L) {
            return localFile
        }
        val uri = Uri.parse(document.mediaStoreUri)
        val restored = copyUriToFile(uri, localFile)
        return if (restored && localFile.exists()) localFile else null
    }

    private fun copyUriToFile(uri: Uri, destination: File): Boolean {
        return runCatching {
            if (uri.scheme == "content") {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destination).use { output ->
                        input.copyTo(output)
                    }
                } ?: return false
            } else {
                val src = uri.path?.let { File(it) } ?: return false
                if (!src.exists()) return false
                src.copyTo(destination, overwrite = true)
            }
            true
        }.getOrDefault(false)
    }

    private fun existsAtUri(uri: Uri): Boolean {
        return runCatching {
            if (uri.scheme == "content") {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            } else {
                uri.path?.let { File(it).exists() } ?: false
            }
        }.getOrDefault(false)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun inspectAndRenderThumbnail(
        pdfFile: File,
        fallbackPageCount: Int,
        idSeed: Long,
    ): Pair<Int, String?> {
        var pageCount = fallbackPageCount.coerceAtLeast(1)
        var thumbnailName: String? = null

        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount > 0) {
                        pageCount = renderer.pageCount
                        renderer.openPage(0).use { page ->
                            val targetWidth = 360
                            val aspectRatio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val targetHeight = (targetWidth * aspectRatio).toInt().coerceIn(220, 560)
                            val bitmap = Bitmap.createBitmap(
                                targetWidth,
                                targetHeight,
                                Bitmap.Config.ARGB_8888,
                            )
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                            )
                            val thumbFile = File(thumbnailsDir, "thumb_${idSeed}_${System.nanoTime()}.png")
                            FileOutputStream(thumbFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                            }
                            bitmap.recycle()
                            thumbnailName = thumbFile.name
                        }
                    }
                }
            }
        }

        return pageCount to thumbnailName
    }

    private fun generateUniqueFileName(nowMillis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US)
        val base = "Scan_${formatter.format(Date(nowMillis))}"
        val candidate = "$base.pdf"
        return resolveNonCollidingLocalFile(candidate).name
    }

    private fun resolveNonCollidingLocalFile(
        desiredName: String,
        excluding: File? = null,
    ): File {
        return resolveNonCollidingFile(scansDir, desiredName, excluding)
    }

    private fun resolveNonCollidingFile(
        directory: File,
        desiredName: String,
        excluding: File? = null,
    ): File {
        val cleanName = sanitizePdfFileName(desiredName)
        val stem = cleanName.removeSuffix(".pdf")
        var candidate = File(directory, cleanName)
        var suffix = 2
        while (candidate.exists() && candidate.absolutePath != excluding?.absolutePath) {
            candidate = File(directory, "${stem}_${suffix}.pdf")
            suffix++
        }
        return candidate
    }

    companion object {
        const val MY_SCANS_FOLDER = "MyScans"
        private const val SCANS_SUBDIR = "scans"
        private const val THUMBNAILS_SUBDIR = "thumbnails"
        private const val PDF_MIME_TYPE = "application/pdf"

        fun sanitizePdfFileName(rawName: String): String {
            val withoutExt = rawName.trim()
                .removeSuffix(".pdf")
                .removeSuffix(".PDF")
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.')
            if (withoutExt.isEmpty()) return ""
            return "$withoutExt.pdf"
        }
    }
}

data class ReconcileResult(
    val missingIds: List<Long>,
    val newlyDiscovered: List<ScannedDocumentEntity>,
)
