package com.anto426.unisdk.internal.session

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.logging.AppLog
import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class UniSessionVault(
    private val onSessionTicketUpdated: (suspend (UniSession, UniSessionTicket) -> Unit)? = null,
) {
    private val lock = Mutex()
    private val recordByCapability = mutableMapOf<UniSession, UniSessionRecord>()
    private var closed = false

    suspend fun ensureOpen() {
        lock.withLock {
            if (closed) throw InvalidUniSessionException()
        }
    }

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
            if (closed) throw InvalidUniSessionException()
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
            if (closed) return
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
        try {
            listener(session, UniSessionTicketCodec.encode(updatedUser))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            AppLog.w("SessionVault", "onSessionTicketUpdated callback failed")
        }
    }

    suspend fun resolve(
        session: UniSession,
        credentials: UniCredentials,
    ): ResolvedUniSession {
        val record =
            lock.withLock {
                if (closed) throw InvalidUniSessionException()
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
            if (closed) throw InvalidUniSessionException()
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

    suspend fun closeAndInvalidateAll(): List<UniSessionRecord> =
        lock.withLock {
            closed = true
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
