package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.update.*

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TransportLoginProtocolHttpTest {
    @Test
    fun loginAcceptsThePhpCookieReturnedByTheDocumentedEndpoint() = runTest {
        val requests = mutableListOf<Pair<String, String>>()
        val mockEngine =
            MockEngine { request ->
                requests += request.method.value to (request.body as? TextContent)?.text.orEmpty()
                respond(
                    content = "<html>authenticated</html>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.SetCookie, "PHPSESSID=fixture-session; Path=/; Secure"),
                )
            }
        val client = HttpClient(mockEngine)
        val backend = UniBackendEngine(client)

        val internalHandle = backend.loginTransportAndExtractSessionCookie(fixtureUser())

        assertTrue(internalHandle.contains("PHPSESSID=fixture-session"))
        assertEquals(1, requests.size)
        assertEquals("POST", requests.single().first)
        assertEquals("username=fixture-user&password=fixture-password", requests.single().second)
        client.close()
    }

    @Test
    fun loginWithoutCookieOrSidLinkFailsWithoutGuessingAnotherEndpoint() = runTest {
        var requestCount = 0
        val mockEngine =
            MockEngine {
                requestCount += 1
                respond(
                    content = "<html>response without a session</html>",
                    status = HttpStatusCode.OK,
                )
            }
        val client = HttpClient(mockEngine)
        val backend = UniBackendEngine(client)

        assertFailsWith<IllegalStateException> {
            backend.loginTransportAndExtractSessionCookie(fixtureUser())
        }
        assertEquals(1, requestCount)
        client.close()
    }

    private fun fixtureUser(): BackendUser =
        BackendUser(
            id = "fixture-user-id",
            displayName = "Fixture User",
            isGuest = false,
            degreeName = "Fixture Degree",
            username = "fixture-user",
            password = "fixture-password",
        )
}
