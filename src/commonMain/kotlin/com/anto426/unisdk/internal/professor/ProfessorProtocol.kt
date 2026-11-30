package com.anto426.unisdk.internal.professor

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.isFatalSessionOrAvailabilityFailure
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.network.putNumericOrString
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.CareerType
import com.anto426.unisdk.model.ProfessorContentItem
import com.anto426.unisdk.model.ProfessorDashboard
import com.anto426.unisdk.model.ProfessorSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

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
): ProfessorSectionResult = try {
    val endpoint = when (section) {
        ProfessorSection.TEACHINGS -> ApiConfig.teacherTeachingsEndpoint
        ProfessorSection.EXAM_ROUNDS -> ApiConfig.teacherExamRoundsEndpoint
        ProfessorSection.THESES -> ApiConfig.teacherThesisEndpoint
        ProfessorSection.REPORTS -> ApiConfig.teacherReportsEndpoint
        ProfessorSection.COURSES_OF_STUDY -> ApiConfig.teacherCoursesOfStudyEndpoint
    }
    val payload = if (section == ProfessorSection.REPORTS) {
        try {
            postV1Data(
                url = endpoint,
                user = user,
                payload = buildJsonObject {
                    put("query", "")
                    put("limit", 100)
                    put("offset", 0)
                },
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (error.isFatalSessionOrAvailabilityFailure()) throw error
            postV1Data(url = endpoint, user = user)
        }
    } else {
        postV1Data(url = endpoint, user = user)
    }
    val items = when (section) {
        ProfessorSection.TEACHINGS -> extractProfessorTeachingsItems(payload)
        ProfessorSection.EXAM_ROUNDS -> extractProfessorExamRoundsItemsV2(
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
    if (error.isFatalSessionOrAvailabilityFailure()) throw error
    ProfessorSectionResult(error = error)
}

private suspend fun UniBackendEngine.enrichProfessorExamRoundsPayload(
    user: BackendUser,
    payload: JsonElement?,
): JsonElement? {
    val teacherId = user.currentCareerSession().teacherId?.trim()?.takeIf { it.isNotBlank() } ?: return payload
    val roundObjects = extractObjectsDeep(payload)
    if (roundObjects.isEmpty()) return payload

    var anyEnriched = false
    val enrichedObjects = roundObjects.map { item ->
        val hasDetails = item.containsKey("committee") ||
            item.containsKey("commissione") ||
            item.containsKey("commission") ||
            item.containsKey("students") ||
            item.containsKey("prenotazioni") ||
            item.containsKey("studenti") ||
            item.containsKey("bookings")
        val cdsId = item.firstString("cdsId", "CDS_ID", "cds_id")
        val adId = item.firstString("adId", "AD_ID", "ad_id")
        val appId = item.firstString("appId", "APP_ID", "app_id", "ID", "id")
        if (hasDetails || adId.isNullOrBlank() || appId.isNullOrBlank()) {
            return@map item
        }
        val detailData = optionalRemoteValue {
            postV1Data(
                url = ApiConfig.examRoundDetailEndpoint,
                user = user,
                payload = buildJsonObject {
                    putNumericOrString("id_docente", teacherId)
                    cdsId?.let { putNumericOrString("cds_id", it) }
                    putNumericOrString("ad_id", adId)
                    putNumericOrString("app_id", appId)
                },
            )
        } as? JsonObject ?: return@map item

        val committee = detailData["committee"] ?: detailData["commissione"] ?: detailData["commission"]
        val students = detailData["students"] ?: detailData["studenti"] ?: detailData["prenotazioni"] ?: detailData["bookings"]
        if (committee == null && students == null) {
            return@map item
        }
        anyEnriched = true
        JsonObject(
            item.toMutableMap().apply {
                committee?.let { put("commissione", it) }
                students?.let { put("studenti", it) }
            },
        )
    }
    return if (anyEnriched) JsonArray(enrichedObjects) else payload
}

private data class ProfessorSectionResult(
    val items: List<ProfessorContentItem> = emptyList(),
    val error: Throwable? = null,
) {
    val isFailure: Boolean
        get() = error != null
}
