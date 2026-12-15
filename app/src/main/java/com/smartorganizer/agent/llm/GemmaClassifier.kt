package com.smartorganizer.agent.llm

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.smartorganizer.agent.data.OrganizerFolder
import java.io.File
import org.json.JSONObject

data class Classification(
    val folder: String,
    val confidence: Float,
    val reason: String,
    val raw: String,
)

class GemmaClassifier {
    private var engine: Engine? = null
    private var visionEnabled: Boolean = false
    private var loadedPath: String? = null

    val isReady: Boolean get() = engine != null

    fun isLoaded(path: String): Boolean = engine != null && loadedPath == path

    fun load(model: OrganizerModel, modelPath: String, cacheDir: String) {
        if (isLoaded(modelPath)) return
        close()
        val attempts = buildList {
            if (model.supportsVision) {
                add(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = Backend.GPU(),
                        visionBackend = Backend.GPU(),
                        maxNumTokens = 4096,
                        maxNumImages = 2,
                        cacheDir = cacheDir,
                    ),
                )
                add(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = Backend.CPU(),
                        visionBackend = Backend.GPU(),
                        maxNumTokens = 4096,
                        maxNumImages = 2,
                        cacheDir = cacheDir,
                    ),
                )
                add(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = Backend.CPU(),
                        visionBackend = Backend.CPU(),
                        maxNumTokens = 4096,
                        maxNumImages = 2,
                        cacheDir = cacheDir,
                    ),
                )
            }
            add(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.GPU(),
                    maxNumTokens = 4096,
                    cacheDir = cacheDir,
                ),
            )
            add(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.CPU(),
                    maxNumTokens = 4096,
                    cacheDir = cacheDir,
                ),
            )
        }

        var lastError: Exception? = null
        for (config in attempts) {
            val candidate = Engine(config)
            try {
                candidate.initialize()
                engine = candidate
                visionEnabled = config.visionBackend != null
                loadedPath = modelPath
                return
            } catch (error: Exception) {
                lastError = error
                runCatching { candidate.close() }
            }
        }
        throw lastError ?: IllegalStateException("Could not initialize ${model.displayName}.")
    }

    fun classify(
        fileName: String,
        mimeType: String,
        imagePaths: List<String>,
        extractedText: String,
        folders: List<OrganizerFolder>,
    ): Classification {
        val current = engine ?: error("The selected model is not loaded yet.")
        val allowed = folders.ifEmpty { OrganizerFolder.defaults }
        val contents = buildContents(fileName, mimeType, imagePaths, extractedText)
        val conversation = current.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(buildSystemPrompt(allowed)),
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                maxOutputToken = 96,
                thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
            ),
        )
        return try {
            val response = conversation.sendMessage(contents)
            parse(response.toString(), allowed)
        } finally {
            runCatching { conversation.close() }
        }
    }

    fun close() {
        val current = engine
        engine = null
        visionEnabled = false
        loadedPath = null
        if (current != null) {
            runCatching { current.close() }
        }
    }

    private fun buildContents(
        fileName: String,
        mimeType: String,
        imagePaths: List<String>,
        extractedText: String,
    ): Contents {
        val prompt = buildString {
            appendLine("Classify this file into exactly one folder from the allowed list.")
            appendLine("File name: $fileName")
            appendLine("MIME type: ${mimeType.ifBlank { "unknown" }}")
            if (extractedText.isNotBlank()) {
                appendLine("ML Kit OCR text:")
                appendLine(extractedText.take(2500))
            } else {
                appendLine("ML Kit found no readable text.")
            }
            if (visionEnabled && imagePaths.isNotEmpty()) {
                appendLine("One or more page/photo images are attached.")
            }
            appendLine("Reply with JSON only.")
        }

        val parts = buildList {
            if (visionEnabled) {
                imagePaths.take(2).mapNotNull { path ->
                    path.takeIf { File(it).exists() }?.let { Content.ImageFile(it) }
                }.forEach { add(it) }
            }
            add(Content.Text(prompt))
        }
        return Contents.of(*parts.toTypedArray())
    }

    private fun parse(raw: String, folders: List<OrganizerFolder>): Classification {
        val jsonText = raw
            .substringAfter("{", missingDelimiterValue = "")
            .substringBeforeLast("}", missingDelimiterValue = "")
            .let { if (it.isBlank()) raw else "{$it}" }

        val parsed = runCatching { JSONObject(jsonText) }.getOrNull()
        val confidence = parsed?.optDouble("confidence", 0.6)?.toFloat()?.coerceIn(0f, 1f) ?: 0.55f
        val reason = parsed?.optString("reason").orEmpty().ifBlank { "On-device classification" }
        val folder = OrganizerFolder.resolve(
            raw = parsed?.optString("folder")?.ifBlank { parsed.optString("category") },
            allowed = folders,
            confidence = confidence,
        )
        return Classification(folder, confidence, reason, raw)
    }

    companion object {
        fun buildSystemPrompt(folders: List<OrganizerFolder>): String {
            val names = folders.joinToString(", ") { it.name }
            val rules = folders.joinToString("\n") { folder ->
                val hint = folder.description.ifBlank { "documents that belong in ${folder.name}" }
                "- ${folder.name}: $hint"
            }
            return """
                You are an on-device document organizer. Use the file name, ML Kit OCR text, and any attached images.
                Choose exactly one folder from: $names.

                Rules:
                $rules

                A ticket photo and a ticket PDF both go to Ticket when that folder exists.
                A grocery shopping list goes to Grocery when that folder exists.
                A formal application or request letter goes to Application when that folder exists.
                If there is no OCR text and the file is a camera image, choose Photo unless it is clearly a document.
                Reply with JSON only, no markdown:
                {"folder":"Grocery","confidence":0.86,"reason":"shopping list"}
            """.trimIndent()
        }
    }
}
