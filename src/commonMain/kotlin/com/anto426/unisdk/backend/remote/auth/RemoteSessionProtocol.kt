package com.anto426.unisdk.backend.remote.auth

import com.anto426.unisdk.backend.remote.profile.*
import com.anto426.unisdk.backend.*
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

internal suspend fun RemoteUniBackendServiceEngine.authenticateProfile(
    username: String,
    password: String,
    selectedCareer: LoginCareerOption? = null,
): RemoteAuthenticationOutcome {
    val appVersion = currentAppVersionName().trim().takeIf { it.isNotBlank() }
    val model = currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
    val osVersion = currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() }
    val platform =
        if (osVersion?.startsWith("ios", ignoreCase = true) == true) "ios"
        else "android"
    val uuid = currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
    val notificationsToken =
        currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"
    val loginPayload = buildJsonObject {
        put("user", username)
        put("pass", password)
        put("password", password)
        put("matricola", selectedCareer?.matricola.orEmpty())
        put("cds_id", selectedCareer?.cdsId.orEmpty())
        put("dip_id", selectedCareer?.dipId.orEmpty())
        put("tokenNotifiche", notificationsToken)
        put("platform", platform)
        uuid?.let { put("uuid", it) }
        appVersion?.let {
            put("appVersion", it)
            put("cordovaVersion", it)
            put("versioneApp", it)
        }
        osVersion?.let { put("osVersion", it) }
        model?.let { put("model", it) }
    }

    val registrationResponse = postJson(ApiConfig.registrationEndpoint, loginPayload)
    val registrationOutcome = resolveAuthenticationOutcome(registrationResponse.payload, username, selectedCareer)
    registrationOutcome?.let {
        if (selectedCareer == null || it is RemoteAuthenticationOutcome.Profile) return it
    }

    val loginCheckResponse = postJson(ApiConfig.loginCheckEndpoint, loginPayload)
    resolveAuthenticationOutcome(loginCheckResponse.payload, username, selectedCareer)?.let {
        return it
    }

    registrationOutcome?.let { return it }

    val message =
        extractErrorMessage(registrationResponse.payload)
            ?: extractErrorMessage(loginCheckResponse.payload)
            ?: defaultLoginErrorMessage(
                registrationStatus = registrationResponse.statusCode,
                loginCheckStatus = loginCheckResponse.statusCode,
            )
    throw IllegalStateException(message)
}

private fun RemoteUniBackendServiceEngine.resolveAuthenticationOutcome(
    payload: JsonElement?,
    fallbackUsername: String,
    selectedCareer: LoginCareerOption?,
): RemoteAuthenticationOutcome? {
    val careers = extractCareerOptions(payload, fallbackUsername)
    val profile = extractProfileObject(payload)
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

internal suspend fun RemoteUniBackendServiceEngine.resolvePhotoUrl(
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
        runCatching {
            getSyncJson(
                user = user,
                serviceId = SyncServiceId.FOTOTESSERA,
            )
        }
            .getOrNull()

    val fromSync = findImageCandidate(payload)
    if (!fromSync.isNullOrBlank()) {
        return ensureImageUrl(fromSync)
    }

    val fromSession =
        runCatching { fetchAppSessionPayload(user) }
            .getOrNull()
            ?.let { sessionPayload -> findImageCandidate(sessionPayload) }
    return ensureImageUrl(fromSession)
}

private fun RemoteUniBackendServiceEngine.ensureImageUrl(raw: String?): String? {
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

private fun RemoteUniBackendServiceEngine.looksLikeRawBase64(value: String): Boolean {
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

private fun RemoteUniBackendServiceEngine.findImageCandidate(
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

private fun RemoteUniBackendServiceEngine.looksLikeImageContent(raw: String): Boolean {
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

private fun RemoteUniBackendServiceEngine.defaultLoginErrorMessage(
    registrationStatus: Int,
    loginCheckStatus: Int
): String {
    val firstErrorStatus =
        listOf(registrationStatus, loginCheckStatus).firstOrNull { it !in 200..299 }
    return when (firstErrorStatus) {
        400 -> "Dati non validi. Verifica username e password."
        401, 403 -> "Credenziali non valide."
        null -> backendString(Res.string.backend_login_failed_check_credentials)
        else -> backendString(Res.string.backend_login_failed_http, firstErrorStatus)
    }
}

internal fun RemoteUniBackendServiceEngine.extractProfileObject(payload: JsonElement?): JsonObject? {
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

internal fun RemoteUniBackendServiceEngine.extractCareerOptions(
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

internal fun RemoteUniBackendServiceEngine.isExplicitSessionInvalidPayload(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject ?: return false
    val normalizedStatus =
        root.firstString("esito", "status", "result", "outcome")
            ?.trim()
            ?.lowercase()
    if (normalizedStatus in
        setOf(
            "ko",
            "error",
            "errore",
            "invalid",
            "unauthorized",
            "forbidden",
            "0",
            "false",
        )
    ) {
        return true
    }
    if (!root.firstString("error", "errorcode", "exception").isNullOrBlank()) {
        return true
    }

    val message =
        root.firstString(
            "messaggio",
            "message",
            "detail",
            "errore",
            "error_description",
        )
    return containsSessionInvalidMarker(message)
}

internal suspend fun RemoteUniBackendServiceEngine.validateSessionWithLegacySyncAccounts(user: BackendUser): Boolean? {
    val payload =
        runCatching { getSyncJson(user = user, serviceId = SyncServiceId.ACCOUNTS) }
            .getOrNull()
            ?: return null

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

internal fun RemoteUniBackendServiceEngine.hasLegacySessionCredentials(user: BackendUser): Boolean {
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

internal fun RemoteUniBackendServiceEngine.isLegacySyncSessionInvalidPayload(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject
    val candidates = linkedSetOf<JsonObject>()
    if (root != null) {
        candidates += root
    }
    extractObjects(payload).forEach { item -> candidates += item }
    extractObjectsDeep(payload).forEach { item -> candidates += item }

    return candidates.any { item ->
        val code = item.firstInt("codice", "code", "status")
        if (code in setOf(-9, -2, 401, 403)) {
            return@any true
        }

        val status =
            item.firstString("esito", "status", "result", "outcome")
                ?.trim()
                ?.lowercase()
        if (status in
            setOf(
                "ko",
                "error",
                "errore",
                "invalid",
                "unauthorized",
                "forbidden",
                "-9",
                "-2",
                "0",
                "false",
            )
        ) {
            return@any true
        }

        val nestedError = item["error"] as? JsonObject
        val nestedCode = nestedError?.firstInt("codice", "code", "status")
        if (nestedCode in setOf(-9, -2, 401, 403)) {
            return@any true
        }

        val message =
            listOf(
                item.firstString(
                    "messaggio",
                    "message",
                    "detail",
                    "errore",
                    "error_description",
                ),
                item.firstString(
                    "error",
                    "errorcode",
                    "exception",
                ),
                nestedError?.firstString(
                    "messaggio",
                    "message",
                    "detail",
                    "errore",
                    "error_description",
                    "error",
                ),
            )
                .firstOrNull { value -> !value.isNullOrBlank() }

        containsSessionInvalidMarker(message)
    }
}

private fun RemoteUniBackendServiceEngine.containsSessionInvalidMarker(rawMessage: String?): Boolean {
    val message = rawMessage?.trim()?.lowercase() ?: return false
    if (message.isBlank()) {
        return false
    }
    return listOf(
        "sessione",
        "token",
        "scadut",
        "expired",
        "invalid",
        "non autorizz",
        "unauthorized",
        "access denied",
        "forbidden",
        "not authorized",
        "autentic",
    )
        .any { marker -> marker in message }
}

private fun RemoteUniBackendServiceEngine.hasProfileIdentity(profile: JsonObject): Boolean {
    return profile.firstString(
        "matricola",
        "mat_id",
        "ana_id",
        "stu_id",
        "username",
        "nome"
    ) != null
}
