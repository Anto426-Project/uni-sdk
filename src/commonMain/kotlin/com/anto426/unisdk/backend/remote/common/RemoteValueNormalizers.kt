package com.anto426.unisdk.backend.remote.common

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

internal fun RemoteUniBackendServiceEngine.normalizeDateTime(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 16 && value[2] == '/' && value[5] == '/') {
        return value.take(16)
    }
    if (value.length >= 16 && value[4] == '-' && value[7] == '-') {
        val date =
            "${value.substring(8, 10)}/${value.substring(5, 7)}/${value.substring(0, 4)}"
        val time = value.substring(11, 16)
        return "$date $time"
    }
    return normalizeDate(value)
}

internal fun RemoteUniBackendServiceEngine.parseDateTimeForSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    if (value.length >= 16 && value[2] == '/' && value[5] == '/') {
        val day = value.substring(0, 2).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(3, 5).toLongOrNull() ?: return Long.MIN_VALUE
        val year = value.substring(6, 10).toLongOrNull() ?: return Long.MIN_VALUE
        val hour = value.substring(11, 13).toLongOrNull() ?: 0L
        val minute = value.substring(14, 16).toLongOrNull() ?: 0L
        return (((year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute
    }
    if (value.length >= 10 && value[4] == '-' && value[7] == '-') {
        val year = value.substring(0, 4).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(5, 7).toLongOrNull() ?: return Long.MIN_VALUE
        val day = value.substring(8, 10).toLongOrNull() ?: return Long.MIN_VALUE
        val hour = value.drop(11).take(2).toLongOrNull() ?: 0L
        val minute = value.drop(14).take(2).toLongOrNull() ?: 0L
        return (((year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute
    }
    return Long.MIN_VALUE
}

internal fun RemoteUniBackendServiceEngine.expandEndpoint(
    endpointTemplate: String,
    pathParams: Map<String, String>
): String {
    var endpoint = endpointTemplate
    pathParams.forEach { (key, value) -> endpoint = endpoint.replace("{$key}", value) }
    return endpoint
}

internal fun RemoteUniBackendServiceEngine.buildDisplayName(
    profile: JsonObject,
    fallback: String
): String {
    val name = profile.firstString("nome", "name").orEmpty()
    val surname = profile.firstString("cognome", "surname").orEmpty()
    val fullName =
        listOf(name, surname).filter { it.isNotBlank() }.joinToString(" ").trim()

    return if (fullName.isBlank()) {
        fallback.substringBefore("@")
    } else {
        fullName
    }
}

internal fun RemoteUniBackendServiceEngine.normalizeDate(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 10 && value[4] == '-' && value[7] == '-') {
        return "${value.substring(8, 10)}/${value.substring(5, 7)}/${value.substring(0, 4)}"
    }
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        return value.substring(0, 10)
    }
    return value.take(16)
}

internal fun RemoteUniBackendServiceEngine.mergeDateAndTime(date: String?, time: String?): String {
    val normalizedDate = normalizeDate(date) ?: "-"
    val cleanTime =
        time?.takeIf { it.isNotBlank() }?.let {
            if (it.length >= 5) it.takeLast(8).take(5) else it
        }
    if (!cleanTime.isNullOrBlank()) return "$normalizedDate $cleanTime"
    if (date != null && Regex("""(?:T|\s)\d{1,2}:\d{2}""").containsMatchIn(date)) {
        val parsed = com.anto426.unisdk.backend.model.parseExamRoundDateTimeOrNull(date) ?: return date
        return "${normalizeDate(parsed.date.toString())} ${parsed.time}"
    }
    return normalizedDate
}

internal fun RemoteUniBackendServiceEngine.normalizeClockValue(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 5 && value[2] == ':') {
        return value.take(5)
    }
    val timeToken =
        Regex("""\d{1,2}:\d{2}""").find(value)?.value ?: return value.take(5)
    return timeToken.padStart(5, '0')
}

internal fun RemoteUniBackendServiceEngine.normalizeMoney(raw: String?): String? {
    val cents = parseMoneyToCents(raw) ?: return null
    return formatMoneyFromCents(cents)
}

internal fun RemoteUniBackendServiceEngine.parseMoneyToCents(raw: String?): Long? {
    val original = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val cleaned =
        original.replace("EUR", "", ignoreCase = true)
            .replace("\u20AC", "")
            .replace(" ", "")
    if (cleaned.isBlank()) {
        return null
    }

    val normalized =
        when {
            cleaned.contains('.') && cleaned.contains(',') -> {
                cleaned.replace(".", "").replace(",", ".")
            }

            cleaned.contains(',') -> cleaned.replace(",", ".")
            else -> cleaned
        }

    val value = normalized.toDoubleOrNull() ?: return null
    return (value * 100).toLong()
}

internal fun RemoteUniBackendServiceEngine.formatMoneyFromCents(cents: Long): String {
    val absolute = abs(cents)
    val units = absolute / 100
    val decimals = (absolute % 100).toString().padStart(2, '0')
    val sign = if (cents < 0) "-" else ""
    return "EUR $sign$units.$decimals"
}
