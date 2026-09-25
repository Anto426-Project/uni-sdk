package com.anto426.unisdk.transport

import kotlin.test.Test
import kotlin.test.assertEquals

class TransportRouteDisplayTest {
    @Test
    fun bookingDirectionChangesThePublicRouteNameAndStopsWithoutChangingItsCode() {
        val data = TransportData(
            routeLabel = "Campobasso/Pesche/A/R",
            availableRoutes = listOf(TransportRouteData("A01", "Campobasso/Pesche/A/R")),
            bookings = emptyList(),
            totalCount = 0,
        )
        val outbound = TransportBooking("out", "1", "A01", "28/09/2026", "Andata", false, "")
        val returning = outbound.copy(id = "back", isReturn = true, direction = "Ritorno")

        assertEquals(TransportRouteDisplay("Campobasso/Pesche", "Campobasso", "Pesche"), data.displayFor(outbound))
        assertEquals(TransportRouteDisplay("Pesche/Campobasso", "Pesche", "Campobasso"), data.displayFor(returning))
        assertEquals("A01", returning.routeCode)
    }

    @Test
    fun unknownRouteLabelsArePreservedInsteadOfInventingStops() {
        assertEquals(
            TransportRouteDisplay("Navetta studenti", "", ""),
            TransportRouteData("N1", "Navetta studenti").displayFor(TransportDirection.RETURN),
        )
    }
}
