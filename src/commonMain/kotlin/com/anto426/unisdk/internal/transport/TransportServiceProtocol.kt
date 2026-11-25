package com.anto426.unisdk.internal.transport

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
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.transport.TransportActionResult
import com.anto426.unisdk.transport.TransportBooking
import com.anto426.unisdk.transport.TransportData
import com.anto426.unisdk.transport.TransportRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last

internal suspend fun UniBackendEngine.fetchTransportData(
    sessionHandle: String,
): TransportData = streamTransportData(sessionHandle).last()

internal fun UniBackendEngine.streamTransportData(
    sessionHandle: String,
): Flow<TransportData> = flow {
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
            .onFailure { if (it is CancellationException) throw it }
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
    check(enrichedRouteCandidates.any { it.code.isNotBlank() }) {
        UniSdkErrorCode.TRANSPORT_DISCOVERY_INCOMPLETE.value
    }

    var selectedRoute =
        enrichedRouteCandidates.firstOrNull()
            ?: TransportRouteOption(
                code = "",
                label = routeCodeToLabel(""),
            )
    val bookingsByRoute = linkedMapOf<String, List<TransportBooking>>()

    fun buildSnapshot(): TransportData {
        val bookings =
            bookingsByRoute.values
                .flatten()
                .distinctBy { booking -> booking.id }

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

        val effectiveRoute =
            if (selectedRoute.code.isBlank() && finalRouteCandidates.isNotEmpty()) {
                finalRouteCandidates.first()
            } else {
                selectedRoute
            }

        return TransportData(
            routeLabel =
                effectiveRoute.label.ifBlank {
                    routeCodeToLabel(effectiveRoute.code)
                },
            routeCode = effectiveRoute.code,
            availableRoutes =
                finalRouteCandidates.map { option ->
                    TransportRoute(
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

    var lastEmitted: TransportData? = null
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
            val snapshot = buildSnapshot()
            if (snapshot != lastEmitted) {
                lastEmitted = snapshot
                emit(snapshot)
            }
        }
    }

    val finalSnapshot = buildSnapshot()
    if (finalSnapshot != lastEmitted) {
        emit(finalSnapshot)
    }
}

internal suspend fun UniBackendEngine.fetchTransportBookingsForRoute(
    sessionCookie: String,
    route: TransportRouteOption,
    bookingContext: TransportSessionBookingContext?,
): List<TransportBooking> {
    if (route.code.isBlank()) {
        return emptyList()
    }
    val routeSelected = selectTransportRouteForBookingList(
        sessionCookie = sessionCookie,
        route = route,
        bookingContext = bookingContext,
    )

    val bookings = mutableListOf<TransportBooking>()
    val seenIds = mutableSetOf<String>()
    var offset = 0
    repeat(MAX_TRANSPORT_BOOKING_PAGES) {
        val page = parseTransportBookingPage(fetchTransportBookingsPayload(route.code, sessionCookie, offset))
        check(routeSelected || page.bookings.isNotEmpty()) {
            UniSdkErrorCode.TRANSPORT_ROUTE_SELECTION_FAILED.value
        }
        check(page.totalCount == null || page.totalCount >= offset + page.rowCount) {
            UniSdkErrorCode.TRANSPORT_BOOKING_COUNT_INCONSISTENT.value
        }
        page.bookings.forEach { booking ->
            check(seenIds.add(booking.id)) { UniSdkErrorCode.TRANSPORT_BOOKING_PAGES_OVERLAP.value }
            bookings += if (booking.routeCode.isBlank()) booking.copy(routeCode = route.code) else booking
        }
        offset += page.rowCount
        check(offset <= MAX_TRANSPORT_BOOKINGS) { UniSdkErrorCode.TRANSPORT_BOOKING_PAGE_LIMIT_EXCEEDED.value }
        if (page.totalCount != null && offset == page.totalCount) return bookings
        if (page.totalCount == null && page.rowCount < TRANSPORT_BOOKING_PAGE_SIZE) return bookings
        check(page.rowCount > 0) { UniSdkErrorCode.TRANSPORT_BOOKING_PAGINATION_INCOMPLETE.value }
    }
    error(UniSdkErrorCode.TRANSPORT_BOOKING_PAGE_LIMIT_EXCEEDED.value)
}

internal data class TransportBookingPage(
    val bookings: List<TransportBooking>,
    val rowCount: Int,
    val totalCount: Int?,
)

internal fun UniBackendEngine.parseTransportBookingPage(payload: JsonElement): TransportBookingPage {
    val root = payload as? JsonObject
    check(root?.firstBoolean("success", "ok") != false) { UniSdkErrorCode.TRANSPORT_BOOKING_REQUEST_REJECTED.value }
    val rows = when (payload) {
        is JsonArray -> payload
        is JsonObject -> when {
            payload["rows"] is JsonArray -> payload["rows"] as JsonArray
            payload["data"] is JsonArray -> payload["data"] as JsonArray
            payload.firstString("idpren", "idPren", "idprenotazione") != null -> JsonArray(listOf(payload))
            else -> error(UniSdkErrorCode.TRANSPORT_BOOKING_LIST_MISSING.value)
        }
        else -> error(UniSdkErrorCode.TRANSPORT_BOOKING_RESPONSE_INVALID.value)
    }
    val objects = rows.map { row ->
        row as? JsonObject ?: error(UniSdkErrorCode.TRANSPORT_BOOKING_ROW_INVALID.value)
    }
    check(objects.all { it.firstString("idpren", "idPren", "idprenotazione")?.isNotBlank() == true }) {
        UniSdkErrorCode.TRANSPORT_BOOKING_ROW_INCOMPLETE.value
    }
    val parsed = parseTransportBookings(JsonArray(objects))
    check(parsed.size == objects.size) { UniSdkErrorCode.TRANSPORT_BOOKING_ROWS_MISSING.value }
    val total = root?.firstInt("total", "recordsTotal", "totalCount")
    check(total == null || total >= 0) { UniSdkErrorCode.TRANSPORT_BOOKING_COUNT_INVALID.value }
    return TransportBookingPage(parsed, objects.size, total)
}

private const val TRANSPORT_BOOKING_PAGE_SIZE = 50
private const val MAX_TRANSPORT_BOOKING_PAGES = 20
private const val MAX_TRANSPORT_BOOKINGS = TRANSPORT_BOOKING_PAGE_SIZE * MAX_TRANSPORT_BOOKING_PAGES

private suspend fun UniBackendEngine.selectTransportRouteForBookingList(
    sessionCookie: String,
    route: TransportRouteOption,
    bookingContext: TransportSessionBookingContext?,
): Boolean {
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
        return true
    }

    return runCatching {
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
    }.onFailure { if (it is CancellationException) throw it }.isSuccess
}

private fun MutableMap<String, String>.putIfMissing(key: String, value: String?) {
    if (this[key].isNullOrBlank() && !value.isNullOrBlank()) {
        this[key] = value
    }
}

internal suspend fun UniBackendEngine.submitTransportBookingDeletion(
    sessionHandle: String,
    bookingId: String,
): TransportActionResult {
    val normalizedCookie =
        sessionHandle.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(
                localizedTransportData(Res.string.backend_transport_session_not_available)
            )
    val normalizedBookingId =
        bookingId.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(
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
                throw UniSdkException(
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
        throw UniSdkException(
            result.exceptionOrNull()?.message
                ?: localizedTransportData(Res.string.backend_transport_booking_delete_failed)
        )
    }
}

private fun localizedTransportData(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
