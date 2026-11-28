package com.anto426.unisdk.internal.survey

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.Res
import com.anto426.unisdk.internal.engine.StringResource
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.getString
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.network.putNumericOrString
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.SurveyCourse
import com.anto426.unisdk.model.SurveyForm
import com.anto426.unisdk.model.SurveySaveRequest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Native UniMol 4.0.0 survey service using:
 * - `POST /api/v1/questionari/elenco`
 * - `POST /api/v1/questionari/compilazione` (`azione`: `"inizia"`, `"pagine"`, `"conferma"`)
 */
internal suspend fun UniBackendEngine.fetchSurveyCourses(
    user: BackendUser,
): List<SurveyCourse> {
    val payload = postV1Data(
        url = ApiConfig.surveysEndpoint,
        user = user,
        fallbackError = UniSdkErrorCode.SURVEY_REQUEST_FAILED,
    )
    return extractSurveyCourses(payload)
}

internal suspend fun UniBackendEngine.fetchSurveyCompilationStatus(
    user: BackendUser,
    adCod: String,
): Boolean {
    val normalizedAdCod = adCod.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_adcod_invalid))

    val courses = fetchSurveyCourses(user)
    val matched = courses.firstOrNull { course ->
        course.courseId.equals(normalizedAdCod, ignoreCase = true) ||
            course.adCod?.equals(normalizedAdCod, ignoreCase = true) == true
    }
    return matched?.completed == true
}

internal suspend fun UniBackendEngine.fetchSurveyFirstPage(
    user: BackendUser,
    courseId: String,
    tagList: String,
): SurveyForm {
    val normalizedCourseId = courseId.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_course_id_invalid))

    val payload = postV1Data(
        url = ApiConfig.surveyCompilationEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "inizia")
            putNumericOrString("adsceId", normalizedCourseId)
            put("tags", tagList.trim())
        },
        fallbackError = UniSdkErrorCode.SURVEY_REQUEST_FAILED,
    )
    return parseSurveyStartResponse(payload)
}

internal suspend fun UniBackendEngine.fetchSurveyQuestions(
    user: BackendUser,
    courseId: String,
    request: SurveySaveRequest,
): SurveyForm {
    courseId.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_course_id_invalid))

    val firstPage = request.surveyPageDtos.firstOrNull()
        ?: throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)

    val payload = postV1Data(
        url = ApiConfig.surveyCompilationEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "pagine")
            put("compilation", request.questCompId)
            put("page", buildV1SurveyPageSubmission(firstPage))
        },
        fallbackError = UniSdkErrorCode.SURVEY_REQUEST_FAILED,
    )
    return parseSurveyPagesResponse(
        payload = payload,
        compilation = request.questCompId,
        fallbackUserCompId = request.userCompId,
    )
}

internal suspend fun UniBackendEngine.submitSurveyAnswers(
    user: BackendUser,
    courseId: String,
    request: SurveySaveRequest,
): String {
    courseId.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_course_id_invalid))

    postV1Data(
        url = ApiConfig.surveyCompilationEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "conferma")
            put("compilation", request.questCompId)
            put("pages", buildV1SurveyPagesArray(request.surveyPageDtos))
        },
        fallbackError = UniSdkErrorCode.SURVEY_REQUEST_FAILED,
        allowPrimitiveData = true,
        allowNullData = true,
    )
    return localized(Res.string.backend_survey_save_completed)
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
