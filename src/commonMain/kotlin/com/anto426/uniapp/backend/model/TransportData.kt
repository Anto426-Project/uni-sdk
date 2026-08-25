package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class TransportData(
    val routeLabel: String,
    val routeCode: String = "",
    val availableRoutes: List<TransportRouteData> = emptyList(),
    val bookings: List<TransportBooking>,
    val totalCount: Int,
    val sessionCookie: String,
)
