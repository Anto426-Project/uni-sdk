package com.anto426.unisdk.library

import com.anto426.unisdk.session.UniCredentials

interface LibraryService {
    suspend fun openGuestSession(): LibrarySession
    suspend fun openSession(credentials: UniCredentials): LibrarySession
    suspend fun searchBooks(session: LibrarySession, query: String, page: Int = 1): LibrarySearchPage
    suspend fun loadBook(session: LibrarySession, id: String): LibraryBook
    /** Creates a local draft. No loan request is sent before [confirmBookRequest]. */
    suspend fun prepareBookRequest(session: LibrarySession, action: LibraryBookAction): LibraryBookRequestDraft
    /** One-shot submission. Notes are currently unsupported and must be empty. */
    suspend fun confirmBookRequest(session: LibrarySession, draft: LibraryBookRequestDraft, note: String = ""): LibraryBookSubmission
    suspend fun loadBookMovements(session: LibrarySession): List<LibraryBookMovement>
    suspend fun cancelBookRequest(session: LibrarySession, movement: LibraryBookMovement)
    suspend fun renewBookLoan(session: LibrarySession, movement: LibraryBookMovement): String
    suspend fun loadBookingContext(session: LibrarySession): LibraryBookingContext
    suspend fun loadResourceSelection(session: LibrarySession, context: LibraryBookingContext, typeId: String): LibraryResourceSelection
    suspend fun loadResourcesForOwner(session: LibrarySession, ownerId: String): List<LibraryOption>
    suspend fun loadCalendar(session: LibrarySession, context: LibraryBookingContext, resourceId: String,
                             fromDate: kotlinx.datetime.LocalDate? = null, toDate: kotlinx.datetime.LocalDate? = null): LibraryCalendar
    /** Loads another calendar page without retaining selections from the previous page. */
    suspend fun loadCalendarPage(session: LibrarySession, calendar: LibraryCalendar, page: Int): LibraryCalendar
    suspend fun bookResource(session: LibrarySession, calendar: LibraryCalendar, slots: List<LibrarySlot>,
                             note: String = "", deviceAddresses: Map<LibrarySlot, String> = emptyMap()): LibraryBookingResult
    suspend fun cancelResourceBooking(session: LibrarySession, booking: LibraryResourceBooking)
    suspend fun closeSession(session: LibrarySession)
    suspend fun close()
}
