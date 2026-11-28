package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

/**
 * Snapshot of account-scoped app preferences synced via UniMol 4.0.0 `/api/v1/app/preferenze`.
 */
@Serializable
data class CloudPreferencesSnapshot(
    val version: Long = 0L,
    val theme: String? = null,
    val language: String? = null,
    val extraValues: Map<String, String> = emptyMap(),
)

/**
 * Optimistically-versioned preference update payload for `/api/v1/app/preferenze` (`azione: "salva"`).
 * Only keys listed in [managedKeys] are modified on the backend; keys omitted from the payload
 * while present in [managedKeys] reset to server defaults.
 */
@Serializable
data class CloudPreferencesUpdate(
    val baseVersion: Long = 0L,
    val managedKeys: List<String> = DEFAULT_MANAGED_KEYS,
    val theme: String? = null,
    val language: String? = null,
) {
    companion object {
        const val KEY_THEME = "tema"
        const val KEY_LANGUAGE = "lingua"
        val DEFAULT_MANAGED_KEYS = listOf(KEY_THEME, KEY_LANGUAGE)
    }
}

sealed interface CloudPreferencesSaveResult {
    data class Saved(val version: Long) : CloudPreferencesSaveResult
    data class Conflict(val serverSnapshot: CloudPreferencesSnapshot) : CloudPreferencesSaveResult
}
