package com.anto426.unisdk.internal.session

import com.anto426.unisdk.session.RegistrationAttestation
import com.anto426.unisdk.session.RegistrationAttestationRequest
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.postV1Public
import com.anto426.unisdk.internal.network.requireBackendSuccess
import com.anto426.unisdk.internal.network.sha256Hex
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64

internal suspend fun UniBackendEngine.prepareRegistrationPayload(
    payload: JsonObject,
    purpose: String = "registration",
): JsonObject {
    val response = postV1Public(
        ApiConfig.registrationChallengeEndpoint,
        buildJsonObject { put("purpose", purpose) },
    )
    response.requireBackendSuccess(
        UniSdkErrorCode.AUTH_ATTESTATION_FAILED,
        UniSdkErrorCode.AUTH_ATTESTATION_FAILED,
    )
    val root = response.payload as? JsonObject
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, httpStatus = response.statusCode)
    // UniMol 4.0.0 wraps the challenge object inside `data`.
    val challenge = (root["data"] as? JsonObject)
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, httpStatus = response.statusCode)

    val enabled = (challenge["verification_enabled"] as? JsonPrimitive)
        ?.takeUnless { it.isString }
        ?.booleanOrNull
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, httpStatus = response.statusCode)

    val payloadJson = payload.toString()
    return buildJsonObject {
        put("payload_json", payloadJson)
        if (enabled) {
            val challengeId = (challenge["challenge_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, httpStatus = response.statusCode)
            val challengeValue = (challenge["challenge"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, httpStatus = response.statusCode)
            val provider = registrationAttestationProvider
                ?: throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED)
            val digest = sha256Hex("$challengeValue\n$payloadJson")
                .chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
            val attestation = try {
                provider.attest(
                    RegistrationAttestationRequest(
                        payloadJson = payloadJson,
                        challengeId = challengeId,
                        challenge = challengeValue,
                        requestHash = Base64.UrlSafe.encode(digest).trimEnd('='),
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_FAILED, error)
            }
            put("attestation", buildJsonObject {
                put("challenge_id", challengeId)
                put("challenge", challengeValue)
                when (attestation) {
                    is RegistrationAttestation.Android -> {
                        if (attestation.integrityToken.isBlank()) {
                            throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_FAILED)
                        }
                        put("platform", "android")
                        put("integrity_token", attestation.integrityToken)
                    }
                    is RegistrationAttestation.Ios -> {
                        if (attestation.keyId.isBlank() || attestation.assertion.isBlank()) {
                            throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_FAILED)
                        }
                        put("platform", "ios")
                        put("key_id", attestation.keyId)
                        put("assertion", attestation.assertion)
                    }
                }
            })
        }
    }
}
