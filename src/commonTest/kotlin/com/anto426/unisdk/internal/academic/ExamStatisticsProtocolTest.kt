package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.session.BackendUser
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExamStatisticsProtocolTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(
        id = "u1",
        displayName = "Test User",
        degreeName = "Informatica",
        isGuest = false,
        token = "session-token",
        matId = "555",
        stuId = "444",
        cdsId = "10018",
        username = "student",
        password = "secret",
    )

    @Test
    fun fetchExamStatisticsCallsV1EndpointAndParsesNumericLodeAndJudgementBuckets() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/carriera/statisticheEsami", request.url.encodedPath)
            assertEquals("Bearer session-token", request.headers[HttpHeaders.Authorization])
            assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
            respond(
                """
                {
                  "data": [
                    {"code":"INF01","academicYear":2023,"rating":27,"count":12,"delay":0},
                    {"code":"INF01","academicYear":2023,"rating":31,"count":4,"delay":1},
                    {"code":"INF02","academicYear":"2024","rating":999,"count":25,"delay":2},
                    {"code":"INF01","academicYear":2024,"rating":17,"count":3,"delay":0},
                    {"code":"INF01","academicYear":2024,"rating":28,"count":0,"delay":0}
                  ]
                }
                """.trimIndent(),
                headers = headers,
            )
        })
        try {
            val stats = UniBackendEngine(client).fetchExamStatistics(user)
            assertEquals(3, stats.size)

            val first = stats[0]
            assertEquals("INF01", first.courseCode)
            assertEquals(2023, first.academicYear)
            assertEquals(27, first.rating)
            assertEquals(12, first.count)
            assertEquals(0, first.delay)
            assertTrue(first.isNumericGrade)
            assertFalse(first.isLode)
            assertEquals(27, first.numericValueForAverage)

            val lode = stats[1]
            assertEquals(31, lode.rating)
            assertTrue(lode.isLode)
            assertEquals(30, lode.numericValueForAverage)

            val judgement = stats[2]
            assertEquals("INF02", judgement.courseCode)
            assertEquals(2024, judgement.academicYear)
            assertTrue(judgement.isJudgement)
            assertEquals(25, judgement.count)
            assertEquals(2, judgement.delay)
        } finally {
            client.close()
        }
    }

    @Test
    fun extractStudyPlanCoursesPreservesAdIdAndCode() {
        val engine = UniBackendEngine(HttpClient(MockEngine { respond("{}", headers = headers) }))
        val payload = Json.parseToJsonElement(
            """
            [
              {
                "adDes": "Algoritmi e Strutture Dati",
                "adsceId": "9001",
                "adId": "31305170",
                "code": "INF01",
                "cfu": 9,
                "annoCorso": 2
              }
            ]
            """.trimIndent(),
        )
        val courses = engine.extractStudyPlanCourses(payload)
        assertEquals(1, courses.size)
        assertEquals("9001", courses.first().adsceId)
        assertEquals("31305170", courses.first().adId)
        assertEquals("INF01", courses.first().code)
    }
}
