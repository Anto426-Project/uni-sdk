package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.content.isTrustedBackendDocumentUrl
import com.anto426.unisdk.internal.content.isTrustedUniversityUrl
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.arrayOrNull
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.TransportActionResult
import com.anto426.unisdk.model.TransportApplication
import com.anto426.unisdk.model.TransportApplicationRoute
import com.anto426.unisdk.model.TransportApplicationStatus
import com.anto426.unisdk.model.TransportApplicationSubmission
import com.anto426.unisdk.model.TransportBooking
import com.anto426.unisdk.model.TransportBookingRequest
import com.anto426.unisdk.model.TransportCalendar
import com.anto426.unisdk.model.TransportCalendarDay
import com.anto426.unisdk.model.TransportCalendarTripSeats
import com.anto426.unisdk.model.TransportData
import com.anto426.unisdk.model.TransportDirection
import com.anto426.unisdk.model.TransportMunicipality
import com.anto426.unisdk.model.TransportNotice
import com.anto426.unisdk.model.TransportNotificationPreferences
import com.anto426.unisdk.model.TransportNotificationsState
import com.anto426.unisdk.model.TransportRequirements
import com.anto426.unisdk.model.TransportRoute
import com.anto426.unisdk.model.TransportSeatAlert
import com.anto426.unisdk.model.TransportShuttleOption
import com.anto426.unisdk.model.TransportSubscriptionPeriod
import com.anto426.unisdk.model.TransportSubscriptionRecord
import com.anto426.unisdk.model.TransportSubscriptionRoute
import com.anto426.unisdk.model.TransportTripBookingOutcome
import com.anto426.unisdk.model.TransportTripSelection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val TRANSPORT_TRIP_OUTWARD = 1
private const val TRANSPORT_TRIP_RETURN = 2

/**
 * Native UniMol 4.0.0 transport protocol over `POST /api/v1/trasporti/trasporti`
 * and `POST /api/v1/trasporti/moduloAbbonamento` using the authenticated Bearer session.
 */
internal suspend fun UniBackendEngine.fetchTransportDataV1(
    user: BackendUser,
): TransportData {
    val summary = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject { put("azione", "riepilogo") },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    return parseTransportSummaryV1(summary)
}

internal fun UniBackendEngine.streamTransportDataV1(
    user: BackendUser,
): Flow<TransportData> = flow {
    emit(fetchTransportDataV1(user))
}

internal fun UniBackendEngine.parseTransportSummaryV1(summary: JsonObject): TransportData {
    val navetteArray = summary.arrayOrNull("navette") ?: JsonArray(emptyList())
    val prenotazioniArray = summary.arrayOrNull("prenotazioni") ?: JsonArray(emptyList())
    val abbonamentiArray = summary.arrayOrNull("abbonamenti") ?: JsonArray(emptyList())
    val storicoArray = summary.arrayOrNull("storico") ?: JsonArray(emptyList())
    val avvisiArray = summary.arrayOrNull("avvisi") ?: JsonArray(emptyList())

    val routes = navetteArray.mapNotNull { node ->
        parseTransportRoute(node as? JsonObject ?: return@mapNotNull null)
    }.distinctBy { it.code.lowercase() }

    val bookings = prenotazioniArray.map { node ->
        val item = node as? JsonObject
            ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_ROW_INVALID)
        val id = item.firstString("id", "idpren")?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_ROW_INCOMPLETE)
        val routeCode = item.firstString("codicecorsa", "codiceCorsa", "routeCode")?.trim().orEmpty()
        val rawDate = item.firstString("data", "date")?.trim().orEmpty()
        val formattedDate = normalizeDate(rawDate) ?: rawDate
        val tipo = item.firstInt("tipo", "direction") ?: TRANSPORT_TRIP_OUTWARD
        val isReturn = tipo == TRANSPORT_TRIP_RETURN
        val directionLabel = if (isReturn) "Ritorno" else "Andata"
        val ticketCode = item.firstString("codice", "number", "numero")?.trim().orEmpty()
        val cancellable = item.firstBoolean("cancellabile") ?: true

        TransportBooking(
            id = id,
            number = ticketCode.ifBlank { id },
            routeCode = routeCode,
            date = formattedDate,
            direction = directionLabel,
            isReturn = isReturn,
            ticketUrl = ticketCode,
            cancellable = cancellable,
        )
    }

    val allRoutes = (routes + bookings.mapNotNull { booking ->
        booking.routeCode.takeIf { it.isNotBlank() }?.let { code ->
            TransportRoute(code = code, label = code)
        }
    }).distinctBy { it.code.lowercase() }

    val subscriptions = abbonamentiArray.mapNotNull { node ->
        parseSubscriptionRoute(node as? JsonObject ?: return@mapNotNull null)
    }

    val currentApplication = summary.objectOrNull("domanda")?.let(::parseTransportApplication)
    val applicationHistory = storicoArray.mapNotNull { node ->
        parseTransportApplication(node as? JsonObject ?: return@mapNotNull null)
    }
    val canSubmitApplication = summary.firstBoolean("puo_presentare", "puoPresentare") ?: false

    val notices = avvisiArray.mapNotNull { node ->
        val item = node as? JsonObject ?: return@mapNotNull null
        val title = item.firstString("titolo", "title")?.trim()?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val rawDate = item.firstString("data", "date")?.trim()
        val url = item.firstString("url")?.trim()?.takeIf(::isTrustedUniversityUrl)
        TransportNotice(
            title = title,
            date = rawDate?.let { normalizeDate(it) ?: it },
            url = url,
        )
    }

    val primaryRoute = allRoutes.firstOrNull()
    return TransportData(
        routeLabel = primaryRoute?.label.orEmpty(),
        routeCode = primaryRoute?.code.orEmpty(),
        availableRoutes = allRoutes,
        bookings = bookings,
        totalCount = bookings.size,
        subscriptions = subscriptions,
        currentApplication = currentApplication,
        applicationHistory = applicationHistory,
        canSubmitApplication = canSubmitApplication,
        notices = notices,
    )
}

private fun parseTransportRoute(item: JsonObject): TransportRoute? {
    val code = item.firstString("codicecorsa", "codiceCorsa", "code")?.trim()?.takeIf { it.isNotBlank() }
        ?: return null
    val corsa = item.firstString("corsa")?.trim()?.takeIf { it.isNotBlank() }
    val partenza = item.firstString("partenza")?.trim()?.takeIf { it.isNotBlank() }
    val arrivo = item.firstString("arrivo")?.trim()?.takeIf { it.isNotBlank() }
    val label = corsa
        ?: listOfNotNull(partenza, arrivo).takeIf { it.size == 2 }?.joinToString(" - ")
        ?: code
    return TransportRoute(code = code, label = label, departure = partenza, arrival = arrivo)
}

private fun UniBackendEngine.parseSubscriptionRoute(item: JsonObject): TransportSubscriptionRoute? {
    val routeId = item.firstString("tratta_id", "trattaId", "id")?.trim()?.takeIf(String::isNotBlank)
        ?: return null
    val departure = item.firstString("partenza")?.trim().orEmpty()
    val arrival = item.firstString("arrivo")?.trim().orEmpty()
    val periodObj = item.objectOrNull("periodo")
    val period = periodObj?.firstString("descrizione", "description")?.trim()?.takeIf(String::isNotBlank)?.let { desc ->
        val until = periodObj.firstString("al", "until")?.trim()
        TransportSubscriptionPeriod(
            description = desc,
            validUntil = until?.let { normalizeDate(it) ?: it },
        )
    }
    val records = (item.arrayOrNull("elenco") ?: JsonArray(emptyList())).mapNotNull { node ->
        parseSubscriptionRecord(node as? JsonObject ?: return@mapNotNull null)
    }
    return TransportSubscriptionRoute(
        routeId = routeId,
        departure = departure,
        arrival = arrival,
        company = item.firstString("azienda")?.trim()?.takeIf(String::isNotBlank),
        line = item.firstString("corsa")?.trim()?.takeIf(String::isNotBlank),
        period = period,
        requested = item.firstBoolean("richiesto") ?: false,
        subscriptions = records,
    )
}

private fun parseSubscriptionRecord(item: JsonObject): TransportSubscriptionRecord? {
    val id = item.firstString("id")?.trim()?.takeIf(String::isNotBlank) ?: return null
    val period = item.firstString("periodo", "period")?.trim().orEmpty()
    val code = item.firstString("codice", "code")?.trim().orEmpty()
    return TransportSubscriptionRecord(id = id, period = period, code = code)
}

private fun UniBackendEngine.parseTransportApplication(item: JsonObject): TransportApplication? {
    val number = item.firstString("numero", "number")?.trim()?.takeIf(String::isNotBlank) ?: return null
    val rawDate = item.firstString("data", "date")?.trim()
    val status = TransportApplicationStatus.fromWireCode(item.firstInt("stato", "status"))
    val statusDesc = item.firstString("stato_descrizione", "statoDescrizione")?.trim().orEmpty()
    val rejectionReason = item.firstString("motivo_rifiuto", "motivoRifiuto")?.trim()?.takeIf(String::isNotBlank)
    val notes = item.firstString("note", "notes")?.trim()?.takeIf(String::isNotBlank)
    val routes = (item.arrayOrNull("tratte") ?: JsonArray(emptyList())).mapNotNull { node ->
        val obj = node as? JsonObject ?: return@mapNotNull null
        TransportApplicationRoute(
            departure = obj.firstString("partenza")?.trim().orEmpty(),
            arrival = obj.firstString("arrivo")?.trim().orEmpty(),
            isShuttle = obj.firstBoolean("navetta") ?: false,
            company = obj.firstString("azienda")?.trim()?.takeIf(String::isNotBlank),
            line = obj.firstString("corsa")?.trim()?.takeIf(String::isNotBlank),
        )
    }
    return TransportApplication(
        number = number,
        date = rawDate?.let { normalizeDate(it) ?: it },
        status = status,
        statusDescription = statusDesc,
        rejectionReason = rejectionReason,
        notes = notes,
        routes = routes,
    )
}

internal suspend fun UniBackendEngine.submitTransportBookingV1(
    user: BackendUser,
    request: TransportBookingRequest,
): TransportActionResult {
    val trips = when (request.direction) {
        TransportDirection.OUTBOUND -> listOf(TransportTripSelection(request.date, TransportDirection.OUTBOUND))
        TransportDirection.RETURN -> listOf(TransportTripSelection(request.date, TransportDirection.RETURN))
        TransportDirection.ROUND_TRIP -> listOf(
            TransportTripSelection(request.date, TransportDirection.OUTBOUND),
            TransportTripSelection(request.date, TransportDirection.RETURN),
        )
    }
    val outcomes = submitTransportTripsBookingV1(user, request.routeCode, trips)
    if (outcomes.isEmpty()) {
        throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL)
    }
    val anyBooked = outcomes.any { it.status == "prenotato" || (it.succeeded && it.status != "gia_prenotato") }
    val anyAlreadyExists = outcomes.any { it.status == "gia_prenotato" }
    return when {
        anyBooked -> TransportActionResult.Completed
        anyAlreadyExists -> TransportActionResult.AlreadyExists
        else -> throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL)
    }
}

internal suspend fun UniBackendEngine.submitTransportTripsBookingV1(
    user: BackendUser,
    routeCode: String,
    trips: List<TransportTripSelection>,
): List<TransportTripBookingOutcome> {
    val cleanCode = routeCode.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_CODE_INVALID)
    if (trips.isEmpty()) {
        throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_DIRECTION_INVALID)
    }

    val wireTrips = trips.flatMap { selection ->
        val isoDate = selection.date.toString()
        when (selection.direction) {
            TransportDirection.OUTBOUND -> listOf(isoDate to TRANSPORT_TRIP_OUTWARD)
            TransportDirection.RETURN -> listOf(isoDate to TRANSPORT_TRIP_RETURN)
            TransportDirection.ROUND_TRIP -> listOf(
                isoDate to TRANSPORT_TRIP_OUTWARD,
                isoDate to TRANSPORT_TRIP_RETURN,
            )
        }
    }

    val payload = buildJsonObject {
        put("azione", "prenota")
        put("codicecorsa", cleanCode)
        put("viaggi", buildJsonArray {
            wireTrips.forEach { (isoDate, tipo) ->
                add(buildJsonObject {
                    put("data", isoDate)
                    put("tipo", tipo)
                })
            }
        })
    }

    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = payload,
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    val outcomes = data.arrayOrNull("esiti")
        ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)
    if (outcomes.isEmpty()) {
        throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL)
    }

    return outcomes.mapNotNull { node ->
        val obj = node as? JsonObject ?: return@mapNotNull null
        val rawDate = obj.firstString("data", "date")?.trim().orEmpty()
        val tipo = obj.firstInt("tipo") ?: TRANSPORT_TRIP_OUTWARD
        val direction = if (tipo == TRANSPORT_TRIP_RETURN) TransportDirection.RETURN else TransportDirection.OUTBOUND
        val message = obj.firstString("messaggio", "message", "errore", "error")?.trim()?.takeIf(String::isNotBlank)
        val okFlag = obj.firstBoolean("ok", "prenotata", "success")
        val rawEsito = obj.firstString("esito", "stato")?.trim()?.lowercase()
        val normalizedStatus = when {
            rawEsito in setOf("prenotato", "gia_prenotato", "pieno", "non_attivo") -> rawEsito!!
            message != null && (message.contains("esist", ignoreCase = true) ||
                message.contains("già", ignoreCase = true) ||
                message.contains("gia ", ignoreCase = true) ||
                message.contains("already", ignoreCase = true)) -> "gia_prenotato"
            okFlag == true -> "prenotato"
            okFlag == false -> "errore"
            else -> rawEsito ?: "prenotato"
        }
        val succeeded = normalizedStatus == "prenotato" || normalizedStatus == "gia_prenotato"
        TransportTripBookingOutcome(
            date = normalizeDate(rawDate) ?: rawDate,
            direction = direction,
            status = normalizedStatus,
            message = message,
            succeeded = succeeded,
        )
    }
}

internal suspend fun UniBackendEngine.submitTransportBookingDeletionV1(
    user: BackendUser,
    bookingId: String,
): TransportActionResult {
    val normalizedId = bookingId.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ID_INVALID)

    postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "cancella")
            val numericId = normalizedId.toLongOrNull()
            if (numericId != null && numericId.toString() == normalizedId) {
                put("id", numericId)
            } else {
                put("id", normalizedId)
            }
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_DELETE_FAILED,
        allowPrimitiveData = true,
        allowNullData = true,
    )
    return TransportActionResult.Completed
}

internal suspend fun UniBackendEngine.fetchTransportCalendarV1(
    user: BackendUser,
    routeCode: String,
): TransportCalendar {
    val cleanCode = routeCode.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_CODE_INVALID)

    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "calendario")
            put("codicecorsa", cleanCode)
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    val route = data.objectOrNull("navetta")?.let(::parseTransportRoute)
        ?: TransportRoute(code = cleanCode, label = cleanCode)
    val days = (data.arrayOrNull("giorni") ?: JsonArray(emptyList())).mapNotNull { node ->
        val obj = node as? JsonObject ?: return@mapNotNull null
        val rawDate = obj.firstString("data", "date")?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val active = obj.firstBoolean("attivo") ?: false
        val outward = parseCalendarSeats(obj.objectOrNull("andata"))
        val ret = parseCalendarSeats(obj.objectOrNull("ritorno"))
        TransportCalendarDay(
            date = rawDate,
            active = active,
            outward = outward,
            returnTrip = ret,
        )
    }

    return TransportCalendar(route = route, days = days)
}

private fun parseCalendarSeats(obj: JsonObject?): TransportCalendarTripSeats {
    if (obj == null) return TransportCalendarTripSeats(availableSeats = 0, bookingId = null)
    val seats = obj.firstInt("posti") ?: 0
    val bookingId = obj.firstString("prenotazione")?.trim()?.takeIf(String::isNotBlank)
    return TransportCalendarTripSeats(availableSeats = seats, bookingId = bookingId)
}

internal suspend fun UniBackendEngine.requestTransportSubscriptionV1(
    user: BackendUser,
    routeId: String,
): TransportSubscriptionRecord {
    val cleanRouteId = routeId.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_CODE_INVALID)

    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "abbonamento")
            val numericId = cleanRouteId.toLongOrNull()
            if (numericId != null) put("tratta_id", numericId) else put("tratta_id", cleanRouteId)
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    return parseSubscriptionRecord(data)
        ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)
}

internal suspend fun UniBackendEngine.fetchTransportSubscriptionPdfUrlV1(
    user: BackendUser,
    subscriptionId: String,
): String {
    val cleanId = subscriptionId.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ID_INVALID)

    val data = postV1Data(
        url = ApiConfig.transportSubscriptionPdfEndpoint,
        user = user,
        payload = buildJsonObject {
            val numericId = cleanId.toLongOrNull()
            if (numericId != null) put("abbonamento_id", numericId) else put("abbonamento_id", cleanId)
        },
        fallbackError = UniSdkErrorCode.CONTENT_NOT_AVAILABLE,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.CONTENT_NOT_AVAILABLE)

    val url = data.firstString("url")?.trim()
    if (!isTrustedBackendDocumentUrl(url)) {
        throw UniSdkException(UniSdkErrorCode.CONTENT_NOT_AVAILABLE)
    }
    return url!!
}

internal suspend fun UniBackendEngine.fetchTransportRequirementsV1(
    user: BackendUser,
): TransportRequirements {
    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject { put("azione", "requisiti") },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    val municipalities = (data.arrayOrNull("comuni") ?: JsonArray(emptyList())).mapNotNull { node ->
        val obj = node as? JsonObject ?: return@mapNotNull null
        val id = obj.firstInt("id") ?: return@mapNotNull null
        val name = obj.firstString("nome", "name")?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        TransportMunicipality(
            id = id,
            name = name,
            province = obj.firstString("provincia")?.trim()?.takeIf(String::isNotBlank),
        )
    }

    val shuttles = (data.arrayOrNull("navette") ?: JsonArray(emptyList())).mapNotNull { node ->
        parseShuttleOption(node as? JsonObject ?: return@mapNotNull null)
    }

    val optionalShuttle = data.objectOrNull("navetta_opzionale")?.let(::parseShuttleOption)
    val studentGender = data.objectOrNull("studente")?.firstString("sesso")?.trim()?.takeIf(String::isNotBlank)

    return TransportRequirements(
        admitted = data.firstBoolean("ammesso") ?: false,
        reason = data.firstString("motivo")?.trim()?.takeIf(String::isNotBlank),
        isMoliseResident = data.firstBoolean("molisano") ?: false,
        studentGender = studentGender,
        municipalities = municipalities,
        shuttles = shuttles,
        optionalShuttle = optionalShuttle,
    )
}

private fun parseShuttleOption(obj: JsonObject): TransportShuttleOption? {
    val id = obj.firstInt("id") ?: return null
    val name = obj.firstString("nome", "name", "corsa")?.trim()?.takeIf(String::isNotBlank) ?: return null
    return TransportShuttleOption(id = id, name = name)
}

internal suspend fun UniBackendEngine.submitTransportApplicationV1(
    user: BackendUser,
    submission: TransportApplicationSubmission,
): String {
    if (!submission.privacyAccepted) {
        throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }
    if (submission.routes.size > 3) {
        throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }
    if (submission.routes.any { it.fromMunicipalityId <= 0 || it.toMunicipalityId <= 0 || it.fromMunicipalityId == it.toMunicipalityId }) {
        throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }
    if (submission.routes.isEmpty() && submission.shuttleId <= 0) {
        throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    }

    val payload = buildJsonObject {
        put("azione", "invia")
        put("privacy", true)
        put("tratte", buildJsonArray {
            submission.routes.forEach { route ->
                add(buildJsonObject {
                    put("da", route.fromMunicipalityId)
                    put("a", route.toMunicipalityId)
                })
            }
        })
        put("navetta", submission.shuttleId)
        put("navetta_opzionale", submission.optionalShuttle)
        put("note", submission.notes.trim())
    }

    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = payload,
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    return data.firstString("numero", "number")?.trim()?.takeIf(String::isNotBlank)
        ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)
}

internal suspend fun UniBackendEngine.cancelTransportApplicationV1(
    user: BackendUser,
    applicationNumber: String,
) {
    val cleanNumber = applicationNumber.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ID_INVALID)

    postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "annulla")
            put("numero", cleanNumber)
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_DELETE_FAILED,
        allowPrimitiveData = true,
        allowNullData = true,
    )
}

internal suspend fun UniBackendEngine.fetchTransportNotificationsV1(
    user: BackendUser,
): TransportNotificationsState {
    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "notifiche")
            put("modo", "leggi")
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    val preferences = parseNotificationPreferences(data.objectOrNull("preferenze"))
    val alerts = parseSeatAlerts(data.arrayOrNull("viaggi"))
    return TransportNotificationsState(preferences = preferences, seatAlerts = alerts)
}

internal suspend fun UniBackendEngine.saveTransportNotificationPreferencesV1(
    user: BackendUser,
    preferences: TransportNotificationPreferences,
): TransportNotificationPreferences {
    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "notifiche")
            put("modo", "salva")
            put("preferenze", buildJsonObject {
                put("attive", preferences.enabled)
                put("esito", preferences.outcome)
                put("posto_liberato", preferences.seatAvailable)
                put("promemoria", preferences.reminder)
                put("abbonamenti", preferences.subscriptions)
                put("avviso", preferences.notice)
            })
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    return parseNotificationPreferences(data.objectOrNull("preferenze"))
}

internal suspend fun UniBackendEngine.setTransportSeatAlertV1(
    user: BackendUser,
    routeCode: String,
    date: LocalDate,
    direction: TransportDirection,
    active: Boolean,
): List<TransportSeatAlert> {
    val cleanCode = routeCode.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_CODE_INVALID)
    val tipo = when (direction) {
        TransportDirection.OUTBOUND -> TRANSPORT_TRIP_OUTWARD
        TransportDirection.RETURN -> TRANSPORT_TRIP_RETURN
        TransportDirection.ROUND_TRIP -> throw UniSdkArgumentException(UniSdkErrorCode.TRANSPORT_BOOKING_DIRECTION_INVALID)
    }

    val data = postV1Data(
        url = ApiConfig.transportEndpoint,
        user = user,
        payload = buildJsonObject {
            put("azione", "notifica_posto")
            put("codicecorsa", cleanCode)
            put("data", date.toString())
            put("tipo", tipo)
            put("attivo", active)
        },
        fallbackError = UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID)

    return parseSeatAlerts(data.arrayOrNull("viaggi"))
}

private fun parseNotificationPreferences(obj: JsonObject?): TransportNotificationPreferences {
    if (obj == null) return TransportNotificationPreferences()
    return TransportNotificationPreferences(
        enabled = obj.firstBoolean("attive") ?: false,
        outcome = obj.firstBoolean("esito") ?: false,
        seatAvailable = obj.firstBoolean("posto_liberato") ?: false,
        reminder = obj.firstBoolean("promemoria") ?: false,
        subscriptions = obj.firstBoolean("abbonamenti") ?: false,
        notice = obj.firstBoolean("avviso") ?: false,
    )
}

private fun parseSeatAlerts(array: JsonArray?): List<TransportSeatAlert> =
    array?.mapNotNull { node ->
        val obj = node as? JsonObject ?: return@mapNotNull null
        val routeCode = obj.firstString("codicecorsa", "codiceCorsa")?.trim()?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val date = obj.firstString("data", "date")?.trim()?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val tipo = obj.firstInt("tipo") ?: TRANSPORT_TRIP_OUTWARD
        TransportSeatAlert(
            routeCode = routeCode,
            date = date,
            direction = if (tipo == TRANSPORT_TRIP_RETURN) TransportDirection.RETURN else TransportDirection.OUTBOUND,
        )
    }.orEmpty()
