package com.anto426.unisdk.internal.session

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.logging.AppLog
import com.anto426.unisdk.internal.network.backendFailure
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.isAppUpdateRequired
import com.anto426.unisdk.internal.network.postV1Public
import com.anto426.unisdk.internal.platform.currentEpochMillis
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal const val DEFAULT_SESSION_TTL_SECONDS = 86_400L

/**
 * Resolves the active Bearer token for [user], proactively renewing it via
 * `POST /api/v1/sessione/rinnovaSessione` if it is close to expiry (`<= min(3600, ttl / 4)` s).
 */
internal suspend fun UniBackendEngine.resolveActiveToken(
    user: BackendUser,
    allowProactiveRenewal: Boolean = true,
): String {
    // Mirrors UniMol 4.1.1 CredentialsInterceptor: if a single-flight renewal is already in progress,
    // wait for it to finish so concurrent requests use the freshly rotated token instead of the stale one.
    if (allowProactiveRenewal && renewalMutex.isLocked) {
        renewalMutex.withLock { }
    }

    val snapshot = tokenState
    val currentToken = snapshot.activeToken?.takeIf { it.isNotBlank() }
        ?: user.token?.trim()?.takeIf { it.isNotBlank() }
        ?: throw UniSdkException(UniSdkErrorCode.TOKEN_MISSING)

    if (!allowProactiveRenewal) return currentToken

    val verifiedAt = snapshot.verifiedAtEpochMillis ?: user.tokenVerifiedAtEpochMillis ?: return currentToken
    if (verifiedAt <= 0L) return currentToken

    val ttlSeconds = (snapshot.ttlSeconds ?: user.tokenTtlSeconds)
        ?.takeIf { it > 0L }
        ?: DEFAULT_SESSION_TTL_SECONDS
    val renewalWindowSeconds = minOf(3_600L, ttlSeconds / 4L)
    val remainingSeconds = ((verifiedAt + ttlSeconds * 1_000L) - currentEpochMillis()) / 1_000L

    if (remainingSeconds > renewalWindowSeconds) {
        return currentToken
    }
    if (user.password.isNullOrBlank()) {
        return currentToken
    }

    return try {
        renewSessionToken(user = user, expiredToken = currentToken)
    } catch (error: UniSdkException) {
        // Proactive renewal failure must not block if the current token is still valid and only the
        // auth backend is transiently unreachable; explicit auth/update failures always propagate.
        if (error.errorCode in setOf(
                UniSdkErrorCode.SESSION_INVALID,
                UniSdkErrorCode.PASSWORD_INVALID,
                UniSdkErrorCode.TOO_MANY_ATTEMPTS,
                UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED,
            ) || remainingSeconds <= 0L
        ) {
            throw error
        }
        AppLog.w("SessionRenewal", "proactive renewal deferred", mapOf("code" to error.errorCode.name))
        currentToken
    }
}

/**
 * Single-flight session renewal per UniMol 4.0.0 Session Protocol v2:
 * `POST /api/v1/sessione/rinnovaSessione` with `{ "token": ..., "pass": ... }` in body (no Bearer header).
 */
internal suspend fun UniBackendEngine.renewSessionToken(
    user: BackendUser,
    expiredToken: String,
): String {
    var renewedNotification: Triple<String, Long, Long>? = null
    val resolvedToken = renewalMutex.withLock {
        val alreadyRenewed = tokenState.activeToken?.takeIf { it.isNotBlank() && it != expiredToken }
        if (alreadyRenewed != null) {
            return@withLock alreadyRenewed
        }

        val password = user.password?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(UniSdkErrorCode.PASSWORD_INVALID)

        val response = postV1Public(
            url = endpoints.renewSessionEndpoint,
            payload = buildJsonObject {
                put("token", expiredToken)
                put("pass", password)
            },
        )

        if (response.isAppUpdateRequired()) {
            throw UniSdkException(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED, httpStatus = response.statusCode)
        }

        // Mirrors UniMol 4.1.1 SessionService.callRenew: only explicit SESSION_INVALID (-9/-2) or
        // PASSWORD_INVALID (-8) invalidate the session; transient/unrecognized 401s map to CINECA_UNAVAILABLE.
        val failure = response.backendFailure(
            fallback = UniSdkErrorCode.CINECA_UNAVAILABLE,
            unauthorized = UniSdkErrorCode.CINECA_UNAVAILABLE,
            unavailable = UniSdkErrorCode.CINECA_UNAVAILABLE,
        )
        if (failure != null) {
            val root = response.payload as? JsonObject
            AppLog.w(
                "SessionRenewal",
                "session renewal rejected",
                mapOf(
                    "status" to response.statusCode,
                    "code" to failure.errorCode.name,
                    "codice" to root?.firstString("codice", "code"),
                    "err" to root?.firstString("error", "errorCode"),
                ),
            )
            throw failure
        }

        val root = response.payload as? JsonObject
            ?: throw UniSdkException(UniSdkErrorCode.CINECA_UNAVAILABLE, httpStatus = response.statusCode)
        val data = (root["data"] as? JsonObject)
            ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)

        val returnedUsername = data.firstString("username")?.trim()?.takeIf { it.isNotBlank() }
        val nonNumericLoginUsername = user.username?.trim()?.takeIf { it.isNotBlank() && !it.all(Char::isDigit) }
        val acceptedUsernames = buildSet {
            user.cinecaUsername?.trim()?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()); add(it.substringBefore("@").lowercase()) }
            nonNumericLoginUsername?.let { add(it.lowercase()); add(it.substringBefore("@").lowercase()) }
            user.email?.trim()?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()); add(it.substringBefore("@").lowercase()) }
        }
        if (acceptedUsernames.isNotEmpty() &&
            returnedUsername != null &&
            returnedUsername.lowercase() !in acceptedUsernames &&
            returnedUsername.substringBefore("@").lowercase() !in acceptedUsernames
        ) {
            AppLog.w(
                "SessionRenewal",
                "renewed session belongs to a different account",
                mapOf("returned" to AppLog.mask(returnedUsername)),
            )
            throw UniSdkException(UniSdkErrorCode.SESSION_INVALID, httpStatus = response.statusCode)
        }

        val nextToken = data.firstString("token")?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = response.statusCode)
        val nextTtl = (data["ttl"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
            ?: DEFAULT_SESSION_TTL_SECONDS
        val verifiedAt = currentEpochMillis()

        applyRenewedToken(
            oldToken = expiredToken,
            newToken = nextToken,
            verifiedAtEpochMillis = verifiedAt,
            ttlSeconds = nextTtl,
        )
        renewedNotification = Triple(nextToken, verifiedAt, nextTtl)

        AppLog.i("SessionRenewal", "session renewed", mapOf("ttlSeconds" to nextTtl))
        nextToken
    }
    // Notify listeners outside renewalMutex to avoid blocking concurrent requests or deadlocking.
    renewedNotification?.let { (nextToken, verifiedAt, nextTtl) ->
        onTokenRenewed?.invoke(nextToken, verifiedAt, nextTtl)
    }
    return resolvedToken
}
