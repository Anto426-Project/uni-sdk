package com.anto426.unisdk.internal.survey

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun UniBackendEngine.parseSurveyFirstPage(
    payload: JsonElement,
    fallbackUserCompId: String? = null,
    fallbackQuestCompId: String? = null,
): SurveyForm {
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

    return SurveyForm(
        userCompId = userCompId,
        questCompId = questCompId,
        pages = pages,
    )
}

private fun UniBackendEngine.extractFirstSurveyString(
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

private fun UniBackendEngine.extractSurveyPages(element: JsonElement?): List<SurveyPage> {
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

private fun UniBackendEngine.parseSurveyParagraphs(
    paragraphArray: JsonArray,
): List<SurveyPage> {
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
                        SurveyAnswerOption(
                            answerId = answerId,
                            answerText = answerText,
                            freeText = answerText.isSurveyFreeTextLabel(),
                        )
                    }

                SurveyQuestion(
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

        SurveyPage(pageId = pageId, questions = questions)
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

internal fun UniBackendEngine.parseSurveyCompilationStatus(payload: JsonElement?): Boolean {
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

internal fun UniBackendEngine.buildSurveySaveBody(request: SurveySaveRequest): JsonObject {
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

internal fun UniBackendEngine.buildSurveyCompiledBody(
    request: SurveySaveRequest,
): JsonObject =
    buildJsonObject {
        put("compiledSurveyDto", buildSurveySaveBody(request))
    }

private fun UniBackendEngine.buildSurveyAnswerBody(answer: SurveyAnswerSubmission): JsonObject {
    return buildJsonObject {
        put("questionId", answer.questionId)
        put("answerId", answer.answerId)
        put("answerBody", answer.answerBody)
    }
}

internal suspend fun UniBackendEngine.loadSurveyPayload(user: BackendUser): JsonElement? {
    val matId = user.matId
    var firstError: Throwable? = null
    val proxyListPayload =
        if (matId.isNullOrBlank()) {
            null
        } else {
            try {
                getSurveyProxyJson(
                    user = user,
                    endpointTemplate = ApiConfig.surveyListProxyEndpoint,
                    queryParams = mapOf("matId" to matId),
                )
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (error is UniSdkFailure && error.errorCode in setOf(
                        UniSdkErrorCode.SESSION_INVALID,
                        UniSdkErrorCode.PASSWORD_INVALID,
                        UniSdkErrorCode.AUTH_INVALID_CREDENTIALS,
                        UniSdkErrorCode.SESSION_EXPIRED_LOGIN_AGAIN,
                    )) throw error
                firstError = error
                null
            }
        }
    val statusPayload =
        if (matId.isNullOrBlank()) {
            null
        } else {
            try {
                getAcademicJson(
                    user = user,
                    endpointTemplate = ApiConfig.surveyStatusEndpoint,
                    pathParams = mapOf("matId" to matId),
                    queryParams =
                        mapOf(
                            "questFilter" to "A",
                            "optionalFields" to "statoLink",
                            "fields" to "adsceId,statoLink",
                        ),
                )
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (error is UniSdkFailure && error.errorCode in setOf(
                        UniSdkErrorCode.SESSION_INVALID,
                        UniSdkErrorCode.PASSWORD_INVALID,
                        UniSdkErrorCode.AUTH_INVALID_CREDENTIALS,
                        UniSdkErrorCode.SESSION_EXPIRED_LOGIN_AGAIN,
                    )) throw error
                if (firstError == null) firstError = error
                null
            }
        }
    val syncPayload =
        if (proxyListPayload == null) {
            optionalRemoteValue { getSyncJson(user = user, serviceId = SyncServiceId.SURVEYS, params = JsonNull) }
        } else {
            null
        }

    if (syncPayload == null && proxyListPayload == null && statusPayload == null) {
        val errorToThrow = firstError
        if (errorToThrow != null) throw errorToThrow
        return null
    }

    return buildJsonObject {
        syncPayload?.let { put("syncSurveyPayload", it) }
        proxyListPayload?.let { put("proxySurveyPayload", it) }
        statusPayload?.let { put("surveyStatusPayload", it) }
    }
}

internal fun UniBackendEngine.extractSurveyCourses(
    payload: JsonElement?,
): List<SurveyCourse> {
    val root = payload as? JsonObject
    val surveyPayloads =
        if (root != null) {
            listOfNotNull(
                root["proxySurveyPayload"],
                root["syncSurveyPayload"],
            )
        } else {
            listOfNotNull(payload)
        }
    val statusPayload = root?.get("surveyStatusPayload")

    val statusByCourseId = mutableMapOf<String, JsonObject>()
    extractObjectsDeep(statusPayload).forEach { item ->
        val key =
            item.firstString("adsceId", "courseId", "adCod", "adId")
                ?: return@forEach
        statusByCourseId[key] = item
    }

    val candidates = mutableListOf<JsonObject>()

    surveyPayloads.forEach { surveyPayload ->
        extractObjectsDeep(surveyPayload).forEach { item ->
            val modules = item["modules"] as? JsonArray
            if (modules != null) {
                modules.mapNotNull { it as? JsonObject }.forEach { module ->
                    val merged =
                        JsonObject(
                            item.toMutableMap().apply {
                                putAll(module)
                                remove("modules")
                            },
                        )
                    candidates += merged
                }
            }

            val splitCourses = item["splitCourses"] as? JsonArray
            if (splitCourses != null) {
                splitCourses.mapNotNull { it as? JsonObject }.forEach { splitCourse ->
                    val merged =
                        JsonObject(
                            item.toMutableMap().apply {
                                putAll(splitCourse)
                                remove("splitCourses")
                            },
                        )
                    candidates += merged
                }
            }

            if (looksLikeSurveyItem(item)) {
                candidates += item
            }
        }
    }

    return candidates
        .distinctBy { surveyIdentityKey(it) }
        .mapIndexedNotNull { index, item ->
            val courseId =
                item.firstString("courseId", "adsceId", "adCod", "adId")
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                    ?: return@mapIndexedNotNull null
            val statusItem = statusByCourseId[courseId]
            if (statusByCourseId.isNotEmpty() && statusItem == null) {
                return@mapIndexedNotNull null
            }

            val title =
                item.firstString(
                    "courseTitle",
                    "titolo",
                    "title",
                    "des",
                    "description",
                    "nome",
                    "name",
                    "questionario",
                    "survey",
                )
                    ?: "Questionario ${index + 1}"

            val tags =
                item.firstDelimitedString("tags", "tagList", "tag_list")
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                    ?: return@mapIndexedNotNull null

            val statoLink =
                statusItem?.firstInt("statoLink", "statusLink", "stato_link")
                    ?: item.firstInt("statoLink", "statusLink", "stato_link")
            val compiled =
                statusItem?.firstBoolean("compiled", "compilato")
                    ?: statoLink?.let { it == 1 }
                    ?: item.firstBoolean("compiled", "compilato")
            val enabled =
                statusItem?.firstBoolean("enabled", "abilitato")
                    ?: statoLink?.let { it != 0 }
                    ?: item.firstBoolean("enabled", "abilitato")
                    ?: false

            SurveyCourse(
                courseId = courseId,
                title = title,
                tagList = tags,
                adCod = item.firstString("adCod", "courseCode", "codice") ?: courseId,
                professor = item.firstString("professor", "docente"),
                completed = compiled == true,
                enabled = enabled,
            )
        }
        .distinctBy { course -> "${course.courseId}|${course.tagList}" }
}

private fun looksLikeSurveyItem(item: JsonObject): Boolean =
    item.firstString(
        "courseTitle",
        "questionario",
        "survey",
        "titolo",
        "title",
        "module",
        "modulo",
        "tagList",
    ) != null ||
        item.firstInt("statoLink", "statusLink", "stato_link") != null ||
        item.firstString("courseId", "adsceId", "adCod", "adId") != null

private fun surveyIdentityKey(item: JsonObject): String =
    listOfNotNull(
        item.firstString("courseId", "adsceId", "id", "questionnaireId"),
        item.firstString("module", "modulo"),
        item.firstString("moduleNumber", "moduleNo", "numeroModulo", "numModulo"),
        item.firstString("professor", "docente"),
        item.firstString("tags"),
        item.firstDelimitedString("tagList", "tag_list"),
        item.firstString("userCompId"),
        item.firstString("questCompId"),
        item.firstString(
            "courseTitle",
            "title",
            "titolo",
            "questionario",
            "survey",
        ),
    )
        .joinToString("|")
        .ifBlank { item.toString() }

