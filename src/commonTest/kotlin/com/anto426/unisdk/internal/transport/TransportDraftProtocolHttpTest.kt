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
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TransportDraftProtocolHttpTest {
    @Test
    fun roundTripDraftUsesOnlyTheRecordedRequestSequence() = runTest {
        val requests = mutableListOf<CapturedRequest>()
        val mockEngine =
            MockEngine { request ->
                requests +=
                    CapturedRequest(
                        method = request.method.value,
                        path = request.url.encodedPath,
                        body = (request.body as? TextContent)?.text.orEmpty(),
                    )
                respond(
                    content = "[]",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        val client = HttpClient(mockEngine)
        val backend = UniBackendEngine(client)

        backend.primeTransportBookingSelection(
            sessionCookie = "PHPSESSID=fixture-session",
            date = "30/08/2026",
            direction = "3",
        )

        assertEquals(
            listOf("POST", "GET", "POST", "GET", "POST", "GET"),
            requests.map { it.method },
        )
        assertTrue(requests[0].body.contains("reset=1"))
        assertTrue(requests[2].body.contains("dates=30%2F08%2F2026"))
        assertTrue(requests[2].body.contains("tipi=1"))
        assertTrue(requests[4].body.contains("change=30%2F08%2F2026"))
        assertTrue(requests[4].body.contains("tipo=3"))
        assertTrue(requests.all { it.path.endsWith("aj_tmp_crea_prenotazioni.php") })
        client.close()
    }

    @Test
    fun failedDraftReadStopsTheProtocolInsteadOfBeingIgnored() = runTest {
        var requestIndex = 0
        val mockEngine =
            MockEngine {
                requestIndex += 1
                respond(
                    content = if (requestIndex == 2) "server unavailable" else "[]",
                    status =
                        if (requestIndex == 2) {
                            HttpStatusCode.ServiceUnavailable
                        } else {
                            HttpStatusCode.OK
                        },
                )
            }
        val client = HttpClient(mockEngine)
        val backend = UniBackendEngine(client)

        assertFailsWith<IllegalStateException> {
            backend.primeTransportBookingSelection(
                sessionCookie = "PHPSESSID=fixture-session",
                date = "30/08/2026",
                direction = "1",
            )
        }
        assertEquals(2, requestIndex)
        client.close()
    }

    private data class CapturedRequest(
        val method: String,
        val path: String,
        val body: String,
    )
}
