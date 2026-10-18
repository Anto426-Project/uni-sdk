package com.anto426.unisdk.internal.session

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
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
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64

internal suspend fun UniBackendEngine.prepareRegistrationPayload(payload: JsonObject): JsonObject {
    val response = postJson(ApiConfig.registrationChallengeEndpoint, buildJsonObject { put("purpose", "registration") })
    response.requireBackendSuccess(UniSdkErrorCode.AUTH_ATTESTATION_FAILED, UniSdkErrorCode.AUTH_ATTESTATION_FAILED)
    val challenge = response.payload as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID)
    val enabled = (challenge["verification_enabled"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID)
    val payloadJson = payload.toString()
    return buildJsonObject {
        put("payload_json", payloadJson)
        if (enabled) {
            val challengeId = (challenge["challenge_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID)
            val challengeValue = (challenge["challenge"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw UniSdkException(UniSdkErrorCode.AUTH_CHALLENGE_INVALID)
            val provider = registrationAttestationProvider ?: throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED)
            val digest = sha256Hex("$challengeValue\n$payloadJson").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val attestation = try {
                provider.attest(RegistrationAttestationRequest(payloadJson, challengeId, challengeValue, Base64.UrlSafe.encode(digest).trimEnd('=')))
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
                        if (attestation.integrityToken.isBlank()) throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_FAILED)
                        put("platform", "android")
                        put("integrity_token", attestation.integrityToken)
                    }
                    is RegistrationAttestation.Ios -> {
                        if (attestation.keyId.isBlank() || attestation.assertion.isBlank()) throw UniSdkException(UniSdkErrorCode.AUTH_ATTESTATION_FAILED)
                        put("platform", "ios")
                        put("key_id", attestation.keyId)
                        put("assertion", attestation.assertion)
                    }
                }
            })
        }
    }
}
