package com.anto426.unisdk.backend

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.cineca.*
import com.anto426.unisdk.backend.remote.survey.*
import com.anto426.unisdk.backend.remote.migration.LegacyFeatureRoute
import com.anto426.unisdk.backend.remote.migration.extractFeatureItems
import com.anto426.unisdk.backend.remote.migration.loadSurveyPayload
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.SurveyFirstPageData
import com.anto426.unisdk.backend.model.SurveySaveRequest
import com.anto426.unisdk.backend.model.SurveyCourseData
import kotlinx.serialization.json.JsonObject

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyFirstPageByCategory(
    user: BackendUser,
    courseId: String,
    tagList: String,
): SurveyFirstPageData {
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

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyCoursesByCategory(
    user: BackendUser,
): List<SurveyCourseData> =
    extractFeatureItems(loadSurveyPayload(user), LegacyFeatureRoute.SURVEY_LIST)
        .mapNotNull { item ->
            val courseId = item.adsceId?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val tags = item.tagList?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            SurveyCourseData(
                courseId = courseId,
                title = item.title,
                tagList = tags,
                adCod = item.code,
                professor = item.professor,
                completed = item.completed == true,
                enabled = item.enabled != false,
            )
        }
        .distinctBy { course -> "${course.courseId}|${course.tagList}" }

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyCompilationStatusByCategory(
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

internal suspend fun RemoteUniBackendServiceEngine.saveSurveyByCategory(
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
