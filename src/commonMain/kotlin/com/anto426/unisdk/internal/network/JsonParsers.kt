package com.anto426.unisdk.internal.network

import com.anto426.unisdk.internal.engine.UniBackendEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private const val MAX_JSON_WALK_DEPTH = 32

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

internal fun UniBackendEngine.forEachJsonObjectDeep(
    payload: JsonElement?,
    onObject: (JsonObject) -> Unit,
) {
    fun walk(node: JsonElement?, depth: Int) {
        if (depth > MAX_JSON_WALK_DEPTH) return
        when (node) {
            is JsonObject -> {
                onObject(node)
                node.values.forEach { child -> walk(child, depth + 1) }
            }

            is JsonArray -> node.forEach { child -> walk(child, depth + 1) }
            is JsonPrimitive -> {
                val content = node.contentOrNull?.trim() ?: return
                if ((content.startsWith("{") && content.endsWith("}")) ||
                    (content.startsWith("[") && content.endsWith("]"))
                ) {
                    walk(parseJson(content), depth + 1)
                }
            }

            else -> Unit
        }
    }

    walk(payload, 0)
}

internal fun UniBackendEngine.extractObjectsDeep(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    forEachJsonObjectDeep(payload) { item ->
        if (seen.add(item.toString())) {
            collected += item
        }
    }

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
                    "output",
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
                is JsonPrimitive -> value.contentOrNull?.trim()
                is JsonObject -> value.firstString("value", "description", "label")
                else -> null
            }
        if (!parsed.isNullOrBlank() && !parsed.equals("null", ignoreCase = true)) {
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
        primitive.doubleOrNull?.takeIf { it.isFinite() }?.toInt()?.let {
            return it
        }
        primitive.contentOrNull?.trim()?.toIntOrNull()?.let {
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
        primitive.contentOrNull?.trim()?.lowercase()?.let { raw ->
            when (raw) {
                "1", "true", "s", "si", "sì", "yes" -> return true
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
                val parsed = value.contentOrNull?.trim().orEmpty()
                if (parsed.isNotBlank() && !parsed.equals("null", ignoreCase = true)) {
                    return parsed
                }
            }

            is JsonArray -> {
                val joined =
                    value
                        .mapNotNull { it as? JsonPrimitive }
                        .mapNotNull { it.contentOrNull?.trim() }
                        .filter { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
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

internal fun JsonObject.objectOrNull(key: String): JsonObject? {
    return this[key] as? JsonObject
}

internal fun JsonObject.arrayOrNull(key: String): JsonArray? {
    return this[key] as? JsonArray
}
