package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.session.BackendUser
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Routes academic requests directly to UniMol 4.0.0 `/api/v1/carriera` and `/api/v1/esami`
 * endpoints with Bearer authentication and strict per-endpoint parameter allow-listing.
 */
internal suspend fun UniBackendEngine.getAcademicJson(
    endpointTemplate: String,
    user: BackendUser,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement {
    val spec = when (endpointTemplate) {
        ApiConfig.examRoundsEndpoint -> AcademicEndpointSpec(setOf("matId"), setOf("q"))
        ApiConfig.bookedExamReservationsEndpoint -> AcademicEndpointSpec(setOf("matId"))
        ApiConfig.taxesEndpoint -> AcademicEndpointSpec(setOf("persId"))
        ApiConfig.gradeAveragesEndpoint -> AcademicEndpointSpec(setOf("matId"))
        ApiConfig.academicRecordLinesEndpoint -> AcademicEndpointSpec(setOf("matId"))
        ApiConfig.courseSyllabusEndpoint -> AcademicEndpointSpec(setOf("matId", "adsceId"))
        ApiConfig.courseTeachingStaffEndpoint -> AcademicEndpointSpec(setOf("aaOffId", "cdsOffId", "adCod"))
        ApiConfig.studyPlanMetadataEndpoint -> AcademicEndpointSpec(setOf("stuId"))
        ApiConfig.completeStudyPlanEndpoint -> AcademicEndpointSpec(setOf("stuId", "pianoId"))
        ApiConfig.courseCreditRequirementsEndpoint -> AcademicEndpointSpec(setOf("cdsId"))
        ApiConfig.propaedeuticsEndpoint -> AcademicEndpointSpec(emptySet())
        ApiConfig.examStatisticsEndpoint -> AcademicEndpointSpec(emptySet())
        ApiConfig.surveyStatusEndpoint -> AcademicEndpointSpec(emptySet())
        else -> throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }

    val values = pathParams + queryParams
    val payload = buildJsonObject {
        for (key in spec.required + spec.optional) {
            val value = values[key]?.takeIf { it.isNotBlank() }
                ?: when {
                    endpointTemplate == ApiConfig.examRoundsEndpoint && key == "q" -> "APPELLI_PRENOTABILI_E_FUTURI"
                    else -> null
                }
            if (value != null) {
                put(key, value)
            } else if (key in spec.required) {
                throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
            }
        }
    }

    return postV1Data(
        url = endpointTemplate,
        user = user,
        payload = payload,
        fallbackError = UniSdkErrorCode.SYNC_ERROR,
    )
}

private data class AcademicEndpointSpec(
    val required: Set<String>,
    val optional: Set<String> = emptySet(),
)
