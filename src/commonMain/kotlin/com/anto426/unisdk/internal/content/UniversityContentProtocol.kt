package com.anto426.unisdk.internal.content

import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.forEachJsonObjectDeep
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.UniversityContact
import com.anto426.unisdk.model.UniversityNews
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal suspend fun UniBackendEngine.fetchUniversityContacts(
    user: BackendUser,
): List<UniversityContact> {
    val data = postV1Data(
        url = ApiConfig.contactsEndpoint,
        user = user,
    )
    return parseUniversityContacts(data)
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
                is JsonPrimitive -> entry.contentOrNull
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
    val data = postV1Data(
        url = ApiConfig.newsEndpoint,
        user = user,
    )
    return parseUniversityNews(data)
}

internal fun UniBackendEngine.streamUniversityNews(
    user: BackendUser,
    includeArchives: Boolean = true,
): Flow<List<UniversityNews>> = flow {
    emit(fetchUniversityNews(user))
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

private val RELATIVE_UPLOAD_HREF_REGEX =
    Regex("""\bhref\s*=\s*["'](/uploads/[^"'\s>]+)["']""", RegexOption.IGNORE_CASE)

private fun extractFirstRelativeUploadUrl(html: String?): String? {
    if (html.isNullOrBlank()) return null
    val match = RELATIVE_UPLOAD_HREF_REGEX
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

    forEachJsonObjectDeep(payload, ::addContactCandidate)
    return collected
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
private val markdownImageRegex = Regex("""!\[[^\]]*]\([^)]*\)""")
private val markdownLinkRegex = Regex("""\[([^\]]+)]\([^)]+\)""")
private val markdownFormattingCharsRegex = Regex("""[*_`#>]""")
private val htmlScriptOrStyleRegex = Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)
private val htmlImgTagRegex = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
private val htmlAnchorTagRegex = Regex("""<a\b[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
private val htmlHeadingTagRegex = Regex("""<h([1-4])\b[^>]*>([\s\S]*?)</h\1>""", RegexOption.IGNORE_CASE)
private val htmlStrongTagRegex = Regex("""<strong\b[^>]*>([\s\S]*?)</strong>""", RegexOption.IGNORE_CASE)
private val htmlBoldTagRegex = Regex("""<b\b[^>]*>([\s\S]*?)</b>""", RegexOption.IGNORE_CASE)
private val htmlEmTagRegex = Regex("""<em\b[^>]*>([\s\S]*?)</em>""", RegexOption.IGNORE_CASE)
private val htmlItalicTagRegex = Regex("""<i\b[^>]*>([\s\S]*?)</i>""", RegexOption.IGNORE_CASE)
private val htmlBlockquoteTagRegex = Regex("""<blockquote\b[^>]*>([\s\S]*?)</blockquote>""", RegexOption.IGNORE_CASE)
private val htmlHrTagRegex = Regex("""<hr\b[^>]*/?>""", RegexOption.IGNORE_CASE)
private val htmlLiOpenTagRegex = Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE)
private val htmlLiCloseTagRegex = Regex("""</li>""", RegexOption.IGNORE_CASE)
private val htmlBrTagRegex = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
private val htmlBlockContainerTagRegex = Regex("""</?(?:p|div|section|article|ul|ol|tr|table|thead|tbody)\b[^>]*>""", RegexOption.IGNORE_CASE)
private val htmlTableCellTagRegex = Regex("""</?(?:td|th)\b[^>]*>""", RegexOption.IGNORE_CASE)
private val htmlAnyTagRegex = Regex("<[^>]+>")
private val tripleNewlineRegex = Regex("""\n{3,}""")
private val htmlEntityRegex = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")

private fun normalizePlainNewsTitle(raw: String?): String? {
    val precleaned = raw?.replace(softHyphenWrappedLineRegex, "")
    val markdown = normalizeNewsRichText(precleaned) ?: return null
    return markdown
        .replace(markdownImageRegex, " ")
        .replace(markdownLinkRegex, "$1")
        .replace(markdownFormattingCharsRegex, "")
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
    text = text.replace(htmlScriptOrStyleRegex, " ")

    text = htmlImgTagRegex.replace(text, " ")

    text = htmlAnchorTagRegex
        .replace(text) { match ->
            val url = resolveNewsAttachmentUrl(match.groupValues[1]) ?: return@replace match.groupValues[2]
            val inner = match.groupValues[2].replace(htmlAnyTagRegex, " ").trim()
            val label = decodeHtmlEntities(inner)
                .replace(invisibleBreakFormattingRegex, "")
                .replace(unicodeLineBreakRegex, " ")
                .replace(unicodeHorizontalSpaceRegex, " ")
                .trim()
                .ifBlank { url }
            "[$label]($url)"
        }

    text = htmlHeadingTagRegex.replace(text) { match ->
        val level = match.groupValues[1].toIntOrNull()?.coerceIn(1, 3) ?: 2
        val heading = decodeHtmlEntities(match.groupValues[2].replace(htmlAnyTagRegex, " "))
            .replace(invisibleBreakFormattingRegex, "")
            .replace(unicodeLineBreakRegex, " ")
            .replace(unicodeHorizontalSpaceRegex, " ")
            .trim()
        if (heading.isBlank()) "\n\n" else "\n\n${"#".repeat(level)} $heading\n\n"
    }

    text = text
        .replace(htmlStrongTagRegex, "**$1**")
        .replace(htmlBoldTagRegex, "**$1**")
        .replace(htmlEmTagRegex, "*$1*")
        .replace(htmlItalicTagRegex, "*$1*")
        .replace(htmlBlockquoteTagRegex) { m ->
            val quote = m.groupValues[1].replace(htmlAnyTagRegex, " ").trim()
            if (quote.isBlank()) "\n\n" else "\n\n> $quote\n\n"
        }
        .replace(htmlHrTagRegex, "\n\n---\n\n")
        .replace(htmlLiOpenTagRegex, "\n- ")
        .replace(htmlLiCloseTagRegex, "\n")
        .replace(htmlBrTagRegex, "\n")
        .replace(htmlBlockContainerTagRegex, "\n\n")
        .replace(htmlTableCellTagRegex, " ")
        .replace(htmlAnyTagRegex, " ")

    text = decodeHtmlEntities(text)
        .replace(htmlBrTagRegex, "\n")
        .replace(htmlAnyTagRegex, " ")
        .replace(invisibleBreakFormattingRegex, "")
        .replace(unicodeLineBreakRegex, "\n")
    val cleanedLines =
        text.lines()
            .map { line -> line.replace(unicodeHorizontalSpaceRegex, " ").trim() }
            .joinToString("\n")
            .replace(tripleNewlineRegex, "\n\n")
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
    return htmlEntityRegex.replace(input) { match ->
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
