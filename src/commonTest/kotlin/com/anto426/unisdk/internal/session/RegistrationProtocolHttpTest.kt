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
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class RegistrationProtocolHttpTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val profile = """{"codice":0,"profilo":{"nome":"Anna","matricola":"001234","token":"fixture-session"}}"""
    private val enabled = """{"verification_enabled":true,"challenge_id":"id-1","challenge":"challenge"}"""

    @Test
    fun disabledVerificationStillUsesTheExactRegistrationEnvelope() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            assertEquals(HttpMethod.Post, request.method)
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            when (request.url.encodedPath) {
                "/3_0/api/attestation/challenge.php" -> {
                    assertEquals(buildJsonObject { put("purpose", "registration") }, body)
                    respond("""{"verification_enabled":false}""", headers = headers)
                }
                "/3_0/api/registra.php" -> {
                    assertEquals(setOf("payload_json"), body.keys)
                    val original = Json.parseToJsonElement(body.getValue("payload_json").jsonPrimitive.content).jsonObject
                    assertEquals(setOf("user", "pass", "matricola", "cds_id", "dip_id", "tokenNotifiche"), original.keys)
                    assertEquals("anna", original.getValue("user").jsonPrimitive.content)
                    assertEquals("secret", original.getValue("pass").jsonPrimitive.content)
                    respond(profile, headers = headers)
                }
                else -> error("Unexpected authentication endpoint")
            }
        })
        try {
            assertIs<RemoteAuthenticationOutcome.Profile>(UniBackendEngine(client).authenticateProfile("anna", "secret"))
            assertEquals(listOf("/3_0/api/attestation/challenge.php", "/3_0/api/registra.php"), paths)
        } finally { client.close() }
    }

    @Test
    fun enabledVerificationWithoutANativeProviderStopsBeforeRegistration() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals("/3_0/api/attestation/challenge.php", it.url.encodedPath)
            respond(enabled, headers = headers)
        })
        try {
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).authenticateProfile("anna", "secret") }
            assertEquals(UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED, error.errorCode)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun nativeAttestationIsBoundToTheExactPayloadAndChallenge() = runTest {
        var attestations = 0
        val provider = RegistrationAttestationProvider { request ->
            attestations++
            assertEquals("id-1", request.challengeId)
            assertEquals("challenge", request.challenge)
            // Independently generated SHA-256/base64url fixture, not the SDK hash helper.
            assertEquals("MSVK9mHRAhMjggldVnIANI2qDSRB49-9Gh3opUAtTMg", request.requestHash)
            assertEquals("secret", Json.parseToJsonElement(request.payloadJson).jsonObject["pass"]?.jsonPrimitive?.content)
            RegistrationAttestation.Android("native-fixture-token")
        }
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/challenge.php")) respond(enabled, headers = headers)
            else {
                assertEquals("/3_0/api/registra.php", request.url.encodedPath)
                val attestation = Json.parseToJsonElement((request.body as TextContent).text).jsonObject.getValue("attestation").jsonObject
                assertEquals("android", attestation["platform"]?.jsonPrimitive?.content)
                assertEquals("native-fixture-token", attestation["integrity_token"]?.jsonPrimitive?.content)
                assertEquals("id-1", attestation["challenge_id"]?.jsonPrimitive?.content)
                respond(profile, headers = headers)
            }
        })
        try {
            UniBackendEngine(client, provider).authenticateProfile("anna", "secret")
            assertEquals(1, attestations)
        } finally { client.close() }
    }

    @Test
    fun malformedChallengeResponsesCannotDowngradeVerification() = runTest {
        for (body in listOf("{}", """{"verification_enabled":"false"}""", """{"verification_enabled":true}""")) {
            val client = HttpClient(MockEngine {
                assertTrue(it.url.encodedPath.endsWith("/challenge.php"))
                respond(body, headers = headers)
            })
            try {
                val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).authenticateProfile("anna", "secret") }
                assertEquals(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, error.errorCode)
            } finally { client.close() }
        }
    }

    @Test
    fun registrationRefusalIsNotMisreportedAsWrongCredentialsOrRetriedAtLoginCheck() = runTest {
        for ((body, status, expected) in listOf(
            Triple("""{"error":"ATTESTATION_REQUIRED"}""", HttpStatusCode.Forbidden, UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED),
            Triple("""{"messaggio":"private remote detail"}""", HttpStatusCode.BadRequest, UniSdkErrorCode.AUTH_REGISTRATION_FAILED),
            Triple("""{"codice":1,"messaggio":"private remote detail"}""", HttpStatusCode.OK, UniSdkErrorCode.AUTH_REGISTRATION_FAILED),
            Triple("""{"codice":0,"profilo":{"nome":"Anna","matricola":"123"}}""", HttpStatusCode.OK, UniSdkErrorCode.AUTH_REGISTRATION_FAILED),
        )) {
            var registrations = 0
            val client = HttpClient(MockEngine {
                if (it.url.encodedPath.endsWith("/challenge.php")) respond("""{"verification_enabled":false}""", headers = headers)
                else {
                    assertEquals("/3_0/api/registra.php", it.url.encodedPath)
                    registrations++
                    respond(body, status, headers)
                }
            })
            try {
                val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).authenticateProfile("anna", "secret") }
                assertEquals(expected, error.errorCode)
                assertEquals(expected.value, error.message)
                assertEquals(1, registrations)
            } finally { client.close() }
        }
    }

    @Test
    fun cancellationOfNativeAttestationPropagates() = runTest {
        val cancellation = CancellationException("cancel fixture")
        val client = HttpClient(MockEngine { respond(enabled, headers = headers) })
        try {
            val engine = UniBackendEngine(client, RegistrationAttestationProvider { throw cancellation })
            assertSame(cancellation, assertFailsWith<CancellationException> { engine.authenticateProfile("anna", "secret") })
        } finally { client.close() }
    }
}
