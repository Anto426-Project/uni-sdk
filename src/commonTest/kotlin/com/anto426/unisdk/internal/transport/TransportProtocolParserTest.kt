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
