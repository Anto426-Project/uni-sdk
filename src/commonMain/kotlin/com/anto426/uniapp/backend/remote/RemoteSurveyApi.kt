package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.SurveyFirstPageData
import com.anto426.uniapp.backend.model.SurveySaveRequest
import kotlinx.serialization.json.JsonObject
import uniapp.composeapp.generated.resources.Res
import uniapp.composeapp.generated.resources.StringResource
import uniapp.composeapp.generated.resources.getString
import uniapp.composeapp.generated.resources.backend_mat_id_missing
import uniapp.composeapp.generated.resources.backend_survey_adcod_invalid
import uniapp.composeapp.generated.resources.backend_survey_course_id_invalid
import uniapp.composeapp.generated.resources.backend_survey_empty_payload
import uniapp.composeapp.generated.resources.backend_survey_save_completed
import uniapp.composeapp.generated.resources.backend_survey_student_id_missing

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyFirstPageByCategory(
    user: BackendUser,
    courseId: String,
    tagList: String,
): SurveyFirstPageData {
    val normalizedCourseId =
        courseId.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(localized(Res.string.backend_survey_course_id_invalid))
    val studentId =
        user.stuId?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(localized(Res.string.backend_survey_student_id_missing))

    val payload =
        getSurveyProxyJson(
            user = user,
            endpointTemplate = ApiConfig.surveyFirstPageProxyEndpoint,
            pathParams = mapOf("courseId" to normalizedCourseId),
            queryParams =
                mapOf(
                    "studentId" to studentId,
                    "tagList" to
                            tagList.trim().takeIf { it.isNotBlank() },
                ),
        )
            ?: throw IllegalStateException(
                localized(Res.string.backend_survey_empty_payload)
            )

    return parseSurveyFirstPage(payload)
}

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyCompilationStatusByCategory(
    user: BackendUser,
    adCod: String,
): Boolean {
    val normalizedAdCod =
        adCod.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(localized(Res.string.backend_survey_adcod_invalid))
    val matId =
        user.matId?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(localized(Res.string.backend_mat_id_missing))

    val payload =
        getSurveyProxyJson(
            user = user,
            endpointTemplate = ApiConfig.surveyCompilationStatusProxyEndpoint,
            pathParams = mapOf("adCod" to normalizedAdCod),
            queryParams = mapOf("matId" to matId),
        )

    return parseSurveyCompilationStatus(payload)
}

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyQuestionsByCategory(
    user: BackendUser,
    courseId: String,
    request: SurveySaveRequest,
): SurveyFirstPageData {
    val normalizedCourseId =
        courseId.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(localized(Res.string.backend_survey_course_id_invalid))

    val response =
        putSurveyProxyJson(
            user = user,
            endpointTemplate = ApiConfig.surveyFirstPageProxyEndpoint,
            pathParams = mapOf("courseId" to normalizedCourseId),
            payload = buildSurveyCompiledBody(request),
        )

    val payload =
        response.payload
            ?: throw IllegalStateException(
                localized(Res.string.backend_survey_empty_payload)
            )
    if (response.statusCode !in 200..299) {
        throw IllegalStateException(
            extractErrorMessage(payload)
                ?: localized(Res.string.backend_survey_empty_payload)
        )
    }

    return parseSurveyFirstPage(
        payload = payload,
        fallbackUserCompId = request.userCompId,
        fallbackQuestCompId = request.questCompId,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.saveSurveyByCategory(
    user: BackendUser,
    courseId: String,
    request: SurveySaveRequest,
): String {
    val normalizedCourseId =
        courseId.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(localized(Res.string.backend_survey_course_id_invalid))

    val response =
        putSurveyProxyJson(
            user = user,
            endpointTemplate = ApiConfig.surveySaveProxyEndpoint,
            pathParams = mapOf("courseId" to normalizedCourseId),
            payload = buildSurveyCompiledBody(request),
        )

    val message =
        extractBookingMessage(response.payload)
            ?: extractErrorMessage(response.payload)
            ?: localized(Res.string.backend_survey_save_completed)

    if (response.statusCode !in 200..299) {
        throw IllegalStateException(message)
    }

    val explicitSuccess =
        (response.payload as? JsonObject)?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess == false) {
        throw IllegalStateException(message)
    }

    return message
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}

