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
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TransportBookingSnapshotTest {
    @Test
    fun onlyAWellFormedEmptyListCanRemovePreviouslySavedBookings() {
        val client = HttpClient(MockEngine { respond("", HttpStatusCode.OK) })
        val backend = UniBackendEngine(client)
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
        val backend = UniBackendEngine(client)
        try {
            assertFailsWith<IllegalArgumentException> {
                backend.fetchTransportBookingsForRoute(
                    sessionCookie = "PHPSESSID=fixture",
                    route = UniBackendEngine.TransportRouteOption("A01", "A01"),
                    bookingContext = null,
                )
            }
        } finally {
            client.close()
        }
    }
}
