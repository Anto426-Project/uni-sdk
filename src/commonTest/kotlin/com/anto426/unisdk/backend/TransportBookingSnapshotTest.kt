package com.anto426.unisdk.backend

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TransportBookingSnapshotTest {
    @Test
    fun onlyAWellFormedEmptyListCanRemovePreviouslySavedBookings() {
        val client = HttpClient(MockEngine { respond("", HttpStatusCode.OK) })
        val backend = RemoteUniBackendServiceEngine(client)
        try {
            val empty = backend.parseTransportBookingPage(Json.parseToJsonElement("""{"total":0,"rows":[]}"""))
            assertEquals(0, empty.totalCount)
            assertEquals(emptyList(), empty.bookings)
            for (body in listOf("{}", "{\"success\":false,\"rows\":[]}", "{\"rows\":[{}]}", "null")) {
                assertFailsWith<IllegalStateException> {
                    backend.parseTransportBookingPage(Json.parseToJsonElement(body))
                }
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun incompleteSecondPageFailsInsteadOfPublishingTheFirstPage() = runTest {
        val client = HttpClient(MockEngine { request ->
            val body = when {
                request.url.encodedPath.endsWith("aj_prenotazioni.php") && request.url.parameters["offset"] == "0" ->
                    """{"total":2,"rows":[{"idpren":"first","dataf":"28/09/2026"}]}"""
                request.url.encodedPath.endsWith("aj_prenotazioni.php") -> "<html>temporarily unavailable</html>"
                else -> "ok"
            }
            respond(body, HttpStatusCode.OK)
        })
        val backend = RemoteUniBackendServiceEngine(client)
        try {
            assertFailsWith<IllegalArgumentException> {
                backend.fetchTransportBookingsForRoute(
                    sessionCookie = "PHPSESSID=fixture",
                    route = RemoteUniBackendServiceEngine.TransportRouteOption("A01", "A01"),
                    bookingContext = null,
                )
            }
        } finally {
            client.close()
        }
    }
}
