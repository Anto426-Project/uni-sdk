package com.anto426.unisdk.internal.engine

import com.anto426.unisdk.UniClientInfo
import com.anto426.unisdk.UniEndpoints
import com.anto426.unisdk.internal.network.createDefaultBackendHttpClient
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.ResolvedUniSession
import com.anto426.unisdk.internal.session.UniSessionRecord
import com.anto426.unisdk.internal.session.UniSessionVault
import com.anto426.unisdk.session.RegistrationAttestationProvider
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import io.ktor.client.HttpClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.concurrent.Volatile

internal data class SessionTokenState(
    val activeToken: String? = null,
    val verifiedAtEpochMillis: Long? = null,
    val ttlSeconds: Long? = null,
    val replacedTokens: Set<String> = emptySet(),
)

internal class UniBackendEngine(
    internal val client: HttpClient = createDefaultBackendHttpClient(),
    internal val registrationAttestationProvider: RegistrationAttestationProvider? = null,
    private val ownsClient: Boolean = false,
    onSessionTicketUpdated: (suspend (UniSession, UniSessionTicket) -> Unit)? = null,
    internal val clientInfo: UniClientInfo = UniClientInfo(),
    internal val pushTokenProvider: (() -> String?)? = null,
    endpointsConfig: UniEndpoints = UniEndpoints(),
    internal val debugLogging: Boolean = false,
) {
    internal val endpoints: ResolvedEndpoints = ResolvedEndpoints(endpointsConfig)

    internal data class HttpJsonResponse(
        val statusCode: Int,
        val payload: JsonElement?,
        val rawBody: String? = null,
    )

    internal data class BookedExamRoundParams(
        val cdsId: String,
        val adId: String,
        val appId: String,
        val status: String?,
        val position: String?,
        val adsceId: String?,
    )

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val uniSessionVault = UniSessionVault(onSessionTicketUpdated = onSessionTicketUpdated)

    // Session Protocol v2 single-flight token renewal state.
    // All mutations happen under renewalMutex; lock-free reads observe a single immutable snapshot.
    internal val renewalMutex = Mutex()
    @Volatile
    internal var tokenState: SessionTokenState = SessionTokenState()
        private set
    @Volatile
    internal var onTokenRenewed: (suspend (newToken: String, verifiedAtEpochMillis: Long, ttlSeconds: Long) -> Unit)? = null

    internal var activeTokenOverride: String?
        get() = tokenState.activeToken
        set(value) {
            tokenState = tokenState.copy(activeToken = value)
        }

    internal val tokenVerifiedAtOverride: Long?
        get() = tokenState.verifiedAtEpochMillis

    internal val tokenTtlOverride: Long?
        get() = tokenState.ttlSeconds

    internal fun recordReplacedToken(oldToken: String, newToken: String) {
        if (oldToken.isNotBlank() && oldToken != newToken) {
            val current = tokenState
            val nextReplaced = buildSet {
                val existing = current.replacedTokens
                if (existing.size >= MAX_REPLACED_TOKENS) {
                    existing.drop(existing.size - MAX_REPLACED_TOKENS + 1).forEach(::add)
                } else {
                    addAll(existing)
                }
                add(oldToken)
            }
            tokenState = current.copy(replacedTokens = nextReplaced)
        }
    }

    internal fun applyRenewedToken(
        oldToken: String,
        newToken: String,
        verifiedAtEpochMillis: Long,
        ttlSeconds: Long,
    ) {
        val current = tokenState
        val nextReplaced = if (oldToken.isNotBlank() && oldToken != newToken) {
            buildSet {
                val existing = current.replacedTokens
                if (existing.size >= MAX_REPLACED_TOKENS) {
                    existing.drop(existing.size - MAX_REPLACED_TOKENS + 1).forEach(::add)
                } else {
                    addAll(existing)
                }
                add(oldToken)
            }
        } else {
            current.replacedTokens
        }
        tokenState = SessionTokenState(
            activeToken = newToken,
            verifiedAtEpochMillis = verifiedAtEpochMillis,
            ttlSeconds = ttlSeconds,
            replacedTokens = nextReplaced,
        )
    }

    internal fun isReplacedSessionToken(token: String): Boolean {
        val snapshot = tokenState
        val current = snapshot.activeToken?.takeIf { it.isNotBlank() } ?: return false
        return token.isNotBlank() && token != current && token in snapshot.replacedTokens
    }

    // Engine-scoped device info sync debounce state
    internal val deviceInfoSyncMutex = Mutex()
    internal var lastDeviceInfoSyncAttemptEpochMillis: Long = 0L
    internal var lastDeviceInfoSyncToken: String? = null

    internal fun currentPushToken(): String? =
        pushTokenProvider?.invoke()?.trim()?.takeIf { it.isNotBlank() }

    internal suspend fun ensureVaultOpen() {
        uniSessionVault.ensureOpen()
    }

    internal suspend fun registerSession(
        user: BackendUser,
        sessionEngine: UniBackendEngine,
    ): UniSession = uniSessionVault.register(user, sessionEngine)

    internal suspend fun resolveSession(
        session: UniSession,
        credentials: UniCredentials,
    ): ResolvedUniSession = uniSessionVault.resolve(session, credentials)

    internal suspend fun sessionProfile(session: UniSession): BackendUser =
        uniSessionVault.profile(session)

    internal suspend fun invalidateSession(session: UniSession): UniSessionRecord =
        uniSessionVault.invalidate(session)

    internal suspend fun closeAndInvalidateAllSessions() {
        uniSessionVault.closeAndInvalidateAll().forEach { record ->
            record.engine.closeOwnedClient()
        }
    }

    internal fun closeOwnedClient() {
        if (ownsClient) {
            client.close()
        }
    }

    private companion object {
        const val MAX_REPLACED_TOKENS = 16
    }
}
