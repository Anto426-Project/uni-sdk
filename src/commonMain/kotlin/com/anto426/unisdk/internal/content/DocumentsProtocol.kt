package com.anto426.unisdk.internal.content

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.arrayOrNull
import com.anto426.unisdk.internal.network.contentOrNull
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.UniversityDocument
import com.anto426.unisdk.model.UniversityDocumentCategory
import com.anto426.unisdk.model.UniversityDocumentPage
import com.anto426.unisdk.model.UniversityDocumentSort
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_DOCUMENT_QUERY_LENGTH = 80

internal suspend fun UniBackendEngine.searchUniversityDocuments(
    user: BackendUser,
    query: String = "",
    offset: Int = 0,
    limit: Int = 30,
    sort: UniversityDocumentSort = UniversityDocumentSort.RELEVANCE,
): UniversityDocumentPage {
    val cleanQuery = query.trim().take(MAX_DOCUMENT_QUERY_LENGTH)
    val safeOffset = offset.coerceAtLeast(0)
    val safeLimit = limit.coerceIn(1, 100)
    val effectiveSort = if (sort == UniversityDocumentSort.RELEVANCE && cleanQuery.isEmpty()) {
        UniversityDocumentSort.TITLE
    } else {
        sort
    }

    val payload = buildJsonObject {
        put("limit", safeLimit)
        put("offset", safeOffset)
        put("sort", effectiveSort.wireValue)
        if (cleanQuery.isNotEmpty()) {
            put("q", cleanQuery)
        }
    }

    val data = postV1Data(
        url = ApiConfig.documentsEndpoint,
        user = user,
        payload = payload,
        fallbackError = UniSdkErrorCode.CONTENT_NOT_AVAILABLE,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.CONTENT_NOT_AVAILABLE)

    val items = (data.arrayOrNull("items") ?: JsonArray(emptyList())).mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        parseUniversityDocument(obj)
    }
    val total = data.firstInt("total") ?: items.size

    return UniversityDocumentPage(
        items = items,
        total = total.coerceAtLeast(items.size),
        offset = safeOffset,
        limit = safeLimit,
    )
}

internal fun UniBackendEngine.parseUniversityDocument(item: JsonObject): UniversityDocument? {
    val title = item.firstString("title", "titolo")?.trim()?.takeIf(String::isNotBlank)
        ?: return null
    val id = item.firstString("id")?.trim()?.takeIf(String::isNotBlank)
        ?: item.firstString("url")?.trim()?.takeIf(String::isNotBlank)
        ?: title
    val categoryObj = item.objectOrNull("category")
    val category = categoryObj?.firstString("name")?.trim()?.takeIf(String::isNotBlank)?.let { name ->
        val group = categoryObj.firstString("group")?.trim()?.takeIf(String::isNotBlank) ?: "other"
        UniversityDocumentCategory(name = name, group = group)
    }
    val rawUrl = item.firstString("url")?.trim()?.takeIf(::isTrustedUniversityUrl)
    val rawSourcePage = item.firstString("sourcePage", "source_page")?.trim()?.takeIf(::isTrustedUniversityUrl)
    val rawDate = item.firstString("date", "data")?.trim()

    return UniversityDocument(
        id = id,
        title = title,
        description = item.firstString("description", "descrizione")?.trim()?.takeIf(String::isNotBlank),
        excerpt = item.firstString("excerpt", "estratto")?.trim()?.takeIf(String::isNotBlank),
        page = item.firstInt("page", "pagina")?.takeIf { it > 0 },
        format = item.firstString("format", "formato")?.trim()?.takeIf(String::isNotBlank),
        date = rawDate?.let { normalizeDate(it) ?: it },
        url = rawUrl,
        sourcePage = rawSourcePage,
        category = category,
        courses = parseStringList(item.arrayOrNull("courses")),
        departments = parseStringList(item.arrayOrNull("departments")),
    )
}

private fun parseStringList(array: JsonArray?): List<String> =
    array?.mapNotNull { entry ->
        (entry as? JsonPrimitive)?.contentOrNull()?.trim()?.takeIf(String::isNotBlank)
    }.orEmpty()

internal fun isTrustedUniversityUrl(raw: String?): Boolean {
    val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return false
    val parsed = runCatching { Url(value) }.getOrNull() ?: return false
    if (parsed.protocol != URLProtocol.HTTPS && parsed.protocol != URLProtocol.HTTP) return false
    val host = parsed.host.lowercase()
    return host == "unimol.it" || host.endsWith(".unimol.it")
}

internal fun isTrustedBackendDocumentUrl(raw: String?): Boolean {
    val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return false
    val parsed = runCatching { Url(value) }.getOrNull() ?: return false
    if (parsed.protocol != URLProtocol.HTTPS) return false
    val host = parsed.host.lowercase()
    return host == "app.unimol.it" || host == "testapp.unimol.it" || host.endsWith(".unimol.it")
}
