package com.anto426.unisdk.internal.content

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
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondOk
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UniversityContentParserTest {
    private val backend =
        UniBackendEngine(HttpClient(MockEngine { respondOk() }))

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
    fun contactKeepsEveryPhoneAndSeparateLocationFields() {
        val contacts = backend.parseUniversityContacts(
            json(
                """
                [{
                  "id": " contact-1 ",
                  "nome": " Ada ",
                  "cognome": " Lovelace ",
                  "email_utente": " ada@example.test ",
                  "tel1": " +39 111 ",
                  "tel2": "+39 222",
                  "tel3": "+39 333",
                  "tel4": "+39 444",
                  "telefono": "+39 555",
                  "phone": "+39 666",
                  "mobile": "+39 777",
                  "struttura": " Dipartimento ",
                  "indirizzo": " Via Esempio 1 ",
                  "edificio": " Edificio A ",
                  "citta": " Pesche "
                }]
                """,
            ),
        )

        assertEquals(
            UniversityContact(
                id = "contact-1",
                firstName = "Ada",
                lastName = "Lovelace",
                displayName = "Ada Lovelace",
                email = "ada@example.test",
                phones = listOf("+39 111", "+39 222", "+39 333", "+39 444", "+39 555", "+39 666", "+39 777"),
                organization = "Dipartimento",
                address = "Via Esempio 1",
                building = "Edificio A",
                city = "Pesche",
            ),
            contacts.single(),
        )
    }

    @Test
    fun contactsWithEnglishAliasesAreRecognizedWithoutAnEmail() {
        val contacts = backend.parseUniversityContacts(
            json(
                """
                {"contacts": [
                  {"contactId":"contact-1","name":"Ada","surname":"Lovelace","phone":"+39 111"},
                  {"userId":"office-1","structure":"Student Office","building":"Building A","address":"Example Street 1","city":"Pesche"}
                ]}
                """,
            ),
        )

        assertEquals(listOf("contact-1", "office-1"), contacts.map { it.id })
        assertEquals(listOf("Ada Lovelace", "Student Office"), contacts.map { it.displayName })
        assertEquals(listOf("+39 111"), contacts.first().phones)
        assertEquals("Building A", contacts.last().building)
        assertEquals("Example Street 1", contacts.last().address)
        assertEquals("Pesche", contacts.last().city)
    }

    @Test
    fun contactDeduplicationKeepsDifferentIdsAdditionalPhonesAndBuildings() {
        val base = json(
            """
            {"id":"contact-1","nome":"Ada","cognome":"Lovelace",
             "email_utente":"office@example.test","tel1":"+39 111","tel2":"+39 222",
             "struttura":"Dipartimento","indirizzo":"Via Esempio 1","citta":"Pesche"}
            """,
        ).jsonObject
        val variants = listOf(
            "id" to "contact-2",
            "tel3" to "+39 333",
            "tel4" to "+39 444",
            "telefono" to "+39 555",
            "phone" to "+39 666",
            "mobile" to "+39 777",
            "edificio" to "Edificio A",
        ).map { (field, value) -> JsonObject(base + (field to JsonPrimitive(value))) }

        val contacts = backend.parseUniversityContacts(JsonArray(listOf(base) + variants + base))

        assertEquals(8, contacts.size)
        assertEquals(2, contacts.map { it.id }.distinct().size)
        assertEquals(
            setOf("+39 111", "+39 222", "+39 333", "+39 444", "+39 555", "+39 666", "+39 777"),
            contacts.flatMap { it.phones }.toSet(),
        )
        assertEquals("Edificio A", contacts.last().building)
    }

    @Test
    fun contactDeduplicationNormalizesAliasesWhitespaceAndPhoneOrder() {
        val contacts = backend.parseUniversityContacts(
            json(
                """
                [{
                  "id":" contact-1 ","nome":" Ada ","cognome":" Lovelace ",
                  "email_utente":" ada@example.test ","tel1":"+39 222","tel2":"+39 111",
                  "struttura":" Dipartimento ","indirizzo":" Via Esempio 1 ",
                  "edificio":" Edificio A ","citta":" Pesche "
                },{
                  "contactId":"contact-1","name":"Ada","surname":"Lovelace",
                  "email":"ada@example.test","phone":"+39 111","mobile":"+39 222",
                  "structure":"Dipartimento","address":"Via Esempio 1",
                  "building":"Edificio A","city":"Pesche"
                }]
                """,
            ),
        )

        assertEquals(listOf("+39 222", "+39 111"), contacts.single().phones)
    }

    @Test
    fun contactsPreferFullExternalNumbersAndKeepExtensionsAndRealDetails() {
        val contact = backend.parseUniversityContacts(json(
            """[{"fullname":"Ada Lovelace","externalTelephone":"+39 0874 404 281 / +39 0874 404 493",
                "tel1":"2281","internalTelephone":"2493","phones":["+39 0874 404 281"],
                "role":"Professoressa","organization":"Dipartimento","officeHours":"Martedì 10:00",
                "building":"Edificio II","city":"Campobasso"}]""",
        )).single()

        assertEquals("Ada Lovelace", contact.displayName)
        assertEquals(listOf("+39 0874 404 281", "+39 0874 404 493", "2281", "2493"), contact.phones)
        assertEquals("Professoressa", contact.role)
        assertEquals("Martedì 10:00", contact.officeHours)
        assertEquals("Edificio II", contact.building)
    }

    @Test
    fun newsCategoriesUseTheActualUniversityDepartmentAndCourseSources() {
        val news = backend.parseUniversityNews(json(
            """[{"id":"one","title":"Ateneo","tipo":16},
                {"id":"two","title":"Dipartimento","tipo":"14"},
                {"id":"three","title":"Corso","tipo":"in evidenza","__newsSourceType":"Corso di studi"}]""",
        ))

        assertEquals(listOf("Ateneo", "Dipartimento", "Corso di studi"), news.map { it.category })
    }

    @Test
    fun newsStripsImagesAndPreservesFormattedHtmlStructure() {
        val news = backend.parseUniversityNews(json(
            """[
              {
                "id": "n-10",
                "titolo": "Avviso &egrave; pubblicato &#8217;26",
                "descrizione": "<p>Sintesi <strong>breve</strong> &agrave;</p>",
                "contenuto": "<h2>Dettagli</h2><p>Prima riga<br/>Seconda riga</p><ul><li>Punto 1</li><li><a href=\"/uploads/Bando_123.pdf\">Scarica bando</a></li></ul><img src=\"/uploads/copertina.jpg\" alt=\"Locandina\">",
                "copertina": {"data": {"attributes": {"url": "/uploads/hero_cover.jpg"}}},
                "data": "2026-11-20",
                "tipo": "Ateneo"
              }
            ]""",
        )).single()

        assertEquals("Avviso è pubblicato ’26", news.title)
        assertNull(news.imageUrl)
        assertEquals("https://apistrapi.unimol.it/uploads/Bando_123.pdf", news.sourceUrl)
        assertEquals("Sintesi **breve** à", news.summary)
        assertTrue(news.content.orEmpty().contains("## Dettagli"))
        assertTrue(news.content.orEmpty().contains("- [Scarica bando](https://apistrapi.unimol.it/uploads/Bando_123.pdf)"))
        assertFalse(news.content.orEmpty().contains("!["))
        assertFalse(news.content.orEmpty().contains("copertina.jpg"))
    }

    @Test
    fun newsTitleNormalizesNonBreakingSpacesUnicodeSeparatorsAndSoftHyphens() {
        val news = backend.parseUniversityNews(json(
            """[
              {
                "id": "n-11",
                "titolo": "Bando\u00A0di&#160;concorso\u202Fper\u2028l&amp;rsquo;am\u00AD\nmissione&amp;nbsp;al&lt;br/&gt;Dottorato\u2060\u034F&ensp;2026\u20112027\u200B",
                "contenuto": "Dettagli",
                "data": "2026-11-24",
                "tipo": "Ateneo"
              }
            ]""",
        )).single()

        assertEquals("Bando di concorso per l’ammissione al Dottorato 2026-2027", news.title)
        assertFalse(
            news.title.any {
                it == '\u00A0' || it == '\u2028' || it == '\u00AD' ||
                    it == '\u2060' || it == '\u2011' || it == '\u034F'
            },
        )
    }

    @Test
    fun streamUniversityNewsEmitsIncrementallyAsEachSourceRespondsAndMergesRicherFields() = runTest {
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        val user = BackendUser(
            id = "u1",
            displayName = "Test User",
            degreeName = "CS",
            isGuest = false,
            token = "local-session-token",
            username = "student",
            password = "secret-password",
        )
        val releasePrimary = CompletableDeferred<Unit>()
        val releaseArchive = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine { request ->
            val bodyText = (request.body as? TextContent)?.text.orEmpty()
            val bodyJson = runCatching { Json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            val serviceId = bodyJson?.get("id_servizio")?.jsonPrimitive?.intOrNull
                ?: bodyJson?.get("service")?.jsonPrimitive?.intOrNull
                ?: bodyJson?.get("idServizio")?.jsonPrimitive?.intOrNull
                ?: bodyJson?.get("id")?.jsonPrimitive?.intOrNull
                ?: request.url.parameters["service"]?.toIntOrNull()
                ?: request.url.parameters["idServizio"]?.toIntOrNull()
            when (serviceId) {
                SyncServiceId.LATEST_NEWS -> respond(
                    """{"data":[{"id":"n-1","titolo":"Avviso Ateneo","contenuto":"Breve","data":"2026-11-25"}]}""",
                    headers = headers,
                )
                SyncServiceId.NEWS -> {
                    releasePrimary.await()
                    respond(
                        """{"data":[
                            {"id":"n-1","titolo":"Avviso Ateneo","contenuto":"Contenuto completo e dettagliato","data":"2026-11-25"},
                            {"id":"n-2","titolo":"Secondo Avviso","contenuto":"Testo 2","data":"2026-11-24"}
                        ]}""",
                        headers = headers,
                    )
                }
                SyncServiceId.NEWS_ARCHIVE_UNIVERSITY -> {
                    releaseArchive.await()
                    respond(
                        """{"data":[{"id":"n-3","titolo":"Avviso Archivio","contenuto":"Archivio","data":"2026-11-01"}]}""",
                        headers = headers,
                    )
                }
                else -> respond("""{"data":[]}""", headers = headers)
            }
        })
        try {
            val emissions = mutableListOf<List<UniversityNews>>()
            withContext(Dispatchers.Default) {
                UniBackendEngine(client).streamUniversityNews(user).collect { batch ->
                    emissions += batch
                    if (batch.any { it.id == "n-1" }) releasePrimary.complete(Unit)
                    if (batch.any { it.id == "n-2" }) releaseArchive.complete(Unit)
                }
            }
            assertEquals(3, emissions.size, "Expected 3 progressive emissions, got ${emissions.size}: $emissions")
            val finalNews = emissions.last()
            assertEquals(setOf("n-1", "n-2", "n-3"), finalNews.mapNotNull { it.id }.toSet())
            val mergedFirst = finalNews.first { it.id == "n-1" }
            assertEquals("Contenuto completo e dettagliato", mergedFirst.content)
            assertEquals("Ateneo", mergedFirst.category)
        } finally {
            client.close()
        }
    }

    @Test
    fun streamUniversityNewsWithoutArchivesSkipsArchiveEndpointsForFastLiveRefresh() = runTest {
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        val user = BackendUser(
            id = "u1",
            displayName = "Test User",
            degreeName = "CS",
            isGuest = false,
            token = "local-session-token",
            username = "student",
            password = "secret-password",
        )
        val requestedLock = Mutex()
        val requestedServices = mutableListOf<Int>()
        val client = HttpClient(MockEngine { request ->
            val bodyText = (request.body as? TextContent)?.text.orEmpty()
            val bodyJson = runCatching { Json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            val serviceId = bodyJson?.get("id_servizio")?.jsonPrimitive?.intOrNull ?: -1
            requestedLock.withLock { requestedServices += serviceId }
            when (serviceId) {
                SyncServiceId.LATEST_NEWS -> respond(
                    """{"data":[{"id":"n-live","titolo":"Notizia live","contenuto":"Testo live","data":"2026-11-25"}]}""",
                    headers = headers,
                )
                else -> respond("""{"data":[]}""", headers = headers)
            }
        })
        try {
            val emissions = mutableListOf<List<UniversityNews>>()
            withContext(Dispatchers.Default) {
                UniBackendEngine(client).streamUniversityNews(user, includeArchives = false).collect { batch ->
                    emissions += batch
                }
            }
            assertEquals(listOf("n-live"), emissions.last().map { it.id })
            assertFalse(SyncServiceId.NEWS_ARCHIVE_UNIVERSITY in requestedServices)
            assertFalse(SyncServiceId.NEWS_ARCHIVE_DEPARTMENT in requestedServices)
            assertFalse(SyncServiceId.NEWS_ARCHIVE_COURSE in requestedServices)
            assertTrue(SyncServiceId.LATEST_NEWS in requestedServices)
            assertTrue(SyncServiceId.NEWS in requestedServices)
        } finally {
            client.close()
        }
    }

    private fun json(raw: String) = Json.parseToJsonElement(raw.trimIndent())
}
