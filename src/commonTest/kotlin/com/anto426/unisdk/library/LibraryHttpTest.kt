package com.anto426.unisdk.library

import com.anto426.unisdk.errors.*
import com.anto426.unisdk.internal.library.SebinaLibraryClient
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.LibrarySession
import com.anto426.unisdk.session.UniCredentials
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class LibraryHttpTest {
    private val origin = "https://opac.regione.molise.it"
    private val home = """<script>SebinaYou.jGlo = {"sysb":"universita","ifo":42};
        urlTicket = 'https://opac.regione.molise.it/cas/login?get-lt=true';</script>"""
    private val dialog = """<form name="myLoginFormDialog" action="https://opac.regione.molise.it/cas/login?submit=LOGIN">
        <input type="hidden" name="execution"><input type="hidden" name="lt">
        <input type="hidden" name="service" value="$origin/SebinaOpac/.s?tipoAut=CAS">
        <input type="hidden" name="error-service" value="$origin/SebinaOpac/.do?sysb=universita">
        <input type="hidden" name="TypeName" value="OPAC"><input type="checkbox" id="ricordami">
        <input type="hidden" name="_eventId" value="submit"></form>"""
    private val panel = """<div id="dashboard"><select id="tpRisorsa" onchange="Dashboard.prenotazioni.risorse(this,'user-1')">
        <option value="study">Sala studio</option><option value="pickup">Ritiro libri</option></select>
        <table><tr><th>Risorsa</th></tr><tr><td>Sala Pesche</td><td><a onclick="Dashboard.prenotazioni.cancella('reservation-1')">Annulla</a></td></tr></table></div>"""
    private val calendar = """<div id="calendario"><table><tr><td>19/10/2026</td><td>
        <select data-id="day-19"><option value="">Scegli</option><option value="slot-9">09:00–13:00</option></select></td></tr></table></div>"""

    private fun client(engine: MockEngine) = HttpClient(engine) {
        followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            socketTimeoutMillis = 25_000
            connectTimeoutMillis = 15_000
        }
        install(HttpCookies) { storage = AcceptAllCookiesStorage() }
    }
    private fun batch(body: String): String = body.lineSequence().first { it.startsWith("batchId=") }.substringAfter('=')
    private fun callback(body: String, payload: JsonElement): String =
        "throw 'allowScriptTagRemoting is false.';\ndwr.engine._remoteHandleCallback('${batch(body)}','0',$payload);"
    private fun dto(html: String): JsonObject = buildJsonObject {
        put("html", html)
        put("exception", "null")
        if (html.contains("/cas/login")) put("json", """{"action":"loginAction"}""")
    }

    @Test fun guestCanSearchButCannotCreateBookingsOrReuseAClosedSession() = runTest {
        var writes = 0
        val service = SebinaLibraryClient {
            client(MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                when {
                    request.url.encodedPath.endsWith(".do") -> respond(home)
                    request.url.encodedPath.endsWith("A.a10m08.dwr") -> {
                        assertEquals("{\"sysb\":\"universita\",\"ifo\":42}", request.headers["jglo"])
                        assertTrue(body.contains("c0-param2=string:informatica"))
                        respond(RealLibraryFixtures.search.replace("_remoteHandleCallback('0'", "_remoteHandleCallback('${batch(body)}'"))
                    }
                    else -> { writes++; error("Unexpected request") }
                }
            })
        }
        val session = service.openGuestSession()
        assertEquals(661, service.searchBooks(session, "informatica").total)
        assertEquals(UniSdkErrorCode.LIBRARY_SESSION_EXPIRED, assertFailsWith<UniSdkException> { service.loadBookingContext(session) }.errorCode)
        service.closeSession(session)
        assertEquals(UniSdkErrorCode.LIBRARY_SESSION_INVALID, assertFailsWith<UniSdkException> { service.searchBooks(session, "informatica") }.errorCode)
        assertEquals(0, writes)
        service.close()
    }

    @Test fun casResourceCalendarCreationAndCancellationFollowThePublishedWireContract() = runTest {
        val methods = mutableListOf<String>()
        var logged = false
        var bookingFormReads = 0
        val bookingList = """<section class="section-pre"><li class="aggiungi"><a onclick="Dashboard.open('pre',{page:'new'})">Nuova</a></li>
            <div class="prenotazioni"><table><tr><th>Risorsa</th></tr><tr><td>Sala Pesche</td>
            <td><a onclick="Dashboard.prenotazioni.cancella('reservation-1')">Annulla</a></td></tr></table></div></section>"""
        val service = SebinaLibraryClient {
            client(MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                val path = request.url.encodedPath
                methods += path
                val timeout = request.getCapabilityOrNull(HttpTimeoutCapability)!!
                val expectedTimeout = if (path == "/cas/login" && request.method == HttpMethod.Post) 90_000L else 25_000L
                assertEquals(expectedTimeout, timeout.requestTimeoutMillis)
                assertEquals(expectedTimeout, timeout.socketTimeoutMillis)
                assertEquals(15_000L, timeout.connectTimeoutMillis)
                when {
                    path.endsWith(".do") -> respond(home + "<script>SYPARAM.guest = ${!logged};</script>")
                    path == "/cas/login" && request.method == HttpMethod.Get -> respond("var _flowExecutionId=\"fresh-lt\";var _execution=\"fresh-exec\";")
                    path == "/cas/login" -> {
                        val values = parseQueryString(body)
                        assertEquals("fresh-lt", values["lt"])
                        assertEquals("fresh-exec", values["execution"])
                        assertEquals("student", values["username"])
                        assertEquals("p&àss", values["password"])
                        assertEquals("false", Url(values["service"]!!).parameters["ricordami"])
                        assertEquals("350", Url(values["error-service"]!!).parameters["d"])
                        assertFalse(values.contains("ricordami"))
                        logged = true
                        respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/SebinaOpac/.s?tipoAut=CAS&ticket=ST-test"))
                    }
                    path.endsWith(".s") -> {
                        assertEquals(HttpMethod.Get, request.method)
                        assertEquals(setOf("tipoAut", "ticket"), request.url.parameters.names())
                        assertEquals("ST-test", request.url.parameters["ticket"])
                        respond("connected")
                    }
                    path.endsWith("W.d350.dwr") -> respond(callback(body, dto(dialog)))
                    path.endsWith("A.a190.dwr") -> {
                        val html = when {
                            !body.contains("string:pre") -> "<div id='dashboard'>Connected</div>"
                            body.contains("=string:new") -> {
                                bookingFormReads++
                                """<form><label><input type="radio" name="tpRisorsa" value="study" onclick="Dashboard.prenotazioni.risorse(this,'user-1')">Sala studio</label>
                                    <label><input type="radio" name="tpRisorsa" value="pickup" onclick="Dashboard.prenotazioni.risorse(this,'user-1')">Ritiro libri</label></form>"""
                            }
                            else -> bookingList
                        }
                        respond(callback(body, dto(html)))
                    }
                    path.endsWith("A.d197.dwr") -> {
                        assertTrue(body.contains("c0-param0=string:study"))
                        assertTrue(body.contains("c0-param1=string:user-1"))
                        respond(callback(body, Json.parseToJsonElement("""[[{"value":"pesche","text":"Pesche"}],[{"value":"room-1","text":"Sala lettura"}]]""")))
                    }
                    path.endsWith("A.d197b.dwr") -> {
                        assertTrue(body.contains("c0-param0=string:room-1"))
                        respond(callback(body, JsonPrimitive(calendar)))
                    }
                    path.endsWith("A.d197d.dwr") -> {
                        assertTrue(body.contains("c0-param0=string:user-1"))
                        assertTrue(body.contains("day-19:reference:"))
                        assertTrue(body.contains("=string:slot-9"))
                        assertTrue(body.contains("c0-param3=Object_Object:{}"))
                        respond(callback(body, JsonPrimitive(1)))
                    }
                    path.endsWith("A.d197e.dwr") -> {
                        assertTrue(body.contains("c0-param0=string:reservation-1"))
                        respond(callback(body, JsonPrimitive(true)))
                    }
                    else -> error("Unexpected path $path")
                }
            })
        }
        val session = service.openSession(UniCredentials("student", "p&àss"))
        val context = service.loadBookingContext(session)
        assertEquals(listOf("study", "pickup"), context.types.map { it.id })
        assertEquals(1, bookingFormReads)
        assertEquals("reservation-1", context.bookings.single().id)
        val selection = service.loadResourceSelection(session, context, "study")
        assertEquals("room-1", selection.resources.single().id)
        val calendar = service.loadCalendar(session, context, selection.resources.single().id)
        assertTrue(service.bookResource(session, calendar, calendar.slots).confirmed)
        assertFailsWith<UniSdkArgumentException> { service.bookResource(session, calendar, calendar.slots) }
        assertEquals(1, methods.count { it.endsWith("A.d197d.dwr") })
        service.cancelResourceBooking(session, context.bookings.single())
        service.close()
    }

    @Test fun redirectsReplacePreviousQueriesAndPreserveFragmentOnlyReferences() = runTest {
        val cases = listOf(
            "$origin/destination?fresh=1" to mapOf("fresh" to listOf("1")),
            "/destination?fresh=1" to mapOf("fresh" to listOf("1")),
            "destination?fresh=1" to mapOf("fresh" to listOf("1")),
            "?fresh=1" to mapOf("fresh" to listOf("1")),
            "/destination" to emptyMap(),
            "?ticket=ST-a%2Bb&key=a&key=b" to mapOf("ticket" to listOf("ST-a+b"), "key" to listOf("a", "b")),
            "#section" to mapOf("sysb" to listOf("universita")),
            "" to mapOf("sysb" to listOf("universita")),
        )
        for ((location, expected) in cases) {
            var requests = 0
            val service = SebinaLibraryClient {
                client(MockEngine { request ->
                    requests++
                    if (requests == 1) {
                        respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, location))
                    } else {
                        assertEquals(expected, request.url.parameters.entries().associate { it.key to it.value }, location)
                        respond(home)
                    }
                })
            }
            try {
                service.closeSession(service.openGuestSession())
                assertEquals(2, requests, location)
            } finally { service.close() }
        }
    }

    @Test fun loginNeverAcceptsA200OrCookieWithoutAnAuthenticatedPage() = runTest {
        val service = SebinaLibraryClient {
            client(MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                when {
                    request.url.encodedPath.endsWith("W.d350.dwr") -> respond(callback(body, dto(dialog)))
                    request.url.encodedPath == "/cas/login" && request.method == HttpMethod.Get -> respond("var _flowExecutionId='lt';var _execution='exec';")
                    request.method == HttpMethod.Post -> respond("No authentication", headers = headersOf(HttpHeaders.SetCookie, "CASTGC=not-proof; Path=/; Secure"))
                    else -> respond(home + "<script>SYPARAM.guest = true;</script>")
                }
            })
        }
        assertEquals(UniSdkErrorCode.LIBRARY_LOGIN_UNVERIFIED, assertFailsWith<UniSdkException> {
            service.openSession(UniCredentials("student", "password"))
        }.errorCode)
        service.close()
    }

    @Test fun casRedirectOutsideTheLibraryOriginIsRejectedBeforeFollowingIt() = runTest {
        val requested = mutableListOf<String>()
        val service = SebinaLibraryClient {
            client(MockEngine { request ->
                requested += request.url.host
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://other.example/collect"))
            })
        }
        assertFailsWith<UniSdkException> { service.openGuestSession() }
        assertEquals(listOf("opac.regione.molise.it"), requested)
        service.close()
    }

    @Test fun httpsDowngradesAndDifferentPortsAreRejectedBeforeFollowingRedirects() = runTest {
        listOf("http://opac.regione.molise.it/SebinaOpac/.do", "https://opac.regione.molise.it:8443/SebinaOpac/.do").forEach { location ->
            var requests = 0
            val service = SebinaLibraryClient {
                client(MockEngine {
                    requests++
                    respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, location))
                })
            }
            assertEquals(UniSdkErrorCode.LIBRARY_REQUEST_FAILED, assertFailsWith<UniSdkException> { service.openGuestSession() }.errorCode)
            assertEquals(1, requests)
            service.close()
        }
    }

    @Test fun casNeverReplaysAPasswordPostOnA307Redirect() = runTest {
        var passwordPosts = 0
        var unexpectedRequests = 0
        val service = SebinaLibraryClient {
            client(MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                when {
                    request.url.encodedPath.endsWith(".do") -> respond(home)
                    request.url.encodedPath.endsWith("W.d350.dwr") -> respond(callback(body, dto(dialog)))
                    request.url.encodedPath == "/cas/login" && request.method == HttpMethod.Get -> respond("var _flowExecutionId='lt';var _execution='exec';")
                    request.url.encodedPath == "/cas/login" -> {
                        passwordPosts++
                        respond("", HttpStatusCode.TemporaryRedirect, headersOf(HttpHeaders.Location, "/unexpected-password-target"))
                    }
                    else -> { unexpectedRequests++; error("Credentials must not be replayed") }
                }
            })
        }
        assertEquals(UniSdkErrorCode.LIBRARY_REQUEST_FAILED, assertFailsWith<UniSdkException> {
            service.openSession(UniCredentials("student", "password"))
        }.errorCode)
        assertEquals(1, passwordPosts)
        assertEquals(0, unexpectedRequests)
        service.close()
    }

    @Test fun oversizedResponsesAreRejectedBeforeBeingDecodedAsPortalData() = runTest {
        val service = SebinaLibraryClient { client(MockEngine { respond("x".repeat(2 * 1024 * 1024 + 1)) }) }
        assertEquals(UniSdkErrorCode.LIBRARY_RESPONSE_INVALID, assertFailsWith<UniSdkException> { service.openGuestSession() }.errorCode)
        service.close()
    }

    @Test fun cancellationIsPreservedAndTheSessionIsNotReplacedWithSuccess() = runTest {
        val service = SebinaLibraryClient { client(MockEngine { throw CancellationException("cancelled") }) }
        assertFailsWith<CancellationException> { service.openGuestSession() }
        service.close()
    }

    @Test fun bookByIdLoadsAllLibrariesUsingTheProgressiveIndexOfferedByTheServer() = runTest {
        val methods = mutableListOf<String>()
        val service = SebinaLibraryClient {
            client(MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                val path = request.url.encodedPath
                methods += path
                when {
                    path.endsWith(".do") -> respond(home)
                    path.endsWith("A.a20m23.dwr") -> respond(callback(body, buildJsonObject {
                        put("headTitle", "BiblioUniMol | Libro")
                        put("html", """<a onclick="scheda.localizzazioni.select('7','*')">Tutte le biblioteche</a>""")
                    }))
                    path.endsWith("A.a20m01.dwr") -> {
                        assertTrue(body.contains("c0-param0=string:7"))
                        assertTrue(body.contains("c0-param1=string:tabloca"))
                        assertTrue(body.contains("c0-param2=string:%2A") || body.contains("c0-param2=string:*"))
                        respond(callback(body, dto("""<p>Pesche</p><a onclick="S.d101K('MOLBA','RPE','copy  1',false,callback)">Richiesta</a>""")))
                    }
                    else -> error("Unexpected request")
                }
            })
        }
        val session = service.openGuestSession()
        val book = service.loadBook(session, "MOL00065117")
        assertEquals("Libro", book.title)
        assertEquals("MOLBA", book.actions.single().libraryCode)
        assertEquals(1, methods.count { it.endsWith("A.a20m01.dwr") })
        service.close()
    }

    @Test fun ambiguousResourceWriteConsumesItsCalendarAndNeverRetriesTheMutation() = runTest {
        var writes = 0
        val service = authenticatedService { request, _ ->
            if (request.url.encodedPath.endsWith("A.d197d.dwr")) {
                writes++
                throw HttpRequestTimeoutException(request)
            }
            error("Unexpected mutation")
        }
        val session = service.openSession(UniCredentials("student", "password"))
        val context = service.loadBookingContext(session)
        service.loadResourceSelection(session, context, "study")
        val calendar = service.loadCalendar(session, context, "room-1")
        assertEquals(UniSdkErrorCode.NETWORK_TIMEOUT, assertFailsWith<UniSdkException> {
            service.bookResource(session, calendar, calendar.slots)
        }.errorCode)
        assertEquals(UniSdkErrorCode.LIBRARY_ACTION_INVALID, assertFailsWith<UniSdkArgumentException> {
            service.bookResource(session, calendar, calendar.slots)
        }.errorCode)
        assertEquals(1, writes)
        service.close()
    }

    @Test fun loadingANewCalendarInvalidatesOldSelectionsAndCrossSessionActions() = runTest {
        var writes = 0
        val service = authenticatedService { _, _ -> writes++; JsonPrimitive(1) }
        val session = service.openSession(UniCredentials("student", "password"))
        val context = service.loadBookingContext(session)
        service.loadResourceSelection(session, context, "study")
        val old = service.loadCalendar(session, context, "room-1")
        val current = service.loadCalendar(session, context, "room-1")
        assertFailsWith<UniSdkArgumentException> { service.bookResource(session, old, old.slots) }
        assertFailsWith<UniSdkArgumentException> { service.bookResource(session, current, old.slots) }
        val other = service.openSession(UniCredentials("other", "password"))
        assertFailsWith<UniSdkArgumentException> { service.bookResource(other, current, current.slots) }
        assertEquals(0, writes)
        assertTrue(service.bookResource(session, current, current.slots).confirmed)
        assertEquals(1, writes)
        service.close()
    }

    @Test fun arbitraryBookConfirmationHtmlDoesNotBecomeAConfirmedBooking() = runTest {
        var writes = 0
        val service = authenticatedService { request, _ ->
            when {
                request.url.encodedPath.endsWith("S.d101K.dwr") -> buildJsonObject {
                    put("html", "<p>Conferma richiesta libro</p>")
                    put("data", """{"polobiblio":"MOLBA","tipoMovi":"RPE","inv":"copy  1","idn":12,"nat":"M","flRichiestaAllKit":false}""")
                }
                request.url.encodedPath.endsWith("S.d101.dwr") -> {
                    writes++
                    buildJsonObject { put("data", "<p>Risposta del portale</p>"); put("script", "doNotExecute()"); put("html", JsonNull) }
                }
                else -> error("Unexpected book mutation")
            }
        }
        val session = service.openSession(UniCredentials("student", "password"))
        val action = LibraryBookAction("Richiesta", "MOLBA", "RPE", session,
            listOf(JsonPrimitive("MOLBA"), JsonPrimitive("RPE"), JsonPrimitive("copy  1"), JsonPrimitive(false)))
        val draft = service.prepareBookRequest(session, action)
        val submission = service.confirmBookRequest(session, draft)
        assertTrue(submission.requiresVerification)
        assertEquals("Risposta del portale", submission.description)
        assertFailsWith<UniSdkArgumentException> { service.confirmBookRequest(session, draft) }
        assertEquals(1, writes)
        service.close()
    }

    @Test fun preparationIsLocalAndImmediateBookRequestsAreSentOnlyAfterConfirmation() = runTest {
        var writes = 0
        val service = authenticatedService { request, _ ->
            assertTrue(request.url.encodedPath.endsWith("S.d101K.dwr"))
            writes++
            buildJsonObject { put("data", "<p>Richiesta inviata. Prenotare il ritiro.</p>"); put("html", JsonNull); put("script", "mustNotRun()") }
        }
        val session = service.openSession(UniCredentials("student", "password"))
        val action = LibraryBookAction("Richiesta", "MOLBA", "RPE", session,
            listOf(JsonPrimitive("MOLBA"), JsonPrimitive("RPE"), JsonPrimitive("copy  1"), JsonPrimitive(false)))
        val draft = service.prepareBookRequest(session, action)
        assertEquals(0, writes)
        assertFailsWith<UniSdkArgumentException> { service.confirmBookRequest(session, draft, "Unsupported note") }
        assertEquals(0, writes)
        val submission = service.confirmBookRequest(session, draft)
        assertEquals("Richiesta inviata. Prenotare il ritiro.", submission.description)
        assertTrue(submission.requiresVerification)
        assertFailsWith<UniSdkArgumentException> { service.confirmBookRequest(session, draft) }
        assertEquals(1, writes)
        service.close()
    }

    @Test fun ambiguousImmediateBookRequestsConsumeTheDraftBeforeAnyRetry() = runTest {
        var writes = 0
        val service = authenticatedService { request, _ ->
            assertTrue(request.url.encodedPath.endsWith("S.d101K.dwr"))
            writes++
            throw HttpRequestTimeoutException(request)
        }
        val session = service.openSession(UniCredentials("student", "password"))
        val action = LibraryBookAction("Richiesta", "MOLBA", "RPE", session,
            listOf(JsonPrimitive("MOLBA"), JsonPrimitive("RPE"), JsonPrimitive("copy  1"), JsonPrimitive(false)))
        val draft = service.prepareBookRequest(session, action)
        assertEquals(UniSdkErrorCode.NETWORK_TIMEOUT, assertFailsWith<UniSdkException> { service.confirmBookRequest(session, draft) }.errorCode)
        assertFailsWith<UniSdkArgumentException> { service.confirmBookRequest(session, draft) }
        assertEquals(1, writes)
        service.close()
    }

    /** Synthetic authenticated fixtures derived from the public client; no real account data. */
    private fun authenticatedService(extra: (io.ktor.client.request.HttpRequestData, String) -> JsonElement): SebinaLibraryClient {
        var logged = false
        return SebinaLibraryClient {
            client(MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                val path = request.url.encodedPath
                when {
                    path.endsWith(".do") -> respond(home + "<script>SYPARAM.guest = ${!logged};</script>")
                    path == "/cas/login" && request.method == HttpMethod.Get -> respond("var _flowExecutionId='lt';var _execution='exec';")
                    path == "/cas/login" -> { logged = true; respond("authenticated") }
                    path.endsWith("W.d350.dwr") -> respond(callback(body, dto(dialog)))
                    path.endsWith("A.a190.dwr") -> respond(callback(body, dto(if (body.contains("string:pre")) panel else "<div id='dashboard'>Connected</div>")))
                    path.endsWith("A.d197.dwr") -> respond(callback(body, Json.parseToJsonElement("""[[{"value":"pesche","text":"Pesche"}],[{"value":"room-1","text":"Sala studio"}]]""")))
                    path.endsWith("A.d197b.dwr") -> respond(callback(body, JsonPrimitive(calendar)))
                    else -> respond(callback(body, extra(request, body)))
                }
            })
        }
    }
}
