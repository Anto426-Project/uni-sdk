package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.Res
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.backendString
import com.anto426.unisdk.internal.logging.AppLog
import com.anto426.unisdk.internal.network.backendFailure
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.postV1Raw
import com.anto426.unisdk.internal.network.postV1WithBearer
import com.anto426.unisdk.internal.network.putNumericOrString
import com.anto426.unisdk.internal.network.sha256Hex
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.buildPushNotificationTokenSyncAttempts
import com.anto426.unisdk.platform.AppInfoProvider
import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentEpochMillis
import com.anto426.unisdk.platform.currentOsVersionLabel
import com.anto426.unisdk.platform.currentPushNotificationsToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val PUSH_BACKEND_LOG_TAG = "PushBackendSync"
private const val DEVICE_INFO_SYNC_DEBOUNCE_MILLIS = 1_500L

internal fun JsonObject.explicitCurrentDeviceVerdict(): Boolean? {
    firstBoolean(
        "local",
        "locale",
        "isCurrentDevice",
        "isCurrent",
        "currentDevice",
        "current",
        "thisDevice",
        "attuale",
        "corrente",
    )?.let { return it }

    val status = firstString("sessionStatus", "deviceStatus", "stato")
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
    val sessionOrDeviceId = item.firstString(
        "id", "token", "sessionToken", "session_token", "logoutToken", "device_id", "deviceId",
    )
    val deviceIdentity = item.firstString(
        "model", "modello", "osVersion", "os_version", "appVersion", "app_version",
        "verApp", "versioneApp", "platform", "manufacturer",
    )
    val sessionMetadata = item.firstString(
        "matricola", "serialCode", "lastLogin", "ultimo_accesso", "last_login", "virtual",
    )
    val hasCurrentMarker = item.keys.any {
        it in setOf(
            "local", "locale", "isCurrentDevice", "isCurrent", "currentDevice",
            "current", "thisDevice", "attuale", "corrente", "sessionStatus", "deviceStatus", "stato",
        )
    }
    return sessionOrDeviceId != null || (deviceIdentity != null && (sessionMetadata != null || hasCurrentMarker))
}

internal fun UniBackendEngine.normalizeDeviceField(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value == "-" || value.equals("unknown", ignoreCase = true) || value.equals("null", ignoreCase = true)) {
        return null
    }
    return value
}

internal fun UniBackendEngine.todayIsoDate(): String {
    return kotlin.time.Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .date
        .toString()
}

internal suspend fun UniBackendEngine.updateDeviceInfoIfNeeded(user: BackendUser) {
    val token = (activeTokenOverride ?: user.token)?.trim()?.takeIf { it.isNotBlank() }
        ?: run {
            AppLog.w(PUSH_BACKEND_LOG_TAG, "device info sync skipped (missing session token)")
            return
        }
    val now = currentEpochMillis()
    val debouncedElapsedMillis = deviceInfoSyncMutex.withLock {
        val elapsedSinceLastAttempt = now - lastDeviceInfoSyncAttemptEpochMillis
        if (lastDeviceInfoSyncToken == token && elapsedSinceLastAttempt in 0 until DEVICE_INFO_SYNC_DEBOUNCE_MILLIS) {
            elapsedSinceLastAttempt
        } else {
            lastDeviceInfoSyncToken = token
            lastDeviceInfoSyncAttemptEpochMillis = now
            null
        }
    }
    if (debouncedElapsedMillis != null) {
        AppLog.d(
            PUSH_BACKEND_LOG_TAG,
            "device info sync skipped (debounced)",
            mapOf("elapsedMillis" to debouncedElapsedMillis),
        )
        return
    }
    // Report UniApp's installed version in device metadata while keeping X-App-Version at protocolAppVersion,
    // and scope UUID per applicationId so Release and Debug builds never overwrite each other's session.
    val rawAppVersion = currentAppVersionName()
        .trim()
        .takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
    val appVersion = if (rawAppVersion != null) {
        if (rawAppVersion.startsWith("UniApp", ignoreCase = true)) rawAppVersion else "UniApp $rawAppVersion"
    } else {
        ApiConfig.protocolAppVersion
    }
    val appScope = AppInfoProvider.current.applicationId.trim().takeIf { it.isNotBlank() }
        ?: AppInfoProvider.current.buildType
    val deviceUid = deriveAccountScopedDeviceUuid(
        baseDeviceUid = appScope,
        user = user,
    )
    val rawModel = currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() } ?: "UniApp Device"
    val manufacturer = rawModel.substringBefore(' ').trim().takeIf { it.isNotBlank() && it != rawModel } ?: "Android"
    val model = rawModel.removePrefix(manufacturer).trim().ifBlank { rawModel }
    val osLabel = currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() } ?: "Android"
    val isIos = osLabel.startsWith("ios", ignoreCase = true)
    val platform = if (isIos) "iOS" else "Android"
    val osVersion = osLabel
        .removePrefix("Android ")
        .removePrefix("android ")
        .removePrefix("iOS ")
        .removePrefix("ios ")
        .trim()
        .ifBlank { osLabel }
    val notificationsToken = currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"

    val payload = buildJsonObject {
        put("uuid", deviceUid)
        put("platform", platform)
        put("osVersion", osVersion)
        put("model", model)
        put("manufacturer", manufacturer)
        put("isVirtual", false)
        put("appVersion", appVersion)
        put("cordovaVersion", appVersion)
        put("tokenNotifiche", notificationsToken)
    }

    val response = postV1Raw(ApiConfig.updateDeviceInfoEndpoint, user, payload)
    if (response.statusCode !in 200..299) {
        AppLog.w(PUSH_BACKEND_LOG_TAG, "device info sync failed", mapOf("statusCode" to response.statusCode))
        return
    }
    AppLog.i(PUSH_BACKEND_LOG_TAG, "device info sync completed", mapOf("statusCode" to response.statusCode))

    if (notificationsToken != "virtual") {
        try {
            updateNotificationsTokenIfNeeded(user = user, notificationsToken = notificationsToken)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            AppLog.e(
                PUSH_BACKEND_LOG_TAG,
                "notification token sync failed",
                mapOf("notificationsToken" to AppLog.mask(notificationsToken)),
                error,
            )
        }
    }
}

private suspend fun UniBackendEngine.updateNotificationsTokenIfNeeded(
    user: BackendUser,
    notificationsToken: String,
): Boolean {
    val cleanedToken = notificationsToken.trim().takeIf { it.isNotBlank() } ?: return false
    val attempts = buildPushNotificationTokenSyncAttempts(notificationsToken = cleanedToken)
    for (attempt in attempts) {
        val response = try {
            postV1Raw(attempt.endpoint, user, attempt.payload)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            continue
        }
        if (response.statusCode in 200..299) {
            AppLog.i(
                PUSH_BACKEND_LOG_TAG,
                "notification token sync succeeded",
                mapOf("endpoint" to attempt.endpointLabel, "statusCode" to response.statusCode),
            )
            return true
        }
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync rejected",
            mapOf("endpoint" to attempt.endpointLabel, "statusCode" to response.statusCode),
        )
    }
    return false
}

internal suspend fun UniBackendEngine.performSelfSessionDisconnect(sessionToken: String) {
    val cleanedToken = sessionToken.trim().takeIf { it.isNotBlank() } ?: return
    val response = postV1WithBearer(ApiConfig.logoutEndpoint, cleanedToken)
    AppLog.i(
        "ConnectedDevices",
        "self session disconnect response",
        mapOf(
            "status" to response.statusCode,
            "body" to response.rawBody?.take(120).orEmpty(),
        ),
    )
}

/**
 * UniMol 4.0.0 `/api/v1/sessione/disconnetti`:
 * - Self logout: `Authorization: Bearer <token>`, body `{}`
 * - Remote device revocation: `Authorization: Bearer <token>`, body `{ "device_id": "<targetId>" }`
 *   (no `pass` or `uuid` needed).
 */
internal suspend fun UniBackendEngine.performDeviceDisconnect(
    user: BackendUser,
    targetToken: String,
) {
    val localToken = (activeTokenOverride ?: user.token)?.trim()?.takeIf { it.isNotBlank() }
        ?: throw UniSdkException(backendString(Res.string.backend_token_session_not_available))
    val cleanedTarget = targetToken.trim()
    val isRemoteDeviceRevocation = cleanedTarget != localToken

    val response = if (isRemoteDeviceRevocation) {
        postV1Raw(
            url = ApiConfig.logoutEndpoint,
            user = user,
            payload = buildJsonObject { putNumericOrString("device_id", cleanedTarget) },
        )
    } else {
        postV1WithBearer(ApiConfig.logoutEndpoint, cleanedTarget)
    }

    AppLog.i(
        "ConnectedDevices",
        "disconnect response",
        mapOf(
            "remote" to isRemoteDeviceRevocation,
            "targetLen" to cleanedTarget.length,
            "status" to response.statusCode,
            "body" to response.rawBody?.take(120).orEmpty(),
        ),
    )
    if (isDisconnectResponseSuccessful(response)) {
        return
    }
    response.backendFailure(UniSdkErrorCode.DEVICE_OPERATION_FAILED)?.let { throw it }
    throw UniSdkException(UniSdkErrorCode.DEVICE_OPERATION_FAILED, httpStatus = response.statusCode)
}

internal fun isDisconnectResponseSuccessful(
    response: UniBackendEngine.HttpJsonResponse,
): Boolean {
    if (response.statusCode !in 200..299) return false
    if (response.backendFailure(UniSdkErrorCode.DEVICE_OPERATION_FAILED) != null) return false
    val root = response.payload as? JsonObject
    val status = root?.firstString("esito", "status", "result")?.trim()?.lowercase()
    if (status != null && status !in setOf("ok", "success", "1", "true")) return false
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

/**
 * Derives a deterministic UUID scoped to the device and account/career so multiple accounts
 * signed in on the same device never collide in `/api/v1/sessione/aggiornaDeviceInfo`.
 */
internal fun UniBackendEngine.deriveAccountScopedDeviceUuid(
    baseDeviceUid: String?,
    user: BackendUser,
): String {
    val digest = sha256Hex("uniapp|${baseDeviceUid ?: "device"}|${user.id}|${user.resolvedActiveCareerKey}")
    return buildString(36) {
        append(digest.substring(0, 8))
        append('-')
        append(digest.substring(8, 12))
        append('-')
        append('5')
        append(digest.substring(13, 16))
        append('-')
        append('8')
        append(digest.substring(17, 20))
        append('-')
        append(digest.substring(20, 32))
    }
}
