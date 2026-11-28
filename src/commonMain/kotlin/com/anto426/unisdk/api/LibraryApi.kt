package com.anto426.unisdk.api

import com.anto426.unisdk.model.LibraryBook
import com.anto426.unisdk.model.LibraryBookAction
import com.anto426.unisdk.model.LibraryBookMovement
import com.anto426.unisdk.model.LibraryBookRequestDraft
import com.anto426.unisdk.model.LibraryBookSubmission
import com.anto426.unisdk.model.LibraryBookingContext
import com.anto426.unisdk.model.LibraryBookingResult
import com.anto426.unisdk.model.LibraryCalendar
import com.anto426.unisdk.model.LibraryOption
import com.anto426.unisdk.model.LibraryResourceBooking
import com.anto426.unisdk.model.LibraryResourceSelection
import com.anto426.unisdk.model.LibrarySearchPage
import com.anto426.unisdk.model.LibrarySlot
import com.anto426.unisdk.session.LibrarySession
import com.anto426.unisdk.session.UniCredentials
import kotlinx.datetime.LocalDate

interface LibraryApi {
    suspend fun openGuestSession(): LibrarySession
    suspend fun openSession(credentials: UniCredentials): LibrarySession
    suspend fun searchBooks(session: LibrarySession, query: String, page: Int = 1): LibrarySearchPage
    suspend fun loadBook(session: LibrarySession, id: String): LibraryBook

    /** Creates a local draft. No loan request is sent before [confirmBookRequest]. */
    suspend fun prepareBookRequest(session: LibrarySession, action: LibraryBookAction): LibraryBookRequestDraft

    /** One-shot submission. Notes are currently unsupported and must be empty. */
    suspend fun confirmBookRequest(
        session: LibrarySession,
        draft: LibraryBookRequestDraft,
        note: String = "",
    ): LibraryBookSubmission

    suspend fun loadBookMovements(session: LibrarySession): List<LibraryBookMovement>
    suspend fun cancelBookRequest(session: LibrarySession, movement: LibraryBookMovement)
    suspend fun renewBookLoan(session: LibrarySession, movement: LibraryBookMovement): String
    suspend fun loadBookingContext(session: LibrarySession): LibraryBookingContext
    suspend fun loadResourceSelection(
        session: LibrarySession,
        context: LibraryBookingContext,
        typeId: String,
    ): LibraryResourceSelection

    suspend fun loadResourcesForOwner(session: LibrarySession, ownerId: String): List<LibraryOption>
    suspend fun loadCalendar(
        session: LibrarySession,
        context: LibraryBookingContext,
        resourceId: String,
        fromDate: LocalDate? = null,
        toDate: LocalDate? = null,
    ): LibraryCalendar

    /** Loads another calendar page without retaining selections from the previous page. */
    suspend fun loadCalendarPage(session: LibrarySession, calendar: LibraryCalendar, page: Int): LibraryCalendar
    suspend fun bookResource(
        session: LibrarySession,
        calendar: LibraryCalendar,
        slots: List<LibrarySlot>,
        note: String = "",
        deviceAddresses: Map<LibrarySlot, String> = emptyMap(),
    ): LibraryBookingResult

    suspend fun cancelResourceBooking(session: LibrarySession, booking: LibraryResourceBooking)
    suspend fun closeSession(session: LibrarySession)
}
