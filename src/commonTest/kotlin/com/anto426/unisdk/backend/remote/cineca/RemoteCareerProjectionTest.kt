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

    @Test
    fun limitsWeightedAverageToMaxTwoDecimals() {
        val payload = buildJsonObject { put("mediaPonderata", "27.857142857142858") }

        assertEquals("27.86", backend.resolveCareerAverage(payload, lines = emptyList()))
    }

    @Test
    fun normalizesAverageWithCommaAndTrailingZeroes() {
        val payloadWithDecimals = buildJsonObject { put("mediaPond", "28,3333") }
        assertEquals("28.33", backend.resolveCareerAverage(payloadWithDecimals, lines = emptyList()))

        val payloadWholeNumber = buildJsonObject { put("mediaPonderata", "28.00") }
        assertEquals("28", backend.resolveCareerAverage(payloadWholeNumber, lines = emptyList()))

        val payloadOneDecimal = buildJsonObject { put("mediaPonderata", "28.50") }
        assertEquals("28.5", backend.resolveCareerAverage(payloadOneDecimal, lines = emptyList()))
    }

    @Test
    fun computesAverageFromLinesAndLimitsToTwoDecimals() {
        // Exam 1: grade 28, cfu 6
        // Exam 2: grade 29, cfu 9
        // Weighted sum = 28*6 + 29*9 = 168 + 261 = 429
        // Total CFU = 15
        // 429 / 15 = 28.6
        val exam1 = buildJsonObject {
            put("voto", 28)
            put("peso", 6)
        }
        val exam2 = buildJsonObject {
            put("voto", 29)
            put("peso", 9)
        }
        assertEquals("28.6", backend.resolveCareerAverage(averageObject = null, lines = listOf(exam1, exam2)))

        // Exam with non-terminating decimal fraction:
        // grade 28 (cfu 6) + grade 29 (cfu 6) + grade 28 (cfu 6) -> (28*12 + 29*6)/18 = 510/18 = 28.3333333333
        val exam3 = buildJsonObject {
            put("voto", 28)
            put("peso", 12)
        }
        val exam4 = buildJsonObject {
            put("voto", 29)
            put("peso", 6)
        }
        assertEquals("28.33", backend.resolveCareerAverage(averageObject = null, lines = listOf(exam3, exam4)))
    }
}
