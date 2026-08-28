package com.anto426.unisdk.backend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TransportBookingProtocolTest {
    @Test
    fun documentedBookingFlowReachesVerifiedState() {
        val protocol = TransportBookingProtocol()

        protocol.routeSelected()
        protocol.bookingFormLoaded()
        protocol.draftPrimed()
        protocol.submitted()
        protocol.verified()

        assertEquals(TransportBookingProtocolState.VERIFIED, protocol.state)
    }

    @Test
    fun undocumentedStepOrderIsRejected() {
        val protocol = TransportBookingProtocol()

        assertFailsWith<IllegalStateException> {
            protocol.submitted()
        }
        assertEquals(TransportBookingProtocolState.SESSION_OPEN, protocol.state)
    }
}
