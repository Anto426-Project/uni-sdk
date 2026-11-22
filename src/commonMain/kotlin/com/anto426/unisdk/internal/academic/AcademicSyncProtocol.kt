package com.anto426.unisdk.internal.academic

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
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*
import kotlinx.serialization.json.*

/** Only remotely addressable services from the official 3.8.6 catalogue belong here.
 * 2001/2002/2003 are client aggregations. Offers (1110) is still direct Cineca.
 */
internal suspend fun UniBackendEngine.getAcademicJson(
    endpointTemplate: String,
    user: BackendUser,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement {
    if (endpointTemplate == ApiConfig.offersEndpoint) {
        return getCinecaJson(endpointTemplate, user, pathParams, queryParams)
            ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
    }
    val (serviceId, required, optional) = when (endpointTemplate) {
        ApiConfig.examRoundsEndpoint -> AcademicService(SyncServiceId.EXAM_ROUNDS_AVAILABLE, setOf("matId"), setOf("q"))
        ApiConfig.bookedExamReservationsEndpoint -> AcademicService(SyncServiceId.EXAM_ROUNDS_BOOKED, setOf("matId"))
        ApiConfig.bookedExamDetailsEndpoint -> AcademicService(SyncServiceId.BOOKED_EXAM_DETAILS, setOf("cdsId", "adId", "appId"))
        ApiConfig.taxesEndpoint -> AcademicService(SyncServiceId.TAXES, setOf("persId"))
        ApiConfig.gradeAveragesEndpoint -> AcademicService(SyncServiceId.AVERAGES, setOf("matId"))
        ApiConfig.academicRecordLinesEndpoint -> AcademicService(SyncServiceId.ACADEMIC_RECORD, setOf("matId"))
        ApiConfig.courseSyllabusEndpoint -> AcademicService(SyncServiceId.COURSE_SYLLABUS, setOf("matId", "adsceId"))
        ApiConfig.courseTeachingStaffEndpoint -> AcademicService(SyncServiceId.COURSE_TEACHING_STAFF, setOf("aaOffId", "cdsOffId", "adCod"))
        ApiConfig.studyPlanMetadataEndpoint -> AcademicService(SyncServiceId.STUDY_PLAN_METADATA, setOf("stuId"), setOf("statoPiano", "order"))
        ApiConfig.completeStudyPlanEndpoint -> AcademicService(SyncServiceId.COMPLETE_STUDY_PLAN, setOf("stuId", "pianoId"))
        ApiConfig.courseCreditRequirementsEndpoint -> AcademicService(SyncServiceId.COURSE_CREDIT_REQUIREMENTS, setOf("cdsId"))
        ApiConfig.studentBadgeEndpoint -> AcademicService(SyncServiceId.STUDENT_BADGE, setOf("stuId"))
        // The proxy derives the academic identity from the active session.
        ApiConfig.surveyStatusEndpoint -> AcademicService(SyncServiceId.SURVEY_STATUS, emptySet())
        else -> throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }
    val values = pathParams + queryParams
    val params = buildJsonObject {
        for (key in required + optional) {
            val value = values[key]?.takeIf { it.isNotBlank() }
                ?: when {
                    serviceId == SyncServiceId.EXAM_ROUNDS_AVAILABLE && key == "q" -> "APPELLI_PRENOTABILI_E_FUTURI"
                    serviceId == SyncServiceId.STUDY_PLAN_METADATA && key == "order" -> "-pianoId"
                    else -> null
                }
            if (value != null) put(key, value)
            else if (key in required) throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
        }
    }
    val response = getSyncJson(user, serviceId, if (params.isEmpty()) JsonNull else params)
    val root = response as? JsonObject
    val data = root?.get("data")
        ?: run {
            AppLog.w(
                "AcademicApi",
                "missing data envelope",
                mapOf(
                    "serviceId" to serviceId,
                    "rootKeys" to root?.keys?.sorted()?.joinToString(",").orEmpty(),
                ),
            )
            throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
        }
    val decoded = if (data is JsonPrimitive && data.isString) parseJson(data.content) else data
    if (decoded == null || decoded == JsonNull || decoded is JsonPrimitive) {
        AppLog.w(
            "AcademicApi",
            "invalid decoded data",
            mapOf(
                "serviceId" to serviceId,
                "dataKind" to data::class.simpleName,
                "decodedKind" to (decoded?.let { it::class.simpleName } ?: "null"),
            ),
        )
        throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
    }
    val innerFailure = UniBackendEngine.HttpJsonResponse(200, decoded).backendFailure(UniSdkErrorCode.SYNC_ERROR)
    if (innerFailure != null) {
        val decodedObj = decoded as? JsonObject
        AppLog.w(
            "AcademicApi",
            "inner payload failure",
            mapOf(
                "serviceId" to serviceId,
                "errorCode" to innerFailure.errorCode.name,
                "keys" to decodedObj?.keys?.sorted()?.joinToString(",").orEmpty(),
                "codice" to decodedObj?.firstString("codice", "code"),
            ),
        )
        throw innerFailure
    }
    return decoded
}

private data class AcademicService(
    val id: Int,
    val required: Set<String>,
    val optional: Set<String> = emptySet(),
)
