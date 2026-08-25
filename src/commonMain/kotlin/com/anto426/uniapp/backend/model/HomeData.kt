package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class HomeData(
    val quickRoutes: List<AppRoute>,
    val newsCount: Int,
) {
    val didatticaCount: Int
        get() = AppRoute.bySection(AppSection.DIDATTICA).size

    val serviziCount: Int
        get() = AppRoute.bySection(AppSection.SERVIZI).size

    val profiloCount: Int
        get() = AppRoute.bySection(AppSection.PROFILO).size
}
