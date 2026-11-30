package com.anto426.unisdk.internal.network

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.errors.UniSdkFailure
import com.anto426.unisdk.internal.engine.UniBackendEngine.HttpJsonResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Detects UniMol 4.0.0 Session Protocol v2 token expiration (HTTP 401 + TOKEN_EXPIRED / -14). */
internal fun HttpJsonResponse.isTokenExpired(): Boolean {
    if (statusCode != 401) return false
    val root = payload as? JsonObject ?: return false
    val errorName = (root["error"] as? JsonPrimitive)?.contentOrNull?.uppercase()
    val codice = (root["codice"] as? JsonPrimitive)?.intOrNull
    return errorName == "TOKEN_EXPIRED" || codice == -14
}

/** Detects UniMol 4.0.0 mandatory update rejection (HTTP 426 + APP_UPDATE_REQUIRED). */
internal fun HttpJsonResponse.isAppUpdateRequired(): Boolean {
    if (statusCode != 426) return false
    val root = payload as? JsonObject ?: return false
    return (root["error"] as? JsonPrimitive)?.contentOrNull?.uppercase() == "APP_UPDATE_REQUIRED"
}

/** Inspect response envelopes only, never arbitrary academic rows or remote display text. */
internal fun HttpJsonResponse.backendFailure(
    fallback: UniSdkErrorCode,
    unauthorized: UniSdkErrorCode = UniSdkErrorCode.SESSION_INVALID,
    unavailable: UniSdkErrorCode = UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
): UniSdkException? {
    if (isAppUpdateRequired()) {
        return UniSdkException(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED, httpStatus = statusCode)
    }
    val root = payload as? JsonObject
    val envelopes = listOfNotNull(root, root?.get("error") as? JsonObject)
    val markers = envelopes.flatMap { obj ->
        listOf("error", "errorCode", "error_code", "code").mapNotNull { key ->
            (obj[key] as? JsonPrimitive)?.contentOrNull?.uppercase()
        }
    } + listOfNotNull((payload as? JsonPrimitive)?.contentOrNull?.uppercase())
    val numbers = envelopes.mapNotNull { (it["codice"] as? JsonPrimitive)?.intOrNull }
    val explicit = when {
        markers.any { it in setOf("SESSION_INVALID", "INVALID TOKEN", "UNAVAILABLE TOKEN") } || numbers.any { it == -9 || it == -2 } -> UniSdkErrorCode.SESSION_INVALID
        "PASSWORD_INVALID" in markers || -8 in numbers -> UniSdkErrorCode.PASSWORD_INVALID
        "TOO_MANY_ATTEMPTS" in markers || -3 in numbers -> UniSdkErrorCode.TOO_MANY_ATTEMPTS
        "CINECA_UNAVAILABLE" in markers || numbers.any { it == -12 || it == -13 } -> UniSdkErrorCode.CINECA_UNAVAILABLE
        "APP_BACKEND_UNAVAILABLE" in markers -> UniSdkErrorCode.APP_BACKEND_UNAVAILABLE
        "SERVICE_UNAVAILABLE" in markers -> UniSdkErrorCode.SERVICE_UNAVAILABLE
        "APP_UPDATE_REQUIRED" in markers -> UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED
        markers.any { it in setOf("INVALID_CREDENTIALS", "CREDENTIALS_INVALID", "AUTH_INVALID_CREDENTIALS") } -> UniSdkErrorCode.AUTH_INVALID_CREDENTIALS
        markers.any { it in setOf("ATTESTATION_REQUIRED", "INTEGRITY_REQUIRED") } -> UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED
        markers.any { it.startsWith("ATTESTATION_") || it.startsWith("INTEGRITY_") } -> UniSdkErrorCode.AUTH_ATTESTATION_FAILED
        else -> null
    }
    val failedEnvelope = envelopes.any { obj ->
        (obj["success"] as? JsonPrimitive)?.booleanOrNull == false ||
            (obj["esito"] as? JsonPrimitive)?.contentOrNull?.lowercase() in setOf("error", "errore", "ko") ||
            (obj["status"] as? JsonPrimitive)?.contentOrNull?.lowercase() in setOf("error", "errore", "ko", "failed") ||
            (obj["error"] is JsonObject) ||
            (obj["error"] as? JsonPrimitive)?.contentOrNull?.let { it.isNotBlank() && it !in setOf("false", "null", "0") } == true
    } || numbers.any { it < 0 }
    val code = explicit ?: when {
        statusCode == 401 -> unauthorized
        statusCode == 403 -> if (unauthorized == UniSdkErrorCode.SESSION_INVALID) UniSdkErrorCode.REQUEST_FORBIDDEN else unauthorized
        statusCode == 426 -> UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED
        statusCode == 429 -> UniSdkErrorCode.TOO_MANY_ATTEMPTS
        statusCode in 500..599 -> unavailable
        statusCode !in 200..299 || failedEnvelope -> fallback
        else -> return null
    }
    return UniSdkException(code, httpStatus = statusCode)
}

internal fun HttpJsonResponse.requireBackendSuccess(
    fallback: UniSdkErrorCode,
    unauthorized: UniSdkErrorCode = UniSdkErrorCode.SESSION_INVALID,
    unavailable: UniSdkErrorCode = UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
) {
    backendFailure(fallback, unauthorized, unavailable)?.let { throw it }
    if (payload == null || payload == kotlinx.serialization.json.JsonNull) {
        throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = statusCode)
    }
}

private val FATAL_SESSION_OR_AVAILABILITY_ERRORS = setOf(
    UniSdkErrorCode.SESSION_INVALID,
    UniSdkErrorCode.PASSWORD_INVALID,
    UniSdkErrorCode.AUTH_INVALID_CREDENTIALS,
    UniSdkErrorCode.SESSION_EXPIRED_LOGIN_AGAIN,
    UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED,
    UniSdkErrorCode.AUTH_ATTESTATION_FAILED,
    UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED,
    UniSdkErrorCode.TOO_MANY_ATTEMPTS,
)

internal fun Throwable.isFatalSessionOrAvailabilityFailure(): Boolean =
    this is UniSdkFailure && errorCode in FATAL_SESSION_OR_AVAILABILITY_ERRORS

/** Optional enrichment may be absent, but cancellation and explicit auth/update failures must escape. */
internal inline fun <T> optionalRemoteValue(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    if (error.isFatalSessionOrAvailabilityFailure()) throw error
    null
}

/** A successful registration need not fail because optional photo/device metadata is offline. */
internal inline fun <T> optionalLoginMetadata(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    if (error is UniSdkFailure && error.errorCode in setOf(
            UniSdkErrorCode.SESSION_INVALID,
            UniSdkErrorCode.PASSWORD_INVALID,
            UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED,
            UniSdkErrorCode.AUTH_ATTESTATION_FAILED,
            UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED,
        )) throw error
    null
}
