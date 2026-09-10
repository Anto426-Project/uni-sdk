package com.anto426.unisdk.backend.remote.cineca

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

internal fun RemoteUniBackendServiceEngine.buildExamBookingPayloadCandidates(
    token: String,
    password: String,
    matId: String,
    cdsId: String,
    adId: String,
    appId: String,
    adsceId: String,
): List<JsonObject> {
    val exactWebPayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("matId", matId)
        put("cds_id", cdsId)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
    }
    val camelCasePayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("matId", matId)
        put("cdsId", cdsId)
        put("adId", adId)
        put("appId", appId)
        put("adsceId", adsceId)
    }
    val snakeCasePayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("mat_id", matId)
        put("cds_id", cdsId)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
    }
    val legacyIdPayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("idMat", matId)
        put("idCds", cdsId)
        put("idAd", adId)
        put("idAppello", appId)
        put("idAdsce", adsceId)
    }
    return listOf(exactWebPayload, camelCasePayload, snakeCasePayload, legacyIdPayload)
}

internal fun RemoteUniBackendServiceEngine.buildExamCancellationPayloadCandidates(
    token: String,
    matId: String,
    cdsId: String,
    adId: String,
    appId: String,
    adsceId: String,
    position: String?,
): List<JsonObject> {
    val exactAppPayload = buildJsonObject {
        put("token", token)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
        put("matId", matId)
    }
    val exactAppPayloadWithCds = buildJsonObject {
        put("token", token)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
        put("cds_id", cdsId)
        put("matId", matId)
    }
    val camelCasePayload = buildJsonObject {
        put("token", token)
        put("adId", adId)
        put("appId", appId)
        put("adsceId", adsceId)
        put("cdsId", cdsId)
        put("matId", matId)
    }
    val snakeCasePayload = buildJsonObject {
        put("token", token)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
        put("cds_id", cdsId)
        put("mat_id", matId)
    }
    val legacyIdPayload = buildJsonObject {
        put("token", token)
        put("idAd", adId)
        put("idAppello", appId)
        put("idAdsce", adsceId)
        put("idCds", cdsId)
        put("idMat", matId)
    }
    val basePayloads =
        listOf(
            exactAppPayload,
            exactAppPayloadWithCds,
            camelCasePayload,
            snakeCasePayload,
            legacyIdPayload,
        )

    fun JsonObject.withPositionFields(): JsonObject =
        JsonObject(
            toMutableMap().apply {
                position?.takeIf { it.isNotBlank() }?.let { value ->
                    put("posizApp", JsonPrimitive(value))
                    put("position", JsonPrimitive(value))
                }
            }
        )

    return (basePayloads + basePayloads.map { payload -> payload.withPositionFields() })
        .distinctBy { payload -> payload.toString() }
}

internal suspend fun RemoteUniBackendServiceEngine.resolveBookableExamRound(
    user: BackendUser,
    round: ExamRoundData,
): ExamRoundData? {
    val matId = user.matId ?: return null
    val payload =
        runCatching {
            getCinecaJson(
                endpointTemplate = ApiConfig.examRoundsEndpoint,
                user = user,
                pathParams = mapOf("matId" to matId),
                queryParams =
                    mapOf(
                        "q" to
                                "APPELLI_PRENOTABILI_E_FUTURI"
                    ),
            )
        }
            .getOrNull()
            ?: return null

    return extractObjects(payload)
        .mapNotNull { item ->
            toExamRound(
                item = item,
                booked = false,
                fallbackCdsId = user.cdsId,
            )
        }
        .firstOrNull { candidate -> matchesExamRound(candidate, round) }
}

internal fun RemoteUniBackendServiceEngine.matchesExamRound(
    a: ExamRoundData,
    b: ExamRoundData
): Boolean {
    if (!a.appId.isNullOrBlank() && !b.appId.isNullOrBlank()) {
        if (a.appId != b.appId) return false
        if (!a.cdsId.isNullOrBlank() && !b.cdsId.isNullOrBlank() && a.cdsId != b.cdsId) return false
        if (!a.adId.isNullOrBlank() && !b.adId.isNullOrBlank()) return a.adId == b.adId
        // Appello IDs are scoped to a course. Without its ID, verify the course name too.
    }
    val normalizedA = a.courseName.trim().lowercase()
    val normalizedB = b.courseName.trim().lowercase()
    if (normalizedA != normalizedB) {
        return false
    }
    return a.dateTime.trim() == b.dateTime.trim()
}

internal fun RemoteUniBackendServiceEngine.isBookingSuccessfulPayload(
    payload: JsonElement?,
    message: String?
): Boolean {
    if (isAlreadyBookedMessage(message)) {
        return true
    }
    val root = payload as? JsonObject
    val explicitSuccess = root?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess != null) {
        return explicitSuccess
    }

    val explicitCode = root?.firstInt("codice", "code", "status")
    if (explicitCode != null && explicitCode < 0) {
        return false
    }

    if (!message.isNullOrBlank()) {
        val normalized = message.lowercase()
        if (normalized.contains("erro")) {
            return false
        }
        if (normalized.contains("impossib")) {
            return false
        }
        if (normalized.contains("mancant")) {
            return false
        }
        if (normalized.contains("invalid")) {
            return false
        }
        if (normalized.contains("non ")) {
            return false
        }
        if (normalized.contains("success") || normalized.contains("effettuat")) {
            return true
        }
    }

    val hasErrorField = root?.firstString("error", "errore")?.isNotBlank() == true
    return !hasErrorField
}

internal fun RemoteUniBackendServiceEngine.isCancellationSuccessfulPayload(
    payload: JsonElement?,
    message: String?
): Boolean {
    val root = payload as? JsonObject
    val explicitSuccess = root?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess != null) {
        return explicitSuccess
    }

    val explicitCode = root?.firstInt("codice", "code", "status")
    if (explicitCode != null && explicitCode < 0) {
        return false
    }

    if (!message.isNullOrBlank()) {
        val normalized = message.lowercase()
        if (normalized.contains("erro") ||
            normalized.contains("impossib") ||
            normalized.contains("mancant") ||
            normalized.contains("invalid") ||
            normalized.contains("fail") ||
            normalized == "ko" ||
            normalized.contains("non ")
        ) {
            return false
        }
        if (normalized.contains("cancell") ||
            normalized.contains("annull") ||
            normalized.contains("elimin") ||
            normalized.contains("success")
        ) {
            return true
        }
        return false
    }

    val hasErrorField = root?.firstString("error", "errore")?.isNotBlank() == true
    return root != null && !hasErrorField
}

internal fun RemoteUniBackendServiceEngine.extractBookingMessage(payload: JsonElement?): String? {
    return when (payload) {
        is JsonObject ->
            payload.firstString(
                "messaggio",
                "message",
                "msg",
                "error",
                "errore",
                "detail",
                "description",
            )

        is JsonPrimitive -> payload.contentOrNull()
        else -> null
    }?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.isAlreadyBookedMessage(message: String?): Boolean {
    if (message.isNullOrBlank()) {
        return false
    }
    val normalized = message.lowercase()
    return (normalized.contains("prenot") && normalized.contains("gia")) ||
            (normalized.contains("already") && normalized.contains("book"))
}

internal fun RemoteUniBackendServiceEngine.isLikelyPayloadMismatch(message: String): Boolean {
    val normalized = message.lowercase()
    return normalized.contains("dato mancante") ||
            normalized.contains("dati mancanti") ||
            normalized.contains("param") ||
            normalized.contains("invalid")
}
