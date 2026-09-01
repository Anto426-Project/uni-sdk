package com.anto426.unisdk.backend.remote.profile

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.remote.cineca.*
import com.anto426.unisdk.backend.remote.auth.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.professor.*
import com.anto426.unisdk.backend.remote.legacy.*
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

private const val PUSH_BACKEND_LOG_TAG = "PushBackendSync"
private const val DEVICE_INFO_SYNC_DEBOUNCE_MILLIS = 1_500L
private var lastDeviceInfoSyncAttemptEpochMillis: Long = 0L
private var lastDeviceInfoSyncToken: String? = null

internal fun JsonObject.isExplicitCurrentDevice(): Boolean =
    firstBoolean(
        "isCurrentDevice",
        "isCurrent",
        "currentDevice",
        "current",
        "thisDevice",
        "attuale",
        "corrente",
    ) == true ||
        firstString("sessionStatus", "deviceStatus", "stato")
            ?.trim()
            ?.lowercase() in setOf("current", "active-current", "corrente", "attuale")

internal fun RemoteUniBackendServiceEngine.isLikelyConnectedDeviceObject(item: JsonObject): Boolean {
    val sessionToken = item.firstString(
        "token",
        "sessionToken",
        "session_token",
        "logoutToken",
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

internal fun RemoteUniBackendServiceEngine.normalizeDeviceField(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value == "-" || value.equals("unknown", ignoreCase = true)) {
        return null
    }
    return if (value.equals("null", ignoreCase = true)) null else value
}

internal fun RemoteUniBackendServiceEngine.todayIsoDate(): String {
    return kotlin.time.Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .date
        .toString()
}

internal suspend fun RemoteUniBackendServiceEngine.updateDeviceInfoIfNeeded(user: BackendUser) {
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
    val model =
        currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
            ?: "UniApp Device"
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

private suspend fun RemoteUniBackendServiceEngine.updateNotificationsTokenIfNeeded(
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

internal suspend fun RemoteUniBackendServiceEngine.performDeviceDisconnect(
    user: BackendUser,
    targetToken: String
) {
    val localToken =
        user.token?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(backendString(Res.string.backend_token_session_not_available))
    val payload = buildJsonObject {
        // Legacy endpoint commonly consumes `token` as target session token.
        put("token", targetToken)
        put("logoutToken", targetToken)
        put("tokenLogout", targetToken)
        put("targetToken", targetToken)
        put("localToken", localToken)
        put("sessionToken", localToken)
        user.password?.takeIf { it.isNotBlank() }?.let {
            put("pass", it)
            put("password", it)
        }
    }

    val response = postJson(ApiConfig.logoutInfoEndpoint, payload)
    val root = response.payload as? JsonObject
    val status = root?.firstString("esito", "status", "result")?.trim()?.lowercase()
    val success =
        status == null || status == "ok" || status == "success" || status == "1"

    if (response.statusCode !in 200..299 || !success) {
        val message =
            root?.firstString(
                "messaggio",
                "message",
                "errore",
                "error",
                "detail"
            )
                ?: "Disconnessione dispositivo non riuscita."
        throw IllegalStateException(message)
    }
}
