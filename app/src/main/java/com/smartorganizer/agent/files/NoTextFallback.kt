package com.smartorganizer.agent.files

import com.smartorganizer.agent.data.OrganizerFolder
import com.smartorganizer.agent.llm.Classification

object NoTextFallback {
    fun classify(fileName: String, mimeType: String, folders: List<OrganizerFolder>): Classification {
        val name = fileName.lowercase()
        val allowed = folders.ifEmpty { OrganizerFolder.defaults }
        val preferred = when {
            "screenshot" in name -> "Screenshot"
            mimeType.startsWith("image/") -> "Photo"
            else -> OrganizerFolder.OTHER
        }
        val folder = OrganizerFolder.resolve(preferred, allowed, confidence = 0.5f)
        return Classification(
            folder = folder,
            confidence = 0.5f,
            reason = "ML Kit found no readable text; sorted from the file name.",
            raw = "",
        )
    }
}
