package com.anto426.unisdk.internal.network

import com.anto426.unisdk.internal.engine.UniBackendEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal fun JsonObjectBuilder.putNumericOrString(key: String, raw: String) {
    val clean = raw.trim()
    val numeric = clean.toLongOrNull()
    if (numeric != null) put(key, numeric) else put(key, clean)
}

internal fun UniBackendEngine.parseJson(raw: String): JsonElement? {
    if (raw.isBlank()) {
        return null
    }
    return runCatching { json.parseToJsonElement(raw) }.getOrNull()
}

internal fun UniBackendEngine.extractErrorMessage(payload: JsonElement?): String? {
    return when (payload) {
        is JsonObject ->
            payload.firstString(
                "message",
                "messaggio",
                "error",
                "errore",
                "detail",
                "description",
            )

        is JsonPrimitive -> payload.contentOrNull()?.takeIf { it.isNotBlank() }
        else -> null
    }
}

internal fun UniBackendEngine.extractObjectsDeep(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    fun add(item: JsonObject) {
        val key = item.toString()
        if (seen.add(key)) {
            collected += item
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonObject -> {
                add(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if ((content.startsWith("{") && content.endsWith("}")) ||
                    (content.startsWith("[") &&
                            content.endsWith("]"))
                ) {
                    walk(parseJson(content))
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return if (collected.isNotEmpty()) {
        collected
    } else {
        extractObjects(payload)
    }
}

internal fun UniBackendEngine.extractObjects(payload: JsonElement?): List<JsonObject> {
    return when (payload) {
        is JsonArray -> payload.mapNotNull { it as? JsonObject }
        is JsonObject -> {
            val preferredKeys =
                listOf(
                    "items",
                    "data",
                    "result",
                    "results",
                    "list",
                    "elenco",
                    "output"
                )
            preferredKeys.forEach { key ->
                val array = payload[key] as? JsonArray
                if (array != null) {
                    return array.mapNotNull { it as? JsonObject }
                }
            }
            val firstNestedArray =
                payload.values.firstNotNullOfOrNull { it as? JsonArray }
            if (firstNestedArray != null) {
                firstNestedArray.mapNotNull { it as? JsonObject }
            } else {
                listOf(payload)
            }
        }

        else -> emptyList()
    }
}

internal fun JsonObject.firstString(vararg keys: String): String? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val parsed =
            when (value) {
                is JsonPrimitive -> value.contentOrNull()
                is JsonObject -> value.firstString("value", "description", "label")
                else -> null
            }
        if (!parsed.isNullOrBlank() && parsed != "null") {
            return parsed
        }
    }
    return null
}

internal fun JsonObject.firstInt(vararg keys: String): Int? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val primitive = value as? JsonPrimitive ?: return@forEach
        primitive.intOrNull?.let {
            return it
        }
        primitive.doubleOrNull?.toInt()?.let {
            return it
        }
        primitive.contentOrNull()?.toIntOrNull()?.let {
            return it
        }
    }
    return null
}

internal fun JsonObject.firstDouble(vararg keys: String): Double? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val primitive = value as? JsonPrimitive ?: return@forEach
        primitive.doubleOrNull?.let {
            return it
        }
        primitive.intOrNull?.toDouble()?.let {
            return it
        }
        primitive.contentOrNull()?.toDoubleOrNull()?.let {
            return it
        }
    }
    return null
}

internal fun JsonObject.firstBoolean(vararg keys: String): Boolean? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val primitive = value as? JsonPrimitive ?: return@forEach
        primitive.booleanOrNull?.let {
            return it
        }
        primitive.intOrNull?.let {
            return it == 1
        }
        primitive.contentOrNull()?.let { raw ->
            when (raw.lowercase()) {
                "1", "true", "s", "yes" -> return true
                "0", "false", "n", "no" -> return false
            }
        }
    }
    return null
}

internal fun JsonObject.firstDelimitedString(vararg keys: String): String? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        when (value) {
            is JsonPrimitive -> {
                val parsed = value.contentOrNull()?.trim().orEmpty()
                if (parsed.isNotBlank() && parsed != "null") {
                    return parsed
                }
            }

            is JsonArray -> {
                val joined =
                    value
                        .mapNotNull { it as? JsonPrimitive }
                        .mapNotNull { it.contentOrNull()?.trim() }
                        .filter { it.isNotBlank() && it != "null" }
                        .distinct()
                        .joinToString(",")
                if (joined.isNotBlank()) {
                    return joined
                }
            }

            else -> Unit
        }
    }
    return null
}

internal fun JsonObject.firstStringMap(vararg keys: String): Map<String, String> {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val parsed =
            when (value) {
                is JsonObject ->
                    buildMap {
                        value.forEach { (entryKey, entryValue) ->
                            val parsedValue =
                                when (entryValue) {
                                    is JsonPrimitive -> entryValue.contentOrNull()
                                    is JsonObject ->
                                        entryValue.firstString(
                                            "url",
                                            "downloadUrl",
                                            "download_url",
                                            "value",
                                            "link",
                                        )

                                    else -> null
                                }
                                    ?.trim()
                                    ?.takeIf { it.isNotBlank() && it != "null" }

                            if (parsedValue != null) {
                                put(entryKey, parsedValue)
                            }
                        }
                    }

                else -> emptyMap()
            }
        if (parsed.isNotEmpty()) {
            return parsed
        }
    }
    return emptyMap()
}

internal fun JsonObject.objectOrNull(key: String): JsonObject? {
    return runCatching { this[key]?.jsonObject }.getOrNull()
}

internal fun JsonObject.arrayOrNull(key: String): JsonArray? {
    return this[key] as? JsonArray
}

internal fun JsonPrimitive.contentOrNull(): String? {
    return runCatching { content }.getOrNull()
}
