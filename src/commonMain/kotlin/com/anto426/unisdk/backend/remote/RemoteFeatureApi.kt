package com.anto426.unisdk.backend

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.backend.remote.profile.*
import com.anto426.unisdk.backend.remote.update.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.model.BackendUser
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal suspend fun RemoteUniBackendServiceEngine.registerAttendanceByCategory(
    user: BackendUser,
    qrCode: String,
    deviceLatitude: Double?,
    deviceLongitude: Double?,
    deviceAccuracyMeters: Double?,
): String {
    val token =
        user.token ?: throw UniSdkException(localized(Res.string.backend_token_missing))
    val password =
        user.password
            ?: throw UniSdkException(localized(Res.string.backend_password_missing))
    val code =
        qrCode.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(localized(Res.string.backend_attendance_qr_required))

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
        throw UniSdkArgumentException(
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
                throw UniSdkException(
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
        throw UniSdkException(UniSdkErrorCode.ATTENDANCE_REGISTER_FAILED)
    }

    return root?.firstString("messaggio", "message")?.takeIf { it.isNotBlank() }
        ?: localized(Res.string.backend_attendance_register_success)
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
