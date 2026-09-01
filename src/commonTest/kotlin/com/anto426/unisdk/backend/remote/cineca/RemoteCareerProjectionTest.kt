package com.anto426.unisdk.backend.remote.cineca

import com.anto426.unisdk.backend.RemoteUniBackendServiceEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class RemoteCareerProjectionTest {
    private val backend = RemoteUniBackendServiceEngine(HttpClient(MockEngine { respondOk() }))

    @Test
    fun readsCinecaBase110Field() {
        val payload = buildJsonObject { put("base110", "103,40") }

        assertEquals("103.4", backend.resolveCareerDegreeBase(payload, fallbackAverage = null))
    }

    @Test
    fun convertsBase30ToTheDegreeScale() {
        val payload = buildJsonObject { put("base30", "28.2") }

        assertEquals("103.4", backend.resolveCareerDegreeBase(payload, fallbackAverage = null))
    }

    @Test
    fun derivesProjectionFromWeightedAverageWhenBaseIsMissing() {
        val payload = buildJsonObject { put("mediaPond", "28,2") }

        assertEquals("103.4", backend.resolveCareerDegreeBase(payload, fallbackAverage = "28,2"))
    }
}
