package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.content.submitAttendanceRegistration
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.TransportActionResult
import com.anto426.unisdk.model.TransportApplicationRouteInput
import com.anto426.unisdk.model.TransportApplicationStatus
import com.anto426.unisdk.model.TransportApplicationSubmission
import com.anto426.unisdk.model.TransportBookingRequest
import com.anto426.unisdk.model.TransportDirection
import com.anto426.unisdk.model.TransportNotificationPreferences
import com.anto426.unisdk.model.TransportTripSelection
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransportV1ProtocolTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(
        id = "u1",
        displayName = "Anna Rossi",
        degreeName = "Informatica",
        isGuest = false,
        token = "v1-bearer-token",
        username = "anna",
        password = "secret",
    )

    @Test
    fun fetchTransportDataParsesNavetteAndPrenotazioniFromV1Endpoint() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/trasporti/trasporti", request.url.encodedPath)
            assertEquals("Bearer v1-bearer-token", request.headers[HttpHeaders.Authorization])
            assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("riepilogo", body["azione"]?.jsonPrimitive?.content)
            assertNull(body["token"])
            respond(
                """{
                    "data": {
                        "navette": [
                            {"codicecorsa": "CB_IS", "corsa": "Campobasso - Isernia", "partenza": "Campobasso", "arrivo": "Isernia"}
                        ],
                        "prenotazioni": [
                            {"id": "101", "data": "2026-12-01", "tipo": 1, "codicecorsa": "CB_IS", "corsa": "Campobasso - Isernia", "codice": "TKT-00101", "cancellabile": true},
                            {"id": "102", "data": "2026-12-01", "tipo": 2, "codicecorsa": "CB_IS", "corsa": "Campobasso - Isernia", "codice": "TKT-00102", "cancellabile": true}
                        ]
                    }
                }""",
                headers = headers,
            )
        })
        try {
            val data = UniBackendEngine(client).fetchTransportDataV1(user)
            assertEquals("CB_IS", data.routeCode)
            assertEquals("Campobasso - Isernia", data.routeLabel)
            assertEquals(1, data.availableRoutes.size)
            assertEquals(2, data.bookings.size)
            assertFalse(data.bookings[0].isReturn)
            assertEquals("TKT-00101", data.bookings[0].number)
            assertEquals("01/12/2026", data.bookings[0].date)
            assertTrue(data.bookings[1].isReturn)
            assertEquals("Ritorno", data.bookings[1].direction)
        } finally {
            client.close()
        }
    }

    @Test
    fun bookTransportSendsV1ViaggiPayloadForRoundTripAndHandlesAlreadyExists() = runTest {
        val requests = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/trasporti/trasporti", request.url.encodedPath)
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            requests += body["azione"]?.jsonPrimitive?.content.orEmpty()
            val viaggi = body["viaggi"]!!.jsonArray
            assertEquals(2, viaggi.size)
            assertEquals("2026-12-02", viaggi[0].jsonObject["data"]?.jsonPrimitive?.content)
            assertEquals(1, viaggi[0].jsonObject["tipo"]?.jsonPrimitive?.int)
            assertEquals(2, viaggi[1].jsonObject["tipo"]?.jsonPrimitive?.int)
            respond(
                """{"data":{"esiti":[{"ok":false,"messaggio":"Prenotazione già esistente"}]}}""",
                headers = headers,
            )
        })
        try {
            val result = UniBackendEngine(client).submitTransportBookingV1(
                user,
                TransportBookingRequest(
                    routeCode = "CB_IS",
                    date = LocalDate(2026, 12, 2),
                    direction = TransportDirection.ROUND_TRIP,
                ),
            )
            assertEquals(TransportActionResult.AlreadyExists, result)
            assertEquals(listOf("prenota"), requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun deleteTransportBookingCallsCancellaActionWithBearerAuth() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/trasporti/trasporti", request.url.encodedPath)
            assertEquals("Bearer v1-bearer-token", request.headers[HttpHeaders.Authorization])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("cancella", body["azione"]?.jsonPrimitive?.content)
            assertEquals("101", body["id"]?.jsonPrimitive?.content)
            respond("""{"data":true}""", headers = headers)
        })
        try {
            assertEquals(
                TransportActionResult.Completed,
                UniBackendEngine(client).submitTransportBookingDeletionV1(user, "101"),
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun deleteTransportBookingAndCancelApplicationAcceptNullDataEnvelope() = runTest {
        val actions = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/trasporti/trasporti", request.url.encodedPath)
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            val action = body["azione"]?.jsonPrimitive?.content.orEmpty()
            actions += action
            when (action) {
                "cancella" -> {
                    assertEquals("00101", body["id"]?.jsonPrimitive?.content)
                    assertTrue(body["id"]?.jsonPrimitive?.isString == true)
                }
                "annulla" -> assertEquals("DOM-2026-09", body["numero"]?.jsonPrimitive?.content)
            }
            respond("""{"data":null}""", headers = headers)
        })
        try {
            val engine = UniBackendEngine(client)
            assertEquals(
                TransportActionResult.Completed,
                engine.submitTransportBookingDeletionV1(user, "00101"),
            )
            engine.cancelTransportApplicationV1(user, "DOM-2026-09")
            assertEquals(listOf("cancella", "annulla"), actions)
        } finally {
            client.close()
        }
    }

    @Test
    fun attendanceRegistrationUsesV1PayloadWithNestedPosizioneAndNoPassword() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/presenze/registraPresenza", request.url.encodedPath)
            assertEquals("Bearer v1-bearer-token", request.headers[HttpHeaders.Authorization])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertNull(body["token"])
            assertNull(body["pass"])
            assertNull(body["password"])
            assertEquals("QR-LESSON-41.56-14.66-100", body["code"]?.jsonPrimitive?.content)
            assertTrue(body["locationVerified"]?.jsonPrimitive?.boolean == true)
            assertEquals("41.56", body["posizione"]?.jsonObject?.get("latitude")?.jsonPrimitive?.content)
            respond("""{"data":{"esito":"ok","messaggio":"Presenza registrata"}}""", headers = headers)
        })
        try {
            val message = UniBackendEngine(client).submitAttendanceRegistration(
                user = user,
                qrCode = "QR-LESSON-41.56-14.66-100",
                deviceLatitude = 41.56,
                deviceLongitude = 14.66,
                deviceAccuracyMeters = 10.0,
            )
            assertEquals("Presenza registrata", message)
        } finally {
            client.close()
        }
    }

    @Test
    fun transportBookingFailureThrowsStableErrorCode() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"data":{"esiti":[{"ok":false,"messaggio":"Posti esauriti"}]}}""", headers = headers)
        })
        try {
            val error = assertFailsWith<UniSdkException> {
                UniBackendEngine(client).submitTransportBookingV1(
                    user,
                    TransportBookingRequest("CB_IS", LocalDate(2026, 12, 2), TransportDirection.OUTBOUND),
                )
            }
            assertEquals(UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL, error.errorCode)
        } finally {
            client.close()
        }
    }

    @Test
    fun transportSummaryCalendarSubscriptionsApplicationAndNotificationsWorkEndToEnd() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer v1-bearer-token", request.headers[HttpHeaders.Authorization])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            when (request.url.encodedPath) {
                "/api/v1/trasporti/moduloAbbonamento" -> {
                    assertEquals("SUB-9", body["abbonamento_id"]?.jsonPrimitive?.content)
                    respond("""{"data":{"url":"https://app.unimol.it/api/v1/trasporti/pdf/SUB-9.pdf"}}""", headers = headers)
                }

                "/api/v1/trasporti/trasporti" -> when (body["azione"]?.jsonPrimitive?.content) {
                    "riepilogo" -> respond(
                        """{
                            "data": {
                                "navette": [{"codicecorsa":"CB_IS","corsa":"Campobasso - Isernia","partenza":"Campobasso","arrivo":"Isernia"}],
                                "prenotazioni": [],
                                "abbonamenti": [{
                                    "tratta_id": "T-1",
                                    "partenza": "Campobasso",
                                    "arrivo": "Pesche",
                                    "azienda": "SATI",
                                    "corsa": "Linea 1",
                                    "periodo": {"descrizione": "Dicembre 2026", "al": "2026-12-31"},
                                    "richiesto": false,
                                    "elenco": [{"id": "SUB-8", "periodo": "Novembre 2026", "codice": "ABB-008"}]
                                }],
                                "domanda": {
                                    "numero": "DOM-2026-01",
                                    "data": "2026-10-01",
                                    "stato": 2,
                                    "stato_descrizione": "Accettata",
                                    "tratte": [{"partenza":"Campobasso","arrivo":"Pesche","navetta":true}]
                                },
                                "storico": [],
                                "puo_presentare": true,
                                "avvisi": [{"titolo":"Sospensione festiva","data":"2026-12-08","url":"https://www3.unimol.it/avviso-trasporti"}]
                            }
                        }""",
                        headers = headers,
                    )

                    "calendario" -> respond(
                        """{
                            "data": {
                                "navetta": {"codicecorsa":"CB_IS","corsa":"Campobasso - Isernia"},
                                "giorni": [{
                                    "data": "2026-12-02",
                                    "attivo": true,
                                    "andata": {"posti": 12, "prenotazione": null},
                                    "ritorno": {"posti": 0, "prenotazione": null}
                                }]
                            }
                        }""",
                        headers = headers,
                    )

                    "abbonamento" -> respond(
                        """{"data":{"id":"SUB-9","periodo":"Dicembre 2026","codice":"ABB-009"}}""",
                        headers = headers,
                    )

                    "requisiti" -> respond(
                        """{
                            "data": {
                                "ammesso": true,
                                "molisano": true,
                                "studente": {"sesso": "F"},
                                "comuni": [{"id": 1, "nome": "Campobasso", "provincia": "CB"}, {"id": 2, "nome": "Isernia", "provincia": "IS"}],
                                "navette": [{"id": 10, "nome": "Navetta Pesche"}],
                                "navetta_opzionale": {"id": 11, "nome": "Navetta Serale"}
                            }
                        }""",
                        headers = headers,
                    )

                    "invia" -> {
                        assertTrue(body["privacy"]?.jsonPrimitive?.boolean == true)
                        respond("""{"data":{"numero":"DOM-2026-02"}}""", headers = headers)
                    }

                    "annulla" -> respond("""{"data":true}""", headers = headers)

                    "notifiche" -> respond(
                        """{"data":{"preferenze":{"attive":true,"esito":true,"posto_liberato":true,"promemoria":false,"abbonamenti":true,"avviso":true},"viaggi":[{"codicecorsa":"CB_IS","data":"2026-12-02","tipo":2}]}}""",
                        headers = headers,
                    )

                    "notifica_posto" -> respond(
                        """{"data":{"viaggi":[{"codicecorsa":"CB_IS","data":"2026-12-02","tipo":2}]}}""",
                        headers = headers,
                    )

                    "prenota" -> respond(
                        """{"data":{"esiti":[{"data":"2026-12-02","tipo":1,"esito":"prenotato"}]}}""",
                        headers = headers,
                    )

                    else -> error("Unexpected action: ${body["azione"]}")
                }

                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val engine = UniBackendEngine(client)
            val summary = engine.fetchTransportDataV1(user)
            assertEquals(1, summary.subscriptions.size)
            assertEquals("SATI", summary.subscriptions.single().company)
            assertEquals(TransportApplicationStatus.ACCEPTED, summary.currentApplication?.status)
            assertTrue(summary.canSubmitApplication)
            assertEquals("Sospensione festiva", summary.notices.single().title)

            val calendar = engine.fetchTransportCalendarV1(user, "CB_IS")
            assertEquals(12, calendar.days.single().outward.availableSeats)
            assertTrue(calendar.days.single().returnTrip.isFull)

            val booked = engine.submitTransportTripsBookingV1(
                user,
                "CB_IS",
                listOf(TransportTripSelection(LocalDate(2026, 12, 2), TransportDirection.OUTBOUND)),
            )
            assertTrue(booked.single().succeeded)
            assertEquals("prenotato", booked.single().status)

            val sub = engine.requestTransportSubscriptionV1(user, "T-1")
            assertEquals("SUB-9", sub.id)
            assertEquals(
                "https://app.unimol.it/api/v1/trasporti/pdf/SUB-9.pdf",
                engine.fetchTransportSubscriptionPdfUrlV1(user, "SUB-9"),
            )

            val req = engine.fetchTransportRequirementsV1(user)
            assertTrue(req.admitted && req.isMoliseResident)
            assertEquals(2, req.municipalities.size)
            assertEquals("Navetta Serale", req.optionalShuttle?.name)

            val appNumber = engine.submitTransportApplicationV1(
                user,
                TransportApplicationSubmission(
                    routes = listOf(TransportApplicationRouteInput(1, 2)),
                    shuttleId = 10,
                    optionalShuttle = true,
                    notes = "Test",
                    privacyAccepted = true,
                ),
            )
            assertEquals("DOM-2026-02", appNumber)
            engine.cancelTransportApplicationV1(user, appNumber)

            val notif = engine.fetchTransportNotificationsV1(user)
            assertTrue(notif.preferences.enabled && notif.preferences.seatAvailable)
            assertEquals(TransportDirection.RETURN, notif.seatAlerts.single().direction)

            val saved = engine.saveTransportNotificationPreferencesV1(
                user,
                TransportNotificationPreferences(enabled = true, seatAvailable = true),
            )
            assertTrue(saved.enabled)
            val alerts = engine.setTransportSeatAlertV1(
                user,
                "CB_IS",
                LocalDate(2026, 12, 2),
                TransportDirection.RETURN,
                active = true,
            )
            assertEquals(1, alerts.size)
        } finally {
            client.close()
        }
    }
}
