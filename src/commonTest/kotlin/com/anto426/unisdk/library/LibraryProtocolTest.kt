package com.anto426.unisdk.library

import com.anto426.unisdk.errors.*
import com.anto426.unisdk.internal.library.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.LibrarySession
import kotlinx.serialization.json.*
import kotlin.test.*

class LibraryProtocolTest {
    @Test fun actualSearchIncludesReferencesHtmlAndTheTotalBeyondThePageSize() {
        val response = LibraryDwrReader(RealLibraryFixtures.search).response("0").dto()
        val page = librarySearch(response, 1)
        assertEquals(661, page.total)
        assertEquals(10, page.books.size)
        assertEquals("MOL00065117", page.books.first().id)
        assertEquals("Informatica : arte e mestiere", page.books.first().title)
    }

    @Test fun actualBookPreservesTheOpaqueCopyReferenceIncludingSpaces() {
        val session = LibrarySession()
        val book = libraryBook(LibraryDwrReader(RealLibraryFixtures.book).response("1").dto(), "MOL00065117", session)
        assertEquals("Informatica : arte e mestiere", book.title)
        val action = book.actions.single()
        assertEquals("MOLBA", action.libraryCode)
        assertEquals("RPE", action.movementType)
        assertEquals("BAD1      1225 @ PE SL004 CERIS", action.arguments[2].textOrNull())
        assertSame(session, action.owner)
    }

    @Test fun actualGuestResponseIsSessionExpiryRatherThanEmptyBookings() {
        val response = LibraryDwrReader(RealLibraryFixtures.guest).response("4")
        assertEquals(UniSdkErrorCode.LIBRARY_SESSION_EXPIRED, assertFailsWith<UniSdkException> { response.dto() }.errorCode)
    }

    @Test fun decoderRejectsExecutableCodeCyclesAndWrongCallbacks() {
        listOf(
            "dwr.engine._remoteHandleCallback('0','0',function(){return true;});",
            "dwr.engine._remoteHandleCallback('0','0',new Date(0));",
            "var s0={};s0.x=s0;dwr.engine._remoteHandleCallback('0','0',s0);",
            "dwr.engine._remoteHandleCallback('other','0',true);",
            "dwr.engine._remoteHandleCallback('0','0',true);runSomething();",
            "dwr.engine._remoteHandleCallback('0','0',true);dwr.engine._remoteHandleCallback('0','0',false);",
        ).forEach { assertFailsWith<UniSdkException> { LibraryDwrReader(it).response("0") } }
    }

    @Test fun serializationEscapesNewlinesAndUsesDwrReferencesForSlotMaps() {
        val body = libraryDwrBody("A", "d197d", listOf(JsonPrimitive("user"), JsonPrimitive("resource"),
            buildJsonObject { put("day:1", "slot\n&other=value") }, JsonObject(emptyMap()), JsonPrimitive("nota à +")), 3, "script/0")
        assertTrue(body.contains("c0-param2=Object_Object:{day%3A1:reference:c0-e1}"))
        assertTrue(body.contains("c0-e1=string:slot%0A%26other%3Dvalue"))
        assertFalse(body.contains("\n&other="))
        assertTrue(body.contains("batchId=3"))
    }

    @Test fun resourceOptionsUseTheValueTextObjectsReadByTheOfficialClient() {
        val result = jsonLibraryOptions(Json.parseToJsonElement("""[{"value":"sale","text":"Sale studio"}]"""))
        assertEquals(listOf(LibraryOption("sale", "Sale studio")), result)
        assertFailsWith<UniSdkException> { jsonLibraryOptions(Json.parseToJsonElement("""[["sale","Sale studio"]]""")) }
    }

    // The authenticated HTML below is a contract fixture derived from Dashboard.js, not a live account capture.
    @Test fun calendarReadsOnlyOfferedSlotsAndKeepsFieldsBoundToOneCalendar() {
        val session = LibrarySession()
        val calendar = libraryCalendar("""<div id="calendario"><table><tr><td>2026-10-19</td><td>
            <select data-id="day-19"><option value="">Scegli</option><option value="slot-9">09:00–13:00</option>
            <option disabled value="full">Completo</option></select></td></tr></table></div>""", session, "user", "resource")
        assertEquals(1, calendar.slots.size)
        assertEquals("day-19", calendar.slots.single().field)
        assertEquals("slot-9", calendar.slots.single().value)
        assertTrue(calendar.slots.single().description.contains("2026-10-19"))
        assertSame(calendar.token, calendar.slots.single().calendar)
        assertFailsWith<UniSdkException> { libraryCalendar("<html>unknown response</html>", session, "user", "resource") }
    }

    @Test fun resourceContextExtractsIdentityAndCancellationWithoutAssumingEveryRowIsCancelable() {
        val session = LibrarySession()
        val dto = buildJsonObject { put("html", """<div id="dashboard"><select id="tpRisorsa" onchange="Dashboard.prenotazioni.risorse(this, 'student-1')">
            <option value="study">Sala studio</option><option value="pickup">Ritiro libri</option></select>
            <table><tr><th>Risorsa</th><th>Data</th></tr><tr><td>Sala Pesche</td><td>19/10/2026</td>
            <td><a onclick="Dashboard.prenotazioni.cancella('booking-1')">Annulla</a></td></tr></table></div>""") }
        val context = libraryBookingContext(dto, session)
        assertEquals("student-1", context.userId)
        assertEquals(2, context.types.size)
        assertEquals("booking-1", context.bookings.single().id)
        assertTrue(context.bookings.single().canCancel)
    }

    @Test fun liveCalendarPlaceholdersAreExcludedAndAfternoonBandsKeepTheirDate() {
        // Structure verified on the authenticated Pesche consultation calendar.
        val calendar = libraryCalendar("""<div id="calendario"><table>
            <tr><th>Data</th><th>Fascia</th><th>Posti</th><th>Disponibili</th><th>N.Posti</th></tr>
            <tr><td>19/10/2026</td><td>08:30 - 13:00</td><td>8</td><td>8</td><td>
              <select data-id="0"><option value="-1">&nbsp;</option><option value="1">1</option></select></td></tr>
            <tr><td></td><td>14:00 - 17:00</td><td>8</td><td>8</td><td>
              <select data-id="1"><option value="-1">&nbsp;</option><option value="1">1</option></select></td></tr>
            <tr><td>20/10/2026</td><td>08:30 - 13:00</td><td>8</td><td>8</td><td>
              <select data-id="2"><option value="-1">&nbsp;</option><option value="1">1</option></select></td></tr>
            </table><table><tr><td></td><td>14:00 - 17:00</td><td>
              <select data-id="3"><option value="1">1</option></select></td></tr></table></div>""",
            LibrarySession(), "user", "resource")
        assertEquals(listOf("0", "1", "2", "3"), calendar.slots.map { it.field })
        assertTrue(calendar.slots.all { it.value == "1" && it.label == "1" })
        assertTrue(calendar.slots[1].description.startsWith("19/10/2026 14:00"))
        assertTrue(calendar.slots[2].description.startsWith("20/10/2026"))
        assertFalse(calendar.slots[3].description.contains("20/10/2026"))
    }

    @Test fun unknownListsFailInsteadOfErasingCachedBookings() {
        assertFailsWith<UniSdkException> {
            libraryMovements(buildJsonObject { put("html", "<div id='dashboard'>Unexpected maintenance page</div>") }, LibrarySession())
        }
        val empty = libraryMovements(buildJsonObject { put("html", "<table><tr><td class='dataTables_empty'>Nessun movimento</td></tr></table>") }, LibrarySession())
        assertTrue(empty.isEmpty())
    }

    @Test fun liveMovementListsReadCancelableAndReadOnlyEntriesWithinThePersonalPanel() {
        val movements = libraryMovements(buildJsonObject { put("html", """<div class="situazione"><h2>In corso</h2>
            <detail class="sezione daritirare"><summary>Documenti richiesti disponibili</summary><ul class="dashboard-list">
            <li class="biblioteca">Biblioteca Pesche</li><li class="movimento"><h3>Libro richiesto</h3>
            <aside><p class="codice-movimento">Richiesta di prestito</p><p class="stato">Da ritirare entro il <span>22/10/2026</span></p>
            <a class="aside-btn cancella" onclick="Dashboard.situazione.cancella('movement-1','MOLBA','RPE');return false;">Cancella</a>
            <p class="id-movimento">Id. Movimento <span>movement-1</span></p></aside></li>
            <li class="movimento"><h3>Libro in consultazione</h3><p class="id-movimento">Id. Movimento <span>movement-2</span></p></li>
            </ul></detail></div><ul><li class="movimento">Fuori dal pannello</li></ul>""") }, LibrarySession())
        assertEquals(listOf("movement-1", "movement-2"), movements.map { it.id })
        assertTrue(movements.first().canCancel)
        assertFalse(movements.last().canCancel)
        assertFalse(movements.any { it.canRenew })
        assertEquals(listOf("movement-1", "MOLBA", "RPE"), movements.first().arguments.map { it.textOrNull() })
        assertTrue(movements.first().description.contains("22/10/2026"))
    }

    @Test fun explicitEmptyMessagesAreScopedToTheRequestedPersonalList() {
        val session = LibrarySession()
        fun dto(html: String) = buildJsonObject { put("html", html) }
        val message = "<p class='message empty'>Nessun prestito presente</p>"
        assertTrue(libraryMovements(dto("<section><div class='situazione'>$message</div></section>"), session).isEmpty())
        for (html in listOf(message, "<div class='prenotazioni'>$message</div>", "<div class='situazione'><p class='message'>Errore</p></div>")) {
            assertFailsWith<UniSdkException> { libraryMovements(dto(html), session) }
        }
        val form = dto("""<select name="tpRisorsa" onchange="Dashboard.prenotazioni.risorse(this,'student-1')"><option value="study">Sala</option></select>""")
        val context = libraryBookingContext(dto("<div class='prenotazioni'><p class='message empty'>Nessuna prenotazione in corso</p></div>"), session, form)
        assertTrue(context.bookings.isEmpty())
        assertEquals("student-1", context.userId)
        assertEquals("study", context.types.single().id)
    }

    @Test fun bookingFormUsesOnlyTheServerProvidedAddActionData() {
        fun dto(html: String) = buildJsonObject { put("html", html) }
        for (function in listOf("Dashboard.open", "Dashboard.refresh")) {
            val result = libraryBookingFormParameters(dto("""<li class="aggiungi"><a onclick="$function('pre', {mode:'new'}); return false;">Nuova prenotazione</a></li>"""))!!
            assertEquals(JsonPrimitive("new"), result["mode"])
            assertEquals(function == "Dashboard.refresh", result["refresh"] == JsonPrimitive(true))
        }
        for (html in listOf(
            """<a onclick="Dashboard.open('pre',{mode:'new'})">Nuova</a>""",
            """<li class="aggiungi"><a onclick="Dashboard.open('sit',{mode:'new'})">Nuova</a></li>""",
            """<li class="aggiungi"><a onclick="Dashboard.open('pre',runSomething())">Nuova</a></li>""",
        )) assertFailsWith<UniSdkException> { libraryBookingFormParameters(dto(html)) }
    }

    @Test fun resourceTypesReadLabeledRadioInputsAndLiteralIdentityFromClickHandlers() {
        val dto = buildJsonObject { put("html", "<div class='prenotazioni'><p class='message empty'>Nessuna prenotazione</p></div>") }
        val form = buildJsonObject { put("html", """<div class="prenotazioni-aggiungi"><form>
            <label><input type="radio" name="tpRisorsa" value="study" onclick="Dashboard.prenotazioni.risorse(this,123)">Sale studio</label>
            <input type="radio" name="tpRisorsa" value="pickup" id="pickup" onclick="Dashboard.prenotazioni.risorse(this,123)"><label for="pickup">Ritiro documenti</label>
            <label><input disabled type="radio" name="tpRisorsa" value="disabled">Non disponibile</label>
            </form></div>""") }
        val context = libraryBookingContext(dto, LibrarySession(), form)
        assertEquals("123", context.userId)
        assertEquals(listOf(LibraryOption("study", "Sale studio"), LibraryOption("pickup", "Ritiro documenti")), context.types)
        assertNull(libraryBookingFormParameters(form))
    }

    @Test fun namedDashboardPagesDoNotMasqueradeAsRecordPagination() {
        val session = LibrarySession()
        fun dto(page: String) = buildJsonObject { put("html", """<aside><a onclick="Dashboard.open('sit',{page:$page})">Vista</a></aside>
            <div class="situazione"><p class="message empty">Nessun prestito presente</p></div>""") }
        for (page in listOf("'storico'", "'statistiche'", "'aggiungi'", "1")) {
            assertTrue(libraryMovements(dto(page), session).isEmpty())
        }
        for (page in listOf("2", "'12'", "getPage()")) {
            assertFailsWith<UniSdkException> { libraryMovements(dto(page), session) }
        }
    }

    @Test fun htmlAttributesKeepQuotedDelimitersAndDecodeEntityValues() {
        val html = LibraryHtml("""<input value="a &amp; b > c" name="service"><script>doNotRun()</script><p>Città &#x1F4DA;</p>""")
        assertEquals("a & b > c", html.field("service")?.attr("value"))
        assertFalse(html.root.text().contains("doNotRun"))
        assertTrue(html.root.text().contains("📚"))
    }
}
