package com.smartorganizer.agent.files

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.smartorganizer.agent.data.OrganizerFolder
import java.io.IOException

data class PlacedFile(
    val file: DocumentFile,
    val removedOriginal: Boolean,
)

class FileOrganizer(private val context: Context) {
    fun moveToFolder(root: DocumentFile, source: DocumentFile, folderName: String): DocumentFile {
        val destination = copyIntoFolder(root, source, folderName)
        if (!source.delete()) {
            throw IOException("Copied ${source.name} but could not remove the original inbox file.")
        }
        return destination
    }

    /**
     * Copies [source] into the category folder. Deletes the original when the picker grant allows it.
     * A sample chosen from outside the inbox is often read-only, so the copy still counts as filed.
     */
    fun importIntoFolder(root: DocumentFile, source: DocumentFile, folderName: String): PlacedFile {
        val destination = copyIntoFolder(root, source, folderName)
        val removed = runCatching { source.delete() }.getOrDefault(false)
        return PlacedFile(destination, removed)
    }

    private fun copyIntoFolder(root: DocumentFile, source: DocumentFile, folderName: String): DocumentFile {
        val safeName = OrganizerFolder.sanitize(folderName)
        val folder = root.findFile(safeName)?.takeIf { it.isDirectory }
            ?: root.createDirectory(safeName)
            ?: throw IOException("Could not create $safeName")

        val originalName = source.name ?: "file"
        val destinationName = uniqueName(folder, originalName)
        val mime = source.type ?: "application/octet-stream"
        val destination = folder.createFile(mime, destinationName)
            ?: throw IOException("Could not create $destinationName in $safeName")

        context.contentResolver.openInputStream(source.uri)?.use { input ->
            context.contentResolver.openOutputStream(destination.uri, "w")?.use { output ->
                input.copyTo(output)
            } ?: throw IOException("Could not write $destinationName")
        } ?: throw IOException("Could not read ${source.name}")
        return destination
    }

    fun relocate(
        root: DocumentFile,
        currentUri: String,
        folderName: String,
    ): DocumentFile {
        val source = DocumentFile.fromSingleUri(context, Uri.parse(currentUri))
            ?: throw IOException("Could not open the sorted file.")
        if (!source.exists()) throw IOException("The sorted file no longer exists.")
        return moveToFolder(root, source, folderName)
    }

    private fun uniqueName(folder: DocumentFile, originalName: String): String {
        if (folder.findFile(originalName) == null) return originalName
        val stem = originalName.substringBeforeLast('.', originalName)
        val extension = originalName.substringAfterLast('.', missingDelimiterValue = "")
        var index = 1
        while (true) {
            val candidate = if (extension.isBlank()) "${stem}_$index" else "${stem}_$index.$extension"
            if (folder.findFile(candidate) == null) return candidate
            index += 1
        }
    }
}
