package com.anto426.unisdk.internal.academic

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
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CareerProjectionTest {
    private val backend = UniBackendEngine(HttpClient(MockEngine { respondOk() }))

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

    @Test
    fun toCareerExamParsesIdoneitaWithCodeAndDescription() {
        // Test Cineca Esse3 exam with tipoGiudCod = "ID"
        val idoneitaItem1 = buildJsonObject {
            put("adDes", "Lingua Inglese")
            put("peso", 3)
            put("adsceId", "ENG-01")
            put("esito", buildJsonObject {
                put("tipoGiudCod", "ID")
                put("dataEsa", "15/02/2024")
            })
        }
        val exam1 = backend.toCareerExam(idoneitaItem1)
        assertNotNull(exam1)
        assertEquals("Lingua Inglese", exam1.name)
        assertEquals("Idoneo", exam1.grade)
        assertEquals("15/02/2024", exam1.date)
        assertEquals(3, exam1.cfu)

        // Test Cineca Esse3 exam with tipoGiudDes = "Idoneità"
        val idoneitaItem2 = buildJsonObject {
            put("adDes", "Tirocinio Formativo")
            put("peso", 6)
            put("adsceId", "TIR-01")
            put("esito", buildJsonObject {
                put("tipoGiudDes", "Idoneità")
                put("dataEsa", "10/05/2025")
            })
        }
        val exam2 = backend.toCareerExam(idoneitaItem2)
        assertNotNull(exam2)
        assertEquals("Tirocinio Formativo", exam2.name)
        assertEquals("Idoneo", exam2.grade)

        // Test Cineca Esse3 exam with 30L
        val lodeItem = buildJsonObject {
            put("adDes", "Fisica")
            put("peso", 9)
            put("esito", buildJsonObject {
                put("voto", 30)
                put("lodeFlg", 1)
                put("dataEsa", "20/01/2024")
            })
        }
        val exam3 = backend.toCareerExam(lodeItem)
        assertNotNull(exam3)
        assertEquals("30L", exam3.grade)
    }

    @Test
    fun isPositiveJudgementRecognizesStandardCodes() {
        assertTrue(isPositiveJudgement("ID"))
        assertTrue(isPositiveJudgement("Id"))
        assertTrue(isPositiveJudgement("Idoneo"))
        assertTrue(isPositiveJudgement("Idoneità"))
        assertTrue(isPositiveJudgement("SUPERATO"))
        assertTrue(isPositiveJudgement("Approvato"))
        assertTrue(isPositiveJudgement("SUP"))
        assertTrue(isPositiveJudgement("I"))
        assertTrue(isPositiveJudgement("S"))
    }

    @Test
    fun plannedStatePAndStudyPlanHeaderAreNotCountedAsPassedOrDuplicateCourses() {
        val plannedRow = buildJsonObject {
            put("adDes", "Sistemi Operativi")
            put("peso", 9)
            put("stato", "P")
        }
        assertEquals(false, backend.isPassedActivity(plannedRow))

        val planHeader = buildJsonObject {
            put("pianoId", 42)
            put("des", "Piano Standard")
            put("statoPiano", "A")
        }
        assertTrue(backend.extractStudyPlanActivityItems(planHeader).isEmpty())

        val duplicateFromLibretto = buildJsonObject {
            put("adDes", "Analisi")
            put("adsceId", "101")
            put("peso", 9)
            put("annoCorso", 1)
            put("stato", "S")
            put("esito", buildJsonObject {
                put("voto", 28)
                put("dataEsa", "10/02/2025")
            })
        }
        val duplicateFromPlan = buildJsonObject {
            put("adDes", "Analisi")
            put("peso", 9)
            put("annoCorso", 2)
            put("stato", "P")
            put("ambitoDes", "Base")
        }
        val merged = backend.extractStudyPlanCourses(
            kotlinx.serialization.json.JsonArray(listOf(duplicateFromLibretto, duplicateFromPlan)),
        )
        assertEquals(1, merged.size)
        assertEquals("Analisi", merged.single().title)
        assertTrue(merged.single().completed)
        assertEquals("Base", merged.single().category)
    }
}
