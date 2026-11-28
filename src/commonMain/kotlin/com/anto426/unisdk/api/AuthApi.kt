package com.anto426.unisdk.api

import com.anto426.unisdk.model.LoginCareerOption
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.SessionResumeResult
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket

interface AuthApi {
    suspend fun login(
        credentials: UniCredentials,
        selectedCareer: LoginCareerOption? = null,
    ): AuthenticationResult

    suspend fun resumeSession(
        ticket: UniSessionTicket,
        credentials: UniCredentials,
    ): SessionResumeResult

    suspend fun isSessionValid(
        session: UniSession,
        credentials: UniCredentials,
    ): Boolean

    /**
     * Exports a fresh [UniSessionTicket] reflecting the session's current in-memory state
     * (including any token rotated via Session Protocol v2 renewal).
     */
    suspend fun exportTicket(session: UniSession): UniSessionTicket

    suspend fun closeSession(session: UniSession)

    suspend fun revokeSession(session: UniSession)

    suspend fun revokeSessionTicket(ticket: UniSessionTicket)
}
