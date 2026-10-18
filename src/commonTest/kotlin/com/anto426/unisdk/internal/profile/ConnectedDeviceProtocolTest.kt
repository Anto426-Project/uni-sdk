package com.anto426.unisdk.internal.profile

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
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectedDeviceProtocolTest {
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
