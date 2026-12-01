package com.anto426.unisdk

import com.anto426.unisdk.model.TransportActionResult
import com.anto426.unisdk.model.TransportBookingRequest
import com.anto426.unisdk.model.TransportDirection
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class UniClientFacadeTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun uniClientCoordinatesAuthContentAndTransportOverSingleUniSession() = runTest {
        val mockHttp = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            when (path) {
                "/api/v1/sessione/attestazione/challenge" ->
                    respond("""{"data":{"verification_enabled":false}}""", headers = jsonHeaders)

                "/api/v1/sessione/registra" ->
                    respond(
                        """{"data":{"profilo":{"nome":"Anna","cognome":"Rossi","matricola":"12345","nome_cds":"Informatica","token":"facade-bearer-token","ttl":86400}}}""",
                        headers = jsonHeaders,
                    )

                "/api/v1/profilo/fototessera" ->
                    respond("""{"data":null}""", headers = jsonHeaders)

                "/api/v1/contenuti/news" -> {
                    assertEquals("Bearer facade-bearer-token", request.headers[HttpHeaders.Authorization])
                    respond(
                        """{"data":[{"id":"n-1","titolo":"Avviso Facade","contenuto":"Dettaglio","data":"2026-11-28","tipo":"Ateneo"}]}""",
                        headers = jsonHeaders,
                    )
                }

                "/api/v1/trasporti/trasporti" -> {
                    assertEquals("Bearer facade-bearer-token", request.headers[HttpHeaders.Authorization])
                    val action = Json.parseToJsonElement((request.body as TextContent).text)
                        .jsonObject["azione"]?.jsonPrimitive?.content
                    when (action) {
                        "riepilogo" -> respond(
                            """{"data":{"navette":[{"codicecorsa":"CB_IS","corsa":"Campobasso - Isernia"}],"prenotazioni":[]}}""",
                            headers = jsonHeaders,
                        )
                        "prenota" -> respond(
                            """{"data":{"esiti":[{"ok":true}]}}""",
                            headers = jsonHeaders,
                        )
                        else -> error("Unexpected transport action: $action")
                    }
                }

                else -> error("Unexpected path: $path")
            }
        })

        val client = UniClient(UniClientConfig(httpClient = mockHttp))
        try {
            val credentials = UniCredentials("anna", "secret")
            val auth = assertIs<AuthenticationResult.Authenticated>(client.auth.login(credentials))
            assertEquals("Anna Rossi", auth.profile.displayName)

            val news = client.content.loadNews(auth.session, credentials)
            assertEquals("Avviso Facade", news.single().title)

            val transport = client.transport.loadData(auth.session, credentials)
            assertEquals("CB_IS", transport.routeCode)

            val booked = client.transport.book(
                auth.session,
                credentials,
                TransportBookingRequest("CB_IS", LocalDate(2026, 12, 3), TransportDirection.OUTBOUND),
            )
            assertEquals(TransportActionResult.Completed, booked)

            client.auth.closeSession(auth.session)
            assertFailsWith<InvalidUniSessionException> {
                client.content.loadNews(auth.session, credentials)
            }
        } finally {
            client.close()
            mockHttp.close()
        }
    }

    @Test
    fun uniClientRespectsCustomEndpointsAndProtocolVersion() = runTest {
        val observedHosts = mutableListOf<String>()
        val observedVersions = mutableListOf<String?>()
        val mockHttp = HttpClient(MockEngine { request ->
            observedHosts += request.url.host
            observedVersions += request.headers["X-App-Version"]
            when (request.url.encodedPath) {
                "/api/v1/sessione/attestazione/challenge" ->
                    respond("""{"data":{"verification_enabled":false}}""", headers = jsonHeaders)
                "/api/v1/sessione/registra" ->
                    respond(
                        """{"data":{"profilo":{"nome":"Mario","cognome":"Bianchi","matricola":"54321","nome_cds":"Fisica","token":"staging-token","ttl":3600}}}""",
                        headers = jsonHeaders,
                    )
                "/api/v1/profilo/fototessera" ->
                    respond("""{"data":null}""", headers = jsonHeaders)
                "/api/v1/sessione/aggiornaDeviceInfo" ->
                    respond("""{"data":{"ok":true}}""", headers = jsonHeaders)
                "/api/v1/contenuti/news" ->
                    respond("""{"data":[{"id":"n-2","titolo":"Staging News","link":"/uploads/doc.pdf"}]}""", headers = jsonHeaders)
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })

        val client = UniClient(
            UniClientConfig(
                httpClient = mockHttp,
                clientInfo = UniClientInfo(name = "CustomClient", version = "9.0.0", applicationId = "org.example.app"),
                endpoints = UniEndpoints(
                    appOrigin = "https://staging.example.edu",
                    newsUploadsBase = "https://cdn.example.edu/uploads/",
                    protocolAppVersion = "4.2.0",
                    trustedDomainSuffixes = setOf("example.edu"),
                ),
            ),
        )
        try {
            val credentials = UniCredentials("mario", "secret")
            val auth = assertIs<AuthenticationResult.Authenticated>(client.auth.login(credentials))
            val news = client.content.loadNews(auth.session, credentials)
            assertEquals("https://cdn.example.edu/uploads/doc.pdf", news.single().sourceUrl)
            assertEquals(setOf("staging.example.edu"), observedHosts.toSet())
            assertEquals(setOf("4.2.0"), observedVersions.toSet())
        } finally {
            client.close()
            mockHttp.close()
        }
    }
}
