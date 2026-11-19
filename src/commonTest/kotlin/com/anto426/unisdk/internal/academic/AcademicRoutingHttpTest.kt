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

import com.anto426.unisdk.errors.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class AcademicRoutingHttpTest {
    private val user = BackendUser(id = "fixture", displayName = "Fixture", degreeName = "Course", isGuest = false,
        token = "session-fixture", username = "anna", password = "secret", matId = "22", stuId = "33", anaId = "44", cdsId = "10")
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private data class Case(val endpoint: String, val id: Int, val path: Map<String, String>,
        val query: Map<String, String?> = emptyMap(), val expected: Map<String, String> = path)

    @Test
    fun academicRequestsFollowTheOfficialRemoteCatalogueAndParameterNames() = runTest {
        val cases = listOf(
            Case(ApiConfig.examRoundsEndpoint, 1001, mapOf("matId" to "22"), expected = mapOf("matId" to "22", "q" to "APPELLI_PRENOTABILI_E_FUTURI")),
            Case(ApiConfig.bookedExamReservationsEndpoint, 1003, mapOf("matId" to "22")),
            Case(ApiConfig.bookedExamDetailsEndpoint, 1004, mapOf("cdsId" to "10", "adId" to "42", "appId" to "1")),
            Case(ApiConfig.taxesEndpoint, 1100, emptyMap(), mapOf("persId" to "44"), mapOf("persId" to "44")),
            Case(ApiConfig.gradeAveragesEndpoint, 1101, mapOf("matId" to "22")),
            Case(ApiConfig.academicRecordLinesEndpoint, 1102, mapOf("matId" to "22")),
            Case(ApiConfig.courseSyllabusEndpoint, 1103, mapOf("matId" to "22", "adsceId" to "999")),
            Case(ApiConfig.courseTeachingStaffEndpoint, 1104, mapOf("aaOffId" to "2026", "cdsOffId" to "10"), mapOf("adCod" to "MAT01"), mapOf("aaOffId" to "2026", "cdsOffId" to "10", "adCod" to "MAT01")),
            Case(ApiConfig.studyPlanMetadataEndpoint, 1108, mapOf("stuId" to "33"), expected = mapOf("stuId" to "33", "order" to "-pianoId")),
            Case(ApiConfig.completeStudyPlanEndpoint, 1109, mapOf("stuId" to "33", "pianoId" to "55")),
            Case(ApiConfig.courseCreditRequirementsEndpoint, 1111, mapOf("cdsId" to "10")),
            Case(ApiConfig.studentBadgeEndpoint, 1112, emptyMap(), mapOf("stuId" to "33"), mapOf("stuId" to "33")),
            Case(ApiConfig.surveyStatusEndpoint, 1113, mapOf("matId" to "22"), mapOf("questFilter" to "A"), emptyMap()),
        )
        for (case in cases) {
            var requests = 0
            val client = HttpClient(MockEngine { request ->
                requests++
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("app.unimol.it", request.url.host)
                assertEquals("/3_0/api/sincronizza.php", request.url.encodedPath)
                assertNull(request.headers[HttpHeaders.Authorization])
                val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertEquals(case.id, body.getValue("id_servizio").jsonPrimitive.int)
                assertEquals("session-fixture", body["token"]?.jsonPrimitive?.content)
                assertEquals("secret", body["pass"]?.jsonPrimitive?.content)
                assertTrue(body.getValue("uuid").jsonPrimitive.content.isNotBlank())
                val params = body.getValue("params")
                if (case.expected.isEmpty()) assertEquals(JsonNull, params)
                else assertEquals(case.expected, params.jsonObject.mapValues { it.value.jsonPrimitive.content })
                respond("""{"timestamp":123,"data":[{"fixture":"ok"}]}""", headers = headers)
            })
            try {
                val data = UniBackendEngine(client).getAcademicJson(case.endpoint, user, case.path, case.query)
                assertEquals("ok", data.jsonArray.single().jsonObject["fixture"]?.jsonPrimitive?.content)
                assertEquals(1, requests)
            } finally { client.close() }
        }
    }

    @Test
    fun offersRemainDirectCinecaWhileUnknownRoutesCannotSilentlyFallBack() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals(HttpMethod.Get, it.method)
            assertEquals("unimol.esse3.cineca.it", it.url.host)
            assertTrue(it.headers[HttpHeaders.Authorization]?.startsWith("Basic ") == true)
            respond("[]", headers = headers)
        })
        try {
            val engine = UniBackendEngine(client)
            assertEquals(JsonArray(emptyList()), engine.getAcademicJson(ApiConfig.offersEndpoint, user))
            assertFailsWith<UniSdkArgumentException> { engine.getAcademicJson("https://unknown.invalid/", user) }
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun examAggregationUses1001Then1003And1004WithoutRemote200xCalls() = runTest {
        val ids = mutableListOf<Int>()
        val client = HttpClient(MockEngine {
            val body = Json.parseToJsonElement((it.body as TextContent).text).jsonObject
            val id = body.getValue("id_servizio").jsonPrimitive.int
            ids += id
            val data = when (id) {
                1001 -> "[]"
                1003 -> """[
                    {"cdsId":"10","adId":"42","appId":"1","adsceId":"999","statoAdsce":{"value":"F"}},
                    {"cdsId":"10","adId":"43","appId":"2","adsceId":"998","statoAdsce":{"value":"A"}}
                ]"""
                1004 -> """[{"adDes":"Analisi","dataInizioApp":"2026-10-20T07:30:00Z"}]"""
                else -> error("Unexpected remote service: $id")
            }
            respond("""{"data":$data}""", headers = headers)
        })
        try {
            val rounds = UniBackendEngine(client).fetchExamRounds(user)
            assertEquals(listOf(1001, 1003, 1004), ids)
            assertTrue(rounds.any { it.booked })
            assertFalse(rounds.any { it.adId == "43" })
            assertEquals("42", rounds.first { it.booked }.adId)
        } finally { client.close() }
    }

    @Test
    fun proxyOutageIsPropagatedWithoutCallingDirectCinecaOrPublishingAnEmptyList() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals("app.unimol.it", it.url.host)
            respond("""{"error":"CINECA_UNAVAILABLE","codice":-12}""", HttpStatusCode.ServiceUnavailable, headers)
        })
        try {
            val engine = UniBackendEngine(client)
            val error = assertFailsWith<UniSdkException> { engine.fetchExamRounds(user) }
            assertEquals(UniSdkErrorCode.CINECA_UNAVAILABLE, error.errorCode)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun malformedProxyEnvelopeIsNotAValidEmptyAcademicResult() = runTest {
        for (body in listOf("{}", "{", """{"data":null}""", """{"data":"not JSON"}""")) {
            val client = HttpClient(MockEngine { respond(body, headers = headers) })
            try {
                val error = assertFailsWith<UniSdkException> {
                    UniBackendEngine(client).getAcademicJson(ApiConfig.academicRecordLinesEndpoint, user, mapOf("matId" to "22"))
                }
                assertEquals(UniSdkErrorCode.RESPONSE_INVALID, error.errorCode)
            } finally { client.close() }
        }
    }

    @Test
    fun unconfirmedReservationCannotTriggerACancellationMutation() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals("/3_0/api/sincronizza.php", it.url.encodedPath)
            val body = Json.parseToJsonElement((it.body as TextContent).text).jsonObject
            assertEquals(1003, body.getValue("id_servizio").jsonPrimitive.int)
            respond("""{"data":[{"cdsId":"10","adId":"42","appId":"1","statoAdsce":{"value":"A"}}]}""", headers = headers)
        })
        try {
            val round = com.anto426.unisdk.model.ExamRound("Analisi", "20/10/2026", "Aula", 10, false,
                booked = true, cdsId = "10", adId = "42", appId = "1")
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).submitExamRoundCancellation(user, round) }
            assertEquals(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE, error.errorCode)
            assertEquals(1, requests)
        } finally { client.close() }
    }

    @Test
    fun missingReservationStateCannotEraseTheLastKnownBookings() = runTest {
        val client = HttpClient(MockEngine {
            val id = Json.parseToJsonElement((it.body as TextContent).text).jsonObject.getValue("id_servizio").jsonPrimitive.int
            respond(if (id == 1001) """{"data":[]}""" else """{"data":[{"cdsId":"10","adId":"42","appId":"1"}]}""", headers = headers)
        })
        try {
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).fetchExamRounds(user) }
            assertEquals(UniSdkErrorCode.RESPONSE_INVALID, error.errorCode)
        } finally { client.close() }
    }

    @Test
    fun taxesAreParsedAfterTheProxyEnvelopeIsRemoved() = runTest {
        val client = HttpClient(MockEngine {
            val id = Json.parseToJsonElement((it.body as TextContent).text).jsonObject.getValue("id_servizio").jsonPrimitive.int
            assertEquals(1100, id)
            respond("""{"data":[{"importoFattura":120.5,"scadFattura":"2026-11-01","pagatoFlg":0,"desMav1":"Contributo"}]}""", headers = headers)
        })
        try {
            val taxes = UniBackendEngine(client).fetchTaxes(user)
            assertEquals(1, taxes.installments.size)
            assertEquals("Contributo", taxes.installments.single().title)
            assertFalse(taxes.installments.single().paid)
        } finally { client.close() }
    }

    @Test
    fun careerAndStudyPlanGracefullyDegradeWhenStudyPlanServiceFailsWithSyncError() = runTest {
        val client = HttpClient(MockEngine { request ->
            val id = Json.parseToJsonElement((request.body as TextContent).text).jsonObject.getValue("id_servizio").jsonPrimitive.int
            when (id) {
                1101 -> respond("""{"data":[{"mediaPonderata":"28.5","base110":"104.5","annoCorso":"2"}]}""", headers = headers)
                1102 -> respond("""{"data":[{"adDes":"Programmazione","adsceId":"101","peso":9,"annoCorso":1,"stato":"S","esito":{"voto":29,"dataEsa":"2026-02-10"}}]}""", headers = headers)
                1108, 1111 -> respond("""{"success":false,"message":"Piano di studi non presente"}""", headers = headers)
                else -> error("Unexpected service id: $id")
            }
        })
        try {
            val engine = UniBackendEngine(client)
            val career = engine.fetchCareer(user)
            assertEquals("28.5", career.average)
            assertEquals("9", career.cfu)
            assertEquals(1, career.exams.size)

            val studyPlan = engine.fetchStudyPlan(user)
            assertEquals(1, studyPlan.courses.size)
            assertEquals("Programmazione", studyPlan.courses.single().title)
        } finally { client.close() }
    }

    @Test
    fun surveyCompilationStatusUsesQueryParametersMatchingOfficialApp() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("sync.faufas.it", request.url.host)
            assertEquals("/api/v1/surveys/status/", request.url.encodedPath)
            assertEquals("22", request.url.parameters["matId"])
            assertEquals("INF01", request.url.parameters["adCod"])
            assertTrue(request.headers[HttpHeaders.Authorization]?.startsWith("Basic ") == true)
            respond("""{"result":true}""", headers = headers)
        })
        try {
            assertTrue(UniBackendEngine(client).fetchSurveyCompilationStatus(user, "INF01"))
        } finally { client.close() }
    }
}
