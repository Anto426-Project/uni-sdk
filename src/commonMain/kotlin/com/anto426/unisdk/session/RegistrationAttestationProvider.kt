package com.anto426.unisdk.session

/**
 * Native integration owned by the consuming app and accepted by the backend.
 * The payload contains credentials: do not log or persist this request.
 * Installing a provider does not authorize an application's identity on the server.
 */
fun interface RegistrationAttestationProvider {
    suspend fun attest(request: RegistrationAttestationRequest): RegistrationAttestation
}

class RegistrationAttestationRequest internal constructor(
    val payloadJson: String,
    val challengeId: String,
    val challenge: String,
    /** Base64url SHA-256(challenge + newline + payloadJson), without padding. */
    val requestHash: String,
)

sealed interface RegistrationAttestation {
    class Android(val integrityToken: String) : RegistrationAttestation
    class Ios(val keyId: String, val assertion: String) : RegistrationAttestation
}
