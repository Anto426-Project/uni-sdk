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
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class BackendErrorProtocolTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(id = "fixture", displayName = "Fixture", degreeName = "Course", isGuest = false,
        token = "fixture", password = "secret", username = "anna", matId = "22", stuId = "33")

    @Test
    fun syncMapsOfficialErrorNamesAndNumericCodesEvenInHttp200Responses() = runTest {
        val cases = listOf(
            """{"error":"SESSION_INVALID"}""" to UniSdkErrorCode.SESSION_INVALID,
            """{"codice":-9}""" to UniSdkErrorCode.SESSION_INVALID,
            """{"error":"PASSWORD_INVALID"}""" to UniSdkErrorCode.PASSWORD_INVALID,
            """{"codice":-8}""" to UniSdkErrorCode.PASSWORD_INVALID,
            """{"error":"CINECA_UNAVAILABLE"}""" to UniSdkErrorCode.CINECA_UNAVAILABLE,
            """{"codice":-12}""" to UniSdkErrorCode.CINECA_UNAVAILABLE,
            """{"codice":-13}""" to UniSdkErrorCode.CINECA_UNAVAILABLE,
            """{"error":"APP_BACKEND_UNAVAILABLE"}""" to UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
            """{"success":false,"message":"private server details"}""" to UniSdkErrorCode.SYNC_ERROR,
        )
        for ((body, expected) in cases) {
            val client = HttpClient(MockEngine { respond(body, headers = headers) })
            try {
                val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).getSyncJson(user, 19) }
                assertEquals(expected, error.errorCode)
                assertEquals(expected.value, error.message)
                assertEquals(200, error.httpStatus)
            } finally { client.close() }
        }
    }

    @Test
    fun sessionOutagesAndForbiddenRequestsCannotBecomeExpiredSessions() = runTest {
        for ((status, expected) in listOf(HttpStatusCode.ServiceUnavailable to UniSdkErrorCode.APP_BACKEND_UNAVAILABLE,
            HttpStatusCode.Forbidden to UniSdkErrorCode.REQUEST_FORBIDDEN)) {
            var requests = 0
            val client = HttpClient(MockEngine {
                requests++
                assertEquals("/3_0/api/getSession.php", it.url.encodedPath)
                respond("{}", status, headers)
            })
            try {
                val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).validateSession(user) }
                assertEquals(expected, error.errorCode)
                assertEquals(1, requests)
            } finally { client.close() }
        }
    }

    @Test
    fun explicitSessionAndPasswordInvalidityRequireReauthentication() = runTest {
        for (body in listOf("""{"error":"SESSION_INVALID"}""", """{"error":"PASSWORD_INVALID"}""")) {
            val client = HttpClient(MockEngine { respond(body, headers = headers) })
            try { assertFalse(UniBackendEngine(client).validateSession(user)) }
            finally { client.close() }
        }
    }

    @Test
    fun optionalEnrichmentPreservesAuthenticationFailuresAndCancellation() = runTest {
        val cancellation = CancellationException("cancel fixture")
        assertSame(cancellation, assertFailsWith<CancellationException> { optionalRemoteValue<String> { throw cancellation } })
        val client = HttpClient(MockEngine { respond("""{"error":"PASSWORD_INVALID"}""", headers = headers) })
        try {
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).fetchStudentDetails(user) }
            assertEquals(UniSdkErrorCode.PASSWORD_INVALID, error.errorCode)
        } finally { client.close() }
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
            when (request.url.encodedPath) {
                "/3_0/api/sincronizza.php" -> respond("""{"success":false,"message":"Servizio non disponibile"}""", headers = headers)
                "/3_0/api/getSession.php" -> respond("Not Found", HttpStatusCode.NotFound, headers)
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val details = UniBackendEngine(client).fetchStudentDetails(userWithBadge)
            assertEquals("001234", details.matricola)
            assertEquals("001234|ROSSI|Anna|Course", details.badgeQrValue)
        } finally { client.close() }
    }

    @Test
    fun validateSessionStopsProbingGetSessionOn404AndFallsBackToAccounts() = runTest {
        var getSessionCalls = 0
        var syncCalls = 0
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/3_0/api/getSession.php" -> {
                    getSessionCalls++
                    respond("Not Found", HttpStatusCode.NotFound, headers)
                }
                "/3_0/api/sincronizza.php" -> {
                    syncCalls++
                    respond("""{"data":[{"token":"fixture","model":"Pixel"}]}""", headers = headers)
                }
                else -> error("Unexpected endpoint: ${request.url.encodedPath}")
            }
        })
        try {
            assertTrue(UniBackendEngine(client).validateSession(user))
            assertEquals(1, getSessionCalls)
            assertEquals(1, syncCalls)
        } finally { client.close() }
    }
}
