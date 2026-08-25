package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.BackendUser

interface TransportBookingBackendService {
    suspend fun createTransportBookingSession(user: BackendUser): String

    suspend fun bookTransport(
        sessionCookie: String,
        routeCode: String,
        date: String,
        direction: String,
    ): String
}
