package com.anto426.unisdk.internal.network

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.transport.TransportBooking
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

private const val CINECA_REQUEST_MAX_ATTEMPTS = 2
private const val CINECA_REQUEST_RETRY_DELAY_MILLIS = 350L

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

internal suspend fun UniBackendEngine.postJson(
    url: String,
    payload: JsonObject
): HttpJsonResponse {
    val response =
        client.post(url) {
            header(
                HttpHeaders.ContentType,
                ContentType.Application.Json.toString()
            )
            setBody(payload.toString())
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

internal suspend fun UniBackendEngine.putJson(
    url: String,
    payload: JsonObject,
    headers: Map<String, String> = emptyMap(),
): HttpJsonResponse {
    val response =
        client.put(url) {
            header(
                HttpHeaders.ContentType,
                ContentType.Application.Json.toString()
            )
            headers.forEach { (key, value) -> header(key, value) }
            setBody(payload.toString())
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

internal suspend fun UniBackendEngine.getSyncJson(
    user: BackendUser,
    serviceId: Int,
    params: JsonElement = JsonNull,
): JsonElement? {
    val token =
        user.token ?: throw UniSdkException(UniSdkErrorCode.TOKEN_MISSING.value)
    val password =
        user.password
            ?: throw UniSdkException(UniSdkErrorCode.PASSWORD_MISSING.value)
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uuid"
    val payload = buildJsonObject {
        put("token", token)
        put("uuid", deviceUid)
        put("id_servizio", serviceId)
        put("pass", password)
        put("params", params)
    }

    val startedAt = currentEpochMillis()
    val response = postJson(ApiConfig.syncServiceEndpoint, payload)
    val elapsedMs = currentEpochMillis() - startedAt
    val failure = response.backendFailure(UniSdkErrorCode.SYNC_ERROR)
    if (failure != null) {
        val root = response.payload as? JsonObject
        AppLog.w(
            "SyncApi",
            "sync request failed",
            mapOf(
                "serviceId" to serviceId,
                "status" to response.statusCode,
                "errorCode" to failure.errorCode.name,
                "codice" to root?.firstString("codice", "code"),
                "err" to root?.firstString("error", "errorCode", "esito"),
                "elapsedMs" to elapsedMs,
            ),
        )
        throw failure
    }
    if (response.payload == null || response.payload == JsonNull) {
        AppLog.w(
            "SyncApi",
            "sync response null",
            mapOf("serviceId" to serviceId, "status" to response.statusCode, "elapsedMs" to elapsedMs),
        )
        throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
    }
    if (elapsedMs > 2_500L) {
        AppLog.i(
            "SyncApi",
            "sync request slow",
            mapOf("serviceId" to serviceId, "status" to response.statusCode, "elapsedMs" to elapsedMs),
        )
    }
    return response.payload
}

internal suspend fun UniBackendEngine.getCinecaJson(
    endpointTemplate: String,
    user: BackendUser,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    val username =
        user.cinecaUsername?.trim()?.takeIf { it.isNotBlank() }
            ?: user.username
            ?: throw UniSdkException(UniSdkErrorCode.USERNAME_MISSING.value)
    val password =
        user.password
            ?: throw UniSdkException(UniSdkErrorCode.PASSWORD_MISSING.value)
    val basic =
        "Basic ${Base64.encode("$username:$password".encodeToByteArray())}"
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    val url =
        URLBuilder(endpoint)
            .apply {
                queryParams.forEach { (key, value) ->
                    if (!value.isNullOrBlank()) {
                        parameters.append(key, value)
                    }
                }
            }
            .buildString()

    val (statusCode, payload) = requestCinecaJsonWithRetry(url = url, basic = basic)
    HttpJsonResponse(statusCode, payload).requireBackendSuccess(
        UniSdkErrorCode.UPDATE_CINECA_ERROR, UniSdkErrorCode.PASSWORD_INVALID, UniSdkErrorCode.CINECA_UNAVAILABLE,
    )
    return payload
}

private suspend fun UniBackendEngine.requestCinecaJsonWithRetry(
    url: String,
    basic: String,
): Pair<Int, JsonElement?> {
    var attempt = 0
    while (attempt < CINECA_REQUEST_MAX_ATTEMPTS) {
        try {
            val response =
                client.get(url) {
                    header(HttpHeaders.Accept, "application/json")
                    header(HttpHeaders.Authorization, basic)
                    header("X-Esse3-permit-invalid-jsessionid", "true")
                }
            val statusCode = response.status.value
            val payload = parseJson(response.bodyAsText())

            val hasRetry = attempt + 1 < CINECA_REQUEST_MAX_ATTEMPTS
            if (statusCode in 500..599 && hasRetry) {
                attempt += 1
                delay(CINECA_REQUEST_RETRY_DELAY_MILLIS * attempt)
                continue
            }
            return statusCode to payload
        } catch (error: Throwable) {
            val hasRetry = attempt + 1 < CINECA_REQUEST_MAX_ATTEMPTS
            if (!isTransientCinecaFailure(error) || !hasRetry) {
                throw error
            }
            attempt += 1
            delay(CINECA_REQUEST_RETRY_DELAY_MILLIS * attempt)
        }
    }

    throw UniSdkException(UniSdkErrorCode.CINECA_REQUEST_FAILED.value)
}

private fun isTransientCinecaFailure(error: Throwable): Boolean =
    error is HttpRequestTimeoutException ||
        error is io.ktor.client.network.sockets.ConnectTimeoutException ||
        error is io.ktor.client.network.sockets.SocketTimeoutException ||
        error is kotlinx.io.IOException


internal suspend fun UniBackendEngine.getSurveyProxyJson(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    val url =
        URLBuilder(endpoint)
            .apply {
                queryParams.forEach { (key, value) ->
                    if (!value.isNullOrBlank()) {
                        parameters.append(key, value)
                    }
                }
            }
            .buildString()

    val response =
        client.get(url) {
            header(HttpHeaders.Accept, "application/json")
            buildSurveyProxyHeaders(user).forEach { (k, v) -> header(k, v) }
        }

    val body = response.bodyAsText()
    val payload = parseJson(body)
    HttpJsonResponse(response.status.value, payload).requireBackendSuccess(
        UniSdkErrorCode.UPDATE_SURVEY_PROXY_ERROR, UniSdkErrorCode.PASSWORD_INVALID, UniSdkErrorCode.SERVICE_UNAVAILABLE,
    )
    return payload
}

internal suspend fun UniBackendEngine.putSurveyProxyJson(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String>,
    payload: JsonObject,
): HttpJsonResponse {
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    return putJson(endpoint, payload, headers = buildSurveyProxyHeaders(user)).also {
        it.backendFailure(UniSdkErrorCode.SURVEY_REQUEST_FAILED, UniSdkErrorCode.PASSWORD_INVALID, UniSdkErrorCode.SERVICE_UNAVAILABLE)
            ?.let { error -> throw error }
    }
}

private fun UniBackendEngine.buildSurveyProxyHeaders(user: BackendUser): Map<String, String> {
    val username =
        user.username?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(UniSdkErrorCode.USERNAME_MISSING.value)
    val password =
        user.password?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(UniSdkErrorCode.PASSWORD_MISSING.value)
    val basic =
        "Basic ${Base64.encode("$username:$password".encodeToByteArray())}"
    return mapOf(HttpHeaders.Authorization to basic)
}
