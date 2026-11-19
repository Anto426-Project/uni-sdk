package com.anto426.unisdk.internal.content

import com.anto426.unisdk.internal.engine.SyncServiceId
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.contentOrNull
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.getSyncJson
import com.anto426.unisdk.internal.network.parseJson
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.UniversityContact
import com.anto426.unisdk.model.UniversityNews
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal suspend fun UniBackendEngine.fetchUniversityContacts(
    user: BackendUser,
): List<UniversityContact> {
    return parseUniversityContacts(getSyncJson(user, SyncServiceId.CONTACTS))
}

internal fun UniBackendEngine.parseUniversityContacts(
    payload: JsonElement?,
): List<UniversityContact> {
    return extractContactObjects(payload).mapNotNull { item ->
        val firstName = item.firstString("nome", "name")?.trim()?.takeIf { it.isNotBlank() }
        val lastName = item.firstString("cognome", "surname")?.trim()?.takeIf { it.isNotBlank() }
        val email = item.firstString("email_utente", "email", "mail", "emailAddress")?.trim()?.takeIf { it.isNotBlank() }
        val organization = item.firstString("struttura", "structure", "organization", "afferenza")?.trim()?.takeIf { it.isNotBlank() }
        val displayName = listOfNotNull(firstName, lastName).joinToString(" ").ifBlank {
            item.firstString("fullname", "fullName", "displayName")?.trim().orEmpty()
        }.ifBlank {
            organization ?: email ?: return@mapNotNull null
        }
        UniversityContact(
            id = item.firstString("id", "contactId", "userId")?.trim(),
            firstName = firstName,
            lastName = lastName,
            displayName = displayName,
            email = email,
            phones = contactPhoneNumbers(item),
            organization = organization,
            address = item.firstString("indirizzo", "address")?.trim(),
            building = item.firstString("edificio", "building", "sede", "office")?.trim(),
            city = item.firstString("citta", "city", "localita")?.trim(),
            role = item.firstString("ruolo", "qualifica", "role")?.trim(),
            officeHours = item.firstString("orarioRicevimento", "ricevimento", "officeHours")?.trim(),
        )
    }.distinctBy { contact ->
        contact.copy(phones = contact.phones.sorted())
    }
}

private fun UniBackendEngine.contactPhoneNumbers(item: JsonObject): List<String> {
    val fields = listOfNotNull(
        item.firstString("externalTelephone"), item.firstString("telefonoEsterno"), item.firstString("telEsterno"),
        item.firstString("tel1"), item.firstString("tel2"),
        item.firstString("tel3"), item.firstString("tel4"),
        item.firstString("telefono"), item.firstString("telephone"), item.firstString("phone"),
        item.firstString("phoneNumber"), item.firstString("numeroTelefono"),
        item.firstString("mobile"), item.firstString("cellulare"), item.firstString("mobilePhone"),
        item.firstString("internalTelephone"), item.firstString("telefonoInterno"),
        item.firstString("telInterno"), item.firstString("interno"),
    ) + listOfNotNull(item["phones"], item["phoneNumbers"]).flatMap { value ->
        (value as? JsonArray)?.mapNotNull { entry ->
            when (entry) {
                is JsonPrimitive -> entry.contentOrNull()
                is JsonObject -> entry.firstString("number", "value", "phone")
                else -> null
            }
        }.orEmpty()
    }
    val numbers = fields.flatMap { field ->
        field.split(';', '\n').flatMap { part ->
            val slashParts = part.split(" / ")
            if (slashParts.size > 1 && slashParts.all { value -> value.count(Char::isDigit) >= 6 }) slashParts
            else listOf(part)
        }
    }.map(String::trim).filter(String::isNotBlank).distinct()
    val (complete, extensions) = numbers.partition { it.count(Char::isDigit) >= 7 }
    return complete + extensions
}

internal suspend fun UniBackendEngine.fetchUniversityNews(
    user: BackendUser,
): List<UniversityNews> {
    val payload = loadNewsPayload(user) ?: return emptyList()
    return parseUniversityNews(payload)
}

internal fun UniBackendEngine.parseUniversityNews(
    payload: JsonElement?,
): List<UniversityNews> {
    return extractObjectsDeep(payload).mapNotNull { item ->
        val title =
            normalizeNewsText(item.firstString("title", "titolo", "newsTitle"))
                ?: normalizeNewsText(item.firstString("messaggio", "message"))
                ?: return@mapNotNull null
        val rawContent = item.firstString("contenuto", "content", "messaggio", "message")
        val rawDescription = item.firstString("descrizione", "description", "summary")
        val directUrl = resolveNewsAttachmentUrl(item.firstString("link", "url"))
        val extractedUploadUrl =
            directUrl
                ?: extractFirstRelativeUploadUrl(rawContent)
                ?: extractFirstRelativeUploadUrl(rawDescription)
        UniversityNews(
            id = item.firstString("id", "newsId"),
            title = title,
            summary = normalizeNewsText(rawDescription),
            content = normalizeNewsText(rawContent),
            publishedAt = item.firstString("data", "date", "dataPubblicazione"),
            category = newsTypeLabel(item.firstString("tipo", "type", "categoria", "newsType"))
                ?: newsTypeLabel(item.firstString("__newsSourceType"))
                ?: item.firstString("tipo", "type", "categoria", "newsType"),
            sourceUrl = extractedUploadUrl,
        )
    }.distinctBy { listOf(it.id, it.title, it.publishedAt).joinToString("|") }
}

private const val NEWS_UPLOADS_BASE_URL = "https://apistrapi.unimol.it/uploads/"

private fun resolveNewsAttachmentUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.startsWith("/uploads/", ignoreCase = true)) {
        return NEWS_UPLOADS_BASE_URL + value.removePrefix("/uploads/").removePrefix("/UPLOADS/")
    }
    return value
}

private fun extractFirstRelativeUploadUrl(html: String?): String? {
    if (html.isNullOrBlank()) return null
    val match =
        Regex("""\b(?:href|src)\s*=\s*["'](/uploads/[^"'\s>]+)["']""", RegexOption.IGNORE_CASE)
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
    return resolveNewsAttachmentUrl(match)
}

private fun UniBackendEngine.extractContactObjects(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()

    fun addContactCandidate(item: JsonObject) {
        val hasContactFields =
            item.firstString(
                "nome",
                "name",
                "cognome",
                "surname",
                "email_utente",
                "email",
                "struttura",
                "structure",
                "fullname",
                "fullName",
                "displayName",
                "organization",
            ) != null
        if (hasContactFields) {
            collected += item
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonObject -> {
                addContactCandidate(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if (content.startsWith("{") || content.startsWith("[")) {
                    val nested = parseJson(content)
                    walk(nested)
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return collected
}

internal suspend fun UniBackendEngine.loadNewsPayload(user: BackendUser): JsonElement? =
    coroutineScope {
        val primaryAteneo = loadNewsPayloadFromSync(user, SyncServiceId.NEWS)
        val primaryItems = collectNewsObjects(primaryAteneo, "Ateneo")
        if (primaryItems.isNotEmpty()) {
            return@coroutineScope JsonArray(primaryItems)
        }

        val departmentDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_DEPARTMENT) }
        val courseDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_COURSE) }
        val ateneoArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_UNIVERSITY)
            }
        val departmentArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_DEPARTMENT)
            }
        val courseArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_COURSE)
            }
        val latestDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.LATEST_NEWS) }

        val department = departmentDeferred.await()
        val course = courseDeferred.await()
        val ateneoArchive = ateneoArchiveDeferred.await()
        val departmentArchive = departmentArchiveDeferred.await()
        val courseArchive = courseArchiveDeferred.await()
        val latest = latestDeferred.await()

        val allNewsObjects =
            (primaryItems +
                    collectNewsObjects(department, "Dipartimento") +
                    collectNewsObjects(course, "Corso di studi") +
                    collectNewsObjects(ateneoArchive, "Ateneo") +
                    collectNewsObjects(departmentArchive, "Dipartimento") +
                    collectNewsObjects(courseArchive, "Corso di studi") +
                    collectNewsObjects(latest, null))
                .distinctBy { item ->
                    listOf(
                        item.firstString("id")?.trim().orEmpty(),
                        item.firstString(
                            "title",
                            "titolo",
                            "newsTitle"
                        )
                            ?.trim()
                            .orEmpty(),
                        item.firstString(
                            "data",
                            "date",
                            "dataPubblicazione"
                        )
                            ?.trim()
                            .orEmpty(),
                        item.firstString(
                            "tipo",
                            "type",
                            "__newsSourceType",
                        )
                            ?.trim()
                            .orEmpty(),
                    )
                        .joinToString("|")
                }

        if (allNewsObjects.isEmpty()) {
            return@coroutineScope null
        }
        return@coroutineScope JsonArray(allNewsObjects)
    }

private suspend fun UniBackendEngine.loadNewsPayloadFromSync(
    user: BackendUser,
    serviceId: Int,
): JsonElement? {
    return withTimeoutOrNull(8_000) {
        com.anto426.unisdk.internal.network.optionalRemoteValue {
            loadFeatureFromSyncWithNullParams(user, serviceId)
        }
    }
}

private suspend fun UniBackendEngine.loadFeatureFromSyncWithNullParams(
    user: BackendUser,
    serviceId: Int,
): JsonElement? {
    return getSyncJson(user, serviceId, JsonNull)
}

private fun UniBackendEngine.collectNewsObjects(
    payload: JsonElement?,
    fallbackType: String?,
): List<JsonObject> {
    return extractObjectsDeep(payload).map { item ->
        val explicitType =
            item.firstString(
                "tipo",
                "type",
                "__newsSourceType",
                "categoria",
                "newsType",
            )
        if (newsTypeLabel(explicitType) != null || fallbackType.isNullOrBlank()) {
            return@map item
        }
        val mutable = item.toMutableMap()
        mutable["__newsSourceType"] = JsonPrimitive(fallbackType)
        JsonObject(mutable)
    }
}

private fun UniBackendEngine.newsTypeLabel(raw: String?): String? {
    val normalized = raw?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    val numeric = normalized.toDoubleOrNull()?.toInt()
    return when {
        numeric in setOf(1, 6, 16, 28) ||
                normalized in
                setOf(
                    "1",
                    "6",
                    "16",
                    "28",
                    "ateneo",
                    "university",
                    "uni",
                ) -> "Ateneo"

        numeric in setOf(2, 14, 26) ||
                normalized in
                setOf(
                    "2",
                    "14",
                    "26",
                    "dip",
                    "dipartimento",
                    "department",
                    "dept",
                ) -> "Dipartimento"

        numeric in setOf(3, 15, 27) ||
                normalized in
                setOf(
                    "3",
                    "15",
                    "27",
                    "cds",
                    "corso",
                    "corso di studi",
                    "course",
                ) -> "Corso di studi"

        else -> null
    }
}

private fun UniBackendEngine.normalizeNewsText(raw: String?): String? {
    val input = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val withLines =
        input.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\r\n", "\n")
    val withoutTags = withLines.replace(Regex("<[^>]+>"), " ")
    val normalized =
        withoutTags
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'", ignoreCase = true)
            .replace(Regex("[\\t ]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    return normalized.takeIf { it.isNotBlank() }
}
