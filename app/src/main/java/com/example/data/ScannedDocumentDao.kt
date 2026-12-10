package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScannedDocumentDao {

    @Query("SELECT * FROM scanned_documents ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<ScannedDocumentEntity>>

    @Query("SELECT * FROM scanned_documents WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<ScannedDocumentEntity?>

    @Query("SELECT * FROM scanned_documents ORDER BY createdAtMillis DESC")
    suspend fun getAllOnce(): List<ScannedDocumentEntity>

    @Query("SELECT * FROM scanned_documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ScannedDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(document: ScannedDocumentEntity): Long

    @Update
    suspend fun update(document: ScannedDocumentEntity)

    @Query("DELETE FROM scanned_documents WHERE id = :id")
    suspend fun deleteById(id: Long)
}
