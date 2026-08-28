package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppSection {
    HOME,
    DIDATTICA,
    SERVIZI,
    PROFILO,
    ;

    companion object {
        fun fromNameOrNull(raw: String?): AppSection? {
            if (raw.isNullOrBlank()) {
                return null
            }
            return entries.firstOrNull { it.name == raw }
        }
    }
}
