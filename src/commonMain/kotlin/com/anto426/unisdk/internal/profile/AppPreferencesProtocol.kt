package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.backendFailure
import com.anto426.unisdk.internal.network.contentOrNull
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.postV1Raw
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.CloudPreferencesSaveResult
import com.anto426.unisdk.model.CloudPreferencesSnapshot
import com.anto426.unisdk.model.CloudPreferencesUpdate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

private val VALID_SERVER_THEMES = setOf("system", "light", "dark", "unimol", "night", "mint", "contrast")
private val VALID_SERVER_LANGUAGES = setOf("system", "de", "en", "es", "fr", "it", "pt", "ja", "zh")

/**
 * Reads account preferences from UniMol 4.0.0 `POST /api/v1/app/preferenze` (`azione: "leggi"`).
 */
internal suspend fun UniBackendEngine.fetchCloudPreferences(
    user: BackendUser,
): CloudPreferencesSnapshot {
    val response = postV1Raw(
        url = ApiConfig.preferencesEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "leggi")
        },
    )
    response.backendFailure(UniSdkErrorCode.REMOTE_REQUEST_FAILED)?.let { throw it }
    val root = response.payload as? JsonObject
        ?: return CloudPreferencesSnapshot()
    val data = root.objectOrNull("data") ?: return CloudPreferencesSnapshot()
    return parseCloudPreferencesSnapshot(data)
}

/**
 * Persists account preferences to UniMol 4.0.0 `POST /api/v1/app/preferenze` (`azione: "salva"`),
 * preserving optimistic concurrency (`base` + `409 Conflict` snapshot recovery).
 */
internal suspend fun UniBackendEngine.saveCloudPreferences(
    user: BackendUser,
    update: CloudPreferencesUpdate,
): CloudPreferencesSaveResult {
    val normalizedTheme = update.theme?.trim()?.lowercase()?.takeIf { it in VALID_SERVER_THEMES && it != "system" }
    val normalizedLanguage = update.language?.trim()?.lowercase()?.takeIf { it in VALID_SERVER_LANGUAGES && it != "system" }
    val managedKeys = update.managedKeys
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinct()
        .ifEmpty { CloudPreferencesUpdate.DEFAULT_MANAGED_KEYS }

    val payload = buildJsonObject {
        put("azione", "salva")
        put("base", update.baseVersion.coerceAtLeast(0L))
        put("gestite", buildJsonArray {
            managedKeys.forEach { key -> add(key) }
        })
        put("preferenze", buildJsonObject {
            if (CloudPreferencesUpdate.KEY_THEME in managedKeys && normalizedTheme != null) {
                put(CloudPreferencesUpdate.KEY_THEME, normalizedTheme)
            }
            if (CloudPreferencesUpdate.KEY_LANGUAGE in managedKeys && normalizedLanguage != null) {
                put(CloudPreferencesUpdate.KEY_LANGUAGE, normalizedLanguage)
            }
        })
    }

    val response = postV1Raw(
        url = ApiConfig.preferencesEndpoint,
        user = user,
        payload = payload,
    )
    if (response.statusCode == 409) {
        val root = response.payload as? JsonObject
        val conflictData = root?.objectOrNull("data")
            ?: root?.objectOrNull("error")?.objectOrNull("data")
        val snapshot = conflictData?.let(::parseCloudPreferencesSnapshot) ?: CloudPreferencesSnapshot()
        return CloudPreferencesSaveResult.Conflict(snapshot)
    }

    response.backendFailure(UniSdkErrorCode.REMOTE_REQUEST_FAILED)?.let { throw it }
    val root = response.payload as? JsonObject
        ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
    val data = root.objectOrNull("data")
        ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
    val updatedVersion = (data["aggiornato_il"] as? JsonPrimitive)?.longOrNull
        ?: (data["aggiornato_il"] as? JsonPrimitive)?.contentOrNull()?.toLongOrNull()
        ?: update.baseVersion

    return CloudPreferencesSaveResult.Saved(updatedVersion)
}

internal fun parseCloudPreferencesSnapshot(data: JsonObject): CloudPreferencesSnapshot {
    val version = (data["aggiornato_il"] as? JsonPrimitive)?.longOrNull
        ?: (data["aggiornato_il"] as? JsonPrimitive)?.contentOrNull()?.toLongOrNull()
        ?: 0L
    val prefs = data.objectOrNull("preferenze")
        ?: return CloudPreferencesSnapshot(version = version)

    val theme = (prefs[CloudPreferencesUpdate.KEY_THEME] as? JsonPrimitive)
        ?.contentOrNull()
        ?.trim()
        ?.lowercase()
        ?.takeIf { it in VALID_SERVER_THEMES }

    val language = (prefs[CloudPreferencesUpdate.KEY_LANGUAGE] as? JsonPrimitive)
        ?.contentOrNull()
        ?.trim()
        ?.lowercase()
        ?.takeIf { it in VALID_SERVER_LANGUAGES }

    val extra = buildMap {
        prefs.forEach { (key, value) ->
            if (key != CloudPreferencesUpdate.KEY_THEME && key != CloudPreferencesUpdate.KEY_LANGUAGE) {
                (value as? JsonPrimitive)?.contentOrNull()?.takeIf(String::isNotBlank)?.let { put(key, it) }
            }
        }
    }

    return CloudPreferencesSnapshot(
        version = version,
        theme = theme,
        language = language,
        extraValues = extra,
    )
}
