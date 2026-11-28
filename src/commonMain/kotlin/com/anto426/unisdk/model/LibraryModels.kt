package com.anto426.unisdk.model

import com.anto426.unisdk.session.LibrarySession

data class LibraryBookSummary(val id: String, val title: String, val description: String)
data class LibrarySearchPage(val books: List<LibraryBookSummary>, val page: Int, val total: Int)
data class LibraryBook(val id: String, val title: String, val description: String, val actions: List<LibraryBookAction>)

/** An action offered by the server for a particular copy, bound to the session that loaded it. */
class LibraryBookAction internal constructor(
    val label: String,
    val libraryCode: String,
    val movementType: String,
    internal val owner: LibrarySession,
    internal val arguments: List<kotlinx.serialization.json.JsonElement>,
) {
    override fun toString(): String = "LibraryBookAction($libraryCode, $movementType)"
}

class LibraryBookRequestDraft internal constructor(
    val description: String,
    internal val owner: LibrarySession,
    internal val action: LibraryBookAction,
) {
    internal var submitted = false
    override fun toString(): String = "LibraryBookRequestDraft([REDACTED])"
}

/** The request was sent, but the response cannot yet prove it was recorded. Refresh movements. */
class LibraryBookSubmission internal constructor(val description: String) {
    val requiresVerification: Boolean get() = true
}

class LibraryBookMovement internal constructor(
    val id: String?,
    val description: String,
    val canCancel: Boolean,
    val canRenew: Boolean,
    internal val owner: LibrarySession,
    internal val arguments: List<kotlinx.serialization.json.JsonElement>,
)

data class LibraryOption(val id: String, val label: String)
data class LibraryResourceSelection(val owners: List<LibraryOption>, val resources: List<LibraryOption>)

/** Types and resources come from the current account, including study access and loan pickup. */
class LibraryBookingContext internal constructor(
    val types: List<LibraryOption>,
    val bookings: List<LibraryResourceBooking>,
    internal val owner: LibrarySession,
    internal val userId: String,
)

class LibraryResourceBooking internal constructor(
    val id: String?,
    val description: String,
    val canCancel: Boolean,
    internal val owner: LibrarySession,
)

class LibrarySlot internal constructor(
    val label: String,
    val description: String,
    val requiresDeviceAddress: Boolean,
    internal val field: String,
    internal val value: String,
    internal val deviceField: String?,
    internal val calendar: Any,
)

class LibraryCalendar internal constructor(
    val resourceId: String,
    val description: String,
    val slots: List<LibrarySlot>,
    internal val owner: LibrarySession,
    internal val userId: String,
    internal val token: Any,
) {
    internal var submitted = false
}

/** Stable server result code; display text belongs to the app. A rejected slot must be reloaded. */
data class LibraryBookingResult(val confirmed: Boolean, val serverCode: Int)
