package com.anto426.unisdk.internal.library

import com.anto426.unisdk.errors.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.LibrarySession
import kotlinx.serialization.json.*

private val HTML_WHITESPACE_REGEX = Regex("\\s+")
private val HTML_ATTR_PATTERN = Regex("([a-zA-Z_:][a-zA-Z0-9_.:-]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?")
private val HTML_ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
private val HTML_NAMED_ENTITIES = mapOf(
    "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ",
    "agrave" to "à", "egrave" to "è", "eacute" to "é", "igrave" to "ì", "ograve" to "ò", "ugrave" to "ù",
)
private val HTML_VOID_TAGS = setOf(
    "input", "br", "hr", "img", "meta", "link", "area", "base", "source", "wbr", "embed", "param", "col",
)
private val HTML_SELF_CLOSING_CONTAINERS = setOf("li", "option", "tr", "td", "th")
private val LIBRARY_TOTAL_REGEX = Regex("\\bdi\\s+([0-9.]+)", RegexOption.IGNORE_CASE)
private val LIBRARY_ZERO_REGEX = Regex("\\b0\\b")
private val LIBRARY_PAGINATION_HINT_REGEX = Regex("page|,\\s*[2-9][0-9]*", RegexOption.IGNORE_CASE)
private val LIBRARY_TABLE_HEADER_REGEX = Regex("prenot|risorsa|prestito|scadenza", RegexOption.IGNORE_CASE)
private val LIBRARY_BOOKING_USER_REGEX = Regex("Dashboard\\.prenotazioni\\.risorse\\(\\s*this\\s*,\\s*([^)]*)\\)")
private val LIBRARY_CALENDAR_DATE_REGEX = Regex("^(?:[0-9]{1,2}/[0-9]{1,2}/[0-9]{4}|[0-9]{4}-[0-9]{2}-[0-9]{2})$")

/** Small commonMain HTML reader for forms, tables and server-generated handlers. No script execution. */
internal class LibraryHtml(source: String) {
    class Element(val tag: String, val attrs: Map<String, String>, val parent: Element?) {
        val children = mutableListOf<Element>()
        private val content = mutableListOf<Any>()
        fun add(child: Element) { children += child; content += child }
        fun add(text: String) { content += text }
        fun text(): String = content.joinToString(" ") { if (it is Element) it.text() else it.toString() }
            .replace(HTML_WHITESPACE_REGEX, " ").trim()
        fun all(): List<Element> = buildList { children.forEach { add(it); addAll(it.all()) } }
        fun attr(name: String): String? = attrs[name]
        fun hasClass(name: String) = attrs["class"].orEmpty().split(HTML_WHITESPACE_REGEX).contains(name)
        fun nearest(vararg tags: String): Element? = if (tag in tags) this else parent?.nearest(*tags)
    }
    val root = Element("root", emptyMap(), null)
    val elements: List<Element> get() = root.all()
    fun id(id: String): Element? = elements.firstOrNull { it.attr("id") == id }
    fun field(name: String): Element? = elements.firstOrNull { it.attr("name") == name || it.attr("id") == name }

    init {
        if (source.length > 2 * 1024 * 1024) invalidLibraryResponse()
        val stack = mutableListOf(root)
        var at = 0
        var count = 0
        while (at < source.length) {
            if (++count > 60000) invalidLibraryResponse()
            val start = source.indexOf('<', at)
            if (start < 0) { stack.last().add(libraryHtmlText(source.substring(at))); break }
            stack.last().add(libraryHtmlText(source.substring(at, start)))
            if (source.startsWith("<!--", start)) {
                at = source.indexOf("-->", start + 4).takeIf { it >= 0 }?.plus(3) ?: source.length
                continue
            }
            var end = start + 1
            var quote: Char? = null
            while (end < source.length) {
                val c = source[end]
                if (quote != null) { if (c == quote) quote = null }
                else if (c == '\'' || c == '"') quote = c
                else if (c == '>') break
                end++
            }
            if (end == source.length) invalidLibraryResponse()
            val raw = source.substring(start + 1, end).trim()
            at = end + 1
            if (raw.startsWith("!") || raw.startsWith("?")) continue
            val closing = raw.startsWith("/")
            val tag = raw.removePrefix("/").takeWhile { it.isLetterOrDigit() || it == '-' }.lowercase()
            if (tag.isBlank()) continue
            if (closing) {
                val index = stack.indexOfLast { it.tag == tag }
                if (index > 0) while (stack.size > index) stack.removeAt(stack.lastIndex)
                continue
            }
            if (tag == "script" || tag == "style") {
                val close = source.indexOf("</$tag", at, ignoreCase = true)
                at = if (close < 0) source.length else source.indexOf('>', close).let { if (it < 0) source.length else it + 1 }
                continue
            }
            if (tag in HTML_SELF_CLOSING_CONTAINERS && stack.last().tag == tag) stack.removeAt(stack.lastIndex)
            val attrs = linkedMapOf<String, String>()
            HTML_ATTR_PATTERN.findAll(raw.substring(tag.length)).forEach {
                val name = it.groupValues[1].lowercase()
                attrs[name] = libraryHtmlText(it.groups[2]?.value ?: it.groups[3]?.value ?: it.groups[4]?.value ?: "")
            }
            val node = Element(tag, attrs, stack.last())
            stack.last().add(node)
            if (tag !in HTML_VOID_TAGS && !raw.endsWith('/')) {
                if (stack.size >= 128) invalidLibraryResponse()
                stack += node
            }
        }
    }
}

internal fun libraryHtmlText(text: String): String = HTML_ENTITY_REGEX.replace(text) {
    val name = it.groupValues[1]
    val point = when {
        name.startsWith("#x", true) -> name.drop(2).toIntOrNull(16)
        name.startsWith("#") -> name.drop(1).toIntOrNull()
        else -> null
    }
    when {
        point != null && point in 0..0x10ffff && point !in 0xd800..0xdfff -> if (point <= 0xffff) point.toChar().toString()
            else { val p = point - 0x10000; "${(0xd800 + (p shr 10)).toChar()}${(0xdc00 + (p and 1023)).toChar()}" }
        else -> HTML_NAMED_ENTITIES[name] ?: it.value
    }
}

internal fun inlineArguments(html: LibraryHtml.Element, function: String, count: Int): List<JsonElement>? {
    val handler = html.attr("onclick") ?: html.attr("onchange") ?: return null
    val match = Regex("(?:^|[^A-Za-z0-9_])${Regex.escape(function)}\\s*\\(").find(handler) ?: return null
    return LibraryDwrReader(handler.substring(match.range.last + 1)).arguments(count)
}

internal fun requireLibraryHtml(dto: JsonObject): LibraryHtml {
    val html = LibraryHtml(dto.string("html"))
    if (html.elements.any { it.tag == "form" && it.attr("action").orEmpty().contains("/cas/login") })
        throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_EXPIRED)
    return html
}

internal fun librarySearch(dto: JsonObject, page: Int): LibrarySearchPage {
    val html = requireLibraryHtml(dto)
    if (html.id("listarisultati") == null) invalidLibraryResponse()
    val docs = html.elements.filter { it.hasClass("documento") && it.attr("data-idopac") != null }
    val books = docs.map { node ->
        val id = node.attr("data-idopac")!!
        val title = node.all().firstOrNull { it.tag == "a" && it.attr("href").orEmpty().contains("/resource/$id") }?.text()
            ?.takeIf { it.isNotBlank() } ?: invalidLibraryResponse()
        LibraryBookSummary(id, title, node.text())
    }
    val totalText = html.id("numdoc")?.text() ?: invalidLibraryResponse()
    val total = LIBRARY_TOTAL_REGEX.find(totalText)?.groupValues?.get(1)?.replace(".", "")?.toIntOrNull()
        ?: if (books.isEmpty() && LIBRARY_ZERO_REGEX.containsMatchIn(totalText)) 0 else invalidLibraryResponse()
    if ((total == 0) != books.isEmpty() || books.map { it.id }.toSet().size != books.size) invalidLibraryResponse()
    return LibrarySearchPage(books, page, total)
}

internal fun libraryBook(dto: JsonObject, id: String, session: LibrarySession): LibraryBook {
    val html = requireLibraryHtml(dto)
    val title = dto["headTitle"]?.textOrNull()?.substringAfter(" | ")?.takeIf { it.isNotBlank() } ?: invalidLibraryResponse()
    val actions = html.elements.mapNotNull { node ->
        val args = inlineArguments(node, "S.d101K", 4) ?: return@mapNotNull null
        if (args.take(3).any { it.textOrNull().isNullOrBlank() } || (args[3] as? JsonPrimitive)?.booleanOrNull == null) invalidLibraryResponse()
        LibraryBookAction(node.text(), args[0].textOrNull()!!, args[1].textOrNull()!!, session, args)
    }
    return LibraryBook(id, title, html.root.text(), actions)
}

internal fun options(element: LibraryHtml.Element?): List<LibraryOption> = element?.all()?.filter { it.tag == "option" }
    ?.filter { !it.attr("value").isNullOrBlank() && !it.attrs.containsKey("disabled") }
    ?.map { LibraryOption(it.attr("value")!!, it.text()) } ?: emptyList()

/** set.select.options creates new Option(option.text, option.value), as observed in 1.02.Verbs.js. */
internal fun jsonLibraryOptions(value: JsonElement): List<LibraryOption> = (value as? JsonArray ?: invalidLibraryResponse()).map { entry ->
    val option = entry as? JsonObject ?: invalidLibraryResponse()
    LibraryOption(option.string("value"), option.string("text"))
}.filter { it.id.isNotBlank() }

private fun reservationRows(html: LibraryHtml, handlerPrefix: String): List<LibraryHtml.Element> {
    // Personal table pagination is not reconstructed yet: never return an incomplete snapshot.
    if (html.elements.any { node ->
        if (node.tag != "a" || !LIBRARY_PAGINATION_HINT_REGEX
                .containsMatchIn(node.attr("onclick").orEmpty())) return@any false
        val args = listOf("Dashboard.panel", "Dashboard.open", "Dashboard.refresh")
            .firstNotNullOfOrNull { inlineArguments(node, it, 2) } ?: return@any false
        val page = (args[1] as? JsonObject)?.get("page") ?: args[1]
        // Named views such as page:'aggiungi' or page:'storico' are navigation, not pagination.
        (page.textOrNull()?.toIntOrNull() ?: 0) > 1
    })
        throw UniSdkException(UniSdkErrorCode.LIBRARY_RESPONSE_INVALID)
    if (handlerPrefix == "Dashboard.situazione.") {
        val movements = html.elements.filter { node -> node.tag == "li" && node.hasClass("movimento") &&
            generateSequence(node.parent) { it.parent }.any { it.hasClass("situazione") } }
        if (movements.isNotEmpty()) return movements
    }
    val tables = html.elements.filter { it.tag == "table" &&
        (it.all().any { n -> n.attr("onclick").orEmpty().contains(handlerPrefix) } ||
            it.all().any { n -> n.tag == "th" && LIBRARY_TABLE_HEADER_REGEX.containsMatchIn(n.text()) }) }
    if (tables.isEmpty()) {
        // Sebina also renders an explicit empty message instead of a table.
        if (html.elements.any { it.hasClass("dataTables_empty") || it.hasClass("dt-empty") }) return emptyList()
        val container = when (handlerPrefix) {
            "Dashboard.situazione." -> "situazione"
            "Dashboard.prenotazioni." -> "prenotazioni"
            else -> invalidLibraryResponse()
        }
        if (html.elements.any { node -> node.tag == "p" && node.hasClass("message") && node.hasClass("empty") &&
            generateSequence(node.parent) { it.parent }.any { it.hasClass(container) } }) return emptyList()
        invalidLibraryResponse()
    }
    return tables.flatMap { it.all().filter { n -> n.tag == "tr" && n.nearest("table") === it && n.children.any { c -> c.tag == "td" } &&
        n.all().none { c -> c.hasClass("dataTables_empty") || c.hasClass("dt-empty") } } }
}

internal fun libraryMovements(dto: JsonObject, session: LibrarySession): List<LibraryBookMovement> {
    val html = requireLibraryHtml(dto)
    return reservationRows(html, "Dashboard.situazione.").map { row ->
        val cancel = row.all().firstNotNullOfOrNull { inlineArguments(it, "Dashboard.situazione.cancella", 3) ?: inlineArguments(it, "A.d191a", 3) }
        val renew = row.all().firstNotNullOfOrNull { inlineArguments(it, "Dashboard.situazione.proroga", 3) ?: inlineArguments(it, "A.d191c", 3) }
        if (cancel != null && renew != null && cancel != renew) invalidLibraryResponse()
        val args = cancel ?: renew ?: emptyList()
        val id = args.firstOrNull()?.textOrNull() ?: row.all().firstOrNull { it.hasClass("id-movimento") }
            ?.all()?.firstOrNull { it.tag == "span" }?.text()?.takeIf { it.isNotBlank() }
        LibraryBookMovement(id, row.text(), cancel != null, renew != null, session, args)
    }
}

private fun bookingType(html: LibraryHtml): LibraryHtml.Element? = html.field("tpRisorsa")
    ?: html.elements.firstOrNull { it.tag == "select" && it.attr("onchange").orEmpty().contains("Dashboard.prenotazioni.risorse(") }

private fun bookingTypes(html: LibraryHtml, type: LibraryHtml.Element): List<LibraryOption> {
    if (type.tag == "select") return options(type)
    if (type.tag != "input" || type.attr("type") != "radio") invalidLibraryResponse()
    return html.elements.filter { it.tag == "input" && it.attr("type") == "radio" &&
        it.attr("name") == type.attr("name") && !it.attrs.containsKey("disabled") }.map { radio ->
        val value = radio.attr("value")?.takeIf { it.isNotBlank() } ?: invalidLibraryResponse()
        val label = radio.nearest("label") ?: radio.attr("id")?.let { id ->
            html.elements.firstOrNull { it.tag == "label" && it.attr("for") == id }
        } ?: invalidLibraryResponse()
        LibraryOption(value, label.text().takeIf { it.isNotBlank() } ?: invalidLibraryResponse())
    }
}

/** Follow only the data arguments of the server's add-booking link; never execute its handler. */
internal fun libraryBookingFormParameters(dto: JsonObject): JsonObject? {
    val html = requireLibraryHtml(dto)
    if (bookingType(html) != null) return null
    for (link in html.elements.filter { node -> node.tag == "a" &&
        generateSequence(node.parent) { it.parent }.any { it.hasClass("aggiungi") } }) {
        for (function in listOf("Dashboard.open", "Dashboard.refresh")) {
            val args = inlineArguments(link, function, 2) ?: continue
            if (args[0] != JsonPrimitive("pre")) continue
            val parameters = args[1] as? JsonObject ?: invalidLibraryResponse()
            return if (function == "Dashboard.refresh") JsonObject(parameters + ("refresh" to JsonPrimitive(true))) else parameters
        }
    }
    throw UniSdkException(UniSdkErrorCode.LIBRARY_SERVICE_UNAVAILABLE)
}

internal fun libraryBookingContext(dto: JsonObject, session: LibrarySession, formDto: JsonObject = dto): LibraryBookingContext {
    val html = requireLibraryHtml(formDto)
    val type = bookingType(html)
        ?: throw UniSdkException(UniSdkErrorCode.LIBRARY_SERVICE_UNAVAILABLE)
    // The first argument is a DOM expression (this), not a data literal. Read the second argument only.
    val user = html.field("idUtente")?.attr("value")?.takeIf { it.isNotBlank() }
        ?: LIBRARY_BOOKING_USER_REGEX.find((type.attr("onchange") ?: type.attr("onclick")).orEmpty())
            ?.groupValues?.get(1)?.let { LibraryDwrReader(it).literal().textOrNull() }
        ?: invalidLibraryResponse()
    val rows = reservationRows(requireLibraryHtml(dto), "Dashboard.prenotazioni.")
    val bookings = rows.map { row ->
        val cancel = row.all().firstNotNullOfOrNull { inlineArguments(it, "Dashboard.prenotazioni.cancella", 1) }
        val id = cancel?.single()?.textOrNull()
            ?: row.all().firstNotNullOfOrNull { inlineArguments(it, "Dashboard.prenotazioni.modificaNota", 2)?.first()?.textOrNull() }
        LibraryResourceBooking(id, row.text(), cancel != null, session)
    }
    return LibraryBookingContext(bookingTypes(html, type), bookings, session, user)
}

internal fun libraryCalendar(source: String, session: LibrarySession, user: String, resource: String): LibraryCalendar {
    val html = LibraryHtml(source)
    if (html.elements.any { it.tag == "form" && it.attr("action").orEmpty().contains("/cas/login") })
        throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_EXPIRED)
    val token = Any()
    // Sebina writes the date only in the first row of each day; later time bands
    // have an empty first cell rather than a rowspan. Keep that date in each slot.
    val rowDescriptions = mutableMapOf<LibraryHtml.Element, String>()
    val tableDates = mutableMapOf<LibraryHtml.Element, String>()
    for (row in html.elements.filter { it.tag == "tr" }) {
        val table = row.nearest("table") ?: continue
        val first = row.children.firstOrNull { it.tag == "td" || it.tag == "th" } ?: continue
        val text = first.text()
        when {
            LIBRARY_CALENDAR_DATE_REGEX.matches(text) -> tableDates[table] = text
            text.isNotBlank() -> tableDates.remove(table)
        }
        rowDescriptions[row] = if (text.isBlank() && tableDates[table] != null)
            "${tableDates.getValue(table)} ${row.text()}" else row.text()
    }
    val selects = html.elements.filter { it.tag == "select" && it.attr("data-id") != null }
    val slots = selects.flatMap { select ->
        val field = select.attr("data-id")!!.takeIf { it.isNotBlank() } ?: invalidLibraryResponse()
        val row = select.nearest("tr", "li") ?: select.parent ?: select
        val device = row.all().firstOrNull { it.tag == "input" && it.attr("data-id1") == field && it.attr("type") == "text" }
            ?.attr("data-id1")
        if (select.attrs.containsKey("disabled")) emptyList() else options(select)
            .filter { it.id != "-1" && it.label.isNotBlank() }.map { option ->
            LibrarySlot(option.label, rowDescriptions[row] ?: row.text(), device != null, field, option.id, device, token)
        }
    }
    if (selects.isEmpty() && html.elements.none { it.attr("id") == "calendario" || it.hasClass("calendario") || it.hasClass("dataTables_empty") })
        invalidLibraryResponse()
    return LibraryCalendar(resource, html.root.text(), slots, session, user, token)
}
