package com.anto426.unisdk.backend.remote.survey

import com.anto426.unisdk.errors.*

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

internal fun RemoteUniBackendServiceEngine.parseSurveyFirstPage(
    payload: JsonElement,
    fallbackUserCompId: String? = null,
    fallbackQuestCompId: String? = null,
): SurveyFirstPageData {
    val root = payload as? JsonObject
    val result = root?.get("result") ?: payload

    val userCompId =
        extractFirstSurveyString(result, "userCompId")
            ?: root?.firstString("userCompId")
            ?: fallbackUserCompId
    val questCompId =
        extractFirstSurveyString(result, "questCompId")
            ?: root?.firstString("questCompId")
            ?: fallbackQuestCompId
    val pages =
        extractSurveyPages(result).ifEmpty {
            throw UniSdkException(
                backendString(Res.string.backend_survey_page_not_found)
            )
        }

    return SurveyFirstPageData(
        userCompId = userCompId,
        questCompId = questCompId,
        pages = pages,
    )
}

private fun RemoteUniBackendServiceEngine.extractFirstSurveyString(
    element: JsonElement?,
    key: String,
): String? {
    when (element) {
        is JsonObject -> {
            element.firstString(key)?.let { value -> return value }
            element.values.forEach { child ->
                extractFirstSurveyString(child, key)?.let { value -> return value }
            }
        }

        is JsonArray -> {
            element.forEach { child ->
                extractFirstSurveyString(child, key)?.let { value -> return value }
            }
        }

        else -> Unit
    }
    return null
}

private fun RemoteUniBackendServiceEngine.extractSurveyPages(element: JsonElement?): List<SurveyPageData> {
    return when (element) {
        is JsonArray -> element.flatMap { node -> extractSurveyPages(node) }
        is JsonObject -> {
            val paragraphArray =
                (element["paragraph"] as? JsonArray)
                    ?: (element["paragraphs"] as? JsonArray)
            if (paragraphArray != null) {
                parseSurveyParagraphs(paragraphArray)
            } else {
                listOfNotNull(
                    element["result"],
                    element["data"],
                    element["pages"],
                )
                    .flatMap { child -> extractSurveyPages(child) }
            }
        }

        else -> emptyList()
    }
}

private fun RemoteUniBackendServiceEngine.parseSurveyParagraphs(
    paragraphArray: JsonArray,
): List<SurveyPageData> {
    return paragraphArray.mapIndexedNotNull { index, node ->
        val paragraph = node as? JsonObject ?: return@mapIndexedNotNull null
        val pageId =
            paragraph.firstString("pageId", "id", "paragraphId")
                ?: (index + 1).toString()
        val questionsArray =
            paragraph["questions"] as? JsonArray ?: JsonArray(emptyList())
        val questions =
            questionsArray.mapNotNull { questionNode ->
                val question =
                    questionNode as? JsonObject
                        ?: return@mapNotNull null
                val questionId =
                    question.firstString("questionId", "id")
                        ?: return@mapNotNull null
                val questionText =
                    question.firstString(
                        "questionText",
                        "question",
                        "text",
                        "title"
                    )
                        ?: ""
                val questionFormat =
                    question.firstString(
                        "questionFormat",
                        "format",
                        "type",
                    )
                        ?.uppercase()
                        .orEmpty()
                val explicitRequired =
                    question.firstBoolean(
                        "required",
                        "mandatory",
                        "obbligatorio",
                        "isRequired",
                        "isMandatory",
                        "requiredFlg",
                        "mandatoryFlg",
                        "obbligatorioFlg",
                    )
                val explicitOptional =
                    question.firstBoolean(
                        "optional",
                        "opzionale",
                        "facoltativo",
                        "isOptional",
                        "optionalFlg",
                        "opzionaleFlg",
                    )
                val answersArray =
                    question["answers"] as? JsonArray
                        ?: JsonArray(emptyList())
                val answers =
                    answersArray.mapNotNull { answerNode ->
                        val answer =
                            answerNode as? JsonObject
                                ?: return@mapNotNull null
                        val answerId =
                            answer.firstString("answerId", "id")
                                ?: return@mapNotNull null
                        val answerText =
                            answer.firstString(
                                "answerText",
                                "text",
                                "value"
                            )
                                ?: ""
                        SurveyAnswerOptionData(
                            answerId = answerId,
                            answerText = answerText,
                            freeText = answerText.isSurveyFreeTextLabel(),
                        )
                    }

                SurveyQuestionData(
                    questionId = questionId,
                    questionText = questionText,
                    answers = answers,
                    pageId = pageId,
                    multipleChoice = questionFormat == "MULTIPLE_CHOICE",
                    freeTextEnabled =
                        questionFormat.contains("HYBRID") ||
                                answers.any { answer -> answer.freeText },
                    required =
                        explicitRequired
                            ?: explicitOptional?.let { optional -> !optional }
                            ?: !questionText.isSurveyOptionalQuestionLabel(),
                    requiredFromPayload =
                        explicitRequired != null || explicitOptional != null,
                )
            }

        SurveyPageData(pageId = pageId, questions = questions)
    }
}

private fun String.isSurveyFreeTextLabel(): Boolean {
    val normalized = trim().lowercase()
    return normalized == "altro" ||
            normalized == "ulteriori suggerimenti" ||
            normalized.contains("suggeriment")
}

private fun String.isSurveyOptionalQuestionLabel(): Boolean {
    val normalized = trim().lowercase()
    return normalized.contains("suggeriment") ||
            normalized.contains("comment") ||
            normalized.contains("osservazion")
}

internal fun RemoteUniBackendServiceEngine.parseSurveyCompilationStatus(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject ?: return false
    root.firstBoolean("result", "compiled", "surveyCompilationStatus", "status")?.let {
        return it
    }
    root.firstInt("result", "status", "statoLink")?.let {
        return it == 1
    }
    root.objectOrNull("result")?.let { resultObj ->
        resultObj.firstBoolean("compiled", "status")?.let {
            return it
        }
        resultObj.firstInt("statoLink", "status")?.let {
            return it == 1
        }
    }
    return false
}

internal fun RemoteUniBackendServiceEngine.buildSurveySaveBody(request: SurveySaveRequest): JsonObject {
    return buildJsonObject {
        put("studentId", request.studentId)
        put("userCompId", request.userCompId)
        put("questCompId", request.questCompId)
        put(
            "surveyPageDtos",
            buildJsonArray {
                request.surveyPageDtos.forEach { page ->
                    add(
                        buildJsonObject {
                            put("pageId", page.pageId)
                            put(
                                "ansBodyDto",
                                buildJsonArray {
                                    page.ansBodyDto
                                        .forEach { answer
                                            ->
                                            add(
                                                buildSurveyAnswerBody(
                                                    answer
                                                )
                                            )
                                        }
                                },
                            )
                        }
                    )
                }
            },
        )
    }
}

internal fun RemoteUniBackendServiceEngine.buildSurveyCompiledBody(
    request: SurveySaveRequest,
): JsonObject =
    buildJsonObject {
        put("compiledSurveyDto", buildSurveySaveBody(request))
    }

private fun RemoteUniBackendServiceEngine.buildSurveyAnswerBody(answer: SurveyAnswerBodyDto): JsonObject {
    return buildJsonObject {
        put("questionId", answer.questionId)
        put("answerId", answer.answerId)
        put("answerBody", answer.answerBody)
    }
}
