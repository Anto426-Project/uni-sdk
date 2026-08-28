package com.anto426.unisdk.session

import com.anto426.unisdk.backend.model.LoginCareerOption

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

class InvalidUniSessionException internal constructor() :
    IllegalStateException("The Uni session is closed or belongs to another SDK instance")

data class UniUserProfile(
    val id: String,
    val displayName: String,
    val degreeName: String,
    val matricola: String?,
    val email: String?,
    val photoUrl: String?,
    val isGuest: Boolean,
)

sealed interface AuthenticationResult {
    data class Authenticated(
        val session: UniSession,
        val profile: UniUserProfile,
    ) : AuthenticationResult

    data class CareerSelectionRequired(
        val careers: List<LoginCareerOption>,
    ) : AuthenticationResult
}
