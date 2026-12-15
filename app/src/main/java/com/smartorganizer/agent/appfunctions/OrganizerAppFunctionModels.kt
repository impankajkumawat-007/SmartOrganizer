package com.smartorganizer.agent.appfunctions

import androidx.appfunctions.AppFunctionSerializable
import com.smartorganizer.agent.runtime.InboxFileSnapshot
import com.smartorganizer.agent.runtime.InboxStatusSnapshot
import com.smartorganizer.agent.runtime.OrganizePassSnapshot
import com.smartorganizer.agent.runtime.OrganizedFileSnapshot

/** An unsorted file sitting in the already selected inbox folder. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class InboxFile(
    /** File name, including extension. */
    val name: String,
    /** MIME type of the file, or application/octet-stream when unknown. */
    val mimeType: String,
    /** File size in bytes. */
    val sizeBytes: Long,
)

/** Status of the inbox folder the user already picked in Smart Organizer. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class InboxStatus(
    /** True when the user has already chosen an inbox folder in the app. */
    val folderSelected: Boolean,
    /** Display name of the selected inbox folder. Empty when none is selected. */
    val folderName: String,
    /** Number of unsorted files waiting in the inbox, not including category subfolders. */
    val pendingFileCount: Int,
    /** Unsorted files currently in the inbox. */
    val pendingFiles: List<InboxFile>,
    /** Category folder names the classifier may choose. */
    val categoryFolders: List<String>,
    /** True when the on-device model is downloaded and ready to classify files. */
    val modelReady: Boolean,
    /** Display name of the selected on-device model. */
    val modelName: String,
    /** True when the app is already watching the inbox in the background. */
    val watching: Boolean,
    /** Short human-readable summary of what to do next. */
    val message: String,
)

/** One file that was moved into a category folder. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class OrganizedFileResult(
    /** Original file name. */
    val fileName: String,
    /** Category folder the file was moved into, created under the inbox if needed. */
    val destinationFolder: String,
    /** Why the classifier chose that folder. */
    val reason: String,
    /** Classifier confidence from 0 to 1. */
    val confidence: Float,
)

/** Result of scanning the selected inbox and moving unsorted files into category folders. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class OrganizeInboxResult(
    /** Display name of the inbox folder that was organized. */
    val folderName: String,
    /** Number of pending files this pass tried to organize. */
    val processedCount: Int,
    /** Files that were classified and moved. */
    val moved: List<OrganizedFileResult>,
    /** File names that could not be organized, with a short error. */
    val failed: List<String>,
    /** Unsorted files still left in the inbox after this pass. */
    val remainingCount: Int,
    /** Short human-readable summary of the pass. */
    val message: String,
)

internal fun InboxFileSnapshot.toInboxFile() = InboxFile(
    name = name,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
)

internal fun InboxStatusSnapshot.toInboxStatus() = InboxStatus(
    folderSelected = folderSelected,
    folderName = folderName,
    pendingFileCount = pendingFileCount,
    pendingFiles = pendingFiles.map { it.toInboxFile() },
    categoryFolders = categoryFolders,
    modelReady = modelReady,
    modelName = modelName,
    watching = watching,
    message = message,
)

internal fun OrganizedFileSnapshot.toResult() = OrganizedFileResult(
    fileName = fileName,
    destinationFolder = destinationFolder,
    reason = reason,
    confidence = confidence,
)

internal fun OrganizePassSnapshot.toResult() = OrganizeInboxResult(
    folderName = folderName,
    processedCount = processedCount,
    moved = moved.map { it.toResult() },
    failed = failed,
    remainingCount = remainingCount,
    message = message,
)
