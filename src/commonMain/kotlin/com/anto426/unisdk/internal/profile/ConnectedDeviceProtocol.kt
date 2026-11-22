package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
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

private const val PUSH_BACKEND_LOG_TAG = "PushBackendSync"
private const val DEVICE_INFO_SYNC_DEBOUNCE_MILLIS = 1_500L
private var lastDeviceInfoSyncAttemptEpochMillis: Long = 0L
private var lastDeviceInfoSyncToken: String? = null

internal fun JsonObject.explicitCurrentDeviceVerdict(): Boolean? {
    firstBoolean(
        "locale",
        "isCurrentDevice",
        "isCurrent",
        "currentDevice",
        "current",
        "thisDevice",
        "attuale",
        "corrente",
    )?.let { return it }

    val status =
        firstString("sessionStatus", "deviceStatus", "stato")
            ?.trim()
            ?.lowercase()
    return when (status) {
        "current", "active-current", "corrente", "attuale" -> true
        else -> null
    }
}

internal fun JsonObject.isExplicitCurrentDevice(): Boolean =
    explicitCurrentDeviceVerdict() == true

internal fun UniBackendEngine.isLikelyConnectedDeviceObject(item: JsonObject): Boolean {
    val sessionToken = item.firstString(
        "token",
        "sessionToken",
        "session_token",
        "logoutToken",
        "device_id",
        "deviceId",
    )
    val deviceIdentity = item.firstString(
        "model",
        "modello",
        "os_version",
        "osVersion",
        "app_version",
        "appVersion",
        "verApp",
        "versioneApp",
        "platform",
        "manufacturer",
    )
    val sessionMetadata = item.firstString(
        "matricola",
        "serialCode",
        "ultimo_accesso",
        "lastLogin",
        "last_login",
        "virtual",
    )
    val hasCurrentMarker = item.keys.any {
        it in setOf(
            "locale",
            "isCurrentDevice",
            "isCurrent",
            "currentDevice",
            "current",
            "thisDevice",
            "attuale",
            "corrente",
            "sessionStatus",
            "deviceStatus",
            "stato",
        )
    }
    return sessionToken != null || deviceIdentity != null && (sessionMetadata != null || hasCurrentMarker)
}

internal fun UniBackendEngine.normalizeDeviceField(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value == "-" || value.equals("unknown", ignoreCase = true)) {
        return null
    }
    return if (value.equals("null", ignoreCase = true)) null else value
}

internal fun UniBackendEngine.todayIsoDate(): String {
    return kotlin.time.Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .date
        .toString()
}

internal suspend fun UniBackendEngine.updateDeviceInfoIfNeeded(user: BackendUser) {
    val token =
        user.token?.trim()?.takeIf { it.isNotBlank() }
            ?: run {
                AppLog.w(PUSH_BACKEND_LOG_TAG, "device info sync skipped (missing session token)")
                return
            }
    val now = currentEpochMillis()
    val elapsedSinceLastAttempt = now - lastDeviceInfoSyncAttemptEpochMillis
    if (lastDeviceInfoSyncToken == token && elapsedSinceLastAttempt in 0 until DEVICE_INFO_SYNC_DEBOUNCE_MILLIS) {
        AppLog.d(
            PUSH_BACKEND_LOG_TAG,
            "device info sync skipped (debounced)",
            mapOf("elapsedMillis" to elapsedSinceLastAttempt),
        )
        return
    }
    lastDeviceInfoSyncToken = token
    lastDeviceInfoSyncAttemptEpochMillis = now
    cachePushSessionToken(token)
    val appVersion =
        currentAppVersionName().trim().takeIf { it.isNotBlank() } ?: "app"
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uniapp-device"
    val rawModel =
        currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
            ?: "UniApp Device"
    val manufacturer =
        rawModel.substringBefore(' ').trim().takeIf { it.isNotBlank() && it != rawModel }
            ?: "Android"
    val model =
        rawModel.removePrefix(manufacturer).trim().ifBlank { rawModel }
    val osLabel =
        currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() } ?: "Android"
    val platform =
        if (osLabel.startsWith("ios", ignoreCase = true)) "ios" else "android"
    val notificationsToken =
        currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"
    AppLog.d(
        PUSH_BACKEND_LOG_TAG,
        "updating device info",
        mapOf(
            "platform" to platform,
            "appVersion" to appVersion,
            "notificationsToken" to AppLog.mask(notificationsToken),
        ),
    )

    val payload = buildJsonObject {
        put("token", token)
        put("uuid", deviceUid)
        put("platform", platform)
        put("osVersion", osLabel)
        put("model", model)
        put("manufacturer", manufacturer)
        put("isVirtual", false)
        put("appVersion", appVersion)
        put("cordovaVersion", appVersion)
        put("tokenNotifiche", notificationsToken)
    }

    val response = postJson(ApiConfig.updateDeviceInfoEndpoint, payload)
    if (response.statusCode !in 200..299) {
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "device info sync failed",
            mapOf("statusCode" to response.statusCode),
        )
        return
    }
    AppLog.i(
        PUSH_BACKEND_LOG_TAG,
        "device info sync completed",
        mapOf("statusCode" to response.statusCode),
    )
    if (notificationsToken != "virtual") {
        val tokenSynced =
            runCatching {
                updateNotificationsTokenIfNeeded(
                    sessionToken = token,
                    notificationsToken = notificationsToken,
                )
            }
                .onFailure { error ->
                    AppLog.e(
                        PUSH_BACKEND_LOG_TAG,
                        "notification token sync failed",
                        mapOf(
                            "sessionToken" to AppLog.mask(token),
                            "notificationsToken" to AppLog.mask(notificationsToken),
                        ),
                        error,
                    )
                }
                .getOrDefault(false)
        if (!tokenSynced) {
            AppLog.w(
                PUSH_BACKEND_LOG_TAG,
                "notification token sync not acknowledged",
                mapOf(
                    "sessionToken" to AppLog.mask(token),
                    "notificationsToken" to AppLog.mask(notificationsToken),
                ),
            )
        }
    } else {
        AppLog.d(PUSH_BACKEND_LOG_TAG, "notification token sync skipped (virtual token)")
    }
}

private suspend fun UniBackendEngine.updateNotificationsTokenIfNeeded(
    sessionToken: String,
    notificationsToken: String,
): Boolean {
    val cleanedSessionToken =
        sessionToken.trim().takeIf { it.isNotBlank() }
            ?: run {
                AppLog.w(PUSH_BACKEND_LOG_TAG, "notification token sync skipped (blank session token)")
                return false
            }
    val cleanedToken =
        notificationsToken.trim().takeIf { it.isNotBlank() }
            ?: run {
                AppLog.w(PUSH_BACKEND_LOG_TAG, "notification token sync skipped (blank token)")
                return false
            }
    val successfulEndpoints = mutableSetOf<String>()
    val attempts =
        buildPushNotificationTokenSyncAttempts(
            sessionToken = cleanedSessionToken,
            notificationsToken = cleanedToken,
        )
    attempts.forEachIndexed { index, attempt ->
        if (attempt.endpoint in successfulEndpoints) return@forEachIndexed
        AppLog.d(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync attempt",
            mapOf(
                "attempt" to (index + 1),
                "endpoint" to attempt.endpoint,
                "endpointLabel" to attempt.endpointLabel,
                "field" to attempt.payloadLabel,
                "notificationsToken" to AppLog.mask(cleanedToken),
            ),
        )
        val response =
            runCatching { postJson(attempt.endpoint, attempt.payload) }
                .onFailure { error ->
                    AppLog.e(
                        PUSH_BACKEND_LOG_TAG,
                        "notification token sync request failed",
                        mapOf(
                            "attempt" to (index + 1),
                            "endpoint" to attempt.endpoint,
                            "endpointLabel" to attempt.endpointLabel,
                            "field" to attempt.payloadLabel,
                        ),
                        error,
                    )
                }
                .getOrNull()
                ?: return@forEachIndexed
        if (response.statusCode in 200..299) {
            successfulEndpoints += attempt.endpoint
            AppLog.i(
                PUSH_BACKEND_LOG_TAG,
                "notification token sync succeeded",
                mapOf(
                    "attempt" to (index + 1),
                    "endpoint" to attempt.endpoint,
                    "endpointLabel" to attempt.endpointLabel,
                    "field" to attempt.payloadLabel,
                    "statusCode" to response.statusCode,
                ),
            )
            return@forEachIndexed
        }
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync rejected",
            mapOf(
                "attempt" to (index + 1),
                "endpoint" to attempt.endpoint,
                "endpointLabel" to attempt.endpointLabel,
                "field" to attempt.payloadLabel,
                "statusCode" to response.statusCode,
            ),
        )
    }
    if (successfulEndpoints.isEmpty()) {
        AppLog.w(PUSH_BACKEND_LOG_TAG, "notification token sync exhausted candidates")
        return false
    }
    val expectedEndpoints = attempts.map { it.endpoint }.distinct().size
    if (successfulEndpoints.size < expectedEndpoints) {
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync partially acknowledged",
            mapOf(
                "successfulEndpoints" to successfulEndpoints.size,
                "expectedEndpoints" to expectedEndpoints,
            ),
        )
    }
    return true
}

internal suspend fun UniBackendEngine.performSelfSessionDisconnect(sessionToken: String) {
    val cleanedToken = sessionToken.trim().takeIf { it.isNotBlank() } ?: return
    val payload = buildJsonObject {
        put("token", cleanedToken)
    }
    val response = postJson(ApiConfig.logoutInfoEndpoint, payload)
    AppLog.i(
        "ConnectedDevices",
        "self session disconnect response",
        mapOf(
            "status" to response.statusCode,
            "body" to response.rawBody?.take(120).orEmpty(),
        ),
    )
}

internal suspend fun UniBackendEngine.performDeviceDisconnect(
    user: BackendUser,
    targetToken: String
) {
    val localToken =
        user.token?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(backendString(Res.string.backend_token_session_not_available))
    val cleanedTarget = targetToken.trim()
    val password = user.password?.trim()?.takeIf { it.isNotBlank() }
    val isRemoteDeviceRevocation = cleanedTarget != localToken && password != null

    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }

    val payload = buildJsonObject {
        if (isRemoteDeviceRevocation) {
            put("token", localToken)
            put("device_id", cleanedTarget)
            put("pass", password)
            if (deviceUid != null) {
                put("uuid", deviceUid)
            }
        } else {
            put("token", cleanedTarget)
        }
    }

    val response = postJson(ApiConfig.logoutInfoEndpoint, payload)
    AppLog.i(
        "ConnectedDevices",
        "disconnect response",
        mapOf(
            "remote" to isRemoteDeviceRevocation,
            "targetLen" to cleanedTarget.length,
            "hasUid" to (deviceUid != null),
            "status" to response.statusCode,
            "body" to response.rawBody?.take(120).orEmpty(),
        ),
    )
    if (isDisconnectResponseSuccessful(response)) {
        return
    }

    if (isRemoteDeviceRevocation && response.statusCode != 401) {
        val legacyPayload = buildJsonObject {
            put("token", cleanedTarget)
        }
        val legacyResponse = postJson(ApiConfig.logoutInfoEndpoint, legacyPayload)
        AppLog.w(
            "ConnectedDevices",
            "disconnect legacy fallback response",
            mapOf(
                "status" to legacyResponse.statusCode,
                "body" to legacyResponse.rawBody?.take(120).orEmpty(),
            ),
        )
        if (isDisconnectResponseSuccessful(legacyResponse)) {
            return
        }
        legacyResponse.backendFailure(UniSdkErrorCode.DEVICE_OPERATION_FAILED)?.let { throw it }
    }

    response.backendFailure(UniSdkErrorCode.DEVICE_OPERATION_FAILED)?.let { throw it }
    throw UniSdkException(UniSdkErrorCode.DEVICE_OPERATION_FAILED, httpStatus = response.statusCode)
}

internal fun isDisconnectResponseSuccessful(
    response: UniBackendEngine.HttpJsonResponse,
): Boolean {
    if (response.statusCode !in 200..299) {
        return false
    }
    if (response.backendFailure(UniSdkErrorCode.DEVICE_OPERATION_FAILED) != null) {
        return false
    }
    val root = response.payload as? JsonObject
    val status = root?.firstString("esito", "status", "result")?.trim()?.lowercase()
    if (status != null && status !in setOf("ok", "success", "1", "true")) {
        return false
    }
    val rawLower = response.rawBody?.trim()?.lowercase().orEmpty()
    if (rawLower.contains("non è associato") ||
        rawLower.contains("non e associato") ||
        rawLower.contains("bad request") ||
        rawLower.contains("non valida") ||
        rawLower.startsWith("error")
    ) {
        return false
    }
    return true
}
