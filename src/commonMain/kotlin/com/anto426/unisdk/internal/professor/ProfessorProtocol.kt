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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonNull

internal suspend fun UniBackendEngine.fetchProfessorDashboard(
    user: BackendUser,
): ProfessorDashboard = streamProfessorDashboard(user).last()

internal fun UniBackendEngine.streamProfessorDashboard(
    user: BackendUser,
): Flow<ProfessorDashboard> = channelFlow {
    require(user.activeCareerType == CareerType.PROFESSOR) {
        UniSdkErrorCode.PROFESSOR_PROFILE_REQUIRED.value
    }

    val sections = listOf(
        ProfessorSection.TEACHINGS,
        ProfessorSection.EXAM_ROUNDS,
        ProfessorSection.THESES,
        ProfessorSection.REPORTS,
        ProfessorSection.COURSES_OF_STUDY,
    )
    val lock = Mutex()
    val resultsBySection = linkedMapOf<ProfessorSection, ProfessorSectionResult>()
    var lastEmitted: ProfessorDashboard? = null

    fun buildDashboard(): ProfessorDashboard = ProfessorDashboard(
        teachings = resultsBySection[ProfessorSection.TEACHINGS]?.items.orEmpty(),
        examRounds = resultsBySection[ProfessorSection.EXAM_ROUNDS]?.items.orEmpty(),
        theses = resultsBySection[ProfessorSection.THESES]?.items.orEmpty(),
        reports = resultsBySection[ProfessorSection.REPORTS]?.items.orEmpty(),
        coursesOfStudy = resultsBySection[ProfessorSection.COURSES_OF_STUDY]?.items.orEmpty(),
        unavailableSections = buildSet {
            sections.forEach { section ->
                if (resultsBySection[section]?.isFailure == true) add(section)
            }
        },
    )

    coroutineScope {
        sections.forEach { section ->
            launch {
                val result = loadProfessorSection(user, section)
                val snapshot = lock.withLock {
                    resultsBySection[section] = result
                    if (!result.isFailure) {
                        val candidate = buildDashboard()
                        if (candidate != lastEmitted) {
                            lastEmitted = candidate
                            candidate
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
                if (snapshot != null) {
                    send(snapshot)
                }
            }
        }
    }

    val finalResults = sections.mapNotNull { resultsBySection[it] }
    if (finalResults.size == sections.size && finalResults.all(ProfessorSectionResult::isFailure)) {
        throw checkNotNull(finalResults.firstNotNullOfOrNull(ProfessorSectionResult::error))
    }
    val finalDashboard = buildDashboard()
    if (finalDashboard != lastEmitted) {
        send(finalDashboard)
    }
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
