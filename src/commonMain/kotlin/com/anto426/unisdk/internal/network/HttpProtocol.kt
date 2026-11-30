package com.anto426.unisdk.internal.network

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.UniBackendEngine.HttpJsonResponse
import com.anto426.unisdk.internal.logging.AppLog
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.renewSessionToken
import com.anto426.unisdk.internal.session.resolveActiveToken
import com.anto426.unisdk.platform.currentEpochMillis
import com.anto426.unisdk.platform.currentOsVersionLabel
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal fun resolveAppPlatformHeaderValue(): String {
    val osLabel = currentOsVersionLabel()?.trim().orEmpty()
    return if (osLabel.startsWith("ios", ignoreCase = true)) "ios" else "android"
}

private fun HttpRequestBuilder.applyUniMolV1Headers(bearerToken: String? = null) {
    header(HttpHeaders.Accept, ContentType.Application.Json.toString())
    header(ApiConfig.sessionProtocolHeader, ApiConfig.sessionProtocolVersion)
    header(ApiConfig.appVersionHeader, ApiConfig.protocolAppVersion)
    header(ApiConfig.appPlatformHeader, resolveAppPlatformHeaderValue())
    if (!bearerToken.isNullOrBlank()) {
        header(HttpHeaders.Authorization, "Bearer $bearerToken")
    }
}

internal suspend fun UniBackendEngine.getPublicJson(url: String): JsonElement? {
    val response =
        client.get(url) {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, "UniApp")
            header("X-GitHub-Api-Version", "2022-11-28")
        }

    if (response.status.value !in 200..299) {
        return null
    }
    return parseJson(response.bodyAsText())
}

/** Sends a JSON POST to a UniMol 4.0.0 `/api/v1` endpoint without Bearer token (e.g. registration, challenge, session renewal). */
internal suspend fun UniBackendEngine.postV1Public(
    url: String,
    payload: JsonObject = buildJsonObject {},
): HttpJsonResponse {
    val response =
        client.post(url) {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            applyUniMolV1Headers(bearerToken = null)
            setBody(payload.toString())
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

/** Sends a GET to a UniMol 4.0.0 `/api/v1` public endpoint (e.g. annoCorrente, versione). */
internal suspend fun UniBackendEngine.getV1Public(url: String): HttpJsonResponse {
    val response =
        client.get(url) {
            applyUniMolV1Headers(bearerToken = null)
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

/**
 * Sends an authenticated JSON POST to a UniMol 4.0.0 `/api/v1` endpoint.
 *
 * Per UniMol 4.0.0 wire protocol v2:
 * - `token` is stripped from the JSON body and sent as `Authorization: Bearer <token>`.
 * - Sends `X-Session-Protocol: 2`, `X-App-Version: 4.0.0`, `X-App-Platform`.
 * - Automatically handles HTTP 401 `TOKEN_EXPIRED` (`-14`) by renewing via `/sessione/rinnovaSessione`
 *   and retrying once with the fresh token.
 */
internal suspend fun UniBackendEngine.postV1Raw(
    url: String,
    user: BackendUser,
    payload: JsonObject = buildJsonObject {},
    allowTokenRenewal: Boolean = true,
): HttpJsonResponse {
    val cleanBody = if ("token" in payload) {
        JsonObject(payload.filterKeys { it != "token" })
    } else {
        payload
    }
    val initialToken = resolveActiveToken(user, allowProactiveRenewal = allowTokenRenewal)
    val firstResponse = executeV1AuthenticatedPost(url, initialToken, cleanBody)

    if (firstResponse.isAppUpdateRequired()) {
        throw UniSdkException(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED, httpStatus = firstResponse.statusCode)
    }

    if (!allowTokenRenewal) {
        return firstResponse
    }

    // Mirrors UniMol 4.1.1 CredentialsInterceptor.isStaleToken: if a parallel in-flight request
    // already rotated initialToken -> activeTokenOverride, the server responds 401 SESSION_INVALID
    // on initialToken. Retry once with the current renewed token instead of dropping the session.
    if (firstResponse.statusCode == 401 && isReplacedSessionToken(initialToken)) {
        val currentToken = activeTokenOverride?.takeIf { it.isNotBlank() && it != initialToken }
        if (currentToken != null) {
            AppLog.i(
                "ApiV1",
                "retrying request sent with replaced token",
                mapOf("url" to url.substringAfter(ApiConfig.apiV1Base)),
            )
            val staleRetry = executeV1AuthenticatedPost(url, currentToken, cleanBody)
            if (staleRetry.isAppUpdateRequired()) {
                throw UniSdkException(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED, httpStatus = staleRetry.statusCode)
            }
            return staleRetry
        }
    }

    if (!firstResponse.isTokenExpired()) {
        return firstResponse
    }

    AppLog.i("ApiV1", "token expired; renewing session", mapOf("url" to url.substringAfter(ApiConfig.apiV1Base)))
    val renewedToken = renewSessionToken(user = user, expiredToken = initialToken)
    val retryResponse = executeV1AuthenticatedPost(url, renewedToken, cleanBody)

    if (retryResponse.isAppUpdateRequired()) {
        throw UniSdkException(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED, httpStatus = retryResponse.statusCode)
    }
    if (retryResponse.isTokenExpired()) {
        throw UniSdkException(UniSdkErrorCode.SESSION_INVALID, httpStatus = retryResponse.statusCode)
    }
    return retryResponse
}

/** Sends an authenticated JSON POST using a raw Bearer token (e.g. revoking a ticket without a full session). */
internal suspend fun UniBackendEngine.postV1WithBearer(
    url: String,
    bearerToken: String,
    payload: JsonObject = buildJsonObject {},
): HttpJsonResponse {
    val cleanBody = if ("token" in payload) {
        JsonObject(payload.filterKeys { it != "token" })
    } else {
        payload
    }
    return executeV1AuthenticatedPost(url, bearerToken.trim(), cleanBody)
}

private suspend fun UniBackendEngine.executeV1AuthenticatedPost(
    url: String,
    bearerToken: String,
    bodyPayload: JsonObject,
): HttpJsonResponse {
    val response =
        client.post(url) {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            applyUniMolV1Headers(bearerToken = bearerToken)
            setBody(bodyPayload.toString())
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

/**
 * Sends an authenticated UniMol 4.0.0 `/api/v1` POST, checks backend error semantics,
 * and unwraps the required `{ "data": ... }` envelope.
 */
internal suspend fun UniBackendEngine.postV1Data(
    url: String,
    user: BackendUser,
    payload: JsonObject = buildJsonObject {},
    fallbackError: UniSdkErrorCode = UniSdkErrorCode.SYNC_ERROR,
    allowTokenRenewal: Boolean = true,
    allowPrimitiveData: Boolean = false,
    allowNullData: Boolean = false,
): JsonElement {
    val startedAt = currentEpochMillis()
    val response = postV1Raw(url, user, payload, allowTokenRenewal)
    val elapsedMs = currentEpochMillis() - startedAt

    val failure = response.backendFailure(fallbackError)
    if (failure != null) {
        val root = response.payload as? JsonObject
        AppLog.w(
            "ApiV1",
            "request failed",
            mapOf(
                "path" to url.substringAfter(ApiConfig.apiV1Base),
                "status" to response.statusCode,
                "errorCode" to failure.errorCode.name,
                "codice" to root?.firstString("codice", "code"),
                "err" to root?.firstString("error", "errorCode", "esito"),
                "elapsedMs" to elapsedMs,
            ),
        )
        throw failure
    }

    val unwrapped = try {
        unwrapV1DataEnvelope(
            response = response,
            fallbackError = fallbackError,
            allowPrimitiveData = allowPrimitiveData,
            allowNullData = allowNullData,
        )
    } catch (error: UniSdkException) {
        val root = response.payload as? JsonObject
        AppLog.w(
            "ApiV1",
            "invalid response envelope",
            mapOf(
                "path" to url.substringAfter(ApiConfig.apiV1Base),
                "status" to response.statusCode,
                "errorCode" to error.errorCode.name,
                "hasData" to (root != null && "data" in root),
                "dataType" to root?.get("data")?.let { it::class.simpleName },
                "elapsedMs" to elapsedMs,
            ),
        )
        throw error
    }

    if (elapsedMs > 2_500L) {
        AppLog.i(
            "ApiV1",
            "request slow",
            mapOf(
                "path" to url.substringAfter(ApiConfig.apiV1Base),
                "status" to response.statusCode,
                "elapsedMs" to elapsedMs,
            ),
        )
    }
    return unwrapped
}

/** Unwraps `{ "data": ... }` from a UniMol 4.0.0 `/api/v1` response and checks inner failure envelopes. */
internal fun UniBackendEngine.unwrapV1DataEnvelope(
    response: HttpJsonResponse,
    fallbackError: UniSdkErrorCode = UniSdkErrorCode.SYNC_ERROR,
    allowPrimitiveData: Boolean = false,
    allowNullData: Boolean = false,
): JsonElement {
    val root = response.payload as? JsonObject
        ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
    val data = root["data"]
        ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)

    if (data == JsonNull) {
        if (allowNullData) {
            return JsonNull
        }
        throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
    }

    if (allowPrimitiveData && data is JsonPrimitive) {
        return data
    }

    val decoded = if (data is JsonPrimitive && data.isString) {
        parseJson(data.content)
    } else {
        data
    }

    if (decoded == null || decoded == JsonNull || (!allowPrimitiveData && decoded is JsonPrimitive)) {
        throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
    }

    if (decoded is JsonObject) {
        HttpJsonResponse(200, decoded).backendFailure(fallbackError)?.let { throw it }
    }
    return decoded
}
