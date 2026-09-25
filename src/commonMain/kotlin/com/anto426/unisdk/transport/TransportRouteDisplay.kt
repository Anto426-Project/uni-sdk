package com.anto426.unisdk.transport

/** Direction-aware route name derived from the portal label without changing its booking code. */
data class TransportRouteDisplay(
    val label: String,
    val departureStop: String,
    val arrivalStop: String,
)

fun TransportRouteData.displayFor(direction: TransportDirection): TransportRouteDisplay {
    val separator = when {
        " -> " in label -> " -> "
        " - " in label -> " - "
        "/" in label -> "/"
        else -> null
    }
    val stops = separator?.let { label.split(it).map(String::trim) }
    if (stops == null || stops.size < 2 || stops[0].isBlank() || stops[1].isBlank()) {
        return TransportRouteDisplay(label, "", "")
    }
    val (departure, arrival) = if (direction == TransportDirection.RETURN) {
        stops[1] to stops[0]
    } else {
        stops[0] to stops[1]
    }
    return TransportRouteDisplay("$departure/$arrival", departure, arrival)
}

fun TransportData.displayFor(booking: TransportBooking): TransportRouteDisplay {
    val label = availableRoutes.firstOrNull { it.code == booking.routeCode }?.label
        ?: booking.routeCode.ifBlank { routeLabel }
    return TransportRouteData(booking.routeCode, label).displayFor(
        if (booking.isReturn) TransportDirection.RETURN else TransportDirection.OUTBOUND,
    )
}
