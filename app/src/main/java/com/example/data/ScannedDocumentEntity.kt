package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scanned_documents")
data class ScannedDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val displayName: String,
    val mediaStoreUri: String,
    val localFileName: String,
    val thumbnailFileName: String? = null,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val createdAtMillis: Long,
)
