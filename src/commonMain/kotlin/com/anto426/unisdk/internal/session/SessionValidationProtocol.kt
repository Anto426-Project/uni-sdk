package com.anto426.unisdk.internal.session

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.logging.AppLog
import com.anto426.unisdk.internal.network.arrayOrNull
import com.anto426.unisdk.internal.network.backendFailure
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.network.postV1Public
import com.anto426.unisdk.internal.network.putNumericOrString
import com.anto426.unisdk.internal.network.requireBackendSuccess
import com.anto426.unisdk.internal.profile.isLikelyConnectedDeviceObject
import com.anto426.unisdk.model.LoginCareerOption
import com.anto426.unisdk.platform.currentPushNotificationsToken
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

internal suspend fun UniBackendEngine.authenticateProfile(
    username: String,
    password: String,
    selectedCareer: LoginCareerOption? = null,
): RemoteAuthenticationOutcome {
    val loginPayload = buildJsonObject {
        put("user", username)
        put("pass", password)
        put("matricola", selectedCareer?.matricola.orEmpty())
        val selectedCdsId = selectedCareer?.cdsId?.trim().orEmpty()
        if (selectedCdsId.isNotEmpty()) putNumericOrString("cds_id", selectedCdsId) else put("cds_id", "")
        val selectedDipId = selectedCareer?.dipId?.trim().orEmpty()
        if (selectedDipId.isNotEmpty()) putNumericOrString("dip_id", selectedDipId) else put("dip_id", "")
        put(
            "tokenNotifiche",
            currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual",
        )
    }
    val prepared = prepareRegistrationPayload(loginPayload)
    val response = postV1Public(ApiConfig.registrationEndpoint, prepared)
    response.backendFailure(
        fallback = UniSdkErrorCode.AUTH_REGISTRATION_FAILED,
        unauthorized = UniSdkErrorCode.AUTH_REGISTRATION_FAILED,
    )?.let { failure ->
        val root = response.payload as? JsonObject
        AppLog.w(
            "Auth",
            "registration rejected",
            mapOf(
                "status" to response.statusCode,
                "errorCode" to failure.errorCode.name,
                "codice" to root?.firstString("codice", "code"),
                "err" to root?.firstString("error", "errorCode"),
            ),
        )
        throw failure
    }
    response.requireBackendSuccess(
        fallback = UniSdkErrorCode.AUTH_REGISTRATION_FAILED,
        unauthorized = UniSdkErrorCode.AUTH_REGISTRATION_FAILED,
    )
    val root = response.payload as? JsonObject
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_REGISTRATION_FAILED, httpStatus = response.statusCode)
    val data = root["data"] as? JsonObject
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_REGISTRATION_FAILED, httpStatus = response.statusCode)

    return resolveAuthenticationOutcome(data, username, selectedCareer)
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_REGISTRATION_FAILED, httpStatus = response.statusCode)
}

private fun UniBackendEngine.resolveAuthenticationOutcome(
    data: JsonObject,
    fallbackUsername: String,
    selectedCareer: LoginCareerOption?,
): RemoteAuthenticationOutcome? {
    val careers = extractCareerOptions(data, fallbackUsername)
    val profile = extractProfileObject(data)?.takeIf { !it.firstString("token").isNullOrBlank() }
    if (selectedCareer != null && profile != null &&
        toLoginCareerOption(profile, fallbackUsername).profileId == selectedCareer.profileId
    ) {
        return RemoteAuthenticationOutcome.Profile(profile)
    }
    if (careers.size > 1) {
        return RemoteAuthenticationOutcome.CareerSelectionRequired(careers)
    }
    if (selectedCareer != null) return null
    profile?.let { return RemoteAuthenticationOutcome.Profile(it) }
    return null
}

internal suspend fun UniBackendEngine.resolvePhotoUrl(
    user: BackendUser,
    profile: JsonObject? = null,
): String? {
    val direct = profile?.firstString(
        "photoId",
        "photo_id",
        "foto",
        "fototessera",
        "immagine",
        "image",
        "img",
        "avatar",
    ) ?: findImageCandidate(profile)
    if (!direct.isNullOrBlank()) {
        return ensureImageUrl(direct)
    }

    val payload = optionalRemoteValue {
        postV1Data(
            url = ApiConfig.profilePhotoIdEndpoint,
            user = user,
            allowPrimitiveData = true,
        )
    }
    val fromV1 = findImageCandidate(payload)
    return ensureImageUrl(fromV1)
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
    return "${ApiConfig.appOrigin}/$normalized"
}

private fun UniBackendEngine.looksLikeRawBase64(value: String): Boolean {
    if (value.length < 120) return false
    val clean = value.replace("\n", "").replace("\r", "").trim()
    if (clean.length < 120 || clean.any { it.isWhitespace() }) return false
    return clean.all { ch -> ch.isLetterOrDigit() || ch == '+' || ch == '/' || ch == '=' }
}

private fun UniBackendEngine.findImageCandidate(
    element: JsonElement?,
    hinted: Boolean = false,
): String? {
    return when (element) {
        is JsonPrimitive -> {
            val content = element.contentOrNull?.trim()
            if (content.isNullOrBlank() || content == "null") {
                null
            } else if (hinted || looksLikeImageContent(content)) {
                content
            } else {
                null
            }
        }
        is JsonObject -> {
            val direct = element.firstString(
                "photoId", "photo_id", "photoUrl", "foto", "fototessera",
                "immagine", "image", "img", "avatar", "url", "path",
            )
            if (!direct.isNullOrBlank()) return direct
            element.entries.forEach { (key, value) ->
                val nested = findImageCandidate(value, hinted = hinted || key.isImageHintKey())
                if (!nested.isNullOrBlank()) return nested
            }
            null
        }
        is JsonArray -> {
            element.forEach { item ->
                val nested = findImageCandidate(item, hinted = hinted)
                if (!nested.isNullOrBlank()) return nested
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
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") ||
        lower.endsWith(".webp") || lower.endsWith(".gif")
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
    return null
}

internal fun UniBackendEngine.extractCareerOptions(
    payload: JsonElement?,
    fallbackUsername: String,
): List<LoginCareerOption> {
    val root = payload as? JsonObject ?: return emptyList()
    val careersArray = root.arrayOrNull("carriere")
        ?: root.arrayOrNull("careers")
        ?: return emptyList()
    return careersArray
        .mapNotNull { it as? JsonObject }
        .map { candidate -> toLoginCareerOption(candidate, fallbackUsername) }
        .distinctBy(LoginCareerOption::profileId)
}

internal suspend fun UniBackendEngine.validateSessionViaV1Devices(user: BackendUser): Boolean {
    val data = try {
        postV1Data(
            url = ApiConfig.connectedDevicesEndpoint,
            user = user,
            fallbackError = UniSdkErrorCode.REMOTE_REQUEST_FAILED,
            allowTokenRenewal = true,
        )
    } catch (error: UniSdkException) {
        if (error.errorCode in setOf(UniSdkErrorCode.SESSION_INVALID, UniSdkErrorCode.PASSWORD_INVALID)) {
            AppLog.w(
                "SessionValidation",
                "session rejected during validation",
                mapOf("code" to error.errorCode.name, "status" to error.httpStatus),
            )
            return false
        }
        throw error
    }
    val objects = extractObjects(data)
    if (objects.isNotEmpty() && objects.any { isLikelyConnectedDeviceObject(it) }) {
        return true
    }
    if (data is JsonArray) {
        return true
    }
    throw UniSdkException(UniSdkErrorCode.SESSION_NOT_AVAILABLE)
}

internal fun UniBackendEngine.hasSessionCredentials(user: BackendUser): Boolean {
    val token = activeTokenOverride?.takeIf { it.isNotBlank() } ?: user.token?.trim().orEmpty()
    val password = user.password?.trim().orEmpty()
    if (token.isBlank() || password.isBlank()) return false
    return listOf(
        user.username,
        user.email?.substringBefore("@"),
        user.matricola,
        user.matId,
        user.stuId,
        user.anaId,
    ).any { !it.isNullOrBlank() }
}

private fun UniBackendEngine.hasProfileIdentity(profile: JsonObject): Boolean {
    return profile.firstString(
        "matricola",
        "mat_id",
        "ana_id",
        "stu_id",
        "username",
        "nome",
    ) != null
}
