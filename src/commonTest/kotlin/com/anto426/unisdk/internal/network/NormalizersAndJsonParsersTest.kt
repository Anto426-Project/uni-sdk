package com.anto426.unisdk.internal.network

import com.anto426.unisdk.internal.engine.UniBackendEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NormalizersAndJsonParsersTest {
    private val engine = UniBackendEngine(HttpClient(MockEngine { respondOk() }))

    @Test
    fun parseMoneyToCentsAvoidsFloatingPointTruncationAndSupportsEuAndUsFormats() {
        assertEquals(1999L, engine.parseMoneyToCents("19.99"))
        assertEquals(115L, engine.parseMoneyToCents("1.15"))
        assertEquals(25429L, engine.parseMoneyToCents("EUR 254,29"))
        assertEquals(123456L, engine.parseMoneyToCents("1.234,56"))
        assertEquals(123456L, engine.parseMoneyToCents("1,234.56"))
        assertEquals(-5025L, engine.parseMoneyToCents("-50,25 €"))
        assertEquals("EUR 19.99", engine.normalizeMoney("19.99"))
        assertEquals("EUR 1234.56", engine.normalizeMoney("1.234,56"))
        assertNull(engine.parseMoneyToCents("NaN"))
        assertNull(engine.parseMoneyToCents("Infinity"))
    }

    @Test
    fun parseDateTimeForSortSupportsDateOnlyItalianAndIsoTimestamps() {
        val dateOnly = engine.parseDateTimeForSort("02/12/2026")
        val withTime = engine.parseDateTimeForSort("02/12/2026 14:30")
        val isoSameDay = engine.parseDateTimeForSort("2026-12-02")
        val isoLater = engine.parseDateTimeForSort("2026-12-02T14:30:00Z")

        assertEquals(isoSameDay, dateOnly)
        assertEquals(isoLater, withTime)
        assertTrue(withTime > dateOnly)
        assertEquals(Long.MIN_VALUE, engine.parseDateTimeForSort("invalid"))
    }

    @Test
    fun mergeDateAndTimeTrimsWhitespaceAroundTime() {
        assertEquals("02/12/2026 09:30", engine.mergeDateAndTime("2026-12-02", "  09:30:00  "))
    }

    @Test
    fun jsonParsersTrimWhitespaceAndHandleNullCaseInsensitively() {
        val obj = Json.parseToJsonElement(
            """{"a":"  NULL  ","b":"  hello  ","n":"  42 ","b1":" SI ","b2":" false "}""",
        ).jsonObject

        assertEquals("hello", obj.firstString("a", "b"))
        assertEquals(42, obj.firstInt("n"))
        assertEquals(true, obj.firstBoolean("b1"))
        assertEquals(false, obj.firstBoolean("b2"))
    }

    @Test
    fun forEachJsonObjectDeepGuardsAgainstExcessiveNesting() {
        var nested: JsonObject = buildJsonObject { put("leaf", "ok") }
        repeat(60) { index ->
            nested = buildJsonObject { put("level$index", nested) }
        }
        var visited = 0
        engine.forEachJsonObjectDeep(nested) { visited += 1 }
        assertTrue(visited in 1..35, "Expected bounded walk, visited=$visited")
    }
}
