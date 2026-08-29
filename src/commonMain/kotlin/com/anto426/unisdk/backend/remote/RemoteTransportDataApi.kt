package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.remote.transport.*
import com.anto426.unisdk.transport.TransportActionResult
import com.anto426.unisdk.transport.TransportBooking
import com.anto426.unisdk.transport.TransportData
import com.anto426.unisdk.transport.TransportRouteData

internal suspend fun RemoteUniBackendServiceEngine.loadTransportDataByCategory(
    sessionHandle: String,
): TransportData {
    val sessionCookie = sessionHandle
    val normalizedSessionCookie = normalizedTransportSessionCookie(sessionCookie)
    transportDeleteUrlByBookingId.clear()
    val routeCandidates =
        discoverTransportRouteOptions(sessionCookie)
            .distinctBy { it.code.lowercase() }
    val bookingContext =
        runCatching {
            discoverTransportSessionBookingContext(
                user = null,
                sessionCookie = sessionCookie,
                routeCandidates = routeCandidates,
            )
        }
            .getOrNull()
    if (bookingContext != null) {
        transportContextBySessionCookie[normalizedSessionCookie] = bookingContext
    }
    val mergedRouteCandidates =
        (routeCandidates + bookingContext?.routesByCode?.values.orEmpty())
            .distinctBy { it.code.lowercase() }
    val enrichedRouteCandidates =
        mergedRouteCandidates.map { candidate ->
            bookingContext
                ?.routesByCode
                ?.get(candidate.code.transportRouteLookupKey())
                ?.let { context ->
                    candidate.copy(
                        internalRouteId = context.internalRouteId,
                        trattaDescription = context.trattaDescription,
                        companyDescription = context.companyDescription,
                        routeDescription = context.routeDescription,
                        label = context.label.ifBlank { candidate.label },
                    )
                }
                ?: candidate
        }

    var selectedRoute =
        enrichedRouteCandidates.firstOrNull()
            ?: TransportRouteOption(
                code = "",
                label = routeCodeToLabel(""),
            )
    val bookingsByRoute = linkedMapOf<String, List<TransportBooking>>()

    for (candidate in enrichedRouteCandidates) {
        val parsed =
            fetchTransportBookingsForRoute(
                sessionCookie = sessionCookie,
                route = candidate,
                bookingContext = bookingContext,
            )
        if (parsed.isNotEmpty()) {
            bookingsByRoute[candidate.code.lowercase()] = parsed
            if (selectedRoute.code.isBlank() || bookingsByRoute.size == 1) {
                selectedRoute = candidate
            }
        }
    }

    var bookings =
        bookingsByRoute.values
            .flatten()
            .distinctBy { booking -> booking.id }

    if (bookings.isEmpty()) {
        bookings =
            fetchTransportBookingsForRoute(
                sessionCookie = sessionCookie,
                route = selectedRoute,
                bookingContext = bookingContext,
            )
    }

    val finalRouteCandidates =
        (
            enrichedRouteCandidates +
                    bookings.mapNotNull { booking ->
                        val routeCode = booking.routeCode.trim().takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        TransportRouteOption(
                            code = routeCode,
                            label = routeCodeToLabel(routeCode),
                        )
                    }
            )
            .distinctBy { it.code.lowercase() }

    if (selectedRoute.code.isBlank() && finalRouteCandidates.isNotEmpty()) {
        selectedRoute = finalRouteCandidates.first()
    }

    return TransportData(
        routeLabel =
            selectedRoute.label.ifBlank {
                routeCodeToLabel(selectedRoute.code)
            },
        routeCode = selectedRoute.code,
        availableRoutes =
            finalRouteCandidates.map { option ->
                TransportRouteData(
                    code = option.code,
                    label =
                        option.label.ifBlank {
                            routeCodeToLabel(option.code)
                        },
                )
            },
        bookings = bookings,
        totalCount = bookings.size,
    )
}

private suspend fun RemoteUniBackendServiceEngine.fetchTransportBookingsForRoute(
    sessionCookie: String,
    route: TransportRouteOption,
    bookingContext: TransportSessionBookingContext?,
): List<TransportBooking> {
    if (route.code.isBlank()) {
        return emptyList()
    }
    selectTransportRouteForBookingList(
        sessionCookie = sessionCookie,
        route = route,
        bookingContext = bookingContext,
    )

    val payload =
        runCatching {
            fetchTransportBookingsPayload(
                routeCode = route.code,
                sessionCookie = sessionCookie,
            )
        }
            .getOrNull()
            ?: return emptyList()

    return parseTransportBookings(payload).map { booking ->
        if (booking.routeCode.isBlank()) {
            booking.copy(routeCode = route.code)
        } else {
            booking
        }
    }
}

private suspend fun RemoteUniBackendServiceEngine.selectTransportRouteForBookingList(
    sessionCookie: String,
    route: TransportRouteOption,
    bookingContext: TransportSessionBookingContext?,
) {
    val fields =
        linkedMapOf<String, String>().apply {
            putAll(route.selectionFormFields)
            putIfMissing("matr", bookingContext?.matricola)
            putIfMissing("username", bookingContext?.username)
            putIfMissing("sid", bookingContext?.sid)
            putIfMissing("iid", route.internalRouteId)
            putIfMissing("tratta_des", route.trattaDescription)
            putIfMissing("ditta", route.companyDescription)
            putIfMissing("navetta_des", route.routeDescription)
            putIfMissing("codicecorsa", route.code)
            remove("ok")
        }
            .filterValues { value -> value.isNotBlank() }

    if (fields.isEmpty()) {
        return
    }

    runCatching {
        val response = submitTransportFormPost(
            endpoint = ApiConfig.transportBookingsPageEndpoint,
            sessionCookie = sessionCookie,
            fields = fields,
            referer =
                transportSessionLinkedHomeUrl(sessionCookie)
                    ?: ApiConfig.transportPortalHomeEndpoint,
        )
        ensureTransportBookingStepAccepted(
            stepName = "prenotazioni.php.route",
            response = response,
        )
    }
}

private fun MutableMap<String, String>.putIfMissing(key: String, value: String?) {
    if (this[key].isNullOrBlank() && !value.isNullOrBlank()) {
        this[key] = value
    }
}

internal suspend fun RemoteUniBackendServiceEngine.deleteTransportBookingByCategory(
    sessionHandle: String,
    bookingId: String,
): TransportActionResult {
    val normalizedCookie =
        sessionHandle.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(
                localizedTransportData(Res.string.backend_transport_session_not_available)
            )
    val normalizedBookingId =
        bookingId.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(
                localizedTransportData(Res.string.backend_transport_booking_id_invalid)
            )

    val deleteEndpoint = "${ApiConfig.transportBase}/table/aj_del_prenotazioni.php"

    val response =
        runCatching {
            submitTransportFormPost(
                endpoint = deleteEndpoint,
                sessionCookie = normalizedCookie,
                fields = mapOf("id" to normalizedBookingId),
                isAjaxRequest = true,
            )
        }
            .getOrElse {
                throw IllegalStateException(
                    localizedTransportData(
                        Res.string.backend_transport_booking_delete_network_error,
                        it.message ?: "",
                    )
                )
            }

    val result =
        parseTransportOperationResponse(
            statusCode = response.statusCode,
            responseBody = response.body,
            successFallback = localizedTransportData(Res.string.backend_transport_booking_delete_success),
            errorFallback =
                localizedTransportData(Res.string.backend_transport_booking_delete_unsuccessful),
            requireSuccessEvidence = false,
        )

    if (result.isSuccess) {
        transportDeleteUrlByBookingId.remove(normalizedBookingId)
        return TransportActionResult.Completed
    } else {
        throw IllegalStateException(
            result.exceptionOrNull()?.message
                ?: localizedTransportData(Res.string.backend_transport_booking_delete_failed)
        )
    }
}

private fun localizedTransportData(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
