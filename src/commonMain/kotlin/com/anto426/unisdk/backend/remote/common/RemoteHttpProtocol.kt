package com.anto426.unisdk.backend.remote.common

import com.anto426.unisdk.backend.remote.profile.updateDeviceInfoIfNeeded
import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.remote.professor.*
import com.anto426.unisdk.backend.remote.legacy.*
import com.anto426.unisdk.backend.remote.moodle.*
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

private const val CINECA_REQUEST_MAX_ATTEMPTS = 2
private const val CINECA_REQUEST_RETRY_DELAY_MILLIS = 350L

internal suspend fun RemoteUniBackendServiceEngine.getPublicJson(url: String): JsonElement? {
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

internal suspend fun RemoteUniBackendServiceEngine.postJson(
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

internal suspend fun RemoteUniBackendServiceEngine.putJson(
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

internal suspend fun RemoteUniBackendServiceEngine.getSyncJson(
    user: BackendUser,
    serviceId: Int,
    params: JsonElement = JsonNull,
): JsonElement? {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val token =
        user.token ?: throw IllegalStateException("Token mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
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

    val response = postJson(ApiConfig.syncServiceEndpoint, payload)
    if (response.statusCode !in 200..299) {
        val message =
            extractErrorMessage(response.payload)
                ?: backendString(Res.string.backend_sync_error, response.statusCode)
        throw IllegalStateException(message)
    }
    return response.payload
}

internal suspend fun RemoteUniBackendServiceEngine.getCinecaJson(
    endpointTemplate: String,
    user: BackendUser,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val username =
        user.cinecaUsername?.trim()?.takeIf { it.isNotBlank() }
            ?: user.username
            ?: throw IllegalStateException("Username mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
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
    if (statusCode !in 200..299) {
        val message =
            extractErrorMessage(payload)
                ?: backendString(Res.string.backend_update_cineca_error, statusCode)
        throw IllegalStateException(message)
    }
    return payload
}

private suspend fun RemoteUniBackendServiceEngine.requestCinecaJsonWithRetry(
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

    throw IllegalStateException("Richiesta CINECA non riuscita.")
}

private fun isTransientCinecaFailure(error: Throwable): Boolean {
    if (error is HttpRequestTimeoutException) {
        return true
    }
    val message = error.message?.trim()?.lowercase().orEmpty()
    if (message.isBlank()) {
        return false
    }
    return message.contains("timeout") ||
            message.contains("temporarily unavailable") ||
            message.contains("connection reset") ||
            message.contains("failed to connect")
}

internal suspend fun RemoteUniBackendServiceEngine.getSurveyProxyJson(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    runCatching { updateDeviceInfoIfNeeded(user) }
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
    if (response.status.value !in 200..299) {
        val message =
            extractErrorMessage(payload)
                ?: backendString(Res.string.backend_update_survey_proxy_error, response.status.value)
        throw IllegalStateException(message)
    }
    return payload
}

internal suspend fun RemoteUniBackendServiceEngine.putSurveyProxyJson(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String>,
    payload: JsonObject,
): HttpJsonResponse {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    return putJson(endpoint, payload, headers = buildSurveyProxyHeaders(user))
}

private fun RemoteUniBackendServiceEngine.buildSurveyProxyHeaders(user: BackendUser): Map<String, String> {
    val username =
        user.username?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Username mancante nella sessione.")
    val password =
        user.password?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val basic =
        "Basic ${Base64.encode("$username:$password".encodeToByteArray())}"
    return mapOf(HttpHeaders.Authorization to basic)
}
