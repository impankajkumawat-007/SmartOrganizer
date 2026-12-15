package com.smartorganizer.agent.data

/**
 * Built-in labels kept for history rows created before custom folders.
 * New sorting uses [OrganizerFolder] names from user preferences.
 */
enum class DocumentCategory(val folderName: String, val label: String) {
    RESUME("Resume", "Resume"),
    TICKET("Ticket", "Ticket"),
    BILL("Bill", "Bill"),
    ID("ID", "ID"),
    NOTES("Notes", "Notes"),
    GROCERY("Grocery", "Grocery"),
    APPLICATION("Application", "Application"),
    LETTER("Letter", "Letter"),
    SCREENSHOT("Screenshot", "Screenshot"),
    PHOTO("Photo", "Photo"),
    OTHER("Other", "Other"),
    REVIEW("Review", "Needs review");

    companion object {
        fun fromModelLabel(raw: String?): DocumentCategory {
            val normalized = raw.orEmpty().trim()
            return entries.firstOrNull { it.folderName.equals(normalized, ignoreCase = true) }
                ?: entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) }
                ?: OTHER
        }
    }
}
