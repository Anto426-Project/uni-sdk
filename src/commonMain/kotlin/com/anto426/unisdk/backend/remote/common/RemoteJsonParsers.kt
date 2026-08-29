package com.anto426.unisdk.backend.remote.common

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

internal fun RemoteUniBackendServiceEngine.parseJson(raw: String): JsonElement? {
    if (raw.isBlank()) {
        return null
    }
    return runCatching { json.parseToJsonElement(raw) }.getOrNull()
}

internal fun RemoteUniBackendServiceEngine.extractErrorMessage(payload: JsonElement?): String? {
    return when (payload) {
        is JsonObject ->
            payload.firstString(
                "message",
                "messaggio",
                "error",
                "errore",
                "detail",
                "description",
            )

        is JsonPrimitive -> payload.contentOrNull()?.takeIf { it.isNotBlank() }
        else -> null
    }
}

internal fun RemoteUniBackendServiceEngine.extractObjectsDeep(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    fun add(item: JsonObject) {
        val key = item.toString()
        if (seen.add(key)) {
            collected += item
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonObject -> {
                add(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if ((content.startsWith("{") && content.endsWith("}")) ||
                    (content.startsWith("[") &&
                            content.endsWith("]"))
                ) {
                    walk(parseJson(content))
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return if (collected.isNotEmpty()) {
        collected
    } else {
        extractObjects(payload)
    }
}

internal fun RemoteUniBackendServiceEngine.extractObjects(payload: JsonElement?): List<JsonObject> {
    return when (payload) {
        is JsonArray -> payload.mapNotNull { it as? JsonObject }
        is JsonObject -> {
            val preferredKeys =
                listOf(
                    "items",
                    "data",
                    "result",
                    "results",
                    "list",
                    "elenco",
                    "output"
                )
            preferredKeys.forEach { key ->
                val array = payload[key] as? JsonArray
                if (array != null) {
                    return array.mapNotNull { it as? JsonObject }
                }
            }
            val firstNestedArray =
                payload.values.firstNotNullOfOrNull { it as? JsonArray }
            if (firstNestedArray != null) {
                firstNestedArray.mapNotNull { it as? JsonObject }
            } else {
                listOf(payload)
            }
        }

        else -> emptyList()
    }
}
