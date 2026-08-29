package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.remote.legacy.parseAttendanceHistory
import com.anto426.unisdk.backend.remote.legacy.parseUniversityContacts
import com.anto426.unisdk.backend.remote.legacy.parseUniversityNews
import com.anto426.unisdk.backend.remote.moodle.parseMoodleOverview
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DomainContentParserTest {
    private val backend =
        RemoteUniBackendServiceEngine(HttpClient(MockEngine { respondOk() }))

    @Test
    fun attendanceFixtureKeepsDomainFieldsSeparate() {
        val payload =
            json(
                """
                {
                  "attendancePayload": [{
                    "idPresenza": "presence-1",
                    "stato": "validata",
                    "locationVerified": true,
                    "locationCode": "2",
                    "insegnamento": {
                      "adDes": "Algoritmi",
                      "adsceId": "activity-42",
                      "ore": "48"
                    },
                    "lezione": {
                      "dataLezione": "2026-08-29",
                      "oraInizio": "09:00",
                      "oraFine": "11:00",
                      "aula": "Aula A",
                      "durata_ore": "2"
                    },
                    "docente": {"nome": "Ada", "cognome": "Lovelace"}
                  }]
                }
                """,
            )

        val record = backend.parseAttendanceHistory(payload).single()

        assertEquals("presence-1", record.id)
        assertEquals("activity-42", record.teachingActivityId)
        assertEquals("Algoritmi", record.courseName)
        assertEquals("Ada Lovelace", record.teacherName)
        assertEquals(2.0, record.durationHours)
        assertEquals(true, record.locationVerified)
    }

    @Test
    fun contactsAndNewsFixturesAreDeduplicatedIntoDomainModels() {
        val contacts =
            backend.parseUniversityContacts(
                json(
                    """
                    [{
                      "id": "contact-1",
                      "nome": "Ada",
                      "cognome": "Lovelace",
                      "email_utente": "ada@example.test",
                      "tel1": "+39 111",
                      "tel2": "+39 111",
                      "struttura": "Dipartimento",
                      "citta": "Campobasso"
                    }]
                    """,
                ),
            )
        val news =
            backend.parseUniversityNews(
                json(
                    """
                    [
                      {"id":"news-1","titolo":"Avviso","contenuto":"Testo","data":"2026-08-29","tipo":"Ateneo"},
                      {"id":"news-1","titolo":"Avviso","contenuto":"Testo","data":"2026-08-29","tipo":"Ateneo"}
                    ]
                    """,
                ),
            )

        assertEquals(listOf("+39 111"), contacts.single().phones)
        assertEquals("Ada Lovelace", contacts.single().displayName)
        assertEquals(1, news.size)
        assertEquals("Testo", news.single().content)
    }

    @Test
    fun moodleFixtureReturnsCoursesEventsAndResourcesWithoutUiRows() {
        val overview =
            backend.parseMoodleOverview(
                source = "MOODLE_FIXTURE",
                payload =
                    json(
                        """
                        {
                          "coursesPayload": {"courses": [{
                            "id": 7,
                            "fullname": "Programmazione",
                            "shortname": "INF-01",
                            "progress": 65,
                            "viewurl": "https://learn.example.test/course/7"
                          }]},
                          "calendarPayload": {"events": [{
                            "id": 9,
                            "name": "Consegna progetto",
                            "timestart": 1788000000,
                            "course": {"fullname": "Programmazione"},
                            "viewurl": "https://learn.example.test/event/9"
                          }]},
                          "courseContentsPayload": [{
                            "coursetitle": "Programmazione",
                            "courseshortname": "INF-01",
                            "contents": [{
                              "name": "Materiale",
                              "modules": [{
                                "id": 11,
                                "name": "Slide 1",
                                "modname": "resource",
                                "url": "https://learn.example.test/resource/11"
                              }]
                            }]
                          }]
                        }
                        """,
                    ),
            )

        assertEquals("MOODLE_FIXTURE", overview.source)
        assertEquals("Programmazione", overview.courses.single().fullName)
        assertEquals(65, overview.courses.single().progressPercentage)
        assertEquals("Consegna progetto", overview.events.single().title)
        assertEquals("Slide 1", overview.resources.single().name)
        assertTrue(overview.resources.single().url?.endsWith("/11") == true)
    }

    private fun json(raw: String) = Json.parseToJsonElement(raw.trimIndent())
}
