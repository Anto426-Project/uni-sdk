package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.logging.AppLog
import com.anto426.uniapp.backend.model.BackendUser
import uniapp.composeapp.generated.resources.Res
import uniapp.composeapp.generated.resources.StringResource
import uniapp.composeapp.generated.resources.getString
import uniapp.composeapp.generated.resources.backend_transport_booking_already_exists
import uniapp.composeapp.generated.resources.backend_transport_booking_already_exists_roundtrip
import uniapp.composeapp.generated.resources.backend_transport_booking_date_invalid
import uniapp.composeapp.generated.resources.backend_transport_booking_direction_invalid
import uniapp.composeapp.generated.resources.backend_transport_booking_roundtrip_success
import uniapp.composeapp.generated.resources.backend_transport_booking_route_code_invalid
import uniapp.composeapp.generated.resources.backend_transport_booking_route_iid_unresolved
import uniapp.composeapp.generated.resources.backend_transport_booking_success
import uniapp.composeapp.generated.resources.backend_transport_booking_unsuccessful
import uniapp.composeapp.generated.resources.backend_transport_booking_unsuccessful_generic
import uniapp.composeapp.generated.resources.backend_transport_company_default
import uniapp.composeapp.generated.resources.backend_transport_session_not_available
import uniapp.composeapp.generated.resources.backend_transport_sid_not_available
import uniapp.composeapp.generated.resources.backend_transport_student_id_not_available
import uniapp.composeapp.generated.resources.backend_transport_username_not_available

private const val TRANSPORT_BOOKING_LOG_TAG = "TransportBookingRemote"

internal suspend fun RemoteUniBackendServiceEngine.createTransportBookingSessionByCategory(
    user: BackendUser,
): String {
    val sessionCookie = loginTransportAndExtractSessionCookie(user)
    val normalizedSessionCookie = normalizedTransportSessionCookie(sessionCookie)
    val routeCandidates =
        discoverTransportRouteOptions(sessionCookie)
            .distinctBy { it.code.transportRouteLookupKey() }
    runCatching {
        discoverTransportSessionBookingContext(
            user = user,
            sessionCookie = sessionCookie,
            routeCandidates = routeCandidates,
        )
    }
        .onSuccess { context ->
            transportContextBySessionCookie[normalizedSessionCookie] = context
        }
    return sessionCookie
}

internal suspend fun RemoteUniBackendServiceEngine.bookTransportByCategory(
    sessionCookie: String,
    routeCode: String,
    date: String,
    direction: String,
): String {
    val normalizedCookie =
        sessionCookie.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(
                localizedTransportBooking(Res.string.backend_transport_session_not_available)
            )
    val normalizedSessionCookie = normalizedTransportSessionCookie(normalizedCookie)
    val normalizedRouteCode =
        routeCode.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(
                localizedTransportBooking(Res.string.backend_transport_booking_route_code_invalid)
            )
    val normalizedDate =
        date.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(
                localizedTransportBooking(Res.string.backend_transport_booking_date_invalid)
            )
    val normalizedDirection =
        direction.trim().takeIf { it == "1" || it == "2" || it == "3" }
            ?: throw IllegalArgumentException(
                localizedTransportBooking(Res.string.backend_transport_booking_direction_invalid)
            )
    val dateVariants = buildTransportDateVariants(normalizedDate)
    val context =
        transportContextBySessionCookie[normalizedSessionCookie]
            ?: runCatching {
                discoverTransportSessionBookingContext(
                    user = null,
                    sessionCookie = normalizedCookie,
                    routeCandidates =
                        listOf(
                            TransportRouteOption(
                                code = normalizedRouteCode,
                                label = routeCodeToLabel(normalizedRouteCode),
                            )
                        ),
                )
            }
                .getOrNull()
                ?.also { discovered ->
                    transportContextBySessionCookie[normalizedSessionCookie] = discovered
                }

    val routeContext = context?.routesByCode?.get(normalizedRouteCode.transportRouteLookupKey())
    val defaultRouteLabel = routeCodeToLabel(normalizedRouteCode)
    val trattaDescription =
        routeContext?.trattaDescription?.takeIf { it.isNotBlank() }
            ?: defaultRouteLabel.removeSuffix(" A/R").replace("/", " - ")
    val navettaDescription =
        routeContext?.routeDescription?.takeIf { it.isNotBlank() }
            ?: defaultRouteLabel
    val iid =
        routeContext?.internalRouteId?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(
                localizedTransportBooking(
                    Res.string.backend_transport_booking_route_iid_unresolved,
                    normalizedRouteCode,
                )
            )
    val sid =
        context.sid?.takeIf { it.isNotBlank() }
            ?: discoverTransportSid(sessionCookie = normalizedCookie)
            ?: throw IllegalStateException(
                localizedTransportBooking(Res.string.backend_transport_sid_not_available)
            )
    val matr =
        context.matricola?.takeIf { it.isNotBlank() }
            ?: discoverTransportMatricola(sessionCookie = normalizedCookie)
            ?: throw IllegalStateException(
                localizedTransportBooking(Res.string.backend_transport_student_id_not_available)
            )
    val username =
        context.username?.takeIf { it.isNotBlank() }
            ?: discoverTransportUsername(sessionCookie = normalizedCookie)
            ?: throw IllegalStateException(
                localizedTransportBooking(Res.string.backend_transport_username_not_available)
            )

    AppLog.d(
        TRANSPORT_BOOKING_LOG_TAG,
        "bookTransportByCategory resolved booking context",
        mapOf(
            "routeCode" to normalizedRouteCode,
            "date" to dateVariants.primary,
            "direction" to normalizedDirection,
            "iid" to iid,
            "sid" to AppLog.mask(sid),
            "username" to AppLog.mask(username),
        ),
    )

    val basePayload =
        linkedMapOf(
            "matr" to matr,
            "username" to username,
            "sid" to sid,
            "iid" to iid,
            "tratta_des" to trattaDescription,
            "ditta" to
                    (routeContext.companyDescription?.takeIf {
                        it.isNotBlank()
                    }
                        ?: localizedTransportBooking(Res.string.backend_transport_company_default)),
            "navetta_des" to navettaDescription,
            "codicecorsa" to normalizedRouteCode,
            "ok" to "1",
        )
    val routeSelectionPayload =
        linkedMapOf<String, String>().apply {
            putAll(routeContext.selectionFormFields)
            listOf(
                "matr",
                "username",
                "sid",
                "iid",
                "tratta_des",
                "ditta",
                "navetta_des",
                "codicecorsa",
            ).forEach { key ->
                if (this[key].isNullOrBlank()) {
                    basePayload[key]?.let { put(key, it) }
                }
            }
            remove("ok")
        }
    val routeSelectionResponse =
        submitTransportFormPost(
            endpoint = ApiConfig.transportBookingsPageEndpoint,
            sessionCookie = normalizedCookie,
            fields = routeSelectionPayload,
            referer =
                transportSessionLinkedHomeUrl(normalizedCookie)
                    ?: ApiConfig.transportPortalHomeEndpoint,
        )
    ensureTransportBookingStepAccepted(
        stepName = "prenotazioni.php",
        response = routeSelectionResponse,
    )
    val resolvedBasePayload =
        extractTransportCreateBookingPayloadFromHtml(
            html = routeSelectionResponse.body,
            fallbackBasePayload = basePayload,
            routeCode = normalizedRouteCode,
        )
    AppLog.d(
        TRANSPORT_BOOKING_LOG_TAG,
        "route selection page loaded",
        mapOf(
            "routeCode" to normalizedRouteCode,
            "statusCode" to routeSelectionResponse.statusCode,
            "summary" to summarizeTransportHtmlForLog(routeSelectionResponse.body),
        ),
    )
    val createBookingPageResponse =
        submitTransportFormPost(
            endpoint = ApiConfig.transportCreateBookingEndpoint,
            sessionCookie = normalizedCookie,
            fields = resolvedBasePayload,
            referer = ApiConfig.transportBookingsPageEndpoint,
        )
    ensureTransportBookingStepAccepted(
        stepName = "crea_prenotazioni.php",
        response = createBookingPageResponse,
    )
    val createPageBasePayload =
        extractTransportFinalizeBookingPayloadFromHtml(
            html = createBookingPageResponse.body,
            fallbackBasePayload = resolvedBasePayload,
            routeCode = normalizedRouteCode,
        )
    AppLog.d(
        TRANSPORT_BOOKING_LOG_TAG,
        "create booking page loaded",
        mapOf(
            "routeCode" to normalizedRouteCode,
            "statusCode" to createBookingPageResponse.statusCode,
            "sid" to AppLog.mask(createPageBasePayload["sid"]),
            "iid" to createPageBasePayload["iid"],
            "summary" to summarizeTransportHtmlForLog(createBookingPageResponse.body),
        ),
    )
    val finalizePayload =
        linkedMapOf<String, String>().apply {
            putAll(createPageBasePayload)
            put("date_prenotazione", dateVariants.primary)
            put("tipo_prenotazione", normalizedDirection)
        }

    val draftSnapshot =
        primeTransportBookingSelection(
            sessionCookie = normalizedCookie,
            date = dateVariants.primary,
            direction = normalizedDirection,
        )
    AppLog.d(
        TRANSPORT_BOOKING_LOG_TAG,
        "temporary booking draft primed",
        mapOf(
            "routeCode" to normalizedRouteCode,
            "date" to dateVariants.primary,
            "direction" to normalizedDirection,
            "summary" to draftSnapshot?.let(::summarizeTransportHtmlForLog).orEmpty(),
        ),
    )
    val bookingsBefore =
        runCatching {
            parseTransportBookings(
                fetchTransportBookingsPayload(
                    routeCode = normalizedRouteCode,
                    sessionCookie = normalizedCookie,
                )
            )
        }
            .getOrDefault(emptyList())
    val hadTargetBookingAlready =
        containsTransportTargetBooking(
            bookings = bookingsBefore,
            routeCode = normalizedRouteCode,
            dateVariants = dateVariants,
            direction = normalizedDirection,
        )
    if (hadTargetBookingAlready) {
        return if (normalizedDirection == "3") {
            localizedTransportBooking(Res.string.backend_transport_booking_already_exists_roundtrip)
        } else {
            localizedTransportBooking(Res.string.backend_transport_booking_already_exists)
        }
    }

    val finalizeResponse =
        submitTransportFormPost(
            endpoint = ApiConfig.transportFinalizeBookingEndpoint,
            sessionCookie = normalizedCookie,
            fields = finalizePayload,
            referer = ApiConfig.transportCreateBookingEndpoint,
        )
    AppLog.d(
        TRANSPORT_BOOKING_LOG_TAG,
        "finalize booking response received",
        mapOf(
            "routeCode" to normalizedRouteCode,
            "statusCode" to finalizeResponse.statusCode,
            "summary" to summarizeTransportHtmlForLog(finalizeResponse.body),
        ),
    )
    val confirmationPayload =
        buildTransportConfirmationPayloadFromHtml(
            html = finalizeResponse.body,
            fallbackBasePayload = createPageBasePayload,
            routeCode = normalizedRouteCode,
        )
    val response =
        if (confirmationPayload != null) {
            submitTransportFormPost(
                endpoint = ApiConfig.transportBookingsPageEndpoint,
                sessionCookie = normalizedCookie,
                fields = confirmationPayload,
                referer = ApiConfig.transportFinalizeBookingEndpoint,
            )
        } else {
            finalizeResponse
        }
    val operationResult =
        parseTransportOperationResponse(
            statusCode = response.statusCode,
            responseBody = response.body,
            successFallback = localizedTransportBooking(Res.string.backend_transport_booking_success),
            errorFallback =
                localizedTransportBooking(Res.string.backend_transport_booking_unsuccessful),
            requireSuccessEvidence = false,
        )

    val bookingsAfter =
        runCatching {
            parseTransportBookings(
                fetchTransportBookingsPayload(
                    routeCode = normalizedRouteCode,
                    sessionCookie = normalizedCookie,
                )
            )
        }
            .getOrDefault(emptyList())
    val hasTargetBookingNow =
        containsTransportTargetBooking(
            bookings = bookingsAfter,
            routeCode = normalizedRouteCode,
            dateVariants = dateVariants,
            direction = normalizedDirection,
        )
    if (hasTargetBookingNow) {
        return if (normalizedDirection == "3") {
            localizedTransportBooking(Res.string.backend_transport_booking_roundtrip_success)
        } else {
            localizedTransportBooking(Res.string.backend_transport_booking_success)
        }
    }

    return operationResult.getOrElse { error ->
        throw IllegalStateException(
            error.message
                ?: localizedTransportBooking(Res.string.backend_transport_booking_unsuccessful_generic)
        )
    }
}

private fun localizedTransportBooking(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}

internal fun extractTransportCreateBookingPayloadFromHtml(
    html: String,
    fallbackBasePayload: Map<String, String>,
    routeCode: String,
): Map<String, String> {
    return extractTransportActionPayloadFromHtml(
        html = html,
        actionFileName = "crea_prenotazioni.php",
        fallbackBasePayload = fallbackBasePayload,
        routeCode = routeCode,
    )
}

internal fun extractTransportFinalizeBookingPayloadFromHtml(
    html: String,
    fallbackBasePayload: Map<String, String>,
    routeCode: String,
): Map<String, String> {
    return extractTransportActionPayloadFromHtml(
        html = html,
        actionFileName = "prenota.php",
        fallbackBasePayload = fallbackBasePayload,
        routeCode = routeCode,
    )
}

private fun extractTransportActionPayloadFromHtml(
    html: String,
    actionFileName: String,
    fallbackBasePayload: Map<String, String>,
    routeCode: String,
): Map<String, String> {
    val escapedAction = Regex.escape(actionFileName)
    val formHtml =
        Regex("(?is)<form\\b[^>]*action\\s*=\\s*['\"][^'\"]*$escapedAction[^>]*>.*?</form>")
            .find(html)
            ?.value
            ?: return fallbackBasePayload
    val extracted =
        Regex("(?is)<input\\b[^>]*name\\s*=\\s*['\"]([^'\"]+)['\"][^>]*>")
            .findAll(formHtml)
            .mapNotNull { match ->
                val inputHtml = match.value
                val name = match.groupValues.getOrNull(1)?.trim().orEmpty()
                if (name.isBlank()) {
                    return@mapNotNull null
                }
                val value =
                    Regex("(?is)\\bvalue\\s*=\\s*['\"]([^'\"]*)['\"]")
                        .find(inputHtml)
                        ?.groupValues
                        ?.getOrNull(1)
                        .orEmpty()
                name to decodeTransportBookingHtmlValue(value)
            }
            .toMap()

    val resolvedRouteCode =
        extracted["codicecorsa"]
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackBasePayload["codicecorsa"].orEmpty()
    if (!resolvedRouteCode.equals(routeCode, ignoreCase = true)) {
        return fallbackBasePayload
    }

    return linkedMapOf<String, String>().apply {
        putAll(fallbackBasePayload)
        extracted["matr"]?.takeIf { it.isNotBlank() }?.let { put("matr", it) }
        extracted["username"]?.takeIf { it.isNotBlank() }?.let { put("username", it) }
        extracted["sid"]?.takeIf { it.isNotBlank() }?.let { put("sid", it) }
        extracted["iid"]?.takeIf { it.isNotBlank() }?.let { put("iid", it) }
        extracted["tratta_des"]?.takeIf { it.isNotBlank() }?.let { put("tratta_des", it) }
        extracted["ditta"]?.takeIf { it.isNotBlank() }?.let { put("ditta", it) }
        extracted["navetta_des"]?.takeIf { it.isNotBlank() }?.let { put("navetta_des", it) }
        put("codicecorsa", resolvedRouteCode)
        put("ok", extracted["ok"]?.takeIf { it.isNotBlank() } ?: "1")
    }
}

private fun decodeTransportBookingHtmlValue(raw: String): String {
    return raw.replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .trim()
}
