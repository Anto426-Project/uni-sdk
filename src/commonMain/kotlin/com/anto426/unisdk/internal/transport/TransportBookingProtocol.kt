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

import com.anto426.unisdk.errors.*

internal enum class TransportBookingProtocolState {
    SESSION_OPEN,
    ROUTE_SELECTED,
    BOOKING_FORM_LOADED,
    DRAFT_PRIMED,
    SUBMITTED,
    VERIFIED,
}

/** Documents and enforces the request order observed in the sanitized transport HAR. */
internal class TransportBookingProtocol {
    var state: TransportBookingProtocolState = TransportBookingProtocolState.SESSION_OPEN
        private set

    fun routeSelected() =
        advance(TransportBookingProtocolState.SESSION_OPEN, TransportBookingProtocolState.ROUTE_SELECTED)

    fun bookingFormLoaded() =
        advance(TransportBookingProtocolState.ROUTE_SELECTED, TransportBookingProtocolState.BOOKING_FORM_LOADED)

    fun draftPrimed() =
        advance(TransportBookingProtocolState.BOOKING_FORM_LOADED, TransportBookingProtocolState.DRAFT_PRIMED)

    fun submitted() =
        advance(TransportBookingProtocolState.DRAFT_PRIMED, TransportBookingProtocolState.SUBMITTED)

    fun verified() =
        advance(TransportBookingProtocolState.SUBMITTED, TransportBookingProtocolState.VERIFIED)

    private fun advance(
        expected: TransportBookingProtocolState,
        next: TransportBookingProtocolState,
    ) {
        check(state == expected) {
            UniSdkErrorCode.TRANSPORT_PROTOCOL_STATE_INVALID.value
        }
        state = next
    }
}
