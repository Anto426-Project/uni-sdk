package com.anto426.unisdk.internal.session

import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class UniSessionVault(
    private val onSessionTicketUpdated: (suspend (UniSession, UniSessionTicket) -> Unit)? = null,
) {
    private val lock = Mutex()
    private val recordByCapability = mutableMapOf<UniSession, UniSessionRecord>()

    suspend fun register(
        user: BackendUser,
        engine: UniBackendEngine,
    ): UniSession {
        check(user.password.isNullOrEmpty()) { UniSdkErrorCode.SESSION_CONTAINS_PASSWORD.value }
        check(user.username.isNullOrEmpty()) { UniSdkErrorCode.SESSION_CONTAINS_CREDENTIALS.value }
        val capability = UniSession()
        engine.onTokenRenewed = { newToken, verifiedAtEpochMillis, ttlSeconds ->
            updateToken(capability, newToken, verifiedAtEpochMillis, ttlSeconds)
        }
        lock.withLock {
            recordByCapability[capability] = UniSessionRecord(user = user, engine = engine)
        }
        return capability
    }

    suspend fun updateToken(
        session: UniSession,
        newToken: String,
        verifiedAtEpochMillis: Long,
        ttlSeconds: Long,
    ) {
        val updatedUser = lock.withLock {
            val existing = recordByCapability[session] ?: return
            val updatedCareers = existing.user.careers.map { career ->
                if (career.key == existing.user.resolvedActiveCareerKey) {
                    career.copy(
                        token = newToken,
                        tokenVerifiedAtEpochMillis = verifiedAtEpochMillis,
                        tokenTtlSeconds = ttlSeconds,
                    )
                } else {
                    career
                }
            }
            val nextUser = existing.user.copy(
                token = newToken,
                tokenVerifiedAtEpochMillis = verifiedAtEpochMillis,
                tokenTtlSeconds = ttlSeconds,
                careers = updatedCareers,
            )
            recordByCapability[session] = existing.copy(user = nextUser)
            nextUser
        }
        val listener = onSessionTicketUpdated ?: return
        runCatching { listener(session, UniSessionTicketCodec.encode(updatedUser)) }
            .onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                AppLog.w("SessionVault", "onSessionTicketUpdated callback failed")
            }
    }

    suspend fun resolve(
        session: UniSession,
        credentials: UniCredentials,
    ): ResolvedUniSession {
        val record =
            lock.withLock {
                recordByCapability[session] ?: throw InvalidUniSessionException()
            }
        return ResolvedUniSession(
            engine = record.engine,
            user =
                record.user.copy(
                    username = credentials.username,
                    password = credentials.password,
                ),
        )
    }

    suspend fun profile(session: UniSession): BackendUser =
        lock.withLock {
            recordByCapability[session]?.user ?: throw InvalidUniSessionException()
        }

    suspend fun invalidate(session: UniSession): UniSessionRecord =
        lock.withLock {
            recordByCapability.remove(session) ?: throw InvalidUniSessionException()
        }

    suspend fun invalidateAll(): List<UniSessionRecord> =
        lock.withLock {
            val records = recordByCapability.values.toList()
            recordByCapability.clear()
            records
        }
}

internal data class UniSessionRecord(
    val user: BackendUser,
    val engine: UniBackendEngine,
)

internal data class ResolvedUniSession(
    val user: BackendUser,
    val engine: UniBackendEngine,
)
