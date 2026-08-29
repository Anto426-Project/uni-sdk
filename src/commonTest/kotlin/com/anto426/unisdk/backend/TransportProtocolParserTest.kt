package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.remote.transport.*
import kotlin.test.Test
import kotlin.test.assertEquals

class TransportProtocolParserTest {
    private val fallback =
        mapOf(
            "matr" to "fallback-matricola",
            "username" to "fallback-user",
            "sid" to "fallback-sid",
            "iid" to "fallback-iid",
            "codicecorsa" to "A01",
            "ok" to "1",
        )

    @Test
    fun routeSelectionFixtureProducesTheDocumentedPhpPayload() {
        val payload =
            extractTransportCreateBookingPayloadFromHtml(
                html = TransportProtocolFixtures.ROUTE_SELECTION_PAGE,
                fallbackBasePayload = fallback,
                routeCode = "A01",
            )

        assertEquals("000000", payload["matr"])
        assertEquals("fixture-user", payload["username"])
        assertEquals("fixture-sid", payload["sid"])
        assertEquals("42", payload["iid"])
        assertEquals("A01", payload["codicecorsa"])
    }

    @Test
    fun finalizeFixtureProducesTheDocumentedPhpPayload() {
        val payload =
            extractTransportFinalizeBookingPayloadFromHtml(
                html = TransportProtocolFixtures.FINALIZE_PAGE,
                fallbackBasePayload = fallback,
                routeCode = "A01",
            )

        assertEquals("000000", payload["matr"])
        assertEquals("fixture-user", payload["username"])
        assertEquals("fixture-sid", payload["sid"])
        assertEquals("42", payload["iid"])
        assertEquals("A01", payload["codicecorsa"])
    }

    @Test
    fun fixtureForAnotherRouteCannotOverwriteTheSelectedRoute() {
        val payload =
            extractTransportCreateBookingPayloadFromHtml(
                html = TransportProtocolFixtures.ROUTE_SELECTION_PAGE,
                fallbackBasePayload = fallback + ("codicecorsa" to "B02"),
                routeCode = "B02",
            )

        assertEquals("B02", payload["codicecorsa"])
        assertEquals("fallback-sid", payload["sid"])
        assertEquals("fallback-iid", payload["iid"])
    }
}
