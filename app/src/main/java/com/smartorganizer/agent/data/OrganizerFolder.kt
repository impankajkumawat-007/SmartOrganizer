package com.smartorganizer.agent.data

/**
 * A destination folder the organizer may create under the inbox.
 * Names are sanitized before mkdir; descriptions guide the model prompt.
 */
data class OrganizerFolder(
    val name: String,
    val description: String = "",
) {
    companion object {
        const val REVIEW = "Review"
        const val OTHER = "Other"

        val defaults: List<OrganizerFolder> = listOf(
            OrganizerFolder("Resume", "CV, curriculum vitae, job application resume"),
            OrganizerFolder("Ticket", "boarding pass, train/bus/movie/event ticket, e-ticket"),
            OrganizerFolder("Bill", "invoice, receipt, utility bill, tax invoice"),
            OrganizerFolder("ID", "passport, Aadhaar, PAN, driving licence, identity card"),
            OrganizerFolder("Notes", "handwritten or typed notes, meeting notes"),
            OrganizerFolder("Grocery", "shopping list, grocery list, market item list"),
            OrganizerFolder("Application", "formal application, request letter, cover letter for a post"),
            OrganizerFolder("Letter", "personal or formal correspondence that is not an application"),
            OrganizerFolder("Screenshot", "phone or computer screenshot"),
            OrganizerFolder("Photo", "personal camera photo that is not a document"),
            OrganizerFolder(OTHER, "anything that does not fit another folder"),
        )

        fun sanitize(raw: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim('.')
                .take(64)
            return cleaned.ifBlank { OTHER }
        }

        fun resolve(
            raw: String?,
            allowed: List<OrganizerFolder>,
            confidence: Float,
            reviewThreshold: Float = 0.45f,
        ): String {
            if (confidence < reviewThreshold) return REVIEW
            val sanitized = sanitize(raw.orEmpty())
            val match = allowed.firstOrNull { it.name.equals(sanitized, ignoreCase = true) }
            return match?.name ?: OTHER
        }
    }
}
