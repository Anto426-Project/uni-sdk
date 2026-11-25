package com.anto426.unisdk.transport

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface TransportService {
    suspend fun openTransportSession(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportSession

    suspend fun loadTransportData(session: TransportSession): TransportData

    fun observeTransportData(session: TransportSession): Flow<TransportData> = flow {
        emit(loadTransportData(session))
    }

    /** Downloads the original ticket image using this transport session's authentication.
     * [source] is the ticketUrl returned by loadTransportData. No session tokens leave the SDK.
     */
    suspend fun loadTransportTicketImage(session: TransportSession, source: String): ByteArray {
        throw UniSdkUnsupportedException(UniSdkErrorCode.TICKET_IMAGE_DOWNLOAD_UNSUPPORTED.value)
    }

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
