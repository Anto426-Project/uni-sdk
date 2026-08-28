package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class ProfessorFeatureData(
    val route: AppRoute,
    val source: String,
    val activeItems: Int,
    val syncMinutes: Int,
    val items: List<FeatureItemData> = emptyList(),
)

fun AppRoute.isProfessorFeatureRoute(): Boolean {
    return when (this) {
        AppRoute.TEACHINGS,
        AppRoute.THESIS,
        AppRoute.THESIS_DETAILS,
        AppRoute.REPORTS_SEARCH,
        AppRoute.PROFESSOR_EXAM_ROUND,
        AppRoute.PROFESSOR_EXAM_ROUNDS,
            -> true

        else -> false
    }
}

fun AppRoute.asProfessorFeatureRoute(): AppRoute {
    val normalized =
        when (this) {
            AppRoute.THESIS_DETAILS -> AppRoute.THESIS
            AppRoute.PROFESSOR_EXAM_ROUND -> AppRoute.PROFESSOR_EXAM_ROUNDS
            else -> this
        }
    require(normalized.isProfessorFeatureRoute()) {
        "Route ${normalized.path} does not belong to the professor feature channel."
    }
    return normalized
}
