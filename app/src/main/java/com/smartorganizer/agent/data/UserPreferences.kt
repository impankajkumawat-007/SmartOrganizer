package com.smartorganizer.agent.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore("smart_organizer_prefs")

class UserPreferences(private val context: Context) {
    val watchFolderUri: Flow<String?> = context.dataStore.data.map { it[WATCH_FOLDER_URI] }
    val huggingFaceToken: Flow<String> = context.dataStore.data.map { it[HF_TOKEN].orEmpty() }
    val selectedModelId: Flow<String> = context.dataStore.data.map {
        it[SELECTED_MODEL_ID] ?: "gemma-4-e2b"
    }
    val folders: Flow<List<OrganizerFolder>> = context.dataStore.data.map { prefs ->
        decodeFolders(prefs[FOLDERS_JSON])
    }
    val httpBridgeEnabled: Flow<Boolean> = context.dataStore.data.map {
        it[HTTP_BRIDGE_ENABLED] ?: false
    }
    val httpBridgeAllowLan: Flow<Boolean> = context.dataStore.data.map {
        it[HTTP_BRIDGE_ALLOW_LAN] ?: false
    }
    val httpBridgeToken: Flow<String> = context.dataStore.data.map {
        it[HTTP_BRIDGE_TOKEN].orEmpty()
    }

    suspend fun setWatchFolderUri(uri: String) {
        context.dataStore.edit { it[WATCH_FOLDER_URI] = uri }
    }

    suspend fun setHuggingFaceToken(token: String) {
        context.dataStore.edit { it[HF_TOKEN] = token.trim() }
    }

    suspend fun setSelectedModelId(id: String) {
        context.dataStore.edit { it[SELECTED_MODEL_ID] = id }
    }

    suspend fun setFolders(folders: List<OrganizerFolder>) {
        val normalized = normalizeFolders(folders)
        context.dataStore.edit { it[FOLDERS_JSON] = encodeFolders(normalized) }
    }

    suspend fun addFolder(name: String, description: String = "") {
        val sanitized = OrganizerFolder.sanitize(name)
        if (sanitized.equals(OrganizerFolder.REVIEW, ignoreCase = true)) return
        context.dataStore.edit { prefs ->
            val existing = decodeFolders(prefs[FOLDERS_JSON]).toMutableList()
            if (existing.none { it.name.equals(sanitized, ignoreCase = true) }) {
                existing.add(OrganizerFolder(sanitized, description.trim()))
                prefs[FOLDERS_JSON] = encodeFolders(normalizeFolders(existing))
            }
        }
    }

    /**
     * Adds [name] as a real category folder. Rejects blank names and the reserved
     * Other / Review buckets. Fills in a description when the folder is new or still has none.
     */
    suspend fun ensureFolder(name: String, description: String = ""): String {
        val sanitized = OrganizerFolder.sanitize(name)
        if (sanitized.equals(OrganizerFolder.OTHER, ignoreCase = true) ||
            sanitized.equals(OrganizerFolder.REVIEW, ignoreCase = true)
        ) {
            error("Choose a folder name other than Other or Review.")
        }
        context.dataStore.edit { prefs ->
            val existing = decodeFolders(prefs[FOLDERS_JSON]).toMutableList()
            val index = existing.indexOfFirst { it.name.equals(sanitized, ignoreCase = true) }
            val hint = description.trim()
            if (index < 0) {
                existing.add(OrganizerFolder(sanitized, hint))
            } else if (existing[index].description.isBlank() && hint.isNotBlank()) {
                existing[index] = existing[index].copy(description = hint)
            }
            prefs[FOLDERS_JSON] = encodeFolders(normalizeFolders(existing))
        }
        return sanitized
    }

    suspend fun removeFolder(name: String) {
        context.dataStore.edit { prefs ->
            val existing = decodeFolders(prefs[FOLDERS_JSON])
                .filterNot { it.name.equals(name, ignoreCase = true) }
            prefs[FOLDERS_JSON] = encodeFolders(normalizeFolders(existing))
        }
    }

    suspend fun resetFoldersToDefaults() {
        context.dataStore.edit {
            it[FOLDERS_JSON] = encodeFolders(OrganizerFolder.defaults)
        }
    }

    suspend fun setHttpBridgeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HTTP_BRIDGE_ENABLED] = enabled }
    }

    suspend fun setHttpBridgeAllowLan(allow: Boolean) {
        context.dataStore.edit { it[HTTP_BRIDGE_ALLOW_LAN] = allow }
    }

    suspend fun ensureHttpBridgeToken(): String {
        var token = ""
        context.dataStore.edit { prefs ->
            token = prefs[HTTP_BRIDGE_TOKEN].orEmpty()
            if (token.isBlank()) {
                token = newBridgeToken()
                prefs[HTTP_BRIDGE_TOKEN] = token
            }
        }
        return token
    }

    suspend fun rotateHttpBridgeToken(): String {
        val token = newBridgeToken()
        context.dataStore.edit { it[HTTP_BRIDGE_TOKEN] = token }
        return token
    }

    private companion object {
        val WATCH_FOLDER_URI = stringPreferencesKey("watch_folder_uri")
        val HF_TOKEN = stringPreferencesKey("hf_token")
        val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
        val FOLDERS_JSON = stringPreferencesKey("folders_json")
        val HTTP_BRIDGE_ENABLED = booleanPreferencesKey("http_bridge_enabled")
        val HTTP_BRIDGE_ALLOW_LAN = booleanPreferencesKey("http_bridge_allow_lan")
        val HTTP_BRIDGE_TOKEN = stringPreferencesKey("http_bridge_token")

        fun newBridgeToken(): String = UUID.randomUUID().toString()

        fun encodeFolders(folders: List<OrganizerFolder>): String {
            val array = JSONArray()
            folders.forEach { folder ->
                array.put(
                    JSONObject()
                        .put("name", folder.name)
                        .put("description", folder.description),
                )
            }
            return array.toString()
        }

        fun decodeFolders(raw: String?): List<OrganizerFolder> {
            if (raw.isNullOrBlank()) return OrganizerFolder.defaults
            return runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val name = OrganizerFolder.sanitize(obj.optString("name"))
                        if (name.equals(OrganizerFolder.REVIEW, ignoreCase = true)) continue
                        add(OrganizerFolder(name, obj.optString("description").trim()))
                    }
                }.let { normalizeFolders(it) }
            }.getOrDefault(OrganizerFolder.defaults)
        }

        fun normalizeFolders(folders: List<OrganizerFolder>): List<OrganizerFolder> {
            val seen = linkedSetOf<String>()
            val result = mutableListOf<OrganizerFolder>()
            for (folder in folders) {
                val name = OrganizerFolder.sanitize(folder.name)
                if (name.equals(OrganizerFolder.REVIEW, ignoreCase = true)) continue
                val key = name.lowercase()
                if (key in seen) continue
                seen += key
                result += OrganizerFolder(name, folder.description.trim())
            }
            if (result.none { it.name.equals(OrganizerFolder.OTHER, ignoreCase = true) }) {
                result += OrganizerFolder(OrganizerFolder.OTHER, "anything that does not fit another folder")
            }
            return result.ifEmpty { OrganizerFolder.defaults }
        }
    }
}
