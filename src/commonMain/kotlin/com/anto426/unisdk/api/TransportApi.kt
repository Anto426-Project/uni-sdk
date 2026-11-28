package com.anto426.unisdk.api

import com.anto426.unisdk.model.TransportActionResult
import com.anto426.unisdk.model.TransportApplicationSubmission
import com.anto426.unisdk.model.TransportBookingRequest
import com.anto426.unisdk.model.TransportCalendar
import com.anto426.unisdk.model.TransportData
import com.anto426.unisdk.model.TransportDirection
import com.anto426.unisdk.model.TransportNotificationPreferences
import com.anto426.unisdk.model.TransportNotificationsState
import com.anto426.unisdk.model.TransportRequirements
import com.anto426.unisdk.model.TransportSeatAlert
import com.anto426.unisdk.model.TransportSubscriptionRecord
import com.anto426.unisdk.model.TransportTripBookingOutcome
import com.anto426.unisdk.model.TransportTripSelection
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.LocalDate

/**
 * Native UniMol 4.0.0 transport API (`/api/v1/trasporti/trasporti` & `/api/v1/trasporti/moduloAbbonamento`).
 * Uses the authenticated [UniSession] Bearer token directly.
 */
interface TransportApi {
    suspend fun loadData(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportData

    fun observeData(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<TransportData> = flow {
        emit(loadData(session, credentials))
    }

    suspend fun book(
        session: UniSession,
        credentials: UniCredentials,
        request: TransportBookingRequest,
    ): TransportActionResult

    suspend fun bookTrips(
        session: UniSession,
        credentials: UniCredentials,
        routeCode: String,
        trips: List<TransportTripSelection>,
    ): List<TransportTripBookingOutcome>

    suspend fun cancelBooking(
        session: UniSession,
        credentials: UniCredentials,
        bookingId: String,
    ): TransportActionResult

    suspend fun loadCalendar(
        session: UniSession,
        credentials: UniCredentials,
        routeCode: String,
    ): TransportCalendar

    suspend fun requestSubscription(
        session: UniSession,
        credentials: UniCredentials,
        routeId: String,
    ): TransportSubscriptionRecord

    suspend fun loadSubscriptionPdfUrl(
        session: UniSession,
        credentials: UniCredentials,
        subscriptionId: String,
    ): String

    suspend fun loadRequirements(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportRequirements

    suspend fun submitApplication(
        session: UniSession,
        credentials: UniCredentials,
        submission: TransportApplicationSubmission,
    ): String

    suspend fun cancelApplication(
        session: UniSession,
        credentials: UniCredentials,
        applicationNumber: String,
    )

    suspend fun loadNotifications(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportNotificationsState

    suspend fun saveNotificationPreferences(
        session: UniSession,
        credentials: UniCredentials,
        preferences: TransportNotificationPreferences,
    ): TransportNotificationPreferences

    suspend fun setSeatAlert(
        session: UniSession,
        credentials: UniCredentials,
        routeCode: String,
        date: LocalDate,
        direction: TransportDirection,
        active: Boolean,
    ): List<TransportSeatAlert>
}
