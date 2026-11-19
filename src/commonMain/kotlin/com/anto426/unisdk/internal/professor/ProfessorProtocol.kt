package com.anto426.unisdk.internal.professor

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
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonNull

internal suspend fun UniBackendEngine.fetchProfessorDashboard(
    user: BackendUser,
): ProfessorDashboard = coroutineScope {
    require(user.activeCareerType == CareerType.PROFESSOR) {
        UniSdkErrorCode.PROFESSOR_PROFILE_REQUIRED.value
    }

    val teachings = async { loadProfessorSection(user, ProfessorSection.TEACHINGS) }
    val examRounds = async { loadProfessorSection(user, ProfessorSection.EXAM_ROUNDS) }
    val theses = async { loadProfessorSection(user, ProfessorSection.THESES) }
    val reports = async { loadProfessorSection(user, ProfessorSection.REPORTS) }
    val courses = async { loadProfessorSection(user, ProfessorSection.COURSES_OF_STUDY) }
    val resolvedTeachings = teachings.await()
    val resolvedExamRounds = examRounds.await()
    val resolvedTheses = theses.await()
    val resolvedReports = reports.await()
    val resolvedCourses = courses.await()
    val results = listOf(resolvedTeachings, resolvedExamRounds, resolvedTheses, resolvedReports, resolvedCourses)
    if (results.all(ProfessorSectionResult::isFailure)) {
        throw checkNotNull(results.firstNotNullOfOrNull(ProfessorSectionResult::error))
    }
    ProfessorDashboard(
        teachings = resolvedTeachings.items,
        examRounds = resolvedExamRounds.items,
        theses = resolvedTheses.items,
        reports = resolvedReports.items,
        coursesOfStudy = resolvedCourses.items,
        unavailableSections = buildSet {
            if (resolvedTeachings.isFailure) add(ProfessorSection.TEACHINGS)
            if (resolvedExamRounds.isFailure) add(ProfessorSection.EXAM_ROUNDS)
            if (resolvedTheses.isFailure) add(ProfessorSection.THESES)
            if (resolvedReports.isFailure) add(ProfessorSection.REPORTS)
            if (resolvedCourses.isFailure) add(ProfessorSection.COURSES_OF_STUDY)
        },
    )
}

private suspend fun UniBackendEngine.loadProfessorSection(
    user: BackendUser,
    section: ProfessorSection,
): ProfessorSectionResult =
    try {
        val serviceId =
            when (section) {
                ProfessorSection.TEACHINGS ->
                    if (user.currentCareerSession().isProfessor) {
                        SyncServiceId.TEACHER_TEACHINGS
                    } else {
                        SyncServiceId.TEACHING_MATERIAL
                    }
                ProfessorSection.EXAM_ROUNDS -> SyncServiceId.TEACHER_EXAM_ROUNDS
                ProfessorSection.THESES -> SyncServiceId.TEACHER_THESIS
                ProfessorSection.REPORTS -> SyncServiceId.TEACHER_REPORT_SEARCH
                ProfessorSection.COURSES_OF_STUDY -> SyncServiceId.TEACHER_COURSES_OF_STUDY
            }
        val payload =
            if (serviceId == SyncServiceId.TEACHER_REPORT_SEARCH) {
                val defaultSearchParams =
                    kotlinx.serialization.json.buildJsonObject {
                        put("query", kotlinx.serialization.json.JsonPrimitive(""))
                        put("limit", kotlinx.serialization.json.JsonPrimitive(100))
                        put("offset", kotlinx.serialization.json.JsonPrimitive(0))
                    }
                try {
                    getSyncJson(user = user, serviceId = serviceId, params = defaultSearchParams)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    getSyncJson(user = user, serviceId = serviceId, params = JsonNull)
                }
            } else {
                getSyncJson(user = user, serviceId = serviceId, params = JsonNull)
            }
        val items =
            when (section) {
                ProfessorSection.TEACHINGS -> extractProfessorTeachingsItems(payload)
                ProfessorSection.EXAM_ROUNDS ->
                    extractProfessorExamRoundsItemsV2(
                        enrichProfessorExamRoundsPayload(user = user, payload = payload),
                    )
                ProfessorSection.THESES -> extractProfessorThesisItems(payload)
                ProfessorSection.REPORTS -> extractProfessorReportsItems(payload)
                ProfessorSection.COURSES_OF_STUDY -> extractGenericProfessorItems(payload)
            }
        ProfessorSectionResult(items = items)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        ProfessorSectionResult(error = error)
    }

private suspend fun UniBackendEngine.enrichProfessorExamRoundsPayload(
    user: BackendUser,
    payload: kotlinx.serialization.json.JsonElement?,
): kotlinx.serialization.json.JsonElement? {
    val token = user.token?.trim()?.takeIf { it.isNotBlank() } ?: return payload
    val teacherId =
        user.currentCareerSession().teacherId?.trim()?.takeIf { it.isNotBlank() } ?: return payload
    val roundObjects = extractObjectsDeep(payload)
    if (roundObjects.isEmpty()) return payload

    var anyEnriched = false
    val enrichedObjects =
        roundObjects.map { item ->
            val hasDetails =
                item.containsKey("commissione") ||
                    item.containsKey("commission") ||
                    item.containsKey("prenotazioni") ||
                    item.containsKey("studenti") ||
                    item.containsKey("bookings")
            val adId = item.firstString("AD_ID", "ad_id", "adId")
            val appId = item.firstString("APP_ID", "app_id", "appId", "ID", "id")
            if (hasDetails || adId.isNullOrBlank() || appId.isNullOrBlank()) {
                return@map item
            }
            val detailResponse =
                optionalRemoteValue {
                    postJson(
                        url = ApiConfig.examRoundDetailEndpoint,
                        payload =
                            kotlinx.serialization.json.buildJsonObject {
                                put("token", kotlinx.serialization.json.JsonPrimitive(token))
                                put("id_docente", kotlinx.serialization.json.JsonPrimitive(teacherId))
                                put("ad_id", kotlinx.serialization.json.JsonPrimitive(adId))
                                put("app_id", kotlinx.serialization.json.JsonPrimitive(appId))
                            },
                    )
                }
            val detailRoot =
                detailResponse
                    ?.takeIf { it.statusCode in 200..299 && it.backendFailure(UniSdkErrorCode.REMOTE_REQUEST_FAILED) == null }
                    ?.payload as? kotlinx.serialization.json.JsonObject
                    ?: return@map item
            val commission = detailRoot["commissione"] ?: detailRoot["commission"]
            val students = detailRoot["studenti"] ?: detailRoot["prenotazioni"] ?: detailRoot["bookings"]
            if (commission == null && students == null) {
                return@map item
            }
            anyEnriched = true
            kotlinx.serialization.json.JsonObject(
                item.toMutableMap().apply {
                    commission?.let { put("commissione", it) }
                    students?.let { put("studenti", it) }
                },
            )
        }
    return if (anyEnriched) kotlinx.serialization.json.JsonArray(enrichedObjects) else payload
}

private data class ProfessorSectionResult(
    val items: List<ProfessorContentItem> = emptyList(),
    val error: Throwable? = null,
) {
    val isFailure: Boolean
        get() = error != null
}
