package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.TransportData

interface TransportDataBackendService {
    suspend fun loadTransportData(user: BackendUser): TransportData

    suspend fun deleteTransportBooking(
        sessionCookie: String,
        bookingId: String,
    ): String
}
