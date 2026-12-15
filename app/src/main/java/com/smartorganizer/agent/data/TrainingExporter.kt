package com.smartorganizer.agent.data

import android.content.Context
import java.io.File
import org.json.JSONObject

object TrainingExporter {
    fun writeJsonl(context: Context, examples: List<TrainingExample>): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "training")
        if (!dir.exists()) dir.mkdirs()
        val out = File(dir, "organizer-training-${System.currentTimeMillis()}.jsonl")
        out.bufferedWriter().use { writer ->
            examples.forEach { example ->
                val row = JSONObject()
                    .put("original_name", example.originalName)
                    .put("folder", example.folder)
                    .put("previous_folder", example.previousFolder)
                    .put("ocr_snippet", example.ocrSnippet)
                    .put("mime_type", example.mimeType)
                    .put("reason", example.reason)
                    .put("source", example.source)
                    .put("created_at", example.createdAt)
                writer.appendLine(row.toString())
            }
        }
        return out
    }
}
