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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
): List<UniversityNews> = streamUniversityNews(user).lastOrNull().orEmpty()

private data class NewsSyncSource(
    val serviceId: Int,
    val fallbackType: String?,
    val isArchive: Boolean = false,
)

private val NEWS_SYNC_SOURCES = listOf(
    NewsSyncSource(SyncServiceId.LATEST_NEWS, null),
    NewsSyncSource(SyncServiceId.NEWS, "Ateneo"),
    NewsSyncSource(SyncServiceId.NEWS_DEPARTMENT, "Dipartimento"),
    NewsSyncSource(SyncServiceId.NEWS_COURSE, "Corso di studi"),
    NewsSyncSource(SyncServiceId.NEWS_ARCHIVE_UNIVERSITY, "Ateneo", isArchive = true),
    NewsSyncSource(SyncServiceId.NEWS_ARCHIVE_DEPARTMENT, "Dipartimento", isArchive = true),
    NewsSyncSource(SyncServiceId.NEWS_ARCHIVE_COURSE, "Corso di studi", isArchive = true),
)

internal fun UniBackendEngine.streamUniversityNews(
    user: BackendUser,
    includeArchives: Boolean = true,
): Flow<List<UniversityNews>> = channelFlow {
    val lock = Mutex()
    val merged = LinkedHashMap<String, UniversityNews>()
    var emittedAny = false
    val sources = if (includeArchives) NEWS_SYNC_SOURCES else NEWS_SYNC_SOURCES.filterNot { it.isArchive }

    coroutineScope {
        sources.forEach { source ->
            launch {
                val payload = loadNewsPayloadFromSync(user, source.serviceId) ?: return@launch
                val objects = collectNewsObjects(payload, source.fallbackType)
                if (objects.isEmpty()) return@launch
                val parsed = parseUniversityNews(JsonArray(objects))
                if (parsed.isEmpty()) return@launch

                val snapshot = lock.withLock {
                    var changed = false
                    for (item in parsed) {
                        val key = newsDedupeKey(item)
                        val existing = merged[key]
                        val next = if (existing == null) item else mergeUniversityNewsItem(existing, item)
                        if (existing != next) {
                            merged[key] = next
                            changed = true
                        }
                    }
                    if (changed) {
                        emittedAny = true
                        merged.values.toList()
                    } else {
                        null
                    }
                }
                if (snapshot != null) {
                    send(snapshot)
                }
            }
        }
    }

    if (!emittedAny) {
        send(emptyList())
    }
}

private fun newsDedupeKey(item: UniversityNews): String {
    val id = item.id?.trim()?.takeIf { it.isNotBlank() }
    if (id != null) return "id:$id"
    return "meta:${item.title.trim().lowercase()}|${item.publishedAt?.trim().orEmpty()}"
}

private fun mergeUniversityNewsItem(
    existing: UniversityNews,
    incoming: UniversityNews,
): UniversityNews = existing.copy(
    id = existing.id?.takeIf { it.isNotBlank() } ?: incoming.id,
    title = if (incoming.title.length > existing.title.length) incoming.title else existing.title,
    summary = pickRicherText(existing.summary, incoming.summary),
    content = pickRicherText(existing.content, incoming.content),
    publishedAt = existing.publishedAt?.takeIf { it.isNotBlank() } ?: incoming.publishedAt,
    category = existing.category?.takeIf { it.isNotBlank() } ?: incoming.category,
    sourceUrl = existing.sourceUrl?.takeIf { it.isNotBlank() } ?: incoming.sourceUrl,
    imageUrl = existing.imageUrl?.takeIf { it.isNotBlank() } ?: incoming.imageUrl,
)

private fun pickRicherText(existing: String?, incoming: String?): String? {
    val cleanExisting = existing?.takeIf { it.isNotBlank() }
    val cleanIncoming = incoming?.takeIf { it.isNotBlank() }
    return when {
        cleanExisting == null -> cleanIncoming
        cleanIncoming == null -> cleanExisting
        cleanIncoming.length > cleanExisting.length -> cleanIncoming
        else -> cleanExisting
    }
}

internal fun UniBackendEngine.parseUniversityNews(
    payload: JsonElement?,
): List<UniversityNews> {
    return extractObjectsDeep(payload).mapNotNull { item ->
        val title =
            normalizePlainNewsTitle(item.firstString("title", "titolo", "newsTitle"))
                ?: normalizePlainNewsTitle(item.firstString("messaggio", "message"))
                ?: return@mapNotNull null
        val rawContent = item.firstString("contenuto", "content", "messaggio", "message")
        val rawDescription = item.firstString("descrizione", "description", "summary")
        val directUrl = resolveNewsAttachmentUrl(item.firstString("link", "url"))
        val extractedUploadUrl =
            directUrl
                ?: extractFirstRelativeUploadUrl(rawContent)
                ?: extractFirstRelativeUploadUrl(rawDescription)
        val normalizedSummary = normalizeNewsRichText(rawDescription)
        val normalizedBody = normalizeNewsRichText(rawContent)
        UniversityNews(
            id = item.firstString("id", "newsId"),
            title = title,
            summary = normalizedSummary,
            content = normalizedBody,
            publishedAt = item.firstString("data", "date", "dataPubblicazione"),
            category = newsTypeLabel(item.firstString("tipo", "type", "categoria", "newsType"))
                ?: newsTypeLabel(item.firstString("__newsSourceType"))
                ?: item.firstString("tipo", "type", "categoria", "newsType"),
            sourceUrl = extractedUploadUrl,
        )
    }.distinctBy { listOf(it.id, it.title, it.publishedAt).joinToString("|") }
}

private const val NEWS_UPLOADS_BASE_URL = "https://apistrapi.unimol.it/uploads/"
private const val NEWS_SITE_BASE_URL = "https://www3.unimol.it/"

private fun resolveNewsAttachmentUrl(raw: String?): String? {
    val decoded = raw?.let(::decodeHtmlEntities)?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (decoded.startsWith("data:", ignoreCase = true) || decoded.startsWith("javascript:", ignoreCase = true)) {
        return null
    }
    val value = decoded.replace(" ", "%20")
    val resolved = when {
        value.startsWith("//") -> "https:$value"
        value.startsWith("/uploads/", ignoreCase = true) ->
            NEWS_UPLOADS_BASE_URL + value.removePrefix("/uploads/").removePrefix("/UPLOADS/")
        value.startsWith("uploads/", ignoreCase = true) ->
            NEWS_UPLOADS_BASE_URL + value.removePrefix("uploads/").removePrefix("UPLOADS/")
        value.startsWith("/") ->
            NEWS_SITE_BASE_URL + value.removePrefix("/")
        value.startsWith("http://", ignoreCase = true) -> {
            val host = value.removePrefix("http://").removePrefix("HTTP://").substringBefore('/').lowercase()
            if (host == "unimol.it" || host.endsWith(".unimol.it")) {
                "https://" + value.substring(7)
            } else {
                value
            }
        }
        else -> value
    }
    return resolved
}

private fun extractFirstRelativeUploadUrl(html: String?): String? {
    if (html.isNullOrBlank()) return null
    val match =
        Regex("""\bhref\s*=\s*["'](/uploads/[^"'\s>]+)["']""", RegexOption.IGNORE_CASE)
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
        val primaryDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS) }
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

        val primaryAteneo = primaryDeferred.await()
        val department = departmentDeferred.await()
        val course = courseDeferred.await()
        val ateneoArchive = ateneoArchiveDeferred.await()
        val departmentArchive = departmentArchiveDeferred.await()
        val courseArchive = courseArchiveDeferred.await()
        val latest = latestDeferred.await()

        val allNewsObjects =
            (collectNewsObjects(primaryAteneo, "Ateneo") +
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
    return extractObjectsDeep(payload)
        .filter { item ->
            item.firstString("title", "titolo", "newsTitle", "messaggio", "message") != null
        }
        .map { item ->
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

private val unicodeHorizontalSpaceRegex =
    Regex("""[\t \u00A0\u1680\u180E\u2000-\u200A\u202F\u205F\u3000]+""")
private val unicodeLineBreakRegex =
    Regex("""\r\n|[\r\n\u000B\u000C\u0085\u2028\u2029]""")
private val invisibleBreakFormattingRegex =
    Regex("""[\u00AD\u034F\u200B-\u200D\u2060-\u2064\uFEFF]""")
private val nonBreakingHyphenRegex =
    Regex("""\u2011""")
private val softHyphenWrappedLineRegex =
    Regex("""(?:\u00AD|&shy;|&#173;|&#xad;)\s*(?:\r\n|[\r\n\u0085\u2028\u2029])\s*""", RegexOption.IGNORE_CASE)

private fun normalizePlainNewsTitle(raw: String?): String? {
    val precleaned = raw?.replace(softHyphenWrappedLineRegex, "")
    val markdown = normalizeNewsRichText(precleaned) ?: return null
    return markdown
        .replace(Regex("""!\[[^\]]*]\([^)]*\)"""), " ")
        .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
        .replace(Regex("""[*_`#>]"""), "")
        .replace(nonBreakingHyphenRegex, "-")
        .replace(invisibleBreakFormattingRegex, "")
        .replace(unicodeLineBreakRegex, " ")
        .replace(unicodeHorizontalSpaceRegex, " ")
        .trim()
        .takeIf { it.isNotBlank() }
}

private fun normalizeNewsRichText(raw: String?): String? {
    val input = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    var text =
        input
            .replace(softHyphenWrappedLineRegex, "")
            .replace("\\r\\n", "\n")
            .replace("\\n", "\n")
            .replace(unicodeLineBreakRegex, "\n")
            .replace("\\\"", "\"")
            .replace("\\'", "'")

    // Decode double-escaped HTML before tag conversion only for entities, keeping structural tags intact.
    // Remove script/style blocks before converting structural HTML to clean Markdown.
    text = text.replace(Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), " ")

    text = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE).replace(text, " ")

    text = Regex("""<a\b[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        .replace(text) { match ->
            val url = resolveNewsAttachmentUrl(match.groupValues[1]) ?: return@replace match.groupValues[2]
            val inner = match.groupValues[2].replace(Regex("<[^>]+>"), " ").trim()
            val label = decodeHtmlEntities(inner)
                .replace(invisibleBreakFormattingRegex, "")
                .replace(unicodeLineBreakRegex, " ")
                .replace(unicodeHorizontalSpaceRegex, " ")
                .trim()
                .ifBlank { url }
            "[$label]($url)"
        }

    text = Regex("""<h([1-4])\b[^>]*>([\s\S]*?)</h\1>""", RegexOption.IGNORE_CASE).replace(text) { match ->
        val level = match.groupValues[1].toIntOrNull()?.coerceIn(1, 3) ?: 2
        val heading = decodeHtmlEntities(match.groupValues[2].replace(Regex("<[^>]+>"), " "))
            .replace(invisibleBreakFormattingRegex, "")
            .replace(unicodeLineBreakRegex, " ")
            .replace(unicodeHorizontalSpaceRegex, " ")
            .trim()
        if (heading.isBlank()) "\n\n" else "\n\n${"#".repeat(level)} $heading\n\n"
    }

    text = text
        .replace(Regex("""<strong\b[^>]*>([\s\S]*?)</strong>""", RegexOption.IGNORE_CASE), "**$1**")
        .replace(Regex("""<b\b[^>]*>([\s\S]*?)</b>""", RegexOption.IGNORE_CASE), "**$1**")
        .replace(Regex("""<em\b[^>]*>([\s\S]*?)</em>""", RegexOption.IGNORE_CASE), "*$1*")
        .replace(Regex("""<i\b[^>]*>([\s\S]*?)</i>""", RegexOption.IGNORE_CASE), "*$1*")
        .replace(Regex("""<blockquote\b[^>]*>([\s\S]*?)</blockquote>""", RegexOption.IGNORE_CASE)) { m ->
            val quote = m.groupValues[1].replace(Regex("<[^>]+>"), " ").trim()
            if (quote.isBlank()) "\n\n" else "\n\n> $quote\n\n"
        }
        .replace(Regex("""<hr\b[^>]*/?>""", RegexOption.IGNORE_CASE), "\n\n---\n\n")
        .replace(Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE), "\n- ")
        .replace(Regex("""</li>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""</?(?:p|div|section|article|ul|ol|tr|table|thead|tbody)\b[^>]*>""", RegexOption.IGNORE_CASE), "\n\n")
        .replace(Regex("""</?(?:td|th)\b[^>]*>""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<[^>]+>"), " ")

    text = decodeHtmlEntities(text)
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace(invisibleBreakFormattingRegex, "")
        .replace(unicodeLineBreakRegex, "\n")
    val cleanedLines =
        text.lines()
            .map { line -> line.replace(unicodeHorizontalSpaceRegex, " ").trim() }
            .joinToString("\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    return cleanedLines.takeIf { it.isNotBlank() }
}

private val namedHtmlEntities = mapOf(
    "nbsp" to " ",
    "ensp" to " ",
    "emsp" to " ",
    "thinsp" to " ",
    "shy" to "",
    "amp" to "&",
    "quot" to "\"",
    "apos" to "'",
    "lt" to "<",
    "gt" to ">",
    "agrave" to "à", "egrave" to "è", "eacute" to "é", "igrave" to "ì", "ograve" to "ò", "ugrave" to "ù",
    "Agrave" to "À", "Egrave" to "È", "Eacute" to "É", "Igrave" to "Ì", "Ograve" to "Ò", "Ugrave" to "Ù",
    "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "laquo" to "«", "raquo" to "»",
    "ndash" to "–", "mdash" to "—", "hellip" to "…", "bull" to "•", "middot" to "·",
    "euro" to "€", "deg" to "°", "ordm" to "º", "ordf" to "ª",
)

private fun codePointToString(code: Int): String =
    if (code <= 0xFFFF) {
        Char(code).toString()
    } else {
        val offset = code - 0x10000
        charArrayOf(
            Char(0xD800 + (offset ushr 10)),
            Char(0xDC00 + (offset and 0x3FF)),
        ).concatToString()
    }

private fun mapDecodedCodePoint(code: Int): String =
    when (code) {
        0x00A0, 0x1680, 0x180E, in 0x2000..0x200A, 0x202F, 0x205F, 0x3000 -> " "
        0x00AD, 0x034F, in 0x200B..0x200D, in 0x2060..0x2064, 0xFEFF -> ""
        0x2011 -> "-"
        0x000B, 0x000C, 0x0085, 0x2028, 0x2029 -> "\n"
        else -> codePointToString(code)
    }

private fun decodeHtmlEntitiesOnce(input: String): String {
    return Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""").replace(input) { match ->
        val entity = match.groupValues[1]
        when {
            entity.startsWith("#x", ignoreCase = true) ->
                entity.drop(2).toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.let(::mapDecodedCodePoint)
                    ?: match.value
            entity.startsWith("#") ->
                entity.drop(1).toIntOrNull()?.takeIf { it in 1..0x10FFFF }?.let(::mapDecodedCodePoint)
                    ?: match.value
            else -> namedHtmlEntities[entity] ?: namedHtmlEntities[entity.lowercase()] ?: match.value
        }
    }
}

private fun decodeHtmlEntities(input: String): String {
    if (!input.contains('&')) return input
    val first = decodeHtmlEntitiesOnce(input)
    return if (first != input && first.contains('&')) decodeHtmlEntitiesOnce(first) else first
}
