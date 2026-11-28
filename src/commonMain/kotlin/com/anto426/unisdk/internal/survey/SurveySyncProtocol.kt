package com.anto426.unisdk.internal.survey

import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.Res
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.backendString
import com.anto426.unisdk.internal.network.arrayOrNull
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstDelimitedString
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.putNumericOrString
import com.anto426.unisdk.model.SurveyAnswerOption
import com.anto426.unisdk.model.SurveyCourse
import com.anto426.unisdk.model.SurveyForm
import com.anto426.unisdk.model.SurveyPage
import com.anto426.unisdk.model.SurveyPageSubmission
import com.anto426.unisdk.model.SurveyQuestion
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Parses `POST /api/v1/questionari/elenco` response data:
 * `[{ academicYear, description, adsceId, compiled, enabled, modules: [{ description, professor, udId, tags }] }]`
 */
internal fun UniBackendEngine.extractSurveyCourses(
    payload: JsonElement?,
): List<SurveyCourse> {
    val result = mutableListOf<SurveyCourse>()
    extractObjects(payload).forEachIndexed { index, course ->
        val courseId = course.firstString("adsceId", "courseId", "adCod", "adId")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return@forEachIndexed
        val baseTitle = course.firstString("description", "courseTitle", "title", "des")
            ?: "Questionario ${index + 1}"
        val compiled = course.firstBoolean("compiled", "compilato") ?: false
        val enabled = course.firstBoolean("enabled", "abilitato") ?: false
        val adCod = course.firstString("adCod", "courseCode", "code") ?: courseId

        val modules = course.arrayOrNull("modules")
        if (modules != null && modules.isNotEmpty()) {
            modules.mapNotNull { it as? JsonObject }.forEach { module ->
                val tags = module.firstDelimitedString("tags", "tagList", "tag_list")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: return@forEach
                val moduleTitle = module.firstString("description", "title")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.equals(baseTitle, ignoreCase = true) }
                val title = if (moduleTitle != null) "$baseTitle - $moduleTitle" else baseTitle
                result += SurveyCourse(
                    courseId = courseId,
                    title = title,
                    tagList = tags,
                    adCod = adCod,
                    professor = module.firstString("professor", "docente") ?: course.firstString("professor", "docente"),
                    completed = compiled,
                    enabled = enabled,
                )
            }
        } else {
            val tags = course.firstDelimitedString("tags", "tagList", "tag_list")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@forEachIndexed
            result += SurveyCourse(
                courseId = courseId,
                title = baseTitle,
                tagList = tags,
                adCod = adCod,
                professor = course.firstString("professor", "docente"),
                completed = compiled,
                enabled = enabled,
            )
        }
    }
    return result.distinctBy { "${it.courseId}|${it.tagList}" }
}

/**
 * Parses `azione: "inizia"` response data:
 * `{ compilation: "<token>", page: { pageId?, questions: [{ id, text, pageId, format, answers: [{ id, text, format }] }] } }`
 */
internal fun UniBackendEngine.parseSurveyStartResponse(
    payload: JsonElement,
): SurveyForm {
    val root = payload as? JsonObject
        ?: throw UniSdkException(backendString(Res.string.backend_survey_page_not_found))
    val compilation = root.firstString("compilation", "questCompId")
    val pageObj = root.objectOrNull("page")
        ?: throw UniSdkException(backendString(Res.string.backend_survey_page_not_found))
    val parsedPage = parseV1SurveyPage(pageObj, fallbackIndex = 0)
    if (parsedPage.questions.isEmpty()) {
        throw UniSdkException(backendString(Res.string.backend_survey_page_not_found))
    }
    return SurveyForm(
        userCompId = compilation,
        questCompId = compilation,
        pages = listOf(parsedPage),
    )
}

/**
 * Parses `azione: "pagine"` response data:
 * `{ pages: [{ pageId, questions: [...] }] }`
 */
internal fun UniBackendEngine.parseSurveyPagesResponse(
    payload: JsonElement,
    compilation: String?,
    fallbackUserCompId: String?,
): SurveyForm {
    val root = payload as? JsonObject
    val pagesArray = root?.arrayOrNull("pages") ?: (payload as? JsonArray)
        ?: throw UniSdkException(backendString(Res.string.backend_survey_page_not_found))
    val pages = pagesArray
        .mapIndexedNotNull { index, node ->
            val obj = node as? JsonObject ?: return@mapIndexedNotNull null
            parseV1SurveyPage(obj, fallbackIndex = index)
        }
        .filter { it.questions.isNotEmpty() }
    if (pages.isEmpty()) {
        throw UniSdkException(backendString(Res.string.backend_survey_page_not_found))
    }
    val resolvedCompilation = root?.firstString("compilation") ?: compilation
    return SurveyForm(
        userCompId = fallbackUserCompId?.takeIf { it.isNotBlank() } ?: resolvedCompilation,
        questCompId = resolvedCompilation,
        pages = pages,
    )
}

private fun parseV1SurveyPage(
    pageObj: JsonObject,
    fallbackIndex: Int,
): SurveyPage {
    val pageIdFromObj = pageObj.firstString("pageId", "page", "id")
    val questionsArray = pageObj.arrayOrNull("questions") ?: JsonArray(emptyList())
    val questions = questionsArray.mapNotNull { questionNode ->
        val question = questionNode as? JsonObject ?: return@mapNotNull null
        val questionId = question.firstString("id", "questionId") ?: return@mapNotNull null
        val questionText = question.firstString("text", "questionText", "question", "title") ?: ""
        val questionPageId = question.firstString("pageId", "page") ?: pageIdFromObj ?: (fallbackIndex + 1).toString()
        val format = question.firstString("format", "questionFormat", "type")?.lowercase().orEmpty()
        val explicitRequired = question.firstBoolean("required", "mandatory", "isRequired")
        val explicitOptional = question.firstBoolean("optional", "isOptional")

        val answersArray = question.arrayOrNull("answers") ?: JsonArray(emptyList())
        val answers = answersArray.mapNotNull { answerNode ->
            val answer = answerNode as? JsonObject ?: return@mapNotNull null
            val answerId = answer.firstString("id", "answerId") ?: return@mapNotNull null
            val answerText = answer.firstString("text", "answerText", "value") ?: ""
            val answerFormat = answer.firstString("format")?.lowercase().orEmpty()
            SurveyAnswerOption(
                answerId = answerId,
                answerText = answerText,
                freeText = answerFormat == "open_text" || answerText.isSurveyFreeTextLabel(),
            )
        }

        val isMultiple = format == "multiple_choice" || format == "hybrid_multiple_choice"
        val isHybrid = format == "hybrid_single_choice" || format == "hybrid_multiple_choice"

        SurveyQuestion(
            questionId = questionId,
            questionText = questionText,
            answers = answers,
            pageId = questionPageId,
            multipleChoice = isMultiple,
            freeTextEnabled = isHybrid || answers.any { it.freeText },
            required = explicitRequired
                ?: explicitOptional?.let { !it }
                ?: !questionText.isSurveyOptionalQuestionLabel(),
            requiredFromPayload = explicitRequired != null || explicitOptional != null,
        )
    }
    val resolvedPageId = pageIdFromObj
        ?: questions.firstOrNull()?.pageId?.takeIf { it.isNotBlank() }
        ?: (fallbackIndex + 1).toString()
    return SurveyPage(pageId = resolvedPageId, questions = questions)
}

internal fun buildV1SurveyPageSubmission(page: SurveyPageSubmission): JsonObject = buildJsonObject {
    putNumericOrString("pageId", page.pageId)
    put("answers", buildJsonArray {
        page.ansBodyDto.forEach { answer ->
            add(buildJsonObject {
                putNumericOrString("questionId", answer.questionId)
                putNumericOrString("answerId", answer.answerId)
                put("text", answer.answerBody)
            })
        }
    })
}

internal fun buildV1SurveyPagesArray(pages: List<SurveyPageSubmission>): JsonArray = buildJsonArray {
    pages.forEach { page -> add(buildV1SurveyPageSubmission(page)) }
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
