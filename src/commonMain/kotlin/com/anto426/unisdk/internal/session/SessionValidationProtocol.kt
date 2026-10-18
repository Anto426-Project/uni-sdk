package com.anto426.unisdk.internal.session

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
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

internal suspend fun UniBackendEngine.authenticateProfile(
    username: String,
    password: String,
    selectedCareer: LoginCareerOption? = null,
): RemoteAuthenticationOutcome {
    val loginPayload = buildJsonObject {
        put("user", username)
        put("pass", password)
        put("matricola", selectedCareer?.matricola.orEmpty())
        put("cds_id", selectedCareer?.cdsId.orEmpty())
        put("dip_id", selectedCareer?.dipId.orEmpty())
        put("tokenNotifiche", currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual")
    }
    val response = postJson(ApiConfig.registrationEndpoint, prepareRegistrationPayload(loginPayload))
    response.requireBackendSuccess(UniSdkErrorCode.AUTH_REGISTRATION_FAILED, UniSdkErrorCode.AUTH_REGISTRATION_FAILED)
    if ((response.payload as? JsonObject)?.firstInt("codice") == 1) {
        throw UniSdkException(UniSdkErrorCode.AUTH_REGISTRATION_FAILED, httpStatus = response.statusCode)
    }
    return resolveAuthenticationOutcome(response.payload, username, selectedCareer)
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_REGISTRATION_FAILED, httpStatus = response.statusCode)
}

private fun UniBackendEngine.resolveAuthenticationOutcome(
    payload: JsonElement?,
    fallbackUsername: String,
    selectedCareer: LoginCareerOption?,
): RemoteAuthenticationOutcome? {
    val careers = extractCareerOptions(payload, fallbackUsername)
    val profile = extractProfileObject(payload)?.takeIf { !it.firstString("token").isNullOrBlank() }
    if (selectedCareer != null && profile != null &&
        toLoginCareerOption(profile, fallbackUsername).profileId == selectedCareer.profileId
    ) {
        return RemoteAuthenticationOutcome.Profile(profile)
    }
    if (careers.size > 1) {
        return RemoteAuthenticationOutcome.CareerSelectionRequired(careers)
    }
    if (selectedCareer != null) return null
    profile?.let { profile ->
        return RemoteAuthenticationOutcome.Profile(profile)
    }
    return null
}

internal suspend fun UniBackendEngine.resolvePhotoUrl(
    user: BackendUser,
    profile: JsonObject? = null,
): String? {
    val direct =
        profile?.firstString(
            "photoId",
            "photo_id",
            "foto",
            "fototessera",
            "immagine",
            "image",
            "img",
            "avatar",
        )
            ?: findImageCandidate(profile)
    if (!direct.isNullOrBlank()) {
        return ensureImageUrl(direct)
    }

    val payload =
        optionalRemoteValue {
            getSyncJson(
                user = user,
                serviceId = SyncServiceId.FOTOTESSERA,
            )
        }

    val fromSync = findImageCandidate(payload)
    if (!fromSync.isNullOrBlank()) {
        return ensureImageUrl(fromSync)
    }

    val fromSession =
        optionalRemoteValue { fetchAppSessionPayload(user) }
            ?.let { sessionPayload -> findImageCandidate(sessionPayload) }
    return ensureImageUrl(fromSession)
}

private fun UniBackendEngine.ensureImageUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.startsWith("http://", ignoreCase = true) ||
        value.startsWith("https://", ignoreCase = true) ||
        value.startsWith("data:", ignoreCase = true)
    ) {
        return value
    }
    if (value.startsWith("base64,", ignoreCase = true)) {
        return "data:image/jpeg;$value"
    }
    if (looksLikeRawBase64(value)) {
        val clean = value.replace("\n", "").replace("\r", "").trim()
        return "data:image/jpeg;base64,$clean"
    }
    val normalized = value.removePrefix("/")
    if (normalized.isBlank()) {
        return null
    }
    return ApiConfig.imagesBaseUrl + normalized
}

private fun UniBackendEngine.looksLikeRawBase64(value: String): Boolean {
    if (value.length < 120) {
        return false
    }
    val clean = value.replace("\n", "").replace("\r", "").trim()
    if (clean.length < 120 || clean.any { it.isWhitespace() }) {
        return false
    }
    return clean.all { ch ->
        ch.isLetterOrDigit() || ch == '+' || ch == '/' || ch == '='
    }
}

private fun UniBackendEngine.findImageCandidate(
    element: JsonElement?,
    hinted: Boolean = false,
): String? {
    return when (element) {
        is JsonPrimitive -> {
            val content = element.contentOrNull()?.trim()
            if (content.isNullOrBlank() || content == "null") {
                null
            } else if (hinted || looksLikeImageContent(content)) {
                content
            } else {
                null
            }
        }

        is JsonObject -> {
            val direct =
                element.firstString(
                    "photoId",
                    "photo_id",
                    "photoUrl",
                    "foto",
                    "fototessera",
                    "immagine",
                    "image",
                    "img",
                    "avatar",
                    "url",
                    "path",
                )
            if (!direct.isNullOrBlank()) {
                return direct
            }

            element.entries.forEach { (key, value) ->
                val nextHinted = hinted || key.isImageHintKey()
                val nested = findImageCandidate(value, hinted = nextHinted)
                if (!nested.isNullOrBlank()) {
                    return nested
                }
            }
            null
        }

        is JsonArray -> {
            element.forEach { item ->
                val nested = findImageCandidate(item, hinted = hinted)
                if (!nested.isNullOrBlank()) {
                    return nested
                }
            }
            null
        }

        else -> null
    }
}

private fun String.isImageHintKey(): Boolean {
    val normalized = lowercase()
    return normalized.contains("photo") ||
            normalized.contains("foto") ||
            normalized.contains("image") ||
            normalized.contains("img") ||
            normalized.contains("avatar")
}

private fun UniBackendEngine.looksLikeImageContent(raw: String): Boolean {
    val value = raw.trim()
    if (value.startsWith("http://", ignoreCase = true) ||
        value.startsWith("https://", ignoreCase = true) ||
        value.startsWith("data:", ignoreCase = true) ||
        value.startsWith("base64,", ignoreCase = true)
    ) {
        return true
    }
    val lower = value.lowercase()
    if (lower.endsWith(".jpg") ||
        lower.endsWith(".jpeg") ||
        lower.endsWith(".png") ||
        lower.endsWith(".webp") ||
        lower.endsWith(".gif")
    ) {
        return true
    }
    return looksLikeRawBase64(value)
}

internal fun UniBackendEngine.extractProfileObject(payload: JsonElement?): JsonObject? {
    val root = payload as? JsonObject ?: return null

    val directProfile = root.objectOrNull("profilo") ?: root.objectOrNull("profile")
    if (directProfile != null && hasProfileIdentity(directProfile)) {
        return directProfile
    }
    if (hasProfileIdentity(root)) {
        return root
    }

    for (value in root.values) {
        val candidate = value as? JsonObject ?: continue
        if (hasProfileIdentity(candidate)) {
            return candidate
        }
    }
    return null
}

internal fun UniBackendEngine.extractCareerOptions(
    payload: JsonElement?,
    fallbackUsername: String,
): List<LoginCareerOption> {
    val root = payload as? JsonObject ?: return emptyList()
    val careersArray =
        root.arrayOrNull("carriere")
            ?: root.arrayOrNull("careers")
            ?: root.objectOrNull("result")?.arrayOrNull("carriere")
            ?: root.objectOrNull("result")?.arrayOrNull("careers")
            ?: return emptyList()

    return careersArray
        .mapNotNull { it as? JsonObject }
        .map { candidate -> toLoginCareerOption(candidate, fallbackUsername) }
        .distinctBy(LoginCareerOption::profileId)
}

internal fun UniBackendEngine.isExplicitSessionInvalidPayload(payload: JsonElement?): Boolean =
    UniBackendEngine.HttpJsonResponse(200, payload)
        .backendFailure(UniSdkErrorCode.REMOTE_REQUEST_FAILED)?.errorCode in
        setOf(UniSdkErrorCode.SESSION_INVALID, UniSdkErrorCode.PASSWORD_INVALID)

internal suspend fun UniBackendEngine.validateSessionWithLegacySyncAccounts(user: BackendUser): Boolean? {
    val payload = try {
        getSyncJson(user = user, serviceId = SyncServiceId.ACCOUNTS)
    } catch (error: UniSdkException) {
        if (error.errorCode in setOf(UniSdkErrorCode.SESSION_INVALID, UniSdkErrorCode.PASSWORD_INVALID)) return false
        throw error
    } ?: return null

    if (isLegacySyncSessionInvalidPayload(payload) ||
        isExplicitSessionInvalidPayload(payload)
    ) {
        return false
    }

    val root = payload as? JsonObject
    val normalizedStatus =
        root?.firstString("esito", "status", "result", "outcome")
            ?.trim()
            ?.lowercase()
    if (normalizedStatus in setOf("ok", "success", "1", "true", "200")) {
        return true
    }

    if (root != null && isLikelyConnectedDeviceObject(root)) {
        return true
    }

    val hasDeviceEntries =
        (extractObjects(payload) + extractObjectsDeep(payload))
            .distinctBy { item -> item.toString() }
            .any { item -> isLikelyConnectedDeviceObject(item) }
    if (hasDeviceEntries) {
        return true
    }

    return null
}

internal fun UniBackendEngine.hasLegacySessionCredentials(user: BackendUser): Boolean {
    val token = user.token?.trim().orEmpty()
    val password = user.password?.trim().orEmpty()
    if (token.isBlank() || password.isBlank()) {
        return false
    }

    return listOf(
        user.username,
        user.email?.substringBefore("@"),
        user.matricola,
        user.matId,
        user.stuId,
        user.anaId,
    )
        .mapNotNull { value -> value?.trim() }
        .any { value -> value.isNotBlank() }
}

internal fun UniBackendEngine.isLegacySyncSessionInvalidPayload(payload: JsonElement?): Boolean =
    isExplicitSessionInvalidPayload(payload)

private fun UniBackendEngine.hasProfileIdentity(profile: JsonObject): Boolean {
    return profile.firstString(
        "matricola",
        "mat_id",
        "ana_id",
        "stu_id",
        "username",
        "nome"
    ) != null
}
