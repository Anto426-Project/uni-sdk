package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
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
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.*
import kotlin.test.*

class ExamBookingRegressionTest {
    private fun round() = ExamRound("Analisi", "20/09/2026 09:30", "Aula 1", 20, true,
        adId = "42", appId = "1", cdsId = "10", adsceId = "999")

    @Test
    fun openingAndClosingTimesAndServiceRefusalAreRespected() {
        fun state(now: String, open: Boolean = true) = resolveExamRoundBookingStateAt(
            "10/09/2026 10:30:15", "11/09/2026 16:00:30", open, LocalDateTime.parse(now))
        assertEquals(ExamRoundBookingState.FUTURE, state("2026-09-10T10:30:14"))
        assertEquals(ExamRoundBookingState.BOOKABLE, state("2026-09-10T10:30:15"))
        assertEquals(ExamRoundBookingState.CLOSED, state("2026-09-11T16:00:31"))
        assertEquals(ExamRoundBookingState.CLOSED, state("2026-09-10T11:00", open = false))
        assertEquals(ExamRoundBookingState.BOOKABLE, resolveExamRoundBookingStateAt(
            "10/09/2026", "11/09/2026", true, LocalDateTime.parse("2026-09-11T23:59:59")))
        assertEquals(ExamRoundBookingState.FUTURE, resolveExamRoundBookingStateAt(
            "2026-09-10T09:00:00Z", null, true, LocalDateTime.parse("2026-09-10T10:59")))
    }

    @Test
    fun parserPreservesWindowsAndDoesNotConfuseActivityIds() {
        val client = HttpClient(MockEngine { error("Unexpected request") })
        try {
            val backend = UniBackendEngine(client)
            val parsed = assertNotNull(backend.toExamRound(buildJsonObject {
                put("adDes", "Analisi")
                put("dataInizioApp", "2026-09-20T07:30:00Z")
                put("data_inizio_iscr", "2026-09-10T10:30:00")
                put("data_fine_iscr", "2026-09-18T12:00:00")
                put("prenotabile", false)
                put("adsceId", "999")
                put("chiaveADContestualizzata", buildJsonObject { put("adId", "42") })
            }))
            assertEquals("42", parsed.adId)
            assertEquals("999", parsed.adsceId)
            assertEquals("20/09/2026 09:30", parsed.dateTime)
            assertEquals("2026-09-10T10:30:00", parsed.registrationStartingDate)
            assertEquals("2026-09-18T12:00:00", parsed.registrationEndingDate)
            assertFalse(parsed.open)
            assertNull(backend.toExamRound(buildJsonObject { put("adDes", "Analisi"); put("adsceId", "999") })?.adId)
        } finally { client.close() }
    }

    @Test
    fun mergingCannotReopenAClosedRoundOrEraseItsBookingTime() {
        val sync = round().copy(registrationStartingDate = "10/09/2026", registrationEndingDate = "18/09/2026")
        val cineca = round().copy(open = false, registrationStartingDate = "2026-09-10T10:30:00",
            registrationEndingDate = "2026-09-18T12:00:00")
        val merged = mergeExamRoundSnapshots(listOf(sync, cineca)).single()
        assertFalse(merged.open)
        assertEquals(cineca.registrationStartingDate, merged.registrationStartingDate)
        assertEquals(cineca.registrationEndingDate, merged.registrationEndingDate)
        assertEquals(2, mergeExamRoundSnapshots(listOf(sync, sync.copy(cdsId = "11"))).size)
    }

    @Test
    fun sharedAppelloNumberDoesNotMatchAnotherCourse() {
        val client = HttpClient(MockEngine { error("Unexpected request") })
        try {
            val backend = UniBackendEngine(client)
            assertTrue(backend.matchesExamRound(round(), round()))
            assertFalse(backend.matchesExamRound(round(), round().copy(adId = "43")))
            assertFalse(backend.matchesExamRound(round(), round().copy(cdsId = "11")))
            assertFalse(backend.matchesExamRound(round(), round().copy(adId = null, courseName = "Fisica")))
        } finally { client.close() }
    }

    @Test
    fun universityNotYetBookableErrorReturnsCodeWithoutRetryingTheMutation() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            assertEquals(HttpMethod.Post, request.method)
            val payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("42", payload["ad_id"]?.jsonPrimitive?.content)
            assertFalse(payload["ad_id"]?.jsonPrimitive?.isString ?: true)
            assertEquals("1", payload["app_id"]?.jsonPrimitive?.content)
            assertFalse(payload["app_id"]?.jsonPrimitive?.isString ?: true)
            assertEquals("999", payload["adsce_id"]?.jsonPrimitive?.content)
            assertFalse(payload["adsce_id"]?.jsonPrimitive?.isString ?: true)
            assertEquals("10", payload["cds_id"]?.jsonPrimitive?.content)
            assertFalse(payload["cds_id"]?.jsonPrimitive?.isString ?: true)
            respond("""{"success":false,"message":"appello ancora non prenotabile"}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val backend = UniBackendEngine(client)
            val error = assertFailsWith<IllegalStateException> {
                backend.submitExamRoundBooking(BackendUser(id = "fixture", displayName = "Fixture", degreeName = "Course",
                    isGuest = false, token = "fixture-token", password = "fixture-password", matId = "123"), round())
            }
            assertEquals(com.anto426.unisdk.errors.UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE.value, error.message)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun positiveNonZeroCodiceIsTreatedAsBookingAndCancellationFailure() {
        val client = HttpClient(MockEngine { error("Unexpected request") })
        try {
            val backend = UniBackendEngine(client)
            val failurePayload = buildJsonObject { put("codice", 1) }
            val successPayload = buildJsonObject { put("codice", 0) }
            assertFalse(backend.isBookingSuccessfulPayload(failurePayload, message = null))
            assertTrue(backend.isBookingSuccessfulPayload(successPayload, message = null))
            assertFalse(backend.isCancellationSuccessfulPayload(failurePayload, message = null))
            assertTrue(backend.isCancellationSuccessfulPayload(successPayload, message = null))
        } finally { client.close() }
    }
}
