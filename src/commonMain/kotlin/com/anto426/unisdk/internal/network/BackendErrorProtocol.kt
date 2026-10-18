package com.anto426.unisdk.internal.network

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** Inspect response envelopes only, never arbitrary academic rows or remote display text. */
internal fun HttpJsonResponse.backendFailure(
    fallback: UniSdkErrorCode,
    unauthorized: UniSdkErrorCode = UniSdkErrorCode.SESSION_INVALID,
    unavailable: UniSdkErrorCode = UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
): UniSdkException? {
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
        "CINECA_UNAVAILABLE" in markers || numbers.any { it == -12 || it == -13 } -> UniSdkErrorCode.CINECA_UNAVAILABLE
        "APP_BACKEND_UNAVAILABLE" in markers -> UniSdkErrorCode.APP_BACKEND_UNAVAILABLE
        "SERVICE_UNAVAILABLE" in markers -> UniSdkErrorCode.SERVICE_UNAVAILABLE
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
    if (payload == null || payload == JsonNull) throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID, httpStatus = statusCode)
}

/** Optional enrichment may be absent, but cancellation and service/auth failures must escape. */
internal inline fun <T> optionalRemoteValue(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    if (error is UniSdkFailure && error.errorCode !in setOf(
            UniSdkErrorCode.RESPONSE_INVALID, UniSdkErrorCode.CONTENT_NOT_AVAILABLE,
            UniSdkErrorCode.COURSE_SYLLABUS_NOT_AVAILABLE,
        )) throw error
    if (error is kotlinx.io.IOException || error is HttpRequestTimeoutException ||
        error is ConnectTimeoutException || error is SocketTimeoutException) throw error
    null
}

/** A successful registration need not fail because optional photo/device metadata is offline. */
internal inline fun <T> optionalLoginMetadata(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    if (error is UniSdkFailure && error.errorCode in setOf(
            UniSdkErrorCode.SESSION_INVALID, UniSdkErrorCode.PASSWORD_INVALID,
            UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED, UniSdkErrorCode.AUTH_ATTESTATION_FAILED,
        )) throw error
    null
}
