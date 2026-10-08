package com.anto426.unisdk.backend.remote.professor

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.backend.RemoteUniBackendServiceEngine
import com.anto426.unisdk.backend.model.BackendCareerType
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.ProfessorContentItem
import com.anto426.unisdk.backend.model.ProfessorDashboardData
import com.anto426.unisdk.backend.model.ProfessorSection
import com.anto426.unisdk.backend.remote.migration.LegacyFeatureItem
import com.anto426.unisdk.backend.remote.migration.LegacyFeatureRoute
import com.anto426.unisdk.backend.remote.migration.extractFeatureItems
import com.anto426.unisdk.backend.remote.migration.loadFeaturePayload
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException

internal suspend fun RemoteUniBackendServiceEngine.loadProfessorDashboardByCategory(
    user: BackendUser,
): ProfessorDashboardData = coroutineScope {
    require(user.activeCareerType == BackendCareerType.PROFESSOR) {
        UniSdkErrorCode.PROFESSOR_PROFILE_REQUIRED.value
    }

    val teachings = async { loadProfessorSection(user, LegacyFeatureRoute.TEACHINGS) }
    val examRounds = async { loadProfessorSection(user, LegacyFeatureRoute.PROFESSOR_EXAM_ROUNDS) }
    val theses = async { loadProfessorSection(user, LegacyFeatureRoute.THESIS) }
    val reports = async { loadProfessorSection(user, LegacyFeatureRoute.REPORTS_SEARCH) }
    val courses = async { loadProfessorSection(user, LegacyFeatureRoute.PROFESSOR_DETAILS) }
    val resolvedTeachings = teachings.await()
    val resolvedExamRounds = examRounds.await()
    val resolvedTheses = theses.await()
    val resolvedReports = reports.await()
    val resolvedCourses = courses.await()
    val results = listOf(resolvedTeachings, resolvedExamRounds, resolvedTheses, resolvedReports, resolvedCourses)
    if (results.all(ProfessorSectionResult::isFailure)) {
        throw checkNotNull(results.firstNotNullOfOrNull(ProfessorSectionResult::error))
    }
    ProfessorDashboardData(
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

private suspend fun RemoteUniBackendServiceEngine.loadProfessorSection(
    user: BackendUser,
    route: LegacyFeatureRoute,
): ProfessorSectionResult =
    try {
        val (_, payload) = loadFeaturePayload(user, route)
        ProfessorSectionResult(
            items = extractFeatureItems(payload, route).map(LegacyFeatureItem::toProfessorContentItem),
        )
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        ProfessorSectionResult(error = error)
    }

private data class ProfessorSectionResult(
    val items: List<ProfessorContentItem> = emptyList(),
    val error: Throwable? = null,
) {
    val isFailure: Boolean
        get() = error != null
}

private fun LegacyFeatureItem.toProfessorContentItem(): ProfessorContentItem =
    ProfessorContentItem(
        title = title,
        subtitle = subtitle,
        detail = detail,
        id = adsceId,
        code = code,
        date = date,
        fields = professorFields,
        commission = professorCommission,
        bookings = professorBookings,
    )
