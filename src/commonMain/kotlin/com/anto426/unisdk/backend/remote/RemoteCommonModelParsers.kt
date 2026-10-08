package com.anto426.unisdk.backend

import com.anto426.unisdk.errors.*

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt


internal fun JsonObject.firstString(vararg keys: String): String? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val parsed =
            when (value) {
                is JsonPrimitive -> value.contentOrNull()
                is JsonObject -> value.firstString("value", "description", "label")
                else -> null
            }
        if (!parsed.isNullOrBlank() && parsed != "null") {
            return parsed
        }
    }
    return null
}

internal fun JsonObject.firstInt(vararg keys: String): Int? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val primitive = value as? JsonPrimitive ?: return@forEach
        primitive.intOrNull?.let {
            return it
        }
        primitive.doubleOrNull?.toInt()?.let {
            return it
        }
        primitive.contentOrNull()?.toIntOrNull()?.let {
            return it
        }
    }
    return null
}

internal fun JsonObject.firstDouble(vararg keys: String): Double? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val primitive = value as? JsonPrimitive ?: return@forEach
        primitive.doubleOrNull?.let {
            return it
        }
        primitive.intOrNull?.toDouble()?.let {
            return it
        }
        primitive.contentOrNull()?.toDoubleOrNull()?.let {
            return it
        }
    }
    return null
}

internal fun JsonObject.firstBoolean(vararg keys: String): Boolean? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val primitive = value as? JsonPrimitive ?: return@forEach
        primitive.booleanOrNull?.let {
            return it
        }
        primitive.intOrNull?.let {
            return it == 1
        }
        primitive.contentOrNull()?.let { raw ->
            when (raw.lowercase()) {
                "1", "true", "s", "yes" -> return true
                "0", "false", "n", "no" -> return false
            }
        }
    }
    return null
}

internal fun JsonObject.firstDelimitedString(vararg keys: String): String? {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        when (value) {
            is JsonPrimitive -> {
                val parsed = value.contentOrNull()?.trim().orEmpty()
                if (parsed.isNotBlank() && parsed != "null") {
                    return parsed
                }
            }

            is JsonArray -> {
                val joined =
                    value
                        .mapNotNull { it as? JsonPrimitive }
                        .mapNotNull { it.contentOrNull()?.trim() }
                        .filter { it.isNotBlank() && it != "null" }
                        .distinct()
                        .joinToString(",")
                if (joined.isNotBlank()) {
                    return joined
                }
            }

            else -> Unit
        }
    }
    return null
}

internal fun JsonObject.firstStringMap(vararg keys: String): Map<String, String> {
    keys.forEach { key ->
        val value = this[key] ?: return@forEach
        val parsed =
            when (value) {
                is JsonObject ->
                    buildMap {
                        value.forEach { (entryKey, entryValue) ->
                            val parsedValue =
                                when (entryValue) {
                                    is JsonPrimitive -> entryValue.contentOrNull()
                                    is JsonObject ->
                                        entryValue.firstString(
                                            "url",
                                            "downloadUrl",
                                            "download_url",
                                            "value",
                                            "link",
                                        )

                                    else -> null
                                }
                                    ?.trim()
                                    ?.takeIf { it.isNotBlank() && it != "null" }

                            if (parsedValue != null) {
                                put(entryKey, parsedValue)
                            }
                        }
                    }

                else -> emptyMap()
            }
        if (parsed.isNotEmpty()) {
            return parsed
        }
    }
    return emptyMap()
}

internal fun JsonObject.objectOrNull(key: String): JsonObject? {
    return runCatching { this[key]?.jsonObject }.getOrNull()
}

internal fun JsonObject.arrayOrNull(key: String): JsonArray? {
    return this[key] as? JsonArray
}

internal data class QrGeoCoordinates(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
)

internal data class AttendanceLocationValidation(
    val verified: Boolean,
    val shouldBlock: Boolean,
    val distanceMeters: Double?,
    val toleranceMeters: Double?,
    val deviceLatitude: Double?,
    val deviceLongitude: Double?,
    val deviceAccuracyMeters: Double?,
)

private val QrGeoRegex = Regex("""-(-?\d+(?:\.\d+)?)-(-?\d+(?:\.\d+)?)-(-?\d+(?:\.\d+)?)$""")

internal fun parseQrCoordinates(rawQr: String): QrGeoCoordinates? {
    val match = QrGeoRegex.find(rawQr.trim()) ?: return null
    val lat = match.groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
    val lon = match.groupValues.getOrNull(2)?.toDoubleOrNull() ?: return null
    val accuracy = match.groupValues.getOrNull(3)?.toDoubleOrNull() ?: return null

    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) {
        return null
    }

    return QrGeoCoordinates(
        latitude = lat,
        longitude = lon,
        accuracyMeters = accuracy,
    )
}

internal fun validateAttendanceLocation(
    qrGeo: QrGeoCoordinates,
    deviceLatitude: Double?,
    deviceLongitude: Double?,
    deviceAccuracyMeters: Double?,
): AttendanceLocationValidation {
    if (deviceLatitude == null || deviceLongitude == null) {
        return AttendanceLocationValidation(
            verified = false,
            shouldBlock = false,
            distanceMeters = null,
            toleranceMeters = null,
            deviceLatitude = null,
            deviceLongitude = null,
            deviceAccuracyMeters = null,
        )
    }

    if (deviceLatitude !in -90.0..90.0 || deviceLongitude !in -180.0..180.0) {
        throw UniSdkArgumentException(UniSdkErrorCode.LOCATION_INVALID.value)
    }

    val normalizedQrAccuracy = qrGeo.accuracyMeters.takeIf { it > 0.0 } ?: 0.0
    val normalizedDeviceAccuracy = deviceAccuracyMeters?.takeIf { it > 0.0 } ?: 0.0
    val toleranceMeters = maxOf(25.0, normalizedQrAccuracy + normalizedDeviceAccuracy)
    val distanceMeters =
        haversineMeters(
            lat1 = deviceLatitude,
            lon1 = deviceLongitude,
            lat2 = qrGeo.latitude,
            lon2 = qrGeo.longitude,
        )
    val verified = distanceMeters <= toleranceMeters

    return AttendanceLocationValidation(
        verified = verified,
        shouldBlock = !verified,
        distanceMeters = distanceMeters,
        toleranceMeters = toleranceMeters,
        deviceLatitude = deviceLatitude,
        deviceLongitude = deviceLongitude,
        deviceAccuracyMeters =
            if (normalizedDeviceAccuracy > 0.0) normalizedDeviceAccuracy else null,
    )
}

private fun haversineMeters(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val radiusMeters = 6_371_000.0
    val dLat = (lat2 - lat1).toRadians()
    val dLon = (lon2 - lon1).toRadians()
    val lat1Rad = lat1.toRadians()
    val lat2Rad = lat2.toRadians()

    val a = sin(dLat / 2.0).pow(2.0) + cos(lat1Rad) * cos(lat2Rad) * sin(dLon / 2.0).pow(2.0)
    val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    return radiusMeters * c
}

private fun Double.toRadians(): Double = this * PI / 180.0

internal fun JsonPrimitive.contentOrNull(): String? {
    return runCatching { content }.getOrNull()
}













