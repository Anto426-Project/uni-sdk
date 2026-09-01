package com.anto426.unisdk.backend.remote.profile

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RemoteDeviceProtocolTest {
    @Test
    fun recognizesBooleanAndLocalizedCurrentSessionMarkers() {
        assertTrue(json("""{"isCurrent":true}""").isExplicitCurrentDevice())
        assertTrue(json("""{"corrente":1}""").isExplicitCurrentDevice())
        assertTrue(json("""{"stato":"attuale"}""").isExplicitCurrentDevice())
    }

    @Test
    fun doesNotTreatOrdinaryActiveSessionAsCurrent() {
        assertFalse(json("""{"isCurrent":false,"stato":"active"}""").isExplicitCurrentDevice())
    }

    private fun json(value: String): JsonObject = Json.parseToJsonElement(value) as JsonObject
}
