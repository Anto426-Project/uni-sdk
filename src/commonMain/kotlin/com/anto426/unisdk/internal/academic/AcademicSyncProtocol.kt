package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.session.BackendUser
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Routes academic requests directly to `/api/v1/carriera` and `/api/v1/esami`
 * endpoints with Bearer authentication and strict per-endpoint parameter allow-listing.
 */
internal suspend fun UniBackendEngine.getAcademicJson(
    endpointTemplate: String,
    user: BackendUser,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement {
    val spec = when (endpointTemplate) {
        endpoints.examRoundsEndpoint -> AcademicEndpointSpec(setOf("matId"), setOf("q"))
        endpoints.bookedExamReservationsEndpoint -> AcademicEndpointSpec(setOf("matId"))
        endpoints.taxesEndpoint -> AcademicEndpointSpec(setOf("persId"))
        endpoints.gradeAveragesEndpoint -> AcademicEndpointSpec(setOf("matId"))
        endpoints.academicRecordLinesEndpoint -> AcademicEndpointSpec(setOf("matId"))
        endpoints.courseSyllabusEndpoint -> AcademicEndpointSpec(setOf("matId", "adsceId"))
        endpoints.courseTeachingStaffEndpoint -> AcademicEndpointSpec(setOf("aaOffId", "cdsOffId", "adCod"))
        endpoints.studyPlanMetadataEndpoint -> AcademicEndpointSpec(setOf("stuId"))
        endpoints.completeStudyPlanEndpoint -> AcademicEndpointSpec(setOf("stuId", "pianoId"))
        endpoints.courseCreditRequirementsEndpoint -> AcademicEndpointSpec(setOf("cdsId"))
        endpoints.propaedeuticsEndpoint -> AcademicEndpointSpec(emptySet())
        endpoints.examStatisticsEndpoint -> AcademicEndpointSpec(emptySet())
        endpoints.surveyStatusEndpoint -> AcademicEndpointSpec(emptySet())
        else -> throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }

    val values = pathParams + queryParams
    val payload = buildJsonObject {
        for (key in spec.required + spec.optional) {
            val value = values[key]?.takeIf { it.isNotBlank() }
                ?: when {
                    endpointTemplate == endpoints.examRoundsEndpoint && key == "q" -> "APPELLI_PRENOTABILI_E_FUTURI"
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
