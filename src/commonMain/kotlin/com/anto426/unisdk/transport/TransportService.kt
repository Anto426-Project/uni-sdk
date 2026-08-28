package com.anto426.unisdk.transport

import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession

interface TransportService {
    suspend fun openTransportSession(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportSession

    suspend fun loadTransportData(session: TransportSession): TransportData

    suspend fun bookTransport(
        session: TransportSession,
        request: TransportBookingRequest,
    ): TransportActionResult

    suspend fun deleteTransportBooking(
        session: TransportSession,
        bookingId: String,
    ): TransportActionResult

    suspend fun closeTransportSession(session: TransportSession)
}
