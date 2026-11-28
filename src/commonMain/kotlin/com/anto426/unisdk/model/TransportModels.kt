package com.anto426.unisdk.model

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
    val cancellable: Boolean = true,
)

@Serializable
data class TransportRoute(
    val code: String,
    val label: String,
    val departure: String? = null,
    val arrival: String? = null,
)

@Serializable
data class TransportSubscriptionPeriod(
    val description: String,
    val validUntil: String? = null,
)

@Serializable
data class TransportSubscriptionRecord(
    val id: String,
    val period: String,
    val code: String,
)

@Serializable
data class TransportSubscriptionRoute(
    val routeId: String,
    val departure: String,
    val arrival: String,
    val company: String? = null,
    val line: String? = null,
    val period: TransportSubscriptionPeriod? = null,
    val requested: Boolean = false,
    val subscriptions: List<TransportSubscriptionRecord> = emptyList(),
)

@Serializable
enum class TransportApplicationStatus(val wireCode: Int) {
    SENT(1),
    ACCEPTED(2),
    REJECTED(3),
    CANCELLED(4),
    UNKNOWN(0);

    companion object {
        fun fromWireCode(code: Int?): TransportApplicationStatus =
            entries.firstOrNull { it.wireCode == code } ?: UNKNOWN
    }
}

@Serializable
data class TransportApplicationRoute(
    val departure: String,
    val arrival: String,
    val isShuttle: Boolean = false,
    val company: String? = null,
    val line: String? = null,
)

@Serializable
data class TransportApplication(
    val number: String,
    val date: String? = null,
    val status: TransportApplicationStatus = TransportApplicationStatus.UNKNOWN,
    val statusDescription: String = "",
    val rejectionReason: String? = null,
    val notes: String? = null,
    val routes: List<TransportApplicationRoute> = emptyList(),
)

@Serializable
data class TransportNotice(
    val title: String,
    val date: String? = null,
    val url: String? = null,
)

@Serializable
data class TransportData(
    val routeLabel: String,
    val routeCode: String = "",
    val availableRoutes: List<TransportRoute> = emptyList(),
    val bookings: List<TransportBooking>,
    val totalCount: Int,
    val subscriptions: List<TransportSubscriptionRoute> = emptyList(),
    val currentApplication: TransportApplication? = null,
    val applicationHistory: List<TransportApplication> = emptyList(),
    val canSubmitApplication: Boolean = false,
    val notices: List<TransportNotice> = emptyList(),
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

@Serializable
data class TransportCalendarTripSeats(
    val availableSeats: Int,
    val bookingId: String? = null,
) {
    val isBooked: Boolean get() = !bookingId.isNullOrBlank()
    val isFull: Boolean get() = !isBooked && availableSeats <= 0
}

@Serializable
data class TransportCalendarDay(
    val date: String,
    val active: Boolean,
    val outward: TransportCalendarTripSeats,
    val returnTrip: TransportCalendarTripSeats,
)

@Serializable
data class TransportCalendar(
    val route: TransportRoute,
    val days: List<TransportCalendarDay>,
)

@Serializable
data class TransportTripSelection(
    val date: LocalDate,
    val direction: TransportDirection,
)

@Serializable
data class TransportTripBookingOutcome(
    val date: String,
    val direction: TransportDirection,
    val status: String,
    val message: String? = null,
    val succeeded: Boolean,
)

@Serializable
data class TransportMunicipality(
    val id: Int,
    val name: String,
    val province: String? = null,
)

@Serializable
data class TransportShuttleOption(
    val id: Int,
    val name: String,
)

@Serializable
data class TransportRequirements(
    val admitted: Boolean,
    val reason: String? = null,
    val isMoliseResident: Boolean = false,
    val studentGender: String? = null,
    val municipalities: List<TransportMunicipality> = emptyList(),
    val shuttles: List<TransportShuttleOption> = emptyList(),
    val optionalShuttle: TransportShuttleOption? = null,
)

@Serializable
data class TransportApplicationRouteInput(
    val fromMunicipalityId: Int,
    val toMunicipalityId: Int,
)

@Serializable
data class TransportApplicationSubmission(
    val routes: List<TransportApplicationRouteInput> = emptyList(),
    val shuttleId: Int = 0,
    val optionalShuttle: Boolean = false,
    val notes: String = "",
    val privacyAccepted: Boolean = true,
)

@Serializable
data class TransportNotificationPreferences(
    val enabled: Boolean = false,
    val outcome: Boolean = false,
    val seatAvailable: Boolean = false,
    val reminder: Boolean = false,
    val subscriptions: Boolean = false,
    val notice: Boolean = false,
)

@Serializable
data class TransportSeatAlert(
    val routeCode: String,
    val date: String,
    val direction: TransportDirection,
)

@Serializable
data class TransportNotificationsState(
    val preferences: TransportNotificationPreferences,
    val seatAlerts: List<TransportSeatAlert> = emptyList(),
)
