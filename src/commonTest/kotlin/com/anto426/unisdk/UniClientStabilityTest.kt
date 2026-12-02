package com.anto426.unisdk

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UniClientStabilityTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun uniEndpointsRejectsInvalidOriginOrNonPositiveTimeout() {
        val badOrigin = assertFailsWith<UniSdkArgumentException> {
            UniEndpoints(appOrigin = "ftp://invalid.example.com")
        }
        assertEquals(UniSdkErrorCode.INVALID_ARGUMENT, badOrigin.errorCode)

        val blankVersion = assertFailsWith<UniSdkArgumentException> {
            UniEndpoints(protocolAppVersion = "   ")
        }
        assertEquals(UniSdkErrorCode.INVALID_ARGUMENT, blankVersion.errorCode)

        val badTimeout = assertFailsWith<UniSdkArgumentException> {
            UniEndpoints(libraryLoginTimeoutMillis = 0L)
        }
        assertEquals(UniSdkErrorCode.INVALID_ARGUMENT, badTimeout.errorCode)
    }

    @Test
    fun closedClientRejectsSubsequentLoginAndResumeCalls() = runTest {
        val mockHttp = HttpClient(MockEngine { error("No HTTP request should run after close") })
        val client = UniClient(UniClientConfig(httpClient = mockHttp))
        try {
            client.close()
            assertFailsWith<InvalidUniSessionException> {
                client.auth.login(UniCredentials("user", "pass"))
            }
        } finally {
            mockHttp.close()
        }
    }

    @Test
    fun onSessionTicketUpdatedRunsOutsideRenewalMutex() = runTest {
        var expiredOnce = false
        var callbackInvoked = false
        var clientRef: UniClient? = null
        val mockHttp = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/sessione/attestazione/challenge" ->
                    respond("""{"data":{"verification_enabled":false}}""", headers = jsonHeaders)
                "/api/v1/sessione/registra" ->
                    respond(
                        """{"data":{"profilo":{"nome":"Luca","cognome":"Verdi","matricola":"11111","nome_cds":"Informatica","token":"tok-initial","ttl":86400}}}""",
                        headers = jsonHeaders,
                    )
                "/api/v1/profilo/fototessera" ->
                    respond("""{"data":null}""", headers = jsonHeaders)
                "/api/v1/sessione/aggiornaDeviceInfo" ->
                    respond("""{"data":{"ok":true}}""", headers = jsonHeaders)
                "/api/v1/contenuti/news" -> {
                    if (!expiredOnce) {
                        expiredOnce = true
                        respond("""{"error":"TOKEN_EXPIRED","codice":-14}""", HttpStatusCode.Unauthorized, jsonHeaders)
                    } else {
                        assertEquals("Bearer tok-rotated", request.headers[HttpHeaders.Authorization])
                        respond("""{"data":[{"id":"1","titolo":"Ok"}]}""", headers = jsonHeaders)
                    }
                }
                "/api/v1/sessione/rinnovaSessione" ->
                    respond("""{"data":{"token":"tok-rotated","ttl":86400,"username":"luca"}}""", headers = jsonHeaders)
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })

        val client = UniClient(
            UniClientConfig(
                httpClient = mockHttp,
                onSessionTicketUpdated = { session, _ ->
                    // Re-entering exportTicket from the callback must not deadlock.
                    val exported = clientRef!!.auth.exportTicket(session)
                    assertTrue(exported.export().isNotEmpty())
                    callbackInvoked = true
                },
            ),
        ).also { clientRef = it }

        try {
            val credentials = UniCredentials("luca", "secret")
            val auth = assertIs<AuthenticationResult.Authenticated>(client.auth.login(credentials))
            val news = client.content.loadNews(auth.session, credentials)
            assertEquals("Ok", news.single().title)
            assertTrue(callbackInvoked)
        } finally {
            client.close()
            mockHttp.close()
        }
    }

    @Test
    fun replacedTokensSnapshotEvictsOldestEntriesCleanly() {
        val mockHttp = HttpClient(MockEngine { respond("", HttpStatusCode.OK) })
        try {
            val engine = UniBackendEngine(mockHttp)
            for (index in 1..20) {
                engine.applyRenewedToken(
                    oldToken = "tok-$index",
                    newToken = "tok-${index + 1}",
                    verifiedAtEpochMillis = index * 1000L,
                    ttlSeconds = 3600L,
                )
            }
            assertEquals("tok-21", engine.activeTokenOverride)
            assertFalse(engine.isReplacedSessionToken("tok-1"))
            assertTrue(engine.isReplacedSessionToken("tok-20"))
            assertFalse(engine.isReplacedSessionToken("tok-21"))
        } finally {
            mockHttp.close()
        }
    }
}
