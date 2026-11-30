package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.survey.fetchSurveyCompilationStatus
import com.anto426.unisdk.internal.survey.fetchSurveyCourses
import com.anto426.unisdk.internal.survey.fetchSurveyFirstPage
import com.anto426.unisdk.internal.survey.fetchSurveyQuestions
import com.anto426.unisdk.internal.survey.submitSurveyAnswers
import com.anto426.unisdk.model.ExamRound
import com.anto426.unisdk.model.SurveyAnswerSubmission
import com.anto426.unisdk.model.SurveyPageSubmission
import com.anto426.unisdk.model.SurveySaveRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AcademicRoutingHttpTest {
    private val user = BackendUser(
        id = "fixture",
        displayName = "Fixture",
        degreeName = "Course",
        isGuest = false,
        token = "session-fixture",
        username = "anna",
        password = "secret",
        matId = "22",
        stuId = "33",
        anaId = "44",
        cdsId = "10",
    )
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")

    private data class Case(
        val endpoint: String,
        val expectedPath: String,
        val path: Map<String, String> = emptyMap(),
        val query: Map<String, String?> = emptyMap(),
        val expectedBody: Map<String, String> = path,
    )

    @Test
    fun academicRequestsUseV1EndpointsWithBearerAuthAndNoPasswordInBody() = runTest {
        val cases = listOf(
            Case(ApiConfig.examRoundsEndpoint, "/api/v1/esami/appelliDisponibili", mapOf("matId" to "22"), expectedBody = mapOf("matId" to "22", "q" to "APPELLI_PRENOTABILI_E_FUTURI")),
            Case(ApiConfig.bookedExamReservationsEndpoint, "/api/v1/esami/prenotazioni", mapOf("matId" to "22")),
            Case(ApiConfig.taxesEndpoint, "/api/v1/carriera/tasse", emptyMap(), mapOf("persId" to "44"), mapOf("persId" to "44")),
            Case(ApiConfig.gradeAveragesEndpoint, "/api/v1/carriera/medie", mapOf("matId" to "22")),
            Case(ApiConfig.academicRecordLinesEndpoint, "/api/v1/carriera/libretto", mapOf("matId" to "22")),
            Case(ApiConfig.courseSyllabusEndpoint, "/api/v1/carriera/syllabus", mapOf("matId" to "22", "adsceId" to "999")),
            Case(ApiConfig.courseTeachingStaffEndpoint, "/api/v1/carriera/docentiInsegnamento", mapOf("aaOffId" to "2026", "cdsOffId" to "10"), mapOf("adCod" to "MAT01"), mapOf("aaOffId" to "2026", "cdsOffId" to "10", "adCod" to "MAT01")),
            Case(ApiConfig.studyPlanMetadataEndpoint, "/api/v1/carriera/piani", mapOf("stuId" to "33")),
            Case(ApiConfig.completeStudyPlanEndpoint, "/api/v1/carriera/pianoCompleto", mapOf("stuId" to "33", "pianoId" to "55")),
            Case(ApiConfig.courseCreditRequirementsEndpoint, "/api/v1/carriera/ordinamenti", mapOf("cdsId" to "10")),
            Case(ApiConfig.surveyStatusEndpoint, "/api/v1/carriera/questionari", mapOf("matId" to "22"), emptyMap(), emptyMap()),
        )
        for (case in cases) {
            var requests = 0
            val client = HttpClient(MockEngine { request ->
                requests++
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("app.unimol.it", request.url.host)
                assertEquals(case.expectedPath, request.url.encodedPath)
                assertEquals("Bearer session-fixture", request.headers[HttpHeaders.Authorization])
                assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
                assertEquals("4.1.1", request.headers[ApiConfig.appVersionHeader])

                val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertNull(body["token"])
                assertNull(body["pass"])
                assertNull(body["uuid"])
                assertEquals(case.expectedBody, body.mapValues { it.value.jsonPrimitive.content })
                respond("""{"data":[{"fixture":"ok"}]}""", headers = headers)
            })
            try {
                val data = UniBackendEngine(client).getAcademicJson(case.endpoint, user, case.path, case.query)
                assertEquals("ok", data.jsonArray.single().jsonObject["fixture"]?.jsonPrimitive?.content)
                assertEquals(1, requests)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun unknownRoutesFailLocallyWithoutFallback() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("[]", headers = headers)
        })
        try {
            assertFailsWith<UniSdkArgumentException> {
                UniBackendEngine(client).getAcademicJson("https://unknown.invalid/", user)
            }
            assertEquals(0, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun examAggregationUsesAppelliDisponibiliAndEnrichedPrenotazioniWithout1004() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            when (request.url.encodedPath) {
                "/api/v1/esami/appelliDisponibili" -> respond(
                    """{"data":[{"cdsId":"10","adId":"50","appId":"3","adsceId":"500","description":"Algoritmi","date":"2026-11-15","examTime":"09:30","registrationStartingDate":"2026-11-01","registrationEndingDate":"2026-11-12","courseStatus":"attended","registrations":14,"presidentName":"Mario","presidentSurname":"Rossi","examType":"written"}]}""",
                    headers = headers,
                )
                "/api/v1/esami/prenotazioni" -> respond(
                    """{"data":[{"adId":42,"appId":1,"adsceId":999,"description":"Analisi","date":"2026-10-20","examTime":"10:00","presidentName":"Lucia","presidentSurname":"Bianchi","registrations":20,"position":5}]}""",
                    headers = headers,
                )
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val rounds = UniBackendEngine(client).fetchExamRounds(user)
            assertEquals(listOf("/api/v1/esami/appelliDisponibili", "/api/v1/esami/prenotazioni"), paths)
            val booked = rounds.first { it.booked }
            val available = rounds.first { !it.booked }
            assertEquals("Analisi", booked.courseName)
            assertEquals("42", booked.adId)
            assertEquals("10", booked.cdsId)
            assertEquals("20/10/2026 10:00", booked.dateTime)
            assertEquals("Algoritmi", available.courseName)
            assertEquals(14, available.totalRegistrations)
            assertEquals("S", available.typeCode)
            assertTrue(available.open)
        } finally {
            client.close()
        }
    }

    @Test
    fun proxyOutageIsPropagatedWithoutPublishingAnEmptyList() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals("app.unimol.it", it.url.host)
            respond("""{"error":"CINECA_UNAVAILABLE","codice":-12}""", HttpStatusCode.ServiceUnavailable, headers)
        })
        try {
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).fetchExamRounds(user) }
            assertEquals(UniSdkErrorCode.CINECA_UNAVAILABLE, error.errorCode)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun malformedEnvelopeIsNotAValidEmptyAcademicResult() = runTest {
        for (body in listOf("{}", "{", """{"data":null}""", """{"data":"not JSON"}""")) {
            val client = HttpClient(MockEngine { respond(body, headers = headers) })
            try {
                val error = assertFailsWith<UniSdkException> {
                    UniBackendEngine(client).getAcademicJson(ApiConfig.academicRecordLinesEndpoint, user, mapOf("matId" to "22"))
                }
                assertEquals(UniSdkErrorCode.RESPONSE_INVALID, error.errorCode)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun unconfirmedReservationCannotTriggerCancellationMutation() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            assertEquals("/api/v1/esami/prenotazioni", it.url.encodedPath)
            respond("""{"data":[{"cdsId":"10","adId":"42","appId":"1","status":"A"}]}""", headers = headers)
        })
        try {
            val round = ExamRound("Analisi", "20/10/2026", "Aula", 10, false, booked = true, cdsId = "10", adId = "42", appId = "1")
            val error = assertFailsWith<UniSdkException> { UniBackendEngine(client).submitExamRoundCancellation(user, round) }
            assertEquals(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE, error.errorCode)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun taxesAndCareerParseNormalizedV1CamelCaseDtos() = runTest {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/carriera/medie" -> respond(
                    """{"data":{"arithmeticAverage":27.5,"weightedAverage":28.4,"degreeBase":104.13}}""",
                    headers = headers,
                )
                "/api/v1/carriera/libretto" -> respond(
                    """{"data":[{"description":"Programmazione","adsceId":"101","cfu":9,"year":1,"state":"S","rating":30,"lode":true,"examDate":"2026-02-10"}]}""",
                    headers = headers,
                )
                "/api/v1/carriera/ordinamenti" -> respond("""{"data":{"maxCfu":180}}""", headers = headers)
                "/api/v1/carriera/tasse" -> respond(
                    """{"data":[{"invoiceId":"901","description":"Prima rata","amount":156.0,"expirationDate":"2026-11-01","paid":false}]}""",
                    headers = headers,
                )
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val engine = UniBackendEngine(client)
            val career = engine.fetchCareer(user)
            assertEquals("28.4", career.average)
            assertEquals("104.13", career.degreeBase)
            assertEquals("9", career.cfu)
            assertEquals(180, career.cfuTarget)
            assertEquals("30L", career.exams.single().grade)
            assertEquals("10/02/2026", career.exams.single().date)

            val taxes = engine.fetchTaxes(user)
            assertEquals(1, taxes.installments.size)
            assertEquals("Prima rata", taxes.installments.single().title)
            assertEquals("EUR 156.00", taxes.installments.single().amount)
            assertFalse(taxes.installments.single().paid)
        } finally {
            client.close()
        }
    }

    @Test
    fun nativeV1SurveyFlowUsesQuestionariEndpointsWithoutFaufas() = runTest {
        val actionsSeen = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("app.unimol.it", request.url.host)
            assertEquals("Bearer session-fixture", request.headers[HttpHeaders.Authorization])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            when (request.url.encodedPath) {
                "/api/v1/questionari/elenco" -> respond(
                    """{"data":[{"academicYear":2026,"description":"Sistemi Operativi","adsceId":"777","compiled":false,"enabled":true,"modules":[{"description":"Modulo A","professor":"Rossi","udId":"1","tags":"TAG1"}]}]}""",
                    headers = headers,
                )
                "/api/v1/questionari/compilazione" -> {
                    val action = body["azione"]?.jsonPrimitive?.content.orEmpty()
                    actionsSeen += action
                    when (action) {
                        "inizia" -> {
                            assertEquals("777", body["adsceId"]?.jsonPrimitive?.content)
                            assertFalse(body["adsceId"]?.jsonPrimitive?.isString ?: true, "adsceId must be JSON integer")
                            respond(
                                """{"data":{"compilation":"comp-tok-1","page":{"pageId":101,"questions":[{"id":201,"text":"Frequenti?","pageId":101,"format":"single_choice","answers":[{"id":301,"text":"Si","format":"radio"}]}]}}}""",
                                headers = headers,
                            )
                        }
                        "pagine" -> {
                            val pageObj = body["page"]!!.jsonObject
                            assertEquals("101", pageObj["pageId"]?.jsonPrimitive?.content)
                            assertFalse(pageObj["pageId"]?.jsonPrimitive?.isString ?: true, "pageId must be JSON integer")
                            val ansObj = pageObj["answers"]!!.jsonArray.single().jsonObject
                            assertFalse(ansObj["questionId"]?.jsonPrimitive?.isString ?: true)
                            assertFalse(ansObj["answerId"]?.jsonPrimitive?.isString ?: true)
                            respond(
                                """{"data":{"pages":[{"pageId":102,"questions":[{"id":202,"text":"Commenti","pageId":102,"format":"hybrid_single_choice","answers":[{"id":302,"text":"Altro","format":"open_text"}]}]}]}}""",
                                headers = headers,
                            )
                        }
                        "conferma" -> respond("""{"data":{"ok":true}}""", headers = headers)
                        else -> error("Unexpected survey action: $action")
                    }
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val engine = UniBackendEngine(client)
            val courses = engine.fetchSurveyCourses(user)
            assertEquals(1, courses.size)
            assertEquals("777", courses.single().courseId)
            assertEquals("TAG1", courses.single().tagList)
            assertFalse(engine.fetchSurveyCompilationStatus(user, "777"))

            val firstPage = engine.fetchSurveyFirstPage(user, "777", "TAG1")
            assertEquals("comp-tok-1", firstPage.questCompId)
            assertEquals("comp-tok-1", firstPage.userCompId)
            assertEquals("201", firstPage.pages.single().questions.single().questionId)

            val request = SurveySaveRequest(
                studentId = "33",
                userCompId = "comp-tok-1",
                questCompId = "comp-tok-1",
                surveyPageDtos = listOf(
                    SurveyPageSubmission("101", listOf(SurveyAnswerSubmission("201", "301", ""))),
                ),
            )
            val nextPages = engine.fetchSurveyQuestions(user, "777", request)
            assertEquals("202", nextPages.pages.single().questions.single().questionId)
            assertTrue(nextPages.pages.single().questions.single().freeTextEnabled)

            engine.submitSurveyAnswers(user, "777", request)
            assertEquals(listOf("inizia", "pagine", "conferma"), actionsSeen)
        } finally {
            client.close()
        }
    }

    @Test
    fun fetchMoodleCoursesResolvesCoursesAndFallbackSearchUrl() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/esami/corsoMoodle", request.url.encodedPath)
            assertEquals("Bearer session-fixture", request.headers[HttpHeaders.Authorization])
            assertEquals("4.1.1", request.headers[ApiConfig.appVersionHeader])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("INF01", body["code"]?.jsonPrimitive?.content)
            assertEquals("2025", body["academicYear"]?.jsonPrimitive?.content)
            assertEquals("MOD-A", body["unitCode"]?.jsonPrimitive?.content)
            respond(
                """{
                    "data": {
                        "academicYear": 2025,
                        "courses": [
                            {"name": "Algoritmi", "fullName": "Algoritmi e Strutture Dati", "unitCode": "MOD-A", "url": "https://learn.unimol.it/course/view.php?id=42"},
                            {"name": "Invalid", "fullName": "Invalid", "url": "javascript:alert(1)"}
                        ]
                    }
                }""",
                headers = headers,
            )
        })
        try {
            val result = UniBackendEngine(client).fetchMoodleCourses(
                user = user,
                courseCode = "INF01",
                academicYear = 2025,
                unitCode = "MOD-A",
            )
            assertEquals(2025, result.academicYear)
            assertEquals(1, result.courses.size)
            assertEquals("Algoritmi", result.courses.single().name)
            assertEquals("MOD-A", result.courses.single().unitCode)
            assertEquals("https://learn.unimol.it/course/view.php?id=42", result.courses.single().url)
            assertEquals("https://learn.unimol.it/course/search.php?search=INF01", result.searchUrl)
        } finally {
            client.close()
        }
    }
}
