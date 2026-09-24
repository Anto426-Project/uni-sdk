package com.anto426.unisdk.backend.remote.transport

import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.logging.AppLog
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.CareerExamData
import com.anto426.unisdk.backend.model.ExamRoundBookingState
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.SurveyAnswerBodyDto
import com.anto426.unisdk.backend.model.SurveyAnswerOptionData
import com.anto426.unisdk.backend.model.SurveyFirstPageData
import com.anto426.unisdk.backend.model.SurveyPageData
import com.anto426.unisdk.backend.model.SurveyQuestionData
import com.anto426.unisdk.backend.model.SurveySaveRequest
import com.anto426.unisdk.transport.TransportBooking
import com.anto426.unisdk.backend.model.resolveExamRoundBookingState
import com.anto426.unisdk.platform.APP_CHANNEL_STABLE
import com.anto426.unisdk.platform.APP_TRACK_DEBUG
import com.anto426.unisdk.platform.APP_TRACK_RELEASE
import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.cachePushSessionToken
import com.anto426.unisdk.platform.currentDeviceAuthorizationUid
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentEpochMillis
import com.anto426.unisdk.platform.currentOsVersionLabel
import com.anto426.unisdk.platform.currentPushNotificationsToken
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.cookies.cookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.math.abs

private const val TRANSPORT_SID_SESSION_PREFIX = "__transport_sid_home__:"

internal suspend fun RemoteUniBackendServiceEngine.loginTransportAndExtractSessionCookie(user: BackendUser): String {
    val username =
        user.username
            ?: throw IllegalStateException("Username mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val formBody =
        "username=${username.encodeURLParameter()}&password=${password.encodeURLParameter()}"

    val response =
        client.post(ApiConfig.transportLoginEndpoint) {
            header(
                HttpHeaders.ContentType,
                ContentType.Application.FormUrlEncoded.toString(),
            )
            header(HttpHeaders.Origin, ApiConfig.transportBase)
            header("Referer", ApiConfig.transportHomeEndpoint)
            setBody(formBody)
        }

    if (response.status.value !in 200..399) {
        throw IllegalStateException(
            "Login trasporti fallito (HTTP ${response.status.value})."
        )
    }

    val responseBody = runCatching { response.bodyAsText() }.getOrDefault("")
    val linkedHomeUrl =
        listOfNotNull(
            normalizeTransportSessionHomeUrl(response.headers[HttpHeaders.Location]),
            extractTransportLinkedUrl(html = responseBody, scriptName = "home.php")
                ?.let(::normalizeTransportSessionHomeUrl),
        )
            .firstOrNull()

    val redirectCookie =
        linkedHomeUrl?.let { redirectUrl ->
                runCatching {
                    client.get(redirectUrl)
                }
                    .getOrNull()
                    ?.let { extractPhpSessionCookie(it.headers) }
        }

    val sessionHandle =
        buildTransportSessionHandle(
            cookieHeader =
                extractPhpSessionCookie(response.headers)
                    ?: redirectCookie
                    ?: extractPhpSessionCookieFromClientJar(),
            homeUrl = linkedHomeUrl,
        )
    if (sessionHandle != null) {
        return sessionHandle
    }
    throw IllegalStateException(
        "Login trasporti fallito: la risposta non contiene una sessione verificabile " +
            "(status=${response.status.value})."
    )
}

private fun RemoteUniBackendServiceEngine.extractPhpSessionCookie(headers: Headers): String? {
    val phpSessionValue =
        headers.getAll(HttpHeaders.SetCookie)?.firstNotNullOfOrNull { setCookie ->
            Regex("(?i)(?:^|;\\s*)PHPSESSID=([^;\\s]+)")
                .find(setCookie)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }
    return phpSessionValue?.let { "PHPSESSID=$it" }
}

private suspend fun RemoteUniBackendServiceEngine.extractPhpSessionCookieFromClientJar(): String? {
    val cookie =
        runCatching { client.cookies(Url(ApiConfig.transportBase)) }
            .getOrNull()
            ?.firstOrNull {
                it.name.equals("PHPSESSID", ignoreCase = true) &&
                        it.value.isNotBlank()
            }
            ?: return null
    return "PHPSESSID=${cookie.value}"
}

internal fun RemoteUniBackendServiceEngine.buildTransportSessionHandle(
    cookieHeader: String?,
    homeUrl: String?,
): String? {
    val normalizedHomeUrl = normalizeTransportSessionHomeUrl(homeUrl)
    val normalizedCookie = transportHttpCookieHeaderOrNull(cookieHeader.orEmpty())
    if (normalizedHomeUrl != null) {
        if (normalizedCookie != null) {
            transportCookieByHomeUrl[normalizedHomeUrl] = normalizedCookie
            return "$TRANSPORT_SID_SESSION_PREFIX$normalizedHomeUrl|cookie:$normalizedCookie"
        }
        return "$TRANSPORT_SID_SESSION_PREFIX$normalizedHomeUrl"
    }
    return normalizedCookie
}

internal fun RemoteUniBackendServiceEngine.transportSessionCookieHeader(
    sessionHandle: String
): String? {
    val directCookie = transportHttpCookieHeaderOrNull(sessionHandle)
    if (directCookie != null) {
        return directCookie
    }
    val homeUrl = transportSessionLinkedHomeUrl(sessionHandle) ?: return null
    return transportCookieByHomeUrl[homeUrl]
}

internal fun RemoteUniBackendServiceEngine.transportSessionLinkedHomeUrl(
    sessionHandle: String
): String? {
    val trimmed = sessionHandle.trim()
    val handleWithoutCookie = if (trimmed.contains("|cookie:")) {
        trimmed.substringBefore("|cookie:")
    } else {
        trimmed
    }
    if (!handleWithoutCookie.startsWith(TRANSPORT_SID_SESSION_PREFIX)) {
        return null
    }
    return normalizeTransportSessionHomeUrl(
        handleWithoutCookie.removePrefix(TRANSPORT_SID_SESSION_PREFIX)
    )
}

private fun RemoteUniBackendServiceEngine.normalizeTransportSessionHomeUrl(rawUrl: String?): String? {
    val candidate =
        rawUrl
            ?.let(::decodeTransportHtmlText)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val absoluteUrl =
        when {
            candidate.startsWith("http://", ignoreCase = true) ||
                    candidate.startsWith("https://", ignoreCase = true) -> candidate

            candidate.startsWith("/") -> "${ApiConfig.transportBase}$candidate"
            candidate.contains("home.php", ignoreCase = true) ->
                "${ApiConfig.transportBase}/${candidate.trimStart('/')}"

            else -> return null
        }
    if (!absoluteUrl.substringBefore('?').contains("home.php", ignoreCase = true)) {
        return null
    }
    val parsed = runCatching { Url(absoluteUrl) }.getOrNull() ?: return null
    val sid =
        parsed.parameters["sid"]
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val username =
        parsed.parameters["username"]
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    return buildString {
        append(ApiConfig.transportPortalHomeEndpoint)
        append("?sid=")
        append(sid.encodeURLParameter())
        if (!username.isNullOrBlank()) {
            append("&username=")
            append(username.encodeURLParameter())
        }
    }
}

private fun RemoteUniBackendServiceEngine.transportSessionLinkedUrl(
    sessionHandle: String,
    scriptName: String,
): String? {
    val homeUrl = transportSessionLinkedHomeUrl(sessionHandle) ?: return null
    val homeBaseUrl = homeUrl.substringBefore('?')
    if (!homeBaseUrl.endsWith("home.php", ignoreCase = true)) {
        return null
    }
    val query = homeUrl.substringAfter('?', "")
    val targetBaseUrl = homeBaseUrl.removeSuffix("home.php") + scriptName
    return if (query.isBlank()) {
        targetBaseUrl
    } else {
        "$targetBaseUrl?$query"
    }
}

private fun RemoteUniBackendServiceEngine.transportSessionQueryValue(
    sessionHandle: String,
    name: String,
): String? {
    val homeUrl = transportSessionLinkedHomeUrl(sessionHandle) ?: return null
    return runCatching { Url(homeUrl) }
        .getOrNull()
        ?.parameters
        ?.get(name)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

internal suspend fun RemoteUniBackendServiceEngine.fetchTransportBookingsPayload(
    routeCode: String,
    sessionCookie: String,
    offset: Int = 0,
    limit: Int = 50,
): JsonElement {
    val url =
        URLBuilder(ApiConfig.transportBookingsEndpoint)
            .apply {
                parameters.append("id", routeCode)
                parameters.append("order", "desc")
                parameters.append("offset", offset.toString())
                parameters.append("limit", limit.toString())
            }
            .buildString()
    val requestUrl = transportFormUrl(url)
    val referer = transportFormUrl(ApiConfig.transportBookingsPageEndpoint)

    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header("Referer", referer)
            header("X-Requested-With", "XMLHttpRequest")
        }
    if (response.status.value !in 200..299) {
        throw IllegalStateException(
            backendString(Res.string.backend_transport_booking_error_http, response.status.value)
        )
    }
    return requireNotNull(parseJson(response.bodyAsText())) {
        "Transport booking list is not valid JSON"
    }
}

internal suspend fun RemoteUniBackendServiceEngine.submitTransportFormPost(
    endpoint: String,
    sessionCookie: String,
    fields: Map<String, String>,
    referer: String = ApiConfig.transportBookingsPageEndpoint,
    isAjaxRequest: Boolean = false,
): TransportHttpResponse {
    val formBody =
        fields.entries
            .filter { (name, _) -> name.trim().isNotBlank() }
            .joinToString("&") { (name, value) ->
                "${name.encodeURLParameter()}=${value.encodeURLParameter()}"
            }
    if (formBody.isBlank()) {
        throw IllegalArgumentException("Parametri richiesta trasporti mancanti.")
    }
    val requestEndpoint = transportFormUrl(endpoint)
    val requestReferer = transportFormUrl(referer)

    val response =
        client.post(requestEndpoint) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(
                HttpHeaders.ContentType,
                ContentType.Application.FormUrlEncoded.toString(),
            )
            header(
                HttpHeaders.Accept,
                if (isAjaxRequest) {
                    "*/*"
                } else {
                    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                },
            )
            header(HttpHeaders.Origin, ApiConfig.transportBase)
            header("Referer", requestReferer)
            if (isAjaxRequest) {
                header("X-Requested-With", "XMLHttpRequest")
            }
            setBody(formBody)
        }
    return TransportHttpResponse(
        statusCode = response.status.value,
        body = response.bodyAsText(),
    )
}

internal fun RemoteUniBackendServiceEngine.buildTransportDateVariants(input: String): TransportDateVariants {
    val trimmed = input.trim()
    val slashMatch = Regex("^(\\d{2})/(\\d{2})/(\\d{4})$").find(trimmed)
    if (slashMatch != null) {
        val day = slashMatch.groupValues[1]
        val month = slashMatch.groupValues[2]
        val year = slashMatch.groupValues[3]
        return TransportDateVariants(
            primary = "$day/$month/$year",
            alternate = "$year-$month-$day",
        )
    }

    val isoMatch = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(trimmed)
    if (isoMatch != null) {
        val year = isoMatch.groupValues[1]
        val month = isoMatch.groupValues[2]
        val day = isoMatch.groupValues[3]
        return TransportDateVariants(
            primary = "$day/$month/$year",
            alternate = "$year-$month-$day",
        )
    }

    throw IllegalArgumentException("Formato data trasporto non valido: atteso ISO yyyy-MM-dd.")
}

internal fun RemoteUniBackendServiceEngine.normalizedTransportSessionCookie(sessionCookie: String): String {
    return sessionCookie.trim().substringBefore(";").trim()
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportSessionBookingContext(
    user: BackendUser?,
    sessionCookie: String,
    routeCandidates: List<TransportRouteOption>,
): TransportSessionBookingContext {
    val htmlPages = loadTransportDiscoveryHtmlPages(sessionCookie)

    val discoveredFromHtml =
        htmlPages.flatMap { html -> parseTransportRouteOptionsFromHtml(html) }

    val mergedRouteByCode = mutableMapOf<String, TransportRouteOption>()
    (routeCandidates + discoveredFromHtml).forEach { option ->
        val key = option.code.transportRouteLookupKey()
        val existing = mergedRouteByCode[key]
        mergedRouteByCode[key] =
            mergeTransportRouteOptionDetails(existing, option)
    }

    if (mergedRouteByCode.isNotEmpty()) {
        val enriched =
            mergedRouteByCode.mapValues { (_, option) ->
                var current = option
                htmlPages.forEach { html ->
                    current =
                        mergeTransportRouteOptionDetails(
                            current,
                            parseTransportRouteContextFromHtml(
                                html = html,
                                routeCode = current.code,
                                fallbackLabel =
                                    current.label,
                            ),
                        )
                }
                current
            }
        mergedRouteByCode.clear()
        mergedRouteByCode.putAll(enriched)
    }

    val deleteEndpoint =
        htmlPages.firstNotNullOfOrNull { html ->
            discoverTransportDeleteEndpointFromHtmlJavascript(html)
        }

    val matricola =
        user?.matricola?.takeIf { it.isNotBlank() }
            ?: user?.matId?.takeIf { it.isNotBlank() }
            ?: htmlPages.firstNotNullOfOrNull { html ->
                extractTransportInputValue(
                    html = html,
                    "matr",
                    "matricola",
                    "mat_id",
                    "mat",
                )
            }
    val username =
        user?.username?.takeIf { it.isNotBlank() }
            ?: htmlPages.firstNotNullOfOrNull { html ->
                extractTransportInputValue(
                    html = html,
                    "username",
                    "user",
                    "utente",
                    "usr",
                )
            }
            ?: transportSessionQueryValue(sessionCookie, "username")
    val sid =
        htmlPages.firstNotNullOfOrNull { html ->
            extractTransportInputValue(
                html = html,
                "sid",
                "sessionid",
                "session_id",
                "php_sid",
            )
        }
            ?: transportSessionQueryValue(sessionCookie, "sid")

    return TransportSessionBookingContext(
        matricola = matricola,
        username = username,
        sid = sid,
        routesByCode = mergedRouteByCode.toMap(),
        discoveredDeleteEndpoint = deleteEndpoint,
    )
}

private suspend fun RemoteUniBackendServiceEngine.fetchTransportPageHtml(
    endpoint: String,
    sessionCookie: String,
): String? {
    val requestEndpoint = transportSessionAwareUrl(sessionCookie, endpoint)
    val response =
        runCatching {
            client.get(requestEndpoint) {
                transportSessionCookieHeader(sessionCookie)?.let {
                    header(HttpHeaders.Cookie, it)
                }
                header(HttpHeaders.Accept, "text/html, */*")
            }
        }
            .getOrNull()
            ?: return null
    if (response.status.value !in 200..299) {
        return null
    }
    return response.bodyAsText()
}

private suspend fun RemoteUniBackendServiceEngine.loadTransportDiscoveryHtmlPages(
    sessionCookie: String,
): List<String> {
    val htmlByEndpoint = linkedMapOf<String, String>()

    suspend fun collectHtml(endpoint: String?) {
        val normalizedEndpoint =
            endpoint
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return
        if (htmlByEndpoint.containsKey(normalizedEndpoint)) {
            return
        }
        fetchTransportPageHtml(
            endpoint = normalizedEndpoint,
            sessionCookie = sessionCookie,
        )?.takeIf { it.isNotBlank() }
            ?.let { htmlByEndpoint[normalizedEndpoint] = it }
    }

    listOf(
        transportSessionLinkedHomeUrl(sessionCookie),
        transportSessionLinkedUrl(sessionCookie, "richieste.php"),
        ApiConfig.transportHomeEndpoint,
        ApiConfig.transportPortalHomeEndpoint,
        ApiConfig.transportRequestsEndpoint,
    ).forEach { endpoint ->
        collectHtml(endpoint)
    }

    htmlByEndpoint.values
        .flatMap { html ->
            listOfNotNull(
                extractTransportLinkedUrl(html = html, scriptName = "home.php"),
                extractTransportLinkedUrl(html = html, scriptName = "richieste.php"),
            )
        }
        .distinct()
        .forEach { linkedEndpoint ->
            collectHtml(linkedEndpoint)
        }

    return htmlByEndpoint.values.distinct()
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportSid(sessionCookie: String): String? {
    transportSessionQueryValue(sessionCookie, "sid")?.let { return it }
    return discoverTransportInputValue(
        sessionCookie = sessionCookie,
        "sid",
        "sessionid",
        "session_id",
    )
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportMatricola(sessionCookie: String): String? {
    return discoverTransportInputValue(
        sessionCookie = sessionCookie,
        "matr",
        "matricola",
        "mat_id",
        "mat",
    )
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportUsername(sessionCookie: String): String? {
    transportSessionQueryValue(sessionCookie, "username")?.let { return it }
    return discoverTransportInputValue(
        sessionCookie = sessionCookie,
        "username",
        "user",
        "utente",
        "usr",
    )
}

internal suspend fun RemoteUniBackendServiceEngine.primeTransportBookingSelection(
    sessionCookie: String,
    date: String,
    direction: String,
): String? {
    // Flusso HAR reale: reset=1, aggiunta iniziale come Andata e successivo change=<data>&tipo=<finale>.
    val normalizedDirection =
        when (direction.trim()) {
            "1", "2", "3" -> direction.trim()
            else -> throw IllegalArgumentException("Direzione trasporto non valida.")
        }

    ensureTransportBookingStepAccepted(
        stepName = "aj_tmp_crea_prenotazioni.reset",
        response =
            submitTransportFormPost(
                endpoint = ApiConfig.transportTempCreateBookingEndpoint,
                sessionCookie = sessionCookie,
                fields = linkedMapOf("reset" to "1"),
                referer = ApiConfig.transportCreateBookingEndpoint,
                isAjaxRequest = true,
            ),
    )
    var draftSnapshot = fetchTransportTemporaryBookingDraft(sessionCookie = sessionCookie)
    ensureTransportBookingBodyAccepted("aj_tmp_crea_prenotazioni.read", draftSnapshot)
    ensureTransportBookingStepAccepted(
        stepName = "aj_tmp_crea_prenotazioni.add_date",
        response =
            submitTransportFormPost(
                endpoint = ApiConfig.transportTempCreateBookingEndpoint,
                sessionCookie = sessionCookie,
                fields =
                    linkedMapOf(
                        "dates" to date,
                        "tipi" to "1",
                    ),
                referer = ApiConfig.transportCreateBookingEndpoint,
                isAjaxRequest = true,
            ),
    )
    draftSnapshot = fetchTransportTemporaryBookingDraft(sessionCookie = sessionCookie)
    ensureTransportBookingBodyAccepted("aj_tmp_crea_prenotazioni.read", draftSnapshot)
    if (normalizedDirection != "1") {
        ensureTransportBookingStepAccepted(
            stepName = "aj_tmp_crea_prenotazioni.change_type",
            response =
                submitTransportFormPost(
                    endpoint = ApiConfig.transportTempCreateBookingEndpoint,
                    sessionCookie = sessionCookie,
                    fields =
                        linkedMapOf(
                            "change" to date,
                            "tipo" to normalizedDirection,
                        ),
                    referer = ApiConfig.transportCreateBookingEndpoint,
                    isAjaxRequest = true,
                ),
        )
        draftSnapshot = fetchTransportTemporaryBookingDraft(sessionCookie = sessionCookie)
        ensureTransportBookingBodyAccepted("aj_tmp_crea_prenotazioni.read", draftSnapshot)
    }
    return draftSnapshot
}

private suspend fun RemoteUniBackendServiceEngine.fetchTransportTemporaryBookingDraft(
    sessionCookie: String,
): String {
    val requestUrl =
        transportFormUrl(
            "${ApiConfig.transportTempCreateBookingEndpoint}?order=desc",
        )
    val referer = transportFormUrl(ApiConfig.transportCreateBookingEndpoint)
    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/javascript, */*; q=0.01")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header("Referer", referer)
            header("X-Requested-With", "XMLHttpRequest")
        }
    if (response.status.value !in 200..299) {
        throw IllegalStateException(
            "Lettura della bozza trasporti fallita (HTTP ${response.status.value})."
        )
    }
    return response.bodyAsText()
}

private suspend fun RemoteUniBackendServiceEngine.discoverTransportDeleteEndpointFromJavascript(
    sessionCookie: String,
): String? {
    val html =
        fetchTransportPageHtml(
            endpoint = ApiConfig.transportBookingsPageEndpoint,
            sessionCookie = sessionCookie,
        )
            ?: return null
    return discoverTransportDeleteEndpointFromHtmlJavascript(html)
}

private fun RemoteUniBackendServiceEngine.discoverTransportDeleteEndpointFromHtmlJavascript(html: String): String? {
    val cancellaFunctionBody =
        Regex("(?is)function\\s+canc\\s*\\([^)]*\\)\\s*\\{.*?\\}").find(html)?.value
    val source = cancellaFunctionBody ?: html
    val patterns =
        listOf(
            Regex("(?is)url\\s*:\\s*['\"]([^'\"]+)['\"]"),
            Regex("(?is)\\$\\.get\\s*\\(\\s*['\"]([^'\"]+)['\"]"),
            Regex("(?is)\\$\\.post\\s*\\(\\s*['\"]([^'\"]+)['\"]"),
            Regex(
                "(?is)(?:window\\.)?location(?:\\.href)?\\s*=\\s*['\"]([^'\"]+)['\"]"
            ),
        )
    patterns.forEach { regex ->
        regex.find(source)?.groupValues?.getOrNull(1)?.let { candidate ->
            val normalized = normalizeTransportActionUrl(candidate)
            if (!normalized.isNullOrBlank()) {
                return normalized
            }
        }
    }
    if ("cancella.php" in source.lowercase()) {
        return ApiConfig.transportCancelBookingEndpoint
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.parseTransportRouteOptionsFromHtml(html: String): List<TransportRouteOption> {
    val optionRegex =
        Regex(
            "<option([^>]*)>(.*?)</option>",
            RegexOption.IGNORE_CASE,
        )
    val optionsFromSelect =
        optionRegex
            .findAll(html)
            .mapNotNull { match ->
                val attrs = match.groupValues.getOrNull(1).orEmpty()
                val value = extractHtmlAttributeValue(attrs, "value").orEmpty()
                val explicitRouteCode =
                    listOf(
                        extractHtmlAttributeValue(
                            attrs,
                            "codicecorsa"
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-codicecorsa",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "routeCode"
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-routecode"
                        ),
                    )
                        .firstOrNull { !it.isNullOrBlank() }
                        ?.trim()
                val code =
                    normalizeTransportRouteCodeCandidate(explicitRouteCode)
                        ?: normalizeTransportRouteCodeCandidate(value)
                        ?: return@mapNotNull null
                val labelRaw =
                    match.groupValues
                        .getOrNull(2)
                        .orEmpty()
                        .replace(Regex("<[^>]+>"), " ")
                val label =
                    decodeTransportHtmlText(labelRaw).ifBlank {
                        routeCodeToLabel(code)
                    }
                val internalRouteId =
                    listOf(
                        extractHtmlAttributeValue(
                            attrs,
                            "iid",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-iid",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "idtratta",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-idtratta",
                        ),
                    )
                        .firstOrNull {
                            !it.isNullOrBlank() &&
                                    it.all { ch ->
                                        ch.isDigit()
                                    }
                        }
                val trattaDescription =
                    extractHtmlAttributeValue(
                        attrs,
                        "tratta_des"
                    )
                        ?: extractHtmlAttributeValue(
                            attrs,
                            "data-tratta-des",
                        )
                        ?: extractHtmlAttributeValue(
                            attrs,
                            "tratta",
                        )
                        ?: extractHtmlAttributeValue(
                            attrs,
                            "data-tratta",
                        )
                TransportRouteOption(
                    code = code,
                    label = label,
                    internalRouteId = internalRouteId,
                    trattaDescription = trattaDescription,
                    companyDescription =
                        extractHtmlAttributeValue(attrs, "ditta")
                            ?: extractHtmlAttributeValue(
                                attrs,
                                "data-ditta",
                            ),
                    routeDescription =
                        extractHtmlAttributeValue(
                            attrs,
                            "navetta_des",
                        )
                            ?: extractHtmlAttributeValue(
                                attrs,
                                "data-navetta-des",
                            ),
                )
            }
            .toList()
    val optionsFromForms =
        extractTransportFormBlocks(html)
            .mapNotNull { formHtml ->
                extractTransportRouteOptionFromForm(
                    formHtml = formHtml,
                    fullHtml = html,
                )
            }
            .toList()
    return (optionsFromSelect + optionsFromForms)
        .map { option ->
            mergeTransportRouteOptionDetails(
                option,
                parseTransportRouteContextFromHtml(
                    html = html,
                    routeCode = option.code,
                    fallbackLabel = option.label,
                ),
            )
        }
        .distinctBy { it.code }
        .toList()
}

private fun RemoteUniBackendServiceEngine.parseTransportRouteContextFromHtml(
    html: String,
    routeCode: String,
    fallbackLabel: String,
): TransportRouteOption {
    extractTransportFormBlocks(html)
        .firstOrNull { formHtml ->
            formHtml.contains(routeCode, ignoreCase = true)
        }
        ?.let { formHtml ->
            extractTransportRouteOptionFromForm(formHtml = formHtml, fullHtml = html)
        }
        ?.let { routeFromForm ->
            return mergeTransportRouteOptionDetails(
                TransportRouteOption(code = routeCode, label = fallbackLabel),
                routeFromForm,
            )
        }

    val index = html.indexOf(routeCode, ignoreCase = true)
    if (index < 0) {
        return TransportRouteOption(code = routeCode, label = fallbackLabel)
    }
    val start = (index - 420).coerceAtLeast(0)
    val end = (index + 420).coerceAtMost(html.length)
    val snippet = html.substring(start, end)
    val internalRouteId =
        Regex("(?is)(?:\\biid\\b|id_tratta|idcorsa)\\s*[:=]\\s*[\"']?(\\d+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
    val trattaDescription =
        Regex("(?is)(?:tratta_des|trattaDes|tratta)\\s*[:=]\\s*[\"']([^\"']+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::decodeTransportHtmlText)
    val companyDescription =
        Regex("(?is)(?:ditta|company)\\s*[:=]\\s*[\"']([^\"']+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::decodeTransportHtmlText)
    val routeDescription =
        Regex("(?is)(?:navetta_des|navettaDes|navetta)\\s*[:=]\\s*[\"']([^\"']+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::decodeTransportHtmlText)

    return TransportRouteOption(
        code = routeCode,
        label = fallbackLabel,
        internalRouteId = internalRouteId,
        trattaDescription = trattaDescription,
        companyDescription = companyDescription,
        routeDescription = routeDescription,
    )
}

private fun RemoteUniBackendServiceEngine.mergeTransportRouteOptionDetails(
    base: TransportRouteOption?,
    incoming: TransportRouteOption,
): TransportRouteOption {
    if (base == null) {
        return incoming
    }
    val mergedSelectionFormFields =
        linkedMapOf<String, String>().apply {
            putAll(base.selectionFormFields)
            putAll(incoming.selectionFormFields)
        }
    return base.copy(
        label = incoming.label.takeIf { it.isNotBlank() } ?: base.label,
        internalRouteId = incoming.internalRouteId?.takeIf { it.isNotBlank() }
            ?: base.internalRouteId,
        trattaDescription = incoming.trattaDescription?.takeIf { it.isNotBlank() }
            ?: base.trattaDescription,
        companyDescription = incoming.companyDescription?.takeIf { it.isNotBlank() }
            ?: base.companyDescription,
        routeDescription = incoming.routeDescription?.takeIf { it.isNotBlank() }
            ?: base.routeDescription,
        selectionFormFields = mergedSelectionFormFields,
    )
}

private suspend fun RemoteUniBackendServiceEngine.discoverTransportInputValue(
    sessionCookie: String,
    vararg names: String,
): String? {
    loadTransportDiscoveryHtmlPages(sessionCookie).forEach { html ->
        val value = extractTransportInputValue(html = html, *names)
        if (!value.isNullOrBlank()) {
            return value
        }
    }
    return null
}

private fun RemoteUniBackendServiceEngine.extractTransportFormBlocks(html: String): Sequence<String> {
    return Regex("(?is)<form\\b[^>]*>.*?</form>")
        .findAll(html)
        .map { it.value }
}

private fun RemoteUniBackendServiceEngine.extractTransportRouteOptionFromForm(
    formHtml: String,
    fullHtml: String,
): TransportRouteOption? {
    val inputs = extractTransportInputMap(formHtml)
    val code =
        normalizeTransportRouteCodeCandidate(
            listOf(
                inputs["codicecorsa"],
                inputs["routecode"],
                inputs["data-routecode"],
            )
                .firstOrNull { !it.isNullOrBlank() }
        ) ?: return null
    val internalRouteId =
        listOf(
            inputs["iid"],
            inputs["id_tratta"],
            inputs["idcorsa"],
        )
            .firstOrNull { value ->
                !value.isNullOrBlank() &&
                        value.all { it.isDigit() }
            }
    val navettaDescription =
        listOf(
            inputs["navetta_des"],
            inputs["navetta"],
        )
            .firstOrNull { !it.isNullOrBlank() }
    val trattaDescription =
        listOf(
            inputs["tratta_des"],
            inputs["tratta"],
        )
            .firstOrNull { !it.isNullOrBlank() }
    val companyDescription =
        listOf(
            inputs["ditta"],
            inputs["company"],
        )
            .firstOrNull { !it.isNullOrBlank() }
    val label =
        listOf(
            extractTransportRouteMenuLabel(
                html = fullHtml,
                internalRouteId = internalRouteId,
            ),
            navettaDescription,
            trattaDescription,
        )
            .firstOrNull { !it.isNullOrBlank() }
            ?.trim()
            ?: routeCodeToLabel(code)
    return TransportRouteOption(
        code = code,
        label = label,
        internalRouteId = internalRouteId,
        trattaDescription = trattaDescription,
        companyDescription = companyDescription,
        routeDescription = navettaDescription,
        selectionFormFields =
            inputs
                .mapNotNull { (name, value) ->
                    val normalizedName = name.trim()
                    val normalizedValue = value.trim()
                    if (normalizedName.isBlank() || normalizedValue.isBlank()) {
                        null
                    } else {
                        normalizedName to normalizedValue
                    }
                }
                .toMap(),
    )
}

private fun RemoteUniBackendServiceEngine.extractTransportRouteMenuLabel(
    html: String,
    internalRouteId: String?,
): String? {
    val normalizedId = internalRouteId?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return Regex(
        "(?is)<a\\b[^>]*onclick\\s*=\\s*['\"][^'\"]*chiamaAbbonamenti\\s*\\(\\s*${Regex.escape(normalizedId)}\\s*\\)[^'\"]*['\"][^>]*>(.*?)</a>"
    )
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let(::decodeTransportHtmlText)
        ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractTransportInputValue(
    html: String,
    vararg names: String,
): String? {
    if (names.isEmpty()) {
        return null
    }
    val normalizedNames = names.map { it.trim().lowercase() }.toSet()
    val inputTags = Regex("(?is)<input\\b[^>]*>")
    inputTags.findAll(html).forEach { match ->
        val tag = match.value
        val name =
            extractHtmlAttributeValue(tag, "name")?.trim()?.lowercase()
                ?: return@forEach
        if (name !in normalizedNames) {
            return@forEach
        }
        val value =
            extractHtmlAttributeValue(tag, "value")
                ?.let(::decodeTransportHtmlText)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        if (value != null) {
            return value
        }
    }
    return null
}

private fun RemoteUniBackendServiceEngine.extractTransportInputMap(html: String): Map<String, String> {
    val values = linkedMapOf<String, String>()
    val inputTags = Regex("(?is)<input\\b[^>]*>")
    inputTags.findAll(html).forEach { match ->
        val tag = match.value
        val name =
            extractHtmlAttributeValue(tag, "name")
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }
                ?: return@forEach
        val value =
            extractHtmlAttributeValue(tag, "value")
                ?.let(::decodeTransportHtmlText)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return@forEach
        if (!values.containsKey(name)) {
            values[name] = value
        }
    }
    return values
}

internal fun RemoteUniBackendServiceEngine.extractTransportLinkedUrl(
    html: String,
    scriptName: String,
): String? {
    val escapedScriptName = Regex.escape(scriptName.trim())
    val pattern =
        Regex(
            "(?is)(?:href|location(?:\\.href)?)\\s*=\\s*[\"']([^\"']*$escapedScriptName(?:\\?[^\"']*)?)[\"']"
        )
    return pattern.findAll(html)
        .mapNotNull { match ->
            match.groupValues
                .getOrNull(1)
                ?.let(::decodeTransportHtmlText)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }
        .map { rawUrl ->
            if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                rawUrl
            } else {
                "${ApiConfig.transportBase}/${rawUrl.trimStart('/')}"
            }
        }
        .firstOrNull()
}

private fun RemoteUniBackendServiceEngine.extractHtmlAttributeValue(
    source: String,
    attributeName: String,
): String? {
    val escapedName = Regex.escape(attributeName)
    val pattern =
        Regex("(?is)\\b$escapedName\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
    val match = pattern.find(source) ?: return null
    return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
        ?: match.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.normalizeTransportRouteCodeCandidate(raw: String?): String? {
    val candidate =
        raw
            ?.let(::decodeTransportHtmlText)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val normalized = candidate.lowercase()
    if (normalized == "0" ||
        normalized == "#" ||
        normalized == "seleziona" ||
        normalized == "select"
    ) {
        return null
    }
    if (candidate.contains(" ")) {
        return null
    }
    if (candidate.all { it.isDigit() }) {
        return null
    }
    if (!candidate.any { it.isLetter() }) {
        return null
    }
    val hasStructuralSeparator =
        candidate.contains("/") || candidate.contains("-") || candidate.contains("_")
    return candidate.takeIf { hasStructuralSeparator }
}

private fun RemoteUniBackendServiceEngine.decodeTransportHtmlText(raw: String): String {
    return raw.replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&#x27;", "'", ignoreCase = true)
        .replace(Regex("\\s+"), " ")
        .trim()
}

private suspend fun RemoteUniBackendServiceEngine.submitTransportDeleteGet(
    endpoint: String,
    sessionCookie: String,
    bookingId: String,
): TransportHttpResponse {
    val url =
        URLBuilder(endpoint)
            .apply {
                parameters.append("id", bookingId)
                parameters.append("idpren", bookingId)
                parameters.append("idprenotazione", bookingId)
                parameters.append("azione", "elimina")
            }
            .buildString()
    val requestUrl = transportFormUrl(url)
    val referer = transportFormUrl(ApiConfig.transportBookingsPageEndpoint)
    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header("Referer", referer)
        }
    return TransportHttpResponse(
        statusCode = response.status.value,
        body = response.bodyAsText(),
    )
}

private suspend fun RemoteUniBackendServiceEngine.submitTransportDirectGet(
    url: String,
    sessionCookie: String,
): TransportHttpResponse {
    val requestUrl = transportFormUrl(url)
    val referer = transportFormUrl(ApiConfig.transportBookingsPageEndpoint)
    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header("Referer", referer)
        }
    return TransportHttpResponse(
        statusCode = response.status.value,
        body = response.bodyAsText(),
    )
}

internal fun RemoteUniBackendServiceEngine.parseTransportOperationResponse(
    statusCode: Int,
    responseBody: String,
    successFallback: String,
    errorFallback: String,
    requireSuccessEvidence: Boolean = false,
): Result<String> {
    if (statusCode !in 200..399) {
        return Result.failure(
            IllegalStateException("$errorFallback (HTTP $statusCode).")
        )
    }

    val payload = parseJson(responseBody)
    val root = payload as? JsonObject
    val explicitSuccess =
        root?.firstBoolean("success", "ok")
            ?: root?.firstString("esito", "status", "result", "outcome")
                ?.trim()
                ?.lowercase()
                ?.let { status ->
                    when (status) {
                        "success", "ok", "1", "true", "200" -> true
                        "error",
                        "errore",
                        "ko",
                        "0",
                        "false",
                        "fail",
                        "failed" -> false

                        else -> null
                    }
                }

    val errorMessage = extractTransportOperationError(payload, responseBody)
    if (explicitSuccess == false || (errorMessage != null && explicitSuccess != true)) {
        return Result.failure(IllegalStateException(errorMessage ?: errorFallback))
    }

    val message = extractTransportOperationMessage(payload, responseBody)
    if (message == null && requireSuccessEvidence && explicitSuccess != true) {
        return Result.failure(IllegalStateException(errorFallback))
    }
    return Result.success(message ?: successFallback)
}

private fun RemoteUniBackendServiceEngine.extractTransportOperationMessage(
    payload: JsonElement?,
    responseBody: String,
): String? {
    val root = payload as? JsonObject
    val directMessage =
        root?.firstString("messaggio", "message", "detail", "descrizione")
            ?.trim()
            ?.takeIf { it.isNotBlank() && !containsTransportErrorTerm(it) }
    if (directMessage != null) {
        return directMessage
    }

    val htmlText = normalizeTransportHtmlText(responseBody)
    if (htmlText.isBlank()) {
        return null
    }
    val successMatch =
        Regex(
            "(?i)prenotazione\\s+(effettuata|inserita|creata|eliminata|cancellata)[^\\n\\r.!?]*"
        )
            .find(htmlText)
            ?.value
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    if (successMatch != null) {
        return successMatch
    }
    if (!containsTransportErrorTerm(htmlText) && htmlText.length <= 120) {
        return htmlText
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.extractTransportOperationError(
    payload: JsonElement?,
    responseBody: String,
): String? {
    val root = payload as? JsonObject
    val directError =
        root?.firstString("errore", "error", "errors", "exception", "detail")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    if (directError != null) {
        return directError
    }

    val explicitMessage =
        root?.firstString("messaggio", "message", "description", "descrizione")
            ?.trim()
            ?.takeIf { it.isNotBlank() && containsTransportErrorTerm(it) }
    if (explicitMessage != null) {
        return explicitMessage
    }

    val rawLower = responseBody.lowercase()
    if ("sessione errata o scaduta" in rawLower) {
        return backendString(Res.string.backend_transport_session_expired_retry)
    }
    if ("name=\"username\"" in rawLower && "name=\"password\"" in rawLower) {
        return backendString(Res.string.backend_transport_session_expired_login_again)
    }

    val htmlText = normalizeTransportHtmlText(responseBody)
    if (htmlText.isBlank()) {
        return null
    }
    return if (containsTransportErrorTerm(htmlText)) {
        htmlText.take(220)
    } else {
        null
    }
}

internal fun RemoteUniBackendServiceEngine.normalizeTransportHtmlText(raw: String): String {
    return raw.replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
        .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace(Regex("\\s+"), " ")
        .trim()
}

internal fun RemoteUniBackendServiceEngine.summarizeTransportHtmlForLog(raw: String): String {
    val normalized = normalizeTransportHtmlText(raw)
    return normalized.take(220).ifBlank { "-" }
}

internal fun RemoteUniBackendServiceEngine.ensureTransportBookingBodyAccepted(
    stepName: String,
    responseBody: String,
) {
    val errorMessage = extractTransportOperationError(payload = null, responseBody = responseBody)
    if (errorMessage == null) {
        return
    }
    val error = IllegalStateException(errorMessage)
    AppLog.e(
        "TransportBookingRemote",
        "transport booking step body rejected",
        mapOf(
            "step" to stepName,
            "summary" to summarizeTransportHtmlForLog(responseBody),
        ),
        error = error,
    )
    throw error
}

internal fun RemoteUniBackendServiceEngine.ensureTransportBookingStepAccepted(
    stepName: String,
    response: TransportHttpResponse,
) {
    if (response.statusCode !in 200..399) {
        val error =
            IllegalStateException(
                backendString(Res.string.backend_transport_booking_error_http, response.statusCode)
            )
        AppLog.e(
            "TransportBookingRemote",
            "transport booking step failed",
            mapOf(
                "step" to stepName,
                "statusCode" to response.statusCode,
                "summary" to summarizeTransportHtmlForLog(response.body),
            ),
            error = error,
        )
        throw error
    }
    ensureTransportBookingBodyAccepted(stepName = stepName, responseBody = response.body)
}

private fun RemoteUniBackendServiceEngine.containsTransportErrorTerm(text: String): Boolean {
    val normalized = text.trim().lowercase()
    if (normalized.isBlank()) {
        return false
    }
    return listOf(
        "errore",
        "error",
        "impossibile",
        "fallit",
        "non disponibile",
        "non consent",
        "invalid",
        "scadut",
        "riprova",
    )
        .any { marker -> marker in normalized }
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportRouteOptions(
    sessionCookie: String
): List<TransportRouteOption> {
    val htmlPages = loadTransportDiscoveryHtmlPages(sessionCookie)
    return htmlPages
        .flatMap { html -> parseTransportRouteOptionsFromHtml(html) }
        .distinctBy { it.code }
}

internal fun RemoteUniBackendServiceEngine.parseTransportBookings(payload: JsonElement?): List<TransportBooking> {
    if (payload == null) {
        return emptyList()
    }

    val explicitRows =
        when (payload) {
            is JsonArray -> payload.mapNotNull { it as? JsonObject }
            is JsonObject -> {
                val rows = payload["rows"] as? JsonArray
                when {
                    rows != null ->
                        rows.mapNotNull { it as? JsonObject }

                    payload["idpren"] != null -> listOf(payload)
                    else -> emptyList()
                }
            }

            else -> emptyList()
        }

    val candidateRows =
        (explicitRows + extractObjectsDeep(payload))
            .filter { row ->
                !row.firstString("idpren", "idPren", "idprenotazione")
                    .isNullOrBlank()
            }
            .distinctBy { row ->
                row.firstString("idpren", "idPren", "idprenotazione")
                    ?.trim()
                    .orEmpty()
            }

    return candidateRows
        .mapNotNull { row ->
            val id =
                row.firstString("idpren", "idPren", "idprenotazione")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
            val routeCode =
                row.firstString("codicecorsa", "routeCode")
                    ?.trim()
                    .orEmpty()
            val typeCode = row.firstString("tipo")?.trim()
            val ar = row.firstString("AR", "direzione")?.trim()
            val isReturn =
                typeCode == "2" || ar.equals("ritorno", ignoreCase = true)
            val direction = ar ?: if (isReturn) "Ritorno" else "Andata"
            val date = row.firstString("dataf", "date")?.trim().orEmpty()
            val deleteUrl = extractTransportDeleteActionUrl(row, id)
            if (!deleteUrl.isNullOrBlank()) {
                transportDeleteUrlByBookingId[id] = deleteUrl
            }
            val ticketUrl =
                extractTransportTicketUrl(row, id)
                    ?: "${ApiConfig.transportTicketEndpoint}?id=$id"
            val ticketId =
                extractTransportTicketId(ticketUrl)
            val number =
                ticketId
                    ?: row.firstString(
                        "numero",
                        "number",
                        "npren",
                        "numpren",
                        "numPren",
                        "numeroPrenotazione",
                        "codice",
                        "codiceprenotazione",
                        "codicePrenotazione",
                        "bookingNumber",
                        "idpren",
                        "idPren",
                        "idprenotazione",
                    )
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: id
            TransportBooking(
                id = id,
                number = number,
                routeCode = routeCode,
                date = date,
                direction = direction,
                isReturn = isReturn,
                ticketUrl = ticketUrl,
            )
        }
        .sortedWith(
            compareByDescending<TransportBooking> {
                parseTransportDateSortKey(it.date)
            }
                .thenByDescending { it.isReturn }
                .thenByDescending { it.number.toLongOrNull() ?: 0L }
        )
}

private fun RemoteUniBackendServiceEngine.extractTransportTicketUrl(
    row: JsonObject,
    bookingId: String
): String? {
    val links = extractTransportLinks(row)
    val byTicketPath =
        links.firstOrNull { link ->
            val normalized = link.lowercase()
            "vis_prenot.php" in normalized &&
                    (normalized.contains("id=$bookingId") ||
                            normalized.contains("idpren=$bookingId") ||
                            normalized.contains("idprenotazione=$bookingId"))
        }
    if (!byTicketPath.isNullOrBlank()) {
        return byTicketPath
    }
    return links.firstOrNull { link ->
        val normalized = link.lowercase()
        normalized.contains("vis_prenot.php") &&
                !Regex("(?i)(?:[?&]|^)(?:id|idpren|idprenotazione)=")
                    .containsMatchIn(normalized)
    }
}

internal fun String.transportRouteLookupKey(): String = trim().lowercase()

private fun extractTransportTicketId(ticketUrl: String): String? {
    return Regex("""(?:[?&]|^)(?:id|idpren|idprenotazione)=([^&#]+)""", RegexOption.IGNORE_CASE)
        .find(ticketUrl.trim())
        ?.groupValues
        ?.getOrNull(1)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractTransportDeleteActionUrl(
    row: JsonObject,
    bookingId: String
): String? {
    val deleteMarkers =
        listOf(
            "elimina",
            "cancella",
            "delete",
            "rimuovi",
            "annulla",
            "op=del",
            "azione=elimina",
            "action=delete",
        )
    return extractTransportLinks(row).firstOrNull { link ->
        val normalized = link.lowercase()
        !("vis_prenot.php" in normalized) &&
                ("id=$bookingId" in normalized ||
                        "idpren=$bookingId" in normalized ||
                        "idprenotazione=$bookingId" in normalized ||
                        "id%3d$bookingId" in normalized ||
                        "idpren%3d$bookingId" in normalized) &&
                deleteMarkers.any { marker -> marker in normalized }
    }
        ?: extractTransportCancelFromOnclick(row = row, bookingId = bookingId)
}

private fun RemoteUniBackendServiceEngine.extractTransportCancelFromOnclick(
    row: JsonObject,
    bookingId: String,
): String? {
    val rowText =
        row.values.joinToString(" ") { value ->
            (value as? JsonPrimitive)?.content.orEmpty()
        }
    val hasCancelCall =
        Regex(
            "(?i)onclick\\s*=\\s*['\"][^'\"]*canc\\s*\\(\\s*${Regex.escape(bookingId)}\\s*\\)"
        )
            .containsMatchIn(rowText) ||
                Regex("(?i)\\bcanc\\s*\\(\\s*${Regex.escape(bookingId)}\\s*\\)")
                    .containsMatchIn(rowText)
    if (!hasCancelCall) {
        return null
    }
    return "${ApiConfig.transportCancelBookingEndpoint}?id=$bookingId"
}

private fun RemoteUniBackendServiceEngine.extractTransportLinks(row: JsonObject): List<String> {
    val hrefRegex = Regex("(?i)href\\s*=\\s*[\"']([^\"'#]+)[\"']")
    val rawValues =
        row.values.mapNotNull { element ->
            (element as? JsonPrimitive)?.content?.trim()?.takeIf {
                it.isNotBlank()
            }
        }

    return rawValues
        .flatMap { raw ->
            val decoded = raw.replace("&amp;", "&", ignoreCase = true).trim()
            val hrefMatches =
                hrefRegex
                    .findAll(decoded)
                    .map { it.groupValues[1] }
                    .toList()
            val directCandidate =
                normalizeTransportActionUrl(decoded)?.let { listOf(it) }
                    ?: emptyList()
            (hrefMatches + directCandidate).mapNotNull { candidate ->
                normalizeTransportActionUrl(candidate)
            }
        }
        .distinct()
}

private fun RemoteUniBackendServiceEngine.normalizeTransportActionUrl(raw: String): String? {
    val candidate = raw.trim()
    if (candidate.isBlank()) {
        return null
    }
    if (candidate.startsWith("javascript:", ignoreCase = true)) {
        return null
    }
    if (candidate.startsWith("#")) {
        return null
    }
    val withoutQuotes = candidate.trim('\"', '\'')
    if (withoutQuotes.contains('<') ||
        withoutQuotes.contains('>') ||
        withoutQuotes.any { it.isWhitespace() }
    ) {
        return null
    }
    return when {
        withoutQuotes.startsWith("http://", ignoreCase = true) ||
                withoutQuotes.startsWith("https://", ignoreCase = true) -> {
            withoutQuotes
        }

        withoutQuotes.startsWith("/") -> "${ApiConfig.transportBase}$withoutQuotes"
        withoutQuotes.contains(".php", ignoreCase = true) ||
                withoutQuotes.contains("id=", ignoreCase = true) ||
                withoutQuotes.contains("idpren", ignoreCase = true) -> {
            "${ApiConfig.transportBase}/${withoutQuotes.trimStart('/')}"
        }

        else -> null
    }
}

internal fun RemoteUniBackendServiceEngine.buildTransportConfirmationPayloadFromHtml(
    html: String,
    fallbackBasePayload: Map<String, String>,
    routeCode: String,
): Map<String, String>? {
    val hasConfirmationForm =
        Regex("(?is)<form[^>]+action\\s*=\\s*['\"][^'\"]*prenotazioni\\.php")
            .containsMatchIn(html)
    if (!hasConfirmationForm) {
        return null
    }
    val merged = linkedMapOf<String, String>()
    merged.putAll(fallbackBasePayload)

    extractTransportInputValue(html, "matr", "matricola", "mat_id")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["matr"] = it }
    extractTransportInputValue(html, "username", "user", "utente")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["username"] = it }
    extractTransportInputValue(html, "sid", "sessionid", "session_id")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["sid"] = it }
    extractTransportInputValue(html, "iid", "id_tratta", "idcorsa")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["iid"] = it }
    extractTransportInputValue(html, "tratta_des", "tratta")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["tratta_des"] = it }
    extractTransportInputValue(html, "ditta", "company")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["ditta"] = it }
    extractTransportInputValue(html, "navetta_des", "navetta", "route")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["navetta_des"] = it }
    extractTransportInputValue(html, "codicecorsa", "routeCode")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["codicecorsa"] = it }

    if (merged["codicecorsa"].isNullOrBlank()) {
        merged["codicecorsa"] = routeCode
    }
    merged["ok"] = "1"
    return merged
}

private fun RemoteUniBackendServiceEngine.parseTransportDateSortKey(raw: String): Long {
    val cleaned = raw.substringAfter(',').trim().ifBlank { raw.trim() }
    val match =
        Regex("(\\d{2})/(\\d{2})/(\\d{4})").find(cleaned) ?: return Long.MIN_VALUE
    val day = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return Long.MIN_VALUE
    val month = match.groupValues.getOrNull(2)?.toLongOrNull() ?: return Long.MIN_VALUE
    val year = match.groupValues.getOrNull(3)?.toLongOrNull() ?: return Long.MIN_VALUE
    return (year * 100 + month) * 100 + day
}

internal fun RemoteUniBackendServiceEngine.containsTransportTargetBooking(
    bookings: List<TransportBooking>,
    routeCode: String,
    dateVariants: TransportDateVariants,
    direction: String,
): Boolean {
    val normalizedRoute = routeCode.trim()
    val normalizedPrimaryDate = dateVariants.primary.trim()
    val normalizedAlternateDate = dateVariants.alternate.trim()
    val requiredDirections =
        when (direction.trim()) {
            "2" -> setOf(true)
            "3" -> setOf(false, true)
            else -> setOf(false)
        }
    val foundDirections = mutableSetOf<Boolean>()
    bookings.forEach { booking ->
        val bookingRoute = booking.routeCode.trim()
        val routeMatches =
            bookingRoute.isBlank() ||
                    bookingRoute.equals(normalizedRoute, ignoreCase = true)
        if (!routeMatches) {
            return@forEach
        }
        val bookingDateRaw = booking.date.trim()
        val bookingDateToken = extractTransportDateToken(bookingDateRaw)
        val dateMatches =
            bookingDateRaw.contains(normalizedPrimaryDate) ||
                    bookingDateRaw.contains(normalizedAlternateDate) ||
                    bookingDateToken == normalizedPrimaryDate ||
                    bookingDateToken == normalizedAlternateDate
        if (!dateMatches) {
            return@forEach
        }
        val bookingIsReturn =
            booking.isReturn ||
                    booking.direction.trim() == "2" ||
                    booking.direction.contains("ritorno", ignoreCase = true)
        if (bookingIsReturn in requiredDirections) {
            foundDirections += bookingIsReturn
        }
    }
    return requiredDirections.all { it in foundDirections }
}

private fun RemoteUniBackendServiceEngine.extractTransportDateToken(raw: String): String? {
    val normalized = raw.trim()
    if (normalized.isBlank()) {
        return null
    }
    Regex("\\d{2}/\\d{2}/\\d{4}").find(normalized)?.let {
        return it.value
    }
    Regex("\\d{4}-\\d{2}-\\d{2}").find(normalized)?.let {
        return it.value
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.routeCodeToLabel(routeCode: String): String {
    val trimmed = routeCode.trim()
    val firstDashIndex = trimmed.indexOf('-')
    val cleaned =
        if (firstDashIndex > 2 &&
            trimmed.drop(firstDashIndex + 1).any { it == '/' || it == '_' || it == '-' }
        ) {
            trimmed.substring(firstDashIndex + 1)
        } else {
            trimmed.removePrefix("unimol-")
        }
    if (cleaned.isBlank()) {
        return "Navetta Unimol"
    }
    val tokens = cleaned.split("/", "-", "_").filter { it.isNotBlank() }
    if (tokens.isEmpty()) {
        return "Navetta Unimol"
    }
    val from = expandRouteToken(tokens.first())
    val to = tokens.getOrNull(1)?.let(::expandRouteToken)
    return if (to != null) "$from/$to A/R" else "$from A/R"
}

private fun RemoteUniBackendServiceEngine.expandRouteToken(raw: String): String {
    return when (raw.trim().uppercase()) {
        "CB" -> "Campobasso"
        "PE" -> "Pesche"
        "IS" -> "Isernia"
        "TE" -> "Termoli"
        else -> raw.trim().replaceFirstChar { it.uppercaseChar() }
    }
}
