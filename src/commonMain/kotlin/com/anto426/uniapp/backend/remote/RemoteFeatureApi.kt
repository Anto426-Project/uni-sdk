package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.AppRoute
import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.FeatureData
import com.anto426.uniapp.backend.model.ProfessorFeatureData
import com.anto426.uniapp.backend.model.asProfessorFeatureRoute
import com.anto426.uniapp.backend.model.isProfessorFeatureRoute
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uniapp.composeapp.generated.resources.Res
import uniapp.composeapp.generated.resources.StringResource
import uniapp.composeapp.generated.resources.getString
import uniapp.composeapp.generated.resources.backend_attendance_location_too_far
import uniapp.composeapp.generated.resources.backend_attendance_qr_required
import uniapp.composeapp.generated.resources.backend_attendance_register_failed
import uniapp.composeapp.generated.resources.backend_attendance_register_network_error
import uniapp.composeapp.generated.resources.backend_attendance_register_success
import uniapp.composeapp.generated.resources.backend_password_missing
import uniapp.composeapp.generated.resources.backend_token_missing

internal suspend fun RemoteUniBackendServiceEngine.loadFeatureByCategory(
    user: BackendUser,
    route: AppRoute,
): FeatureData {
    require(!route.isProfessorFeatureRoute()) {
        "Professor route ${route.path} must be loaded through the dedicated professor channel."
    }
    val (source, payload) = loadFeaturePayload(user, route)
    val items = extractFeatureItems(payload, route)
    val outputItems =
        when (route) {
            AppRoute.CONTACT,
            AppRoute.CONTACTS,
            AppRoute.ATTENDANCE,
            AppRoute.NEWS,
            AppRoute.NEWS_ITEM,
            AppRoute.SUMMARY -> items
            else -> items.take(30)
        }

    return FeatureData(
        source = source,
        activeItems = outputItems.size,
        syncMinutes = 0,
        items = outputItems,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.loadProfessorFeatureByCategory(
    user: BackendUser,
    route: AppRoute,
): ProfessorFeatureData {
    val normalizedRoute = route.asProfessorFeatureRoute()
    val (source, payload) = loadFeaturePayload(user, normalizedRoute)
    val items = extractFeatureItems(payload, normalizedRoute)

    return ProfessorFeatureData(
        route = normalizedRoute,
        source = source,
        activeItems = items.size,
        syncMinutes = 0,
        items = items,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.registerAttendanceByCategory(
    user: BackendUser,
    qrCode: String,
    deviceLatitude: Double?,
    deviceLongitude: Double?,
    deviceAccuracyMeters: Double?,
): String {
    val token =
        user.token ?: throw IllegalStateException(localized(Res.string.backend_token_missing))
    val password =
        user.password
            ?: throw IllegalStateException(localized(Res.string.backend_password_missing))
    val code =
        qrCode.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(localized(Res.string.backend_attendance_qr_required))

    val qrGeo = parseQrCoordinates(code)
    val locationValidation =
        qrGeo?.let {
            validateAttendanceLocation(
                qrGeo = it,
                deviceLatitude = deviceLatitude,
                deviceLongitude = deviceLongitude,
                deviceAccuracyMeters = deviceAccuracyMeters,
            )
        }
            ?: AttendanceLocationValidation(
                verified = false,
                shouldBlock = false,
                distanceMeters = null,
                toleranceMeters = null,
                deviceLatitude = deviceLatitude,
                deviceLongitude = deviceLongitude,
                deviceAccuracyMeters = deviceAccuracyMeters,
            )

    if (qrGeo != null && locationValidation.shouldBlock) {
        throw IllegalArgumentException(
            localized(Res.string.backend_attendance_location_too_far)
        )
    }

    val hashPayload = "${todayIsoDate()}-$token"
    val payload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("password", password)
        put("codice", code)
        put("code", code)
        put("hash", sha256Hex(hashPayload))
        put("locationVerified", locationValidation.verified)
        qrGeo?.let {
            put("qrLat", it.latitude)
            put("qrLon", it.longitude)
            put("qrAccuracy", it.accuracyMeters)
        }
        locationValidation.distanceMeters?.let { distance ->
            put("distanceFromQr", distance)
        }
        locationValidation.toleranceMeters?.let { tolerance ->
            put("distanceTolerance", tolerance)
        }
        locationValidation.deviceLatitude?.let { lat ->
            put("lat", lat)
            put("latitude", lat)
        }
        locationValidation.deviceLongitude?.let { lon ->
            put("lon", lon)
            put("longitude", lon)
        }
        locationValidation.deviceAccuracyMeters?.let { accuracy ->
            put("accuracy", accuracy)
            put("deviceAccuracy", accuracy)
        }
    }

    val response =
        runCatching { postJson(ApiConfig.registerAttendanceEndpoint, payload) }
            .getOrElse { error ->
                throw IllegalStateException(
                    error.message
                        ?: localized(Res.string.backend_attendance_register_network_error)
                )
            }

    val root = response.payload as? JsonObject
    val esito = root?.firstString("esito", "status", "result")?.trim()?.lowercase()
    val isSuccess = esito == null || esito == "success" || esito == "ok" || esito == "1"
    if (response.statusCode !in 200..299 || !isSuccess) {
        val message =
            root?.firstString(
                "messaggio",
                "message",
                "errore",
                "error",
                "detail"
            )
                ?: localized(Res.string.backend_attendance_register_failed)
        throw IllegalStateException(message)
    }

    return root?.firstString("messaggio", "message")?.takeIf { it.isNotBlank() }
        ?: localized(Res.string.backend_attendance_register_success)
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}

