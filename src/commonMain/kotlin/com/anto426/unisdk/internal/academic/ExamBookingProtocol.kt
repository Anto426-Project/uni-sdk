package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.contentOrNull
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.network.putNumericOrString
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.ExamRound
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** UniMol 4.0.0 `/api/v1/esami/prenotaAppello` body (Bearer token in Authorization header). */
internal fun buildExamBookingPayload(
    cdsId: String,
    adId: String,
    appId: String,
    adsceId: String,
): JsonObject = buildJsonObject {
    putNumericOrString("ad_id", adId)
    putNumericOrString("app_id", appId)
    putNumericOrString("adsce_id", adsceId)
    putNumericOrString("cds_id", cdsId)
}

/** UniMol 4.0.0 `/api/v1/esami/cancellaPrenotazione` body (Bearer token in Authorization header). */
internal fun buildExamCancellationPayload(
    cdsId: String?,
    adId: String,
    appId: String,
    adsceId: String,
): JsonObject = buildJsonObject {
    putNumericOrString("ad_id", adId)
    putNumericOrString("app_id", appId)
    putNumericOrString("adsce_id", adsceId)
    cdsId?.takeIf { it.isNotBlank() }?.let { putNumericOrString("cds_id", it) }
}

internal suspend fun UniBackendEngine.resolveBookableExamRound(
    user: BackendUser,
    round: ExamRound,
): ExamRound? {
    val matId = user.matId ?: return null
    val payload = optionalRemoteValue {
        getAcademicJson(
            endpointTemplate = ApiConfig.examRoundsEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
            queryParams = mapOf("q" to "APPELLI_PRENOTABILI_E_FUTURI"),
        )
    } ?: return null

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

internal fun UniBackendEngine.matchesExamRound(
    a: ExamRound,
    b: ExamRound,
): Boolean {
    if (!a.appId.isNullOrBlank() && !b.appId.isNullOrBlank()) {
        if (a.appId != b.appId) return false
        if (!a.cdsId.isNullOrBlank() && !b.cdsId.isNullOrBlank() && a.cdsId != b.cdsId) return false
        if (!a.adId.isNullOrBlank() && !b.adId.isNullOrBlank()) return a.adId == b.adId
    }
    val normalizedA = a.courseName.trim().lowercase()
    val normalizedB = b.courseName.trim().lowercase()
    if (normalizedA != normalizedB) return false
    return a.dateTime.trim() == b.dateTime.trim()
}

internal fun UniBackendEngine.isBookingSuccessfulPayload(
    payload: JsonElement?,
    message: String?,
): Boolean {
    if (isAlreadyBookedMessage(message)) return true
    val root = payload as? JsonObject
    val explicitSuccess = root?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess != null) return explicitSuccess

    val explicitCode = root?.firstInt("codice", "code")
    if (explicitCode != null && explicitCode != 0) return false

    val explicitStatus = root?.firstInt("status")
    if (explicitStatus != null && explicitStatus != 0 && explicitStatus !in 200..299) return false

    if (!message.isNullOrBlank()) {
        val normalized = message.lowercase()
        if (normalized.contains("erro") || normalized.contains("impossib") ||
            normalized.contains("mancant") || normalized.contains("invalid") ||
            normalized.contains("non ")
        ) {
            return false
        }
        if (normalized.contains("success") || normalized.contains("effettuat")) return true
    }

    val hasErrorField = root?.firstString("error", "errore")?.isNotBlank() == true
    return !hasErrorField
}

internal fun UniBackendEngine.isCancellationSuccessfulPayload(
    payload: JsonElement?,
    message: String?,
): Boolean {
    val root = payload as? JsonObject
    val explicitSuccess = root?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess != null) return explicitSuccess

    val explicitCode = root?.firstInt("codice", "code")
    if (explicitCode != null && explicitCode != 0) return false

    val explicitStatus = root?.firstInt("status")
    if (explicitStatus != null && explicitStatus != 0 && explicitStatus !in 200..299) return false

    if (!message.isNullOrBlank()) {
        val normalized = message.lowercase()
        if (normalized.contains("erro") || normalized.contains("impossib") ||
            normalized.contains("mancant") || normalized.contains("invalid") ||
            normalized.contains("fail") || normalized == "ko" || normalized.contains("non ")
        ) {
            return false
        }
        if (normalized.contains("cancell") || normalized.contains("annull") ||
            normalized.contains("elimin") || normalized.contains("success")
        ) {
            return true
        }
        return false
    }

    val hasErrorField = root?.firstString("error", "errore")?.isNotBlank() == true
    return root != null && !hasErrorField
}

internal fun UniBackendEngine.extractBookingMessage(payload: JsonElement?): String? {
    return when (payload) {
        is JsonObject -> {
            val dataObj = payload["data"] as? JsonObject
            dataObj?.firstString("messaggio", "message", "msg", "detail", "description")
                ?: payload.firstString("messaggio", "message", "msg", "error", "errore", "detail", "description")
        }
        is JsonPrimitive -> payload.contentOrNull()
        else -> null
    }?.takeIf { it.isNotBlank() }
}

private fun UniBackendEngine.isAlreadyBookedMessage(message: String?): Boolean {
    if (message.isNullOrBlank()) return false
    val normalized = message.lowercase()
    return (normalized.contains("prenot") && normalized.contains("gia")) ||
        (normalized.contains("already") && normalized.contains("book"))
}
