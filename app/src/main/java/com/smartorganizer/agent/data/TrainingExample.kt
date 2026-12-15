package com.smartorganizer.agent.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "training_examples")
data class TrainingExample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalName: String,
    val folder: String,
    val previousFolder: String,
    val ocrSnippet: String,
    val mimeType: String,
    val reason: String,
    val source: String,
    val createdAt: Long,
)
