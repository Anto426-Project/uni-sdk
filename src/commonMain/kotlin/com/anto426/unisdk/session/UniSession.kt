package com.anto426.unisdk.session

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.BackendCareerType

/** One-shot credentials supplied and owned by UniApp. Uni SDK never persists this object. */
class UniCredentials(
    username: String,
    password: String,
) {
    internal val username: String = username
    internal val password: String = password

    override fun toString(): String = "UniCredentials([REDACTED])"
}

/** Opaque capability for one authenticated UniApp usage cycle. */
class UniSession internal constructor() {
    override fun toString(): String = "UniSession([REDACTED])"
}

/**
 * Opaque continuation material for the primary portal session.
 *
 * Uni SDK never persists this object. UniApp may export it and store the returned bytes in its
 * platform secure storage. Transport/PHP session material is never included.
 */
class UniSessionTicket private constructor(payload: ByteArray) {
    private val payload = payload.copyOf()

    fun export(): ByteArray = payload.copyOf()

    override fun toString(): String = "UniSessionTicket([REDACTED])"

    companion object {
        fun restore(payload: ByteArray): UniSessionTicket {
            require(payload.isNotEmpty()) { UniSdkErrorCode.SESSION_TICKET_EMPTY.value }
            require(payload.size <= MAX_TICKET_BYTES) { UniSdkErrorCode.SESSION_TICKET_TOO_LARGE.value }
            return UniSessionTicket(payload)
        }

        internal fun create(payload: ByteArray): UniSessionTicket = restore(payload)

        private const val MAX_TICKET_BYTES = 256 * 1024
    }
}

class InvalidUniSessionException internal constructor() :
    UniSdkException(UniSdkErrorCode.SESSION_INVALID.value)

data class UniUserProfile(
    val id: String,
    val displayName: String,
    val degreeName: String,
    val matricola: String?,
    val email: String?,
    val photoUrl: String?,
    val isGuest: Boolean,
    val activeProfileId: String? = null,
    val profiles: List<UniCareerProfile> = emptyList(),
    val activeProfileType: BackendCareerType = BackendCareerType.STUDENT,
)

/** A student career or professor profile belonging to one university identity. */
data class UniCareerProfile(
    val profileId: String,
    val displayName: String,
    val degreeName: String,
    val matricola: String? = null,
    val matId: String? = null,
    val stuId: String? = null,
    val anaId: String? = null,
    val cdsId: String? = null,
    val dipId: String? = null,
    val departmentName: String? = null,
    val teacherId: String? = null,
    val type: BackendCareerType = BackendCareerType.STUDENT,
)

sealed interface AuthenticationResult {
    data class Authenticated(
        val session: UniSession,
        val ticket: UniSessionTicket,
        val profile: UniUserProfile,
    ) : AuthenticationResult

    data class CareerSelectionRequired(
        val careers: List<LoginCareerOption>,
    ) : AuthenticationResult
}

sealed interface SessionResumeResult {
    data class Resumed(
        val session: UniSession,
        val ticket: UniSessionTicket,
        val profile: UniUserProfile,
    ) : SessionResumeResult

    data object ReauthenticationRequired : SessionResumeResult
}

class InvalidUniSessionTicketException internal constructor(cause: Throwable? = null) :
    UniSdkArgumentException(UniSdkErrorCode.SESSION_TICKET_INVALID.value, cause)
