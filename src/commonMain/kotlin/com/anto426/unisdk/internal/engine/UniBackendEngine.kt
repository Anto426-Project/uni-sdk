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

    // Session Protocol v2 single-flight token renewal state
    internal val renewalMutex = Mutex()
    internal var activeTokenOverride: String? = null
    internal var tokenVerifiedAtOverride: Long? = null
    internal var tokenTtlOverride: Long? = null
    internal val replacedSessionTokens: MutableSet<String> = LinkedHashSet()
    internal var onTokenRenewed: (suspend (newToken: String, verifiedAtEpochMillis: Long, ttlSeconds: Long) -> Unit)? = null

    internal fun recordReplacedToken(oldToken: String, newToken: String) {
        if (oldToken.isNotBlank() && oldToken != newToken) {
            if (replacedSessionTokens.size >= 16) {
                replacedSessionTokens.firstOrNull()?.let(replacedSessionTokens::remove)
            }
            replacedSessionTokens.add(oldToken)
        }
    }

    internal fun isReplacedSessionToken(token: String): Boolean {
        val current = activeTokenOverride?.takeIf { it.isNotBlank() } ?: return false
        return token.isNotBlank() && token != current && token in replacedSessionTokens
    }

    // Engine-scoped device info sync debounce state
    internal val deviceInfoSyncMutex = Mutex()
    internal var lastDeviceInfoSyncAttemptEpochMillis: Long = 0L
    internal var lastDeviceInfoSyncToken: String? = null

    internal fun currentPushToken(): String? =
        pushTokenProvider?.invoke()?.trim()?.takeIf { it.isNotBlank() }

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

    internal suspend fun invalidateAllSessions() {
        uniSessionVault.invalidateAll().forEach { record ->
            record.engine.closeOwnedClient()
        }
    }

    internal fun closeOwnedClient() {
        if (ownsClient) {
            client.close()
        }
    }
}
