package com.anto426.unisdk.internal.session

import com.anto426.unisdk.session.RegistrationAttestation
import com.anto426.unisdk.session.RegistrationAttestationProvider
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.postV1Data
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RegistrationProtocolHttpTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val profileEnvelope =
        """{"data":{"profilo":{"nome":"Anna","cognome":"Rossi","matricola":"001234","nome_cds":"Informatica","token":"fixture-session","ttl":86400}}}"""
    private val challengeEnabled =
        """{"data":{"verification_enabled":true,"challenge_id":"id-1","challenge":"challenge"}}"""
    private val challengeDisabled =
        """{"data":{"verification_enabled":false}}"""

    @Test
    fun disabledVerificationStillUsesTheExactV1RegistrationEnvelopeAndProtocolHeaders() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
            assertEquals("4.0.0", request.headers[ApiConfig.appVersionHeader])
            assertTrue(!request.headers[ApiConfig.appPlatformHeader].isNullOrBlank())
            assertNull(request.headers[HttpHeaders.Authorization])

            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            when (request.url.encodedPath) {
                "/api/v1/sessione/attestazione/challenge" -> {
                    assertEquals(buildJsonObject { put("purpose", "registration") }, body)
                    respond(challengeDisabled, headers = headers)
                }
                "/api/v1/sessione/registra" -> {
                    assertEquals(setOf("payload_json"), body.keys)
                    val original = Json.parseToJsonElement(body.getValue("payload_json").jsonPrimitive.content).jsonObject
                    assertEquals(setOf("user", "pass", "matricola", "cds_id", "dip_id", "tokenNotifiche"), original.keys)
                    assertEquals("anna", original.getValue("user").jsonPrimitive.content)
                    assertEquals("secret", original.getValue("pass").jsonPrimitive.content)
                    respond(profileEnvelope, headers = headers)
                }
                else -> error("Unexpected authentication endpoint: ${request.url.encodedPath}")
            }
        })
        try {
            assertIs<RemoteAuthenticationOutcome.Profile>(UniBackendEngine(client).authenticateProfile("anna", "secret"))
            assertEquals(
                listOf("/api/v1/sessione/attestazione/challenge", "/api/v1/sessione/registra"),
                paths,
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun enabledVerificationWithoutANativeProviderStopsBeforeRegistration() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals("/api/v1/sessione/attestazione/challenge", it.url.encodedPath)
            respond(challengeEnabled, headers = headers)
        })
        try {
            val error = assertFailsWith<UniSdkException> {
                UniBackendEngine(client).authenticateProfile("anna", "secret")
            }
            assertEquals(UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED, error.errorCode)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun nativeAttestationIsBoundToTheExactPayloadAndChallenge() = runTest {
        var attestations = 0
        val provider = RegistrationAttestationProvider { request ->
            attestations++
            assertEquals("id-1", request.challengeId)
            assertEquals("challenge", request.challenge)
            assertEquals("MSVK9mHRAhMjggldVnIANI2qDSRB49-9Gh3opUAtTMg", request.requestHash)
            assertEquals("secret", Json.parseToJsonElement(request.payloadJson).jsonObject["pass"]?.jsonPrimitive?.content)
            RegistrationAttestation.Android("native-fixture-token")
        }
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/challenge")) {
                respond(challengeEnabled, headers = headers)
            } else {
                assertEquals("/api/v1/sessione/registra", request.url.encodedPath)
                val attestation = Json.parseToJsonElement((request.body as TextContent).text)
                    .jsonObject.getValue("attestation").jsonObject
                assertEquals("android", attestation["platform"]?.jsonPrimitive?.content)
                assertEquals("native-fixture-token", attestation["integrity_token"]?.jsonPrimitive?.content)
                assertEquals("id-1", attestation["challenge_id"]?.jsonPrimitive?.content)
                respond(profileEnvelope, headers = headers)
            }
        })
        try {
            UniBackendEngine(client, provider).authenticateProfile("anna", "secret")
            assertEquals(1, attestations)
        } finally {
            client.close()
        }
    }

    @Test
    fun malformedChallengeResponsesCannotDowngradeVerification() = runTest {
        for (body in listOf(
            "{}",
            """{"data":{}}""",
            """{"data":{"verification_enabled":"false"}}""",
            """{"data":{"verification_enabled":true}}""",
        )) {
            val client = HttpClient(MockEngine {
                assertTrue(it.url.encodedPath.endsWith("/challenge"))
                respond(body, headers = headers)
            })
            try {
                val error = assertFailsWith<UniSdkException> {
                    UniBackendEngine(client).authenticateProfile("anna", "secret")
                }
                assertEquals(UniSdkErrorCode.AUTH_CHALLENGE_INVALID, error.errorCode)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun registrationRefusalPreservesErrorCodesAndDoesNotFallBack() = runTest {
        for ((body, status, expected) in listOf(
            Triple("""{"error":"ATTESTATION_REQUIRED"}""", HttpStatusCode.Forbidden, UniSdkErrorCode.AUTH_ATTESTATION_REQUIRED),
            Triple("""{"error":"CREDENTIALS_INVALID"}""", HttpStatusCode.Unauthorized, UniSdkErrorCode.AUTH_INVALID_CREDENTIALS),
            Triple("""{"messaggio":"private remote detail"}""", HttpStatusCode.BadRequest, UniSdkErrorCode.AUTH_REGISTRATION_FAILED),
            Triple("""{"data":{"profilo":{"nome":"Anna","matricola":"123"}}}""", HttpStatusCode.OK, UniSdkErrorCode.AUTH_REGISTRATION_FAILED),
        )) {
            var registrations = 0
            val client = HttpClient(MockEngine {
                if (it.url.encodedPath.endsWith("/challenge")) {
                    respond(challengeDisabled, headers = headers)
                } else {
                    assertEquals("/api/v1/sessione/registra", it.url.encodedPath)
                    registrations++
                    respond(body, status, headers)
                }
            })
            try {
                val error = assertFailsWith<UniSdkException> {
                    UniBackendEngine(client).authenticateProfile("anna", "secret")
                }
                assertEquals(expected, error.errorCode)
                assertEquals(expected.value, error.message)
                assertEquals(1, registrations)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun expiredTokenTriggersSingleFlightSessionRenewalAndRetriesWithBearerHeader() = runTest {
        var renewCalls = 0
        val authHeadersSeen = mutableListOf<String?>()
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/contenuti/news" -> {
                    val auth = request.headers[HttpHeaders.Authorization]
                    authHeadersSeen += auth
                    if (auth == "Bearer expired-token") {
                        respond(
                            """{"error":"TOKEN_EXPIRED","codice":-14}""",
                            HttpStatusCode.Unauthorized,
                            headers,
                        )
                    } else {
                        assertEquals("Bearer fresh-token", auth)
                        respond("""{"data":[{"id":"1","message":"Avviso"}]}""", headers = headers)
                    }
                }
                "/api/v1/sessione/rinnovaSessione" -> {
                    renewCalls++
                    assertNull(request.headers[HttpHeaders.Authorization])
                    assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
                    val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                    assertEquals("expired-token", body["token"]?.jsonPrimitive?.content)
                    assertEquals("secret", body["pass"]?.jsonPrimitive?.content)
                    respond(
                        """{"data":{"username":"anna","token":"fresh-token","ttl":86400}}""",
                        headers = headers,
                    )
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val engine = UniBackendEngine(client)
            val user = BackendUser(
                id = "anna",
                displayName = "Anna",
                degreeName = "Informatica",
                isGuest = false,
                username = "anna",
                password = "secret",
                token = "expired-token",
            )
            val results = listOf(
                async { engine.postV1Data(ApiConfig.newsEndpoint, user) },
                async { engine.postV1Data(ApiConfig.newsEndpoint, user) },
            ).awaitAll()
            assertEquals(2, results.size)
            assertEquals(1, renewCalls)
            assertEquals("fresh-token", engine.activeTokenOverride)
            assertTrue(authHeadersSeen.any { it == "Bearer fresh-token" })
        } finally {
            client.close()
        }
    }

    @Test
    fun renewalWithWrongPasswordPropagatesPasswordInvalid() = runTest {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/contenuti/news" -> respond(
                    """{"error":"TOKEN_EXPIRED","codice":-14}""",
                    HttpStatusCode.Unauthorized,
                    headers,
                )
                "/api/v1/sessione/rinnovaSessione" -> respond(
                    """{"error":"PASSWORD_INVALID","codice":-8}""",
                    HttpStatusCode.Unauthorized,
                    headers,
                )
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val user = BackendUser(
                id = "anna",
                displayName = "Anna",
                degreeName = "Informatica",
                isGuest = false,
                username = "anna",
                password = "old-password",
                token = "expired-token",
            )
            val error = assertFailsWith<UniSdkException> {
                UniBackendEngine(client).postV1Data(ApiConfig.newsEndpoint, user)
            }
            assertEquals(UniSdkErrorCode.PASSWORD_INVALID, error.errorCode)
        } finally {
            client.close()
        }
    }

    @Test
    fun cancellationOfNativeAttestationPropagates() = runTest {
        val cancellation = CancellationException("cancel fixture")
        val client = HttpClient(MockEngine { respond(challengeEnabled, headers = headers) })
        try {
            val engine = UniBackendEngine(client, RegistrationAttestationProvider { throw cancellation })
            assertSame(cancellation, assertFailsWith<CancellationException> { engine.authenticateProfile("anna", "secret") })
        } finally {
            client.close()
        }
    }
}
