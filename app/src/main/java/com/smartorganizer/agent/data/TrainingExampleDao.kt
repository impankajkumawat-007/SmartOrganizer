package com.smartorganizer.agent.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrainingExampleDao {
    @Query("SELECT * FROM training_examples ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TrainingExample>>

    @Query("SELECT * FROM training_examples ORDER BY createdAt DESC")
    suspend fun all(): List<TrainingExample>

    @Insert
    suspend fun insert(example: TrainingExample): Long

    @Query("SELECT COUNT(*) FROM training_examples")
    fun observeCount(): Flow<Int>
}
