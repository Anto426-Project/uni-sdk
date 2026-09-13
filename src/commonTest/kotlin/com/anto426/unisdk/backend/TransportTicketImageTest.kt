package com.anto426.unisdk.backend

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TransportTicketImageTest {
    private val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 1, 2)

    @Test fun originalImageIsDownloadedWithTransportAuthentication() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("PHPSESSID=fixture", request.headers[HttpHeaders.Cookie])
            assertEquals("00123", request.url.parameters["id"])
            respond(png, headers = headersOf(HttpHeaders.ContentType, "image/png"))
        })
        try {
            assertContentEquals(png, RemoteUniBackendServiceEngine(client).downloadTransportTicketImage("PHPSESSID=fixture", "/vis_prenot.php?id=00123"))
        } finally { client.close() }
    }

    @Test fun htmlTicketImageResolvesRelativeToItsDocumentAndPreservesBytes() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            if (paths.size == 1) respond("<html><img src='images/ticket.png?a=1&amp;b=2'></html>", headers = headersOf(HttpHeaders.ContentType, "text/html"))
            else {
                assertEquals("2", request.url.parameters["b"])
                respond(png)
            }
        })
        try {
            assertContentEquals(png, RemoteUniBackendServiceEngine(client).downloadTransportTicketImage("PHPSESSID=fixture", "/tickets/view.php?id=1"))
            assertEquals(listOf("/tickets/view.php", "/tickets/images/ticket.png"), paths)
        } finally { client.close() }
    }

    @Test fun redirectCannotSendSessionToAnotherHost() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://example.org/image.png"))
        })
        try {
            assertFailsWith<IllegalArgumentException> {
                RemoteUniBackendServiceEngine(client).downloadTransportTicketImage("PHPSESSID=fixture", "/vis_prenot.php?id=1")
            }
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test fun loginPagesAmbiguousImagesAndOversizedResponsesAreRejected() = runTest {
        for (body in listOf("<form>Login</form>", "<img src='logo.png'><img src='ticket.png'>", "x".repeat(3 * 1024 * 1024 + 1))) {
            val client = HttpClient(MockEngine { respond(body, headers = headersOf(HttpHeaders.ContentType, "text/html")) })
            try {
                assertFails { RemoteUniBackendServiceEngine(client).downloadTransportTicketImage("PHPSESSID=fixture", "/vis_prenot.php?id=1") }
            } finally { client.close() }
        }
    }
}
