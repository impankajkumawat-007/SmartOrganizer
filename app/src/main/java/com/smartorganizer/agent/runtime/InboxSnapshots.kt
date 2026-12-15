package com.smartorganizer.agent.runtime

class MissingInboxFolderException(
    message: String = "No inbox folder is selected. Open Smart Organizer and choose a folder first.",
) : IllegalStateException(message)

class ModelNotReadyException(
    message: String = "The on-device model is not downloaded yet. Open Smart Organizer and download it first.",
) : IllegalStateException(message)

data class InboxFileSnapshot(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
)

data class InboxStatusSnapshot(
    val folderSelected: Boolean,
    val folderName: String,
    val pendingFileCount: Int,
    val pendingFiles: List<InboxFileSnapshot>,
    val categoryFolders: List<String>,
    val modelReady: Boolean,
    val modelName: String,
    val watching: Boolean,
    val message: String,
)

data class OrganizedFileSnapshot(
    val fileName: String,
    val destinationFolder: String,
    val reason: String,
    val confidence: Float,
)

data class OrganizePassSnapshot(
    val folderName: String,
    val processedCount: Int,
    val moved: List<OrganizedFileSnapshot>,
    val failed: List<String>,
    val remainingCount: Int,
    val message: String,
)

internal sealed interface DocumentProcessResult {
    data class Moved(val snapshot: OrganizedFileSnapshot) : DocumentProcessResult
    data class Failed(val fileName: String, val error: String) : DocumentProcessResult
    data object Skipped : DocumentProcessResult
}
