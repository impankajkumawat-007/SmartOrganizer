package com.smartorganizer.agent.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OrganizedFileDao {
    @Query("SELECT * FROM organized_files ORDER BY organizedAt DESC")
    fun observeAll(): Flow<List<OrganizedFile>>

    @Query("SELECT * FROM organized_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): OrganizedFile?

    @Query(
        """
        SELECT * FROM organized_files
        WHERE originalUri = :uri OR destinationUri = :uri
        ORDER BY organizedAt DESC
        LIMIT 1
        """,
    )
    suspend fun findByUri(uri: String): OrganizedFile?

    @Insert
    suspend fun insert(file: OrganizedFile): Long

    @Query(
        """
        UPDATE organized_files
        SET destinationUri = :destinationUri,
            destinationFolder = :destinationFolder,
            category = :category,
            reason = :reason,
            confidence = :confidence,
            organizedAt = :organizedAt
        WHERE id = :id
        """,
    )
    suspend fun updateCorrection(
        id: Long,
        destinationUri: String,
        destinationFolder: String,
        category: String,
        reason: String,
        confidence: Float,
        organizedAt: Long,
    )

    @Query("SELECT COUNT(*) FROM organized_files WHERE originalUri = :uri")
    suspend fun countByOriginalUri(uri: String): Int
}
