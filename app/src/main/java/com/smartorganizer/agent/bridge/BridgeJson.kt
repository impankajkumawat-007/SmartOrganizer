package com.smartorganizer.agent.bridge

import com.smartorganizer.agent.runtime.InboxFileSnapshot
import com.smartorganizer.agent.runtime.InboxStatusSnapshot
import com.smartorganizer.agent.runtime.OrganizePassSnapshot
import com.smartorganizer.agent.runtime.OrganizedFileSnapshot
import org.json.JSONArray
import org.json.JSONObject

internal fun InboxStatusSnapshot.toJson(): JSONObject = JSONObject()
    .put("folderSelected", folderSelected)
    .put("folderName", folderName)
    .put("pendingFileCount", pendingFileCount)
    .put(
        "pendingFiles",
        JSONArray().also { array ->
            pendingFiles.forEach { array.put(it.toJson()) }
        },
    )
    .put(
        "categoryFolders",
        JSONArray().also { array ->
            categoryFolders.forEach { array.put(it) }
        },
    )
    .put("modelReady", modelReady)
    .put("modelName", modelName)
    .put("watching", watching)
    .put("message", message)

internal fun InboxFileSnapshot.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("mimeType", mimeType)
    .put("sizeBytes", sizeBytes)

internal fun OrganizePassSnapshot.toJson(): JSONObject = JSONObject()
    .put("folderName", folderName)
    .put("processedCount", processedCount)
    .put(
        "moved",
        JSONArray().also { array ->
            moved.forEach { array.put(it.toJson()) }
        },
    )
    .put(
        "failed",
        JSONArray().also { array ->
            failed.forEach { array.put(it) }
        },
    )
    .put("remainingCount", remainingCount)
    .put("message", message)

internal fun OrganizedFileSnapshot.toJson(): JSONObject = JSONObject()
    .put("fileName", fileName)
    .put("destinationFolder", destinationFolder)
    .put("reason", reason)
    .put("confidence", confidence.toDouble())

internal fun errorJson(message: String): String =
    JSONObject().put("error", message).toString()

internal fun healthJson(listening: String): String =
    JSONObject()
        .put("ok", true)
        .put("service", "smart-organizer-bridge")
        .put("listening", listening)
        .toString()
