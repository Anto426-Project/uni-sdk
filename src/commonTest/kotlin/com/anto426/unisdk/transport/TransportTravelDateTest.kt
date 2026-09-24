package com.anto426.unisdk.transport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransportTravelDateTest {
    @Test fun extractsPortalDateWithoutConfusingTheWeekdayWithTheTicketDate() {
        val travel = parseTransportTravelDate("lun 28/09/2026 14:05 - Andata")!!
        assertEquals("28/09/2026", travel.displayDate)
        assertEquals("14:05", travel.time)
        assertTrue(travel.sortKey > parseTransportTravelDate("27/09/2026 23:59")!!.sortKey)
        assertEquals("28/09/2026", parseTransportTravelDate("2026-09-28")?.displayDate)
        assertNull(parseTransportTravelDate("lun"))
        assertNull(parseTransportTravelDate("31/02/2026"))
    }
}
