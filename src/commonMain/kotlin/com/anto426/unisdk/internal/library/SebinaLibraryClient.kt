package com.anto426.unisdk.internal.library

import com.anto426.unisdk.UniEndpoints
import com.anto426.unisdk.api.LibraryApi
import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.errors.sdkCall
import com.anto426.unisdk.model.LibraryBook
import com.anto426.unisdk.model.LibraryBookAction
import com.anto426.unisdk.model.LibraryBookMovement
import com.anto426.unisdk.model.LibraryBookRequestDraft
import com.anto426.unisdk.model.LibraryBookSubmission
import com.anto426.unisdk.model.LibraryBookingContext
import com.anto426.unisdk.model.LibraryBookingResult
import com.anto426.unisdk.model.LibraryCalendar
import com.anto426.unisdk.model.LibraryOption
import com.anto426.unisdk.model.LibraryResourceBooking
import com.anto426.unisdk.model.LibraryResourceSelection
import com.anto426.unisdk.model.LibrarySearchPage
import com.anto426.unisdk.model.LibrarySlot
import com.anto426.unisdk.session.LibrarySession
import com.anto426.unisdk.session.UniCredentials
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.takeFrom
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.random.Random

/**
 * Sebina adapter implementing [LibraryApi]. A fresh HTTP client (and cookie jar) is owned by each session.
 * [clientFactory] must return a NEW client with redirects disabled; the SDK closes it.
 * No background retries, persistence, JavaScript evaluation or logging of portal bodies.
 */
internal class SebinaLibraryClient(
    libraryBase: String = UniEndpoints.DEFAULT_LIBRARY_BASE,
    private val loginTimeoutMillis: Long = UniEndpoints.DEFAULT_LIBRARY_LOGIN_TIMEOUT_MILLIS,
    private val clientFactory: () -> HttpClient = ::createLibraryHttpClient,
) : LibraryApi {
    private val originBase: String = libraryBase.trimEnd('/')
    private val originUrl: Url = Url(originBase)
    private class Connection(val client: HttpClient) {
        val lock = Mutex()
        var closed = false
        var authenticated = false
        val resourceIds = mutableSetOf<String>()
        val resourceOwnerIds = mutableSetOf<String>()
        var currentCalendar: Any? = null
        lateinit var context: JsonObject
        var batch = 0
        val scriptId = Random.nextLong().toString(16).replace("-", "") + "/0"
        fun close() {
            closed = true
            client.close()
        }
    }

    private val lock = Mutex()
    private val sessions = mutableMapOf<LibrarySession, Connection>()
    private var closed = false

    override suspend fun openGuestSession(): LibrarySession = sdkCall { open(null) }

    override suspend fun openSession(credentials: UniCredentials): LibrarySession = sdkCall {
        require(credentials.username.isNotBlank()) { UniSdkErrorCode.USERNAME_MISSING.value }
        require(credentials.password.isNotBlank()) { UniSdkErrorCode.PASSWORD_MISSING.value }
        open(credentials)
    }

    private suspend fun open(credentials: UniCredentials?): LibrarySession {
        lock.withLock { if (closed) throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_INVALID) }
        val connection = Connection(clientFactory())
        try {
            val landing = connection.request("$originBase/SebinaOpac/.do?sysb=universita")
            connection.context = extractContext(landing)
            if (credentials != null) connection.login(landing, credentials)
            val session = LibrarySession()
            lock.withLock {
                if (closed) throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_INVALID)
                sessions[session] = connection
            }
            return session
        } catch (error: Throwable) {
            connection.close()
            throw error
        }
    }

    private suspend fun Connection.login(landing: String, credentials: UniCredentials) {
        val dialog = rpc("W", "d350").dto(allowLoginForm = true)
        val html = LibraryHtml(dialog.string("html"))
        val form = html.elements.singleOrNull { it.tag == "form" && it.attr("action").orEmpty().contains("/cas/login") }
            ?: throw UniSdkException(UniSdkErrorCode.LIBRARY_LOGIN_UNVERIFIED)
        val action = trustedUrl(form.attr("action") ?: invalidLibraryResponse())
        val fields = form.all().filter { it.tag == "input" && it.attr("type") == "hidden" }
            .associate { (it.attr("name") ?: invalidLibraryResponse()) to it.attr("value").orEmpty() }.toMutableMap()
        val ticketValue = URL_TICKET_REGEX.find(landing)
            ?.groupValues?.get(1)?.let { LibraryDwrReader(it).literal().textOrNull() }
            ?: throw UniSdkException(UniSdkErrorCode.LIBRARY_LOGIN_UNVERIFIED)
        val ticket = request(trustedUrl(ticketValue))
        fun token(name: String): String =
            Regex("\\b${Regex.escape(name)}\\s*=\\s*('(?:\\\\.|[^'\\\\])*'|\"(?:\\\\.|[^\"\\\\])*\")")
                .find(ticket)?.groupValues?.get(1)?.let { LibraryDwrReader(it).literal().textOrNull() }
                ?.takeIf { it.isNotBlank() }
                ?: throw UniSdkException(UniSdkErrorCode.LIBRARY_LOGIN_UNVERIFIED)
        fields["lt"] = token("_flowExecutionId")
        fields["execution"] = token("_execution")
        val serviceUrl = trustedUrl(fields["service"] ?: invalidLibraryResponse())
        val errorUrl = trustedUrl(fields["error-service"] ?: invalidLibraryResponse())
        // Match AUTENTICAZIONE.login without requesting a persistent login cookie.
        if (html.field("ricordami") != null) {
            fields["service"] = URLBuilder(Url(serviceUrl)).apply {
                parameters["ricordami"] = "false"
            }.buildString()
        }
        if (form.attr("name") == "myLoginFormDialog") {
            fields["error-service"] = URLBuilder(Url(errorUrl)).apply {
                parameters["d"] = "350"
            }.buildString()
        }
        fields["username"] = credentials.username
        fields["password"] = credentials.password
        request(
            url = action,
            body = fields.entries.joinToString("&") { (key, value) ->
                "${key.encodeURLParameter()}=${value.encodeURLParameter()}"
            },
            type = ContentType.Application.FormUrlEncoded,
            loginTimeout = true,
        )
        val fresh = request("$originBase/SebinaOpac/.do?sysb=universita")
        context = extractContext(fresh)
        if (!SYPARAM_GUEST_FALSE_REGEX.containsMatchIn(fresh)) {
            throw UniSdkException(UniSdkErrorCode.LIBRARY_LOGIN_UNVERIFIED)
        }
        // A 200 response or a CAS cookie alone cannot prove authentication.
        rpc("A", "a190", listOf(JsonPrimitive("sit"), JsonObject(emptyMap()))).dto()
        authenticated = true
    }

    override suspend fun searchBooks(session: LibrarySession, query: String, page: Int): LibrarySearchPage =
        withConnection(session) {
            require(query.isNotBlank() && query.length <= 1000 && page in 1..10000) {
                UniSdkErrorCode.INVALID_ARGUMENT.value
            }
            var response = rpc(
                "A",
                "a10m08",
                listOf(JsonPrimitive("catalogo"), JsonPrimitive("0"), JsonPrimitive(query)),
            ).dto()
            if (page > 1) response = rpc("A", "a10m01", listOf(JsonPrimitive(page))).dto()
            librarySearch(response, page)
        }

    override suspend fun loadBook(session: LibrarySession, id: String): LibraryBook = withConnection(session) {
        require(id.matches(LIBRARY_BOOK_ID_REGEX)) { UniSdkErrorCode.INVALID_ARGUMENT.value }
        val dto = rpc("A", "a20m23", listOf(JsonPrimitive(id))).dto()
        val allLocations = requireLibraryHtml(dto).elements.firstNotNullOfOrNull { node ->
            inlineArguments(node, "scheda.localizzazioni.select", 2)?.takeIf { it[1] == JsonPrimitive("*") }
        }
        val complete = if (allLocations == null) dto else {
            val locations = rpc("A", "a20m01", listOf(allLocations[0], JsonPrimitive("tabloca"), allLocations[1])).dto()
            requireLibraryHtml(locations)
            JsonObject(dto + ("html" to JsonPrimitive(locations.string("html"))))
        }
        libraryBook(complete, id, session)
    }

    override suspend fun prepareBookRequest(
        session: LibrarySession,
        action: LibraryBookAction,
    ): LibraryBookRequestDraft = withConnection(session, true) {
        owned(action.owner, session)
        LibraryBookRequestDraft("${action.label} (${action.libraryCode})", session, action)
    }

    override suspend fun confirmBookRequest(
        session: LibrarySession,
        draft: LibraryBookRequestDraft,
        note: String,
    ): LibraryBookSubmission = withConnection(session, true) {
        owned(draft.owner, session)
        require(!draft.submitted && note.isEmpty()) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
        draft.submitted = true
        val initial = rpc("S", "d101K", draft.action.arguments).dto()
        val dto = if (!initial["html"]?.textOrNull().isNullOrBlank() && initial["data"]?.textOrNull() != null) {
            val config = initial["data"]?.textOrNull()?.let { Json.parseToJsonElement(it) as? JsonObject }
                ?: invalidLibraryResponse()
            listOf("polobiblio", "tipoMovi", "inv", "idn", "nat", "flRichiestaAllKit").forEach {
                if (it !in config || config[it] == JsonNull) invalidLibraryResponse()
            }
            if (config["consultazionemail"] != null || config["tipoMoviOri"] == JsonPrimitive("RPIA")) {
                throw UniSdkException(UniSdkErrorCode.LIBRARY_SERVICE_UNAVAILABLE)
            }
            rpc(
                "S",
                "d101",
                listOf(
                    config.getValue("polobiblio"),
                    config.getValue("tipoMovi"),
                    config.getValue("inv"),
                    config.getValue("idn"),
                    config.getValue("nat"),
                    JsonPrimitive(true),
                    JsonPrimitive(""),
                    config.getValue("flRichiestaAllKit"),
                ),
            ).dto()
        } else {
            initial
        }
        val description = dto["data"]?.textOrNull()?.let { LibraryHtml(it).root.text() }
            ?: dto["html"]?.textOrNull()?.let { LibraryHtml(it).root.text() } ?: invalidLibraryResponse()
        LibraryBookSubmission(description)
    }

    override suspend fun loadBookMovements(session: LibrarySession): List<LibraryBookMovement> =
        withConnection(session, true) {
            libraryMovements(rpc("A", "a190", listOf(JsonPrimitive("sit"), JsonObject(emptyMap()))).dto(), session)
        }

    override suspend fun cancelBookRequest(session: LibrarySession, movement: LibraryBookMovement): Unit =
        withConnection(session, true) {
            owned(movement.owner, session)
            require(movement.canCancel && movement.arguments.size == 3) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
            requireTrue(rpc("A", "d191a", movement.arguments))
        }

    override suspend fun renewBookLoan(session: LibrarySession, movement: LibraryBookMovement): String =
        withConnection(session, true) {
            owned(movement.owner, session)
            require(movement.canRenew && movement.arguments.size == 3) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
            val reply = rpc("A", "d191c", movement.arguments) as? JsonArray ?: invalidLibraryResponse()
            if (reply.size < 2 || reply[1].textOrNull() != "bnu.0") {
                throw UniSdkException(UniSdkErrorCode.LIBRARY_BOOKING_UNVERIFIED)
            }
            reply[0].textOrNull().orEmpty()
        }

    override suspend fun loadBookingContext(session: LibrarySession): LibraryBookingContext =
        withConnection(session, true) {
            val snapshot = rpc("A", "a190", listOf(JsonPrimitive("pre"), JsonObject(emptyMap()))).dto()
            val parameters = libraryBookingFormParameters(snapshot)
            val form = if (parameters == null) snapshot else rpc("A", "a190", listOf(JsonPrimitive("pre"), parameters)).dto()
            libraryBookingContext(snapshot, session, form)
        }

    override suspend fun loadResourceSelection(
        session: LibrarySession,
        context: LibraryBookingContext,
        typeId: String,
    ): LibraryResourceSelection = withConnection(session, true) {
        owned(context.owner, session)
        require(context.types.any { it.id == typeId }) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
        val result = rpc("A", "d197", listOf(JsonPrimitive(typeId), JsonPrimitive(context.userId))) as? JsonArray
            ?: invalidLibraryResponse()
        if (result.size != 2) invalidLibraryResponse()
        LibraryResourceSelection(jsonLibraryOptions(result[0]), jsonLibraryOptions(result[1])).also { selection ->
            resourceOwnerIds += selection.owners.map { it.id }
            resourceIds += selection.resources.map { it.id }
        }
    }

    override suspend fun loadResourcesForOwner(session: LibrarySession, ownerId: String): List<LibraryOption> =
        withConnection(session, true) {
            require(ownerId in resourceOwnerIds) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
            jsonLibraryOptions(rpc("A", "d197a", listOf(JsonPrimitive(ownerId)))).also {
                resourceIds += it.map { option -> option.id }
            }
        }

    override suspend fun loadCalendar(
        session: LibrarySession,
        context: LibraryBookingContext,
        resourceId: String,
        fromDate: LocalDate?,
        toDate: LocalDate?,
    ): LibraryCalendar = withConnection(session, true) {
        owned(context.owner, session)
        require(resourceId in resourceIds && (fromDate == null || toDate == null || fromDate <= toDate)) {
            UniSdkErrorCode.LIBRARY_ACTION_INVALID.value
        }
        val html = rpc(
            "A",
            "d197b",
            listOf(
                JsonPrimitive(resourceId),
                JsonPrimitive(context.userId),
                JsonPrimitive(fromDate?.toString().orEmpty()),
                JsonPrimitive(toDate?.toString().orEmpty()),
            ),
        ).textOrNull() ?: invalidLibraryResponse()
        libraryCalendar(html, session, context.userId, resourceId).also { currentCalendar = it.token }
    }

    override suspend fun loadCalendarPage(
        session: LibrarySession,
        calendar: LibraryCalendar,
        page: Int,
    ): LibraryCalendar = withConnection(session, true) {
        owned(calendar.owner, session)
        require(!calendar.submitted && calendar.token === currentCalendar && page in 1..1000) {
            UniSdkErrorCode.LIBRARY_ACTION_INVALID.value
        }
        calendar.submitted = true
        currentCalendar = null
        val html = rpc(
            "A",
            "d197c",
            listOf(
                JsonPrimitive(calendar.resourceId),
                JsonPrimitive(calendar.userId),
                JsonPrimitive(page),
                JsonObject(emptyMap()),
                JsonObject(emptyMap()),
            ),
        ).textOrNull() ?: invalidLibraryResponse()
        libraryCalendar(html, session, calendar.userId, calendar.resourceId).also { currentCalendar = it.token }
    }

    override suspend fun bookResource(
        session: LibrarySession,
        calendar: LibraryCalendar,
        slots: List<LibrarySlot>,
        note: String,
        deviceAddresses: Map<LibrarySlot, String>,
    ): LibraryBookingResult = withConnection(session, true) {
        owned(calendar.owner, session)
        require(
            !calendar.submitted && calendar.token === currentCalendar && slots.isNotEmpty() &&
                slots.all { it.calendar === calendar.token && it in calendar.slots } &&
                slots.map { it.field }.toSet().size == slots.size && note.length <= 3000 &&
                deviceAddresses.keys.all { it in slots },
        ) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
        val fields = JsonObject(slots.associate { it.field to JsonPrimitive(it.value) })
        val deviceFields = linkedMapOf<String, JsonElement>()
        slots.filter { it.requiresDeviceAddress }.forEach {
            val value = deviceAddresses[it]?.takeIf { address -> address.isNotBlank() && address.length <= 100 }
                ?: throw UniSdkArgumentException(UniSdkErrorCode.LIBRARY_ACTION_INVALID)
            deviceFields[it.deviceField ?: invalidLibraryResponse()] = JsonPrimitive(value)
        }
        calendar.submitted = true
        currentCalendar = null
        val reply = rpc(
            "A",
            "d197d",
            listOf(
                JsonPrimitive(calendar.userId),
                JsonPrimitive(calendar.resourceId),
                fields,
                JsonObject(deviceFields),
                JsonPrimitive(note),
            ),
        )
        val code = (reply as? JsonPrimitive)?.intOrNull ?: invalidLibraryResponse()
        LibraryBookingResult(code == 1, code)
    }

    override suspend fun cancelResourceBooking(
        session: LibrarySession,
        booking: LibraryResourceBooking,
    ): Unit = withConnection(session, true) {
        owned(booking.owner, session)
        require(booking.canCancel && !booking.id.isNullOrBlank()) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
        requireTrue(rpc("A", "d197e", listOf(JsonPrimitive(booking.id))))
    }

    override suspend fun closeSession(session: LibrarySession): Unit = sdkCall {
        val connection = lock.withLock { sessions.remove(session) }
            ?: throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_INVALID)
        connection.lock.withLock { connection.close() }
    }

    internal suspend fun close(): Unit = sdkCall {
        val connections = lock.withLock { closed = true; sessions.values.toList().also { sessions.clear() } }
        connections.forEach { connection -> connection.lock.withLock { connection.close() } }
    }

    private suspend fun <T> withConnection(
        session: LibrarySession,
        auth: Boolean = false,
        block: suspend Connection.() -> T,
    ): T = sdkCall {
        val connection = lock.withLock { sessions[session] }
            ?: throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_INVALID)
        connection.lock.withLock {
            if (connection.closed) throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_INVALID)
            if (auth && !connection.authenticated) throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_EXPIRED)
            try {
                connection.block()
            } catch (error: UniSdkException) {
                if (error.errorCode == UniSdkErrorCode.LIBRARY_SESSION_EXPIRED) connection.authenticated = false
                throw error
            }
        }
    }

    private suspend fun Connection.rpc(
        service: String,
        method: String,
        args: List<JsonElement> = emptyList(),
    ): JsonElement {
        val batchId = batch++
        val reply = request(
            "$originBase/SebinaOpac/dwr/call/plaincall/$service.$method.dwr",
            libraryDwrBody(service, method, args, batchId, scriptId),
            ContentType.Text.Plain,
            context.toString(),
        )
        val result = LibraryDwrReader(reply).response(batchId.toString())
        if (result is JsonObject) result.dto(allowLoginForm = service == "W" && method == "d350")
        return result
    }

    private suspend fun Connection.request(
        url: String,
        body: String? = null,
        type: ContentType = ContentType.Text.Plain,
        jglo: String? = null,
        loginTimeout: Boolean = false,
    ): String {
        var next = trustedUrl(url)
        var post = body != null
        repeat(9) {
            var result: String? = null
            client.prepareRequest(next) {
                method = if (post) HttpMethod.Post else HttpMethod.Get
                header(HttpHeaders.Origin, originBase)
                header(HttpHeaders.Referrer, "$originBase/SebinaOpac/.do?sysb=universita")
                if (jglo != null) header("jglo", jglo)
                if (post && loginTimeout) {
                    timeout {
                        requestTimeoutMillis = loginTimeoutMillis
                        socketTimeoutMillis = loginTimeoutMillis
                    }
                }
                if (post) {
                    contentType(type)
                    setBody(body!!)
                }
            }.execute { response ->
                trustedUrl(response.call.request.url.toString())
                if (response.status.value in listOf(301, 302, 303, 307, 308)) {
                    val location = response.headers[HttpHeaders.Location] ?: invalidLibraryResponse()
                    next = trustedUrl(
                        URLBuilder(Url(next)).apply {
                            val target = location.trim()
                            if (target.isNotEmpty() && !target.startsWith("#")) encodedParameters.clear()
                            takeFrom(target)
                        }.buildString(),
                    )
                    if (post && response.status.value in listOf(307, 308)) {
                        throw UniSdkException(UniSdkErrorCode.LIBRARY_REQUEST_FAILED)
                    }
                    post = false
                } else {
                    if (response.status.value !in 200..299) {
                        throw UniSdkException(UniSdkErrorCode.LIBRARY_REQUEST_FAILED, httpStatus = response.status.value)
                    }
                    if ((response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0) > 2 * 1024 * 1024) {
                        invalidLibraryResponse()
                    }
                    val bytes = response.bodyAsChannel().readBuffer((2 * 1024 * 1024 + 1).toLong()).readByteArray()
                    if (bytes.size > 2 * 1024 * 1024) invalidLibraryResponse()
                    result = bytes.decodeToString()
                }
            }
            result?.let { return it }
        }
        throw UniSdkException(UniSdkErrorCode.LIBRARY_REQUEST_FAILED)
    }

    private fun owned(owner: LibrarySession, expected: LibrarySession) {
        require(owner === expected) { UniSdkErrorCode.LIBRARY_ACTION_INVALID.value }
    }

    private fun requireTrue(reply: JsonElement) {
        if (reply == JsonPrimitive(false)) throw UniSdkException(UniSdkErrorCode.LIBRARY_BOOKING_REJECTED)
        if (reply != JsonPrimitive(true)) invalidLibraryResponse()
    }

    private fun extractContext(html: String): JsonObject {
        val context = SEBINA_JGLO_REGEX.find(html)?.groupValues?.get(1)
            ?.let { Json.parseToJsonElement(it) as? JsonObject } ?: invalidLibraryResponse()
        if (context["sysb"] != JsonPrimitive("universita") || context["ifo"] == null) invalidLibraryResponse()
        return context
    }

    private fun trustedUrl(value: String): String {
        val url = Url(value)
        if (url.protocol != URLProtocol.HTTPS || url.host != originUrl.host || url.port != originUrl.port ||
            !url.user.isNullOrEmpty() || !url.password.isNullOrEmpty()
        ) {
            throw UniSdkException(UniSdkErrorCode.LIBRARY_REQUEST_FAILED)
        }
        return url.toString()
    }

    private companion object {
        val URL_TICKET_REGEX = Regex("urlTicket\\s*=\\s*('(?:\\\\.|[^'\\\\])*'|\"(?:\\\\.|[^\"\\\\])*\")")
        val SYPARAM_GUEST_FALSE_REGEX = Regex("SYPARAM\\.guest\\s*=\\s*false\\s*;")
        val LIBRARY_BOOK_ID_REGEX = Regex("[A-Za-z0-9_-]{1,80}")
        val SEBINA_JGLO_REGEX = Regex("SebinaYou\\.jGlo\\s*=\\s*(\\{[^\\r\\n]+\\});")
    }
}
