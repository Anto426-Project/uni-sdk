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

import kotlinx.serialization.json.JsonObject

internal suspend fun UniBackendEngine.fetchSurveyFirstPage(
    user: BackendUser,
    courseId: String,
    tagList: String,
): SurveyForm {
    val normalizedCourseId =
        courseId.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_course_id_invalid))
    val studentId =
        user.stuId?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(localized(Res.string.backend_survey_student_id_missing))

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
            ?: throw UniSdkException(
                localized(Res.string.backend_survey_empty_payload)
            )

    return parseSurveyFirstPage(payload)
}

internal suspend fun UniBackendEngine.fetchSurveyCourses(
    user: BackendUser,
): List<SurveyCourse> =
    extractSurveyCourses(loadSurveyPayload(user))

internal suspend fun UniBackendEngine.fetchSurveyCompilationStatus(
    user: BackendUser,
    adCod: String,
): Boolean {
    val normalizedAdCod =
        adCod.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_adcod_invalid))
    val matId =
        user.matId?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(localized(Res.string.backend_mat_id_missing))

    val payload =
        getSurveyProxyJson(
            user = user,
            endpointTemplate = ApiConfig.surveyCompilationStatusProxyEndpoint,
            queryParams =
                mapOf(
                    "matId" to matId,
                    "adCod" to normalizedAdCod,
                ),
        )

    return parseSurveyCompilationStatus(payload)
}

internal suspend fun UniBackendEngine.fetchSurveyQuestions(
    user: BackendUser,
    courseId: String,
    request: SurveySaveRequest,
): SurveyForm {
    val normalizedCourseId =
        courseId.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_course_id_invalid))

    val response =
        putSurveyProxyJson(
            user = user,
            endpointTemplate = ApiConfig.surveyFirstPageProxyEndpoint,
            pathParams = mapOf("courseId" to normalizedCourseId),
            payload = buildSurveyCompiledBody(request),
        )

    val payload =
        response.payload
            ?: throw UniSdkException(
                localized(Res.string.backend_survey_empty_payload)
            )
    if (response.statusCode !in 200..299) {
        throw UniSdkException(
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

internal suspend fun UniBackendEngine.submitSurveyAnswers(
    user: BackendUser,
    courseId: String,
    request: SurveySaveRequest,
): String {
    val normalizedCourseId =
        courseId.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(localized(Res.string.backend_survey_course_id_invalid))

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
        throw UniSdkException(UniSdkErrorCode.SURVEY_REQUEST_FAILED)
    }

    val explicitSuccess =
        (response.payload as? JsonObject)?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess == false) {
        throw UniSdkException(UniSdkErrorCode.SURVEY_REQUEST_FAILED)
    }

    return message
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
