package com.anto426.unisdk.internal.network

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.profile.fetchStudentDetails
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.validateSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BackendErrorProtocolTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(
        id = "fixture",
        displayName = "Fixture",
        degreeName = "Course",
        isGuest = false,
        token = "fixture",
        password = "secret",
        username = "anna",
        matId = "22",
        stuId = "33",
    )

    @Test
    fun v1MapsOfficialErrorNamesAndNumericCodesEvenInHttp200Responses() = runTest {
        val cases = listOf(
            """{"error":"SESSION_INVALID"}""" to UniSdkErrorCode.SESSION_INVALID,
            """{"codice":-9}""" to UniSdkErrorCode.SESSION_INVALID,
            """{"error":"PASSWORD_INVALID"}""" to UniSdkErrorCode.PASSWORD_INVALID,
            """{"codice":-8}""" to UniSdkErrorCode.PASSWORD_INVALID,
            """{"error":"TOO_MANY_ATTEMPTS","codice":-3}""" to UniSdkErrorCode.TOO_MANY_ATTEMPTS,
            """{"error":"CINECA_UNAVAILABLE"}""" to UniSdkErrorCode.CINECA_UNAVAILABLE,
            """{"codice":-12}""" to UniSdkErrorCode.CINECA_UNAVAILABLE,
            """{"codice":-13}""" to UniSdkErrorCode.CINECA_UNAVAILABLE,
            """{"error":"APP_BACKEND_UNAVAILABLE"}""" to UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
            """{"success":false,"message":"private server details"}""" to UniSdkErrorCode.SYNC_ERROR,
        )
        for ((body, expected) in cases) {
            val client = HttpClient(MockEngine { respond(body, headers = headers) })
            try {
                val error = assertFailsWith<UniSdkException> {
                    UniBackendEngine(client).postV1Data(ApiConfig.connectedDevicesEndpoint, user)
                }
                assertEquals(expected, error.errorCode)
                assertEquals(expected.value, error.message)
                assertEquals(200, error.httpStatus)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun http426AppUpdateRequiredAnd429TooManyAttemptsMapToStableCodes() = runTest {
        val updateClient = HttpClient(MockEngine {
            respond(
                """{"error":"APP_UPDATE_REQUIRED","versione_minima":"4.0.0","ultima_versione":"4.0.1"}""",
                HttpStatusCode.UpgradeRequired,
                headers,
            )
        })
        try {
            val error = assertFailsWith<UniSdkException> {
                UniBackendEngine(updateClient).postV1Data(ApiConfig.newsEndpoint, user)
            }
            assertEquals(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED, error.errorCode)
            assertEquals(426, error.httpStatus)
        } finally {
            updateClient.close()
        }

        val rateLimitClient = HttpClient(MockEngine {
            respond(
                """{"error":"TOO_MANY_ATTEMPTS","codice":-3}""",
                HttpStatusCode.TooManyRequests,
                headers,
            )
        })
        try {
            val error = assertFailsWith<UniSdkException> {
                UniBackendEngine(rateLimitClient).postV1Data(ApiConfig.newsEndpoint, user)
            }
            assertEquals(UniSdkErrorCode.TOO_MANY_ATTEMPTS, error.errorCode)
            assertEquals(429, error.httpStatus)
        } finally {
            rateLimitClient.close()
        }
    }

    @Test
    fun sessionOutagesAndForbiddenRequestsCannotBecomeExpiredSessions() = runTest {
        for ((status, expected) in listOf(
            HttpStatusCode.ServiceUnavailable to UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
            HttpStatusCode.Forbidden to UniSdkErrorCode.REQUEST_FORBIDDEN,
        )) {
            var requests = 0
            val client = HttpClient(MockEngine {
                requests++
                assertEquals("/api/v1/sessione/dispositivi", it.url.encodedPath)
                assertEquals("Bearer fixture", it.headers[HttpHeaders.Authorization])
                respond("{}", status, headers)
            })
            try {
                val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).validateSession(user) }
                assertEquals(expected, error.errorCode)
                assertEquals(1, requests)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun explicitSessionAndPasswordInvalidityRequireReauthentication() = runTest {
        for (body in listOf("""{"error":"SESSION_INVALID"}""", """{"error":"PASSWORD_INVALID"}""")) {
            val client = HttpClient(MockEngine { respond(body, HttpStatusCode.Unauthorized, headers) })
            try {
                assertFalse(UniBackendEngine(client).validateSession(user))
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun validateSessionSucceedsAgainstV1DispositiviEndpoint() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/sessione/dispositivi", request.url.encodedPath)
            assertEquals("Bearer fixture", request.headers[HttpHeaders.Authorization])
            respond("""{"data":[{"id":"dev-1","local":true,"model":"Pixel 9"}]}""", headers = headers)
        })
        try {
            assertTrue(UniBackendEngine(client).validateSession(user))
        } finally {
            client.close()
        }
    }

    @Test
    fun optionalEnrichmentPreservesAuthenticationFailuresAndCancellation() = runTest {
        val cancellation = CancellationException("cancel fixture")
        assertSame(cancellation, assertFailsWith<CancellationException> { optionalRemoteValue<String> { throw cancellation } })
        val client = HttpClient(MockEngine {
            assertEquals("/api/v1/profilo/fototessera", it.url.encodedPath)
            respond("""{"error":"PASSWORD_INVALID"}""", HttpStatusCode.Unauthorized, headers)
        })
        try {
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).fetchStudentDetails(user) }
            assertEquals(UniSdkErrorCode.PASSWORD_INVALID, error.errorCode)
        } finally {
            client.close()
        }
    }

    @Test
    fun optionalEnrichmentDoesNotCrashParentFeatureOnNonAuthSyncErrors() = runTest {
        assertNull(optionalRemoteValue<String> { throw UniSdkException(UniSdkErrorCode.SYNC_ERROR) })
        assertNull(optionalRemoteValue<String> { throw UniSdkException(UniSdkErrorCode.REMOTE_REQUEST_FAILED) })
        assertNull(optionalRemoteValue<String> { throw kotlinx.io.IOException("network timeout") })

        val userWithBadge = user.copy(
            matricola = "001234",
            badgeQrValue = "001234|ROSSI|Anna|Course",
        )
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/profilo/fototessera", request.url.encodedPath)
            respond("""{"success":false,"message":"Servizio non disponibile"}""", headers = headers)
        })
        try {
            val details = UniBackendEngine(client).fetchStudentDetails(userWithBadge)
            assertEquals("001234", details.matricola)
            assertEquals("001234|ROSSI|Anna|Course", details.badgeQrValue)
        } finally {
            client.close()
        }
    }
}
