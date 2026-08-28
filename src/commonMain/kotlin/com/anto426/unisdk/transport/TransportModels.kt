package com.anto426.unisdk.transport

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class TransportBooking(
    val id: String,
    val number: String,
    val routeCode: String,
    val date: String,
    val direction: String,
    val isReturn: Boolean,
    val ticketUrl: String,
)

@Serializable
data class TransportRouteData(
    val code: String,
    val label: String,
)

@Serializable
data class TransportData(
    val routeLabel: String,
    val routeCode: String = "",
    val availableRoutes: List<TransportRouteData> = emptyList(),
    val bookings: List<TransportBooking>,
    val totalCount: Int,
)

enum class TransportDirection {
    OUTBOUND,
    RETURN,
    ROUND_TRIP,
}

data class TransportBookingRequest(
    val routeCode: String,
    val date: LocalDate,
    val direction: TransportDirection,
)

sealed interface TransportActionResult {
    data object Completed : TransportActionResult

    data object AlreadyExists : TransportActionResult
}
