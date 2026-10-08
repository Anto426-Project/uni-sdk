package com.anto426.unisdk.backend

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
