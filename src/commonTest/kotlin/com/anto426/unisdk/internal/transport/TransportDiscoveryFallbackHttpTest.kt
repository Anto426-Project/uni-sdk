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
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransportDiscoveryFallbackHttpTest {
    @Test
    fun cookieSessionKeepsAllKnownDiscoveryFallbacksAndFollowsDiscoveredLinks() = runTest {
        val requestedUrls = mutableListOf<String>()
        val linkedHome =
            "${ApiConfig.transportPortalHomeEndpoint}?sid=fixture-linked&username=fixture-user"
        val client =
            HttpClient(
                MockEngine { request ->
                    requestedUrls += request.url.toString()
                    val body =
                        when (request.url.toString()) {
                            ApiConfig.transportHomeEndpoint ->
                                "<a href=\"$linkedHome\">area riservata</a>"

                            ApiConfig.transportPortalHomeEndpoint ->
                                "<input name=\"matricola\" value=\"fixture-matricola\">"

                            else -> "<html>fixture</html>"
                        }
                    respond(body, HttpStatusCode.OK)
                },
            )
        val backend = UniBackendEngine(client)

        val matricola = backend.discoverTransportMatricola("PHPSESSID=fixture-session")

        assertEquals("fixture-matricola", matricola)
        assertEquals(
            listOf(
                ApiConfig.transportHomeEndpoint,
                ApiConfig.transportPortalHomeEndpoint,
                ApiConfig.transportRequestsEndpoint,
                linkedHome,
            ),
            requestedUrls,
        )
        assertEquals(requestedUrls.distinct(), requestedUrls)
        client.close()
    }

    @Test
    fun sidSessionPreservesAllFiveLogicalFallbackAttemptsAfterUrlRewriting() = runTest {
        val requestedUrls = mutableListOf<String>()
        val client =
            HttpClient(
                MockEngine { request ->
                    requestedUrls += request.url.toString()
                    respond(
                        "<input name=\"matricola\" value=\"fixture-matricola\">",
                        HttpStatusCode.OK,
                    )
                },
            )
        val backend = UniBackendEngine(client)
        val session =
            backend.buildTransportSessionHandle(
                cookieHeader = null,
                homeUrl =
                    "${ApiConfig.transportPortalHomeEndpoint}" +
                        "?sid=fixture-sid&username=fixture-user",
            ) ?: error("Fixture SID session not created")

        val matricola = backend.discoverTransportMatricola(session)

        assertEquals("fixture-matricola", matricola)
        assertEquals(5, requestedUrls.size)
        assertEquals(3, requestedUrls.distinct().size)
        assertTrue(requestedUrls.all { "sid=fixture-sid" in it })
        assertEquals(2, requestedUrls.count { "/home.php" in it })
        assertEquals(2, requestedUrls.count { "/richieste.php" in it })
        assertTrue(requestedUrls.any { request ->
            request.substringBefore('?') == ApiConfig.transportHomeEndpoint
        })
        client.close()
    }
}
