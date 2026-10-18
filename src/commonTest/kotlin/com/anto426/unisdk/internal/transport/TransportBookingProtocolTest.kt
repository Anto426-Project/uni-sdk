package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.update.*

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
