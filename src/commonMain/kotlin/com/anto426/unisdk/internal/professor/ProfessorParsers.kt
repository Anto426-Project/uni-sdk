package com.anto426.unisdk.internal.professor

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.parseDateTimeForSort
import com.anto426.unisdk.model.ProfessorContentItem
import com.anto426.unisdk.model.ProfessorDetailField
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
internal fun UniBackendEngine.professorDetailFields(
    vararg fields: Pair<String, String?>,
): List<ProfessorDetailField> =
    fields.mapNotNull { (label, value) ->
        value?.trim()?.takeIf(String::isNotBlank)?.let { ProfessorDetailField(label, it) }
    }

internal fun UniBackendEngine.buildProfessorDetailText(vararg fields: Pair<String, String?>): String? {
    return fields
        .mapNotNull { (label, value) ->
            value
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { "$label: $it" }
        }
        .joinToString("\n")
        .ifBlank { null }
}

internal fun UniBackendEngine.normalizeProfessorAcademicYear(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val startYear = value.take(4).toIntOrNull()
    if (value.length == 4 && startYear != null && startYear in 1900..2999) {
        return "$startYear/${startYear + 1}"
    }
    return value
}

internal fun UniBackendEngine.normalizeProfessorHours(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized = value.removeSuffix(".0")
    return if (normalized.any { it.isDigit() } && !normalized.contains("ore", ignoreCase = true)) {
        "$normalized ore"
    } else {
        normalized
    }
}

internal fun UniBackendEngine.parseAcademicYearForProfessorSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    return value.take(4).toLongOrNull() ?: Long.MIN_VALUE
}

internal fun UniBackendEngine.parseDateForProfessorSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        val day = value.substring(0, 2).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(3, 5).toLongOrNull() ?: return Long.MIN_VALUE
        val year = value.substring(6, 10).toLongOrNull() ?: return Long.MIN_VALUE
        return (year * 10_000L) + (month * 100L) + day
    }
    return parseDateTimeForSort(value)
}

internal fun UniBackendEngine.extractLegacyProfessorObjects(
    payload: JsonElement?,
    predicate: (JsonObject) -> Boolean,
): List<JsonObject> {
    val directCandidates = extractObjects(payload).filter(predicate)
    if (directCandidates.isNotEmpty() || hasExplicitProfessorLegacyCollection(payload)) {
        return directCandidates
    }
    return extractObjectsDeep(payload).filter(predicate)
}

internal fun UniBackendEngine.resolveProfessorLegacyItemsOrFallback(
    payload: JsonElement?,
    items: List<ProfessorContentItem>,
): List<ProfessorContentItem> {
    if (items.isNotEmpty()) {
        return items
    }
    if (hasExplicitProfessorLegacyCollection(payload)) {
        return emptyList()
    }
    return extractGenericProfessorItems(payload)
}

internal fun UniBackendEngine.extractGenericProfessorItems(payload: JsonElement?): List<ProfessorContentItem> {
    val objects = extractObjects(payload)
    if (objects.isNotEmpty()) {
        return objects.mapIndexed { index, item -> buildProfessorFeatureItem(item, index) }
    }

    return when (payload) {
        is JsonArray ->
            payload.mapIndexedNotNull { index, item ->
                when (item) {
                    is JsonObject -> buildProfessorFeatureItem(item, index)
                    is JsonPrimitive ->
                        item.contentOrNull
                            ?.takeIf { it.isNotBlank() }
                            ?.let { value ->
                                ProfessorContentItem(
                                    title = value,
                                )
                            }

                    else -> null
                }
            }

        is JsonObject -> listOf(buildProfessorFeatureItem(payload, 0))
        is JsonPrimitive ->
            payload.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { value -> listOf(ProfessorContentItem(title = value)) }
                .orEmpty()

        else -> emptyList()
    }
}

private fun UniBackendEngine.buildProfessorFeatureItem(
    item: JsonObject,
    index: Int,
): ProfessorContentItem {
    val title =
        item.firstString(
            "titolo",
            "title",
            "des",
            "description",
            "adDes",
            "nome",
            "name",
            "insegnamento",
            "materia",
            "subject",
            "course",
            "newsTitle",
            "oggetto",
            "messaggio",
            "message",
            "contenuto",
            "content",
            "descrizione",
            "desApp",
        )
            ?: "Elemento ${index + 1}"

    val subtitle =
        item.firstString(
            "sottotitolo",
            "subtitle",
            "stato",
            "status",
            "desStatus",
            "data",
            "date",
            "dataPubblicazione",
            "dataInizioApp",
            "oraEsa",
            "formattedDate",
            "ultimo_accesso",
            "lastLogin",
            "email_utente",
        )

    val detail =
        item.firstString(
            "testo",
            "text",
            "contenuto",
            "content",
            "message",
            "messaggio",
            "detail",
            "email",
            "email_utente",
            "indirizzo",
            "address",
            "struttura",
            "structure",
            "tel1",
            "tel2",
            "tel3",
            "tel4",
            "aula",
            "room",
            "model",
            "device",
        )
            ?: summarizeProfessorObject(item)

    return ProfessorContentItem(
        title = title,
        subtitle = subtitle,
        detail = detail,
    )
}

private fun summarizeProfessorObject(item: JsonObject): String? {
    val ignoredKeys = setOf("id", "ids", "uuid", "token", "password", "pass")
    val preview =
        item.entries
            .asSequence()
            .filter { (key, _) -> key !in ignoredKeys }
            .mapNotNull { (key, value) ->
                val rendered =
                    when (value) {
                        is JsonPrimitive ->
                            value.contentOrNull

                        is JsonObject ->
                            value.firstString(
                                "value",
                                "description",
                                "label",
                                "name",
                            )

                        else -> null
                    }
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "null" }
                if (rendered == null) null else "$key: $rendered"
            }
            .take(3)
            .toList()
            .joinToString(" | ")
    return preview.takeIf { it.isNotBlank() }
}

private fun hasExplicitProfessorLegacyCollection(payload: JsonElement?): Boolean {
    return when (payload) {
        is JsonArray -> true
        is JsonObject ->
            listOf("items", "data", "result", "results", "list", "elenco", "output")
                .any { key -> payload[key] is JsonArray }

        else -> false
    }
}

