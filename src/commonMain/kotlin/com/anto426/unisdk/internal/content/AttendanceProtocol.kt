package com.anto426.unisdk.internal.content

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.Res
import com.anto426.unisdk.internal.engine.StringResource
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.getString
import com.anto426.unisdk.internal.network.backendFailure
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.network.parseJson
import com.anto426.unisdk.internal.network.postJson
import com.anto426.unisdk.internal.profile.todayIsoDate
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.update.sha256Hex
import com.anto426.unisdk.model.AttendanceRecord
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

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

    val normalizedQrAccuracy = qrGeo.accuracyMeters.takeIf { it > 0.0 } ?: 50.0
    val normalizedDeviceAccuracy = deviceAccuracyMeters?.takeIf { it > 0.0 } ?: 0.0
    val toleranceMeters = maxOf(50.0, normalizedQrAccuracy + normalizedDeviceAccuracy)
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

internal suspend fun UniBackendEngine.submitAttendanceRegistration(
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
        throw UniSdkException(UniSdkErrorCode.ATTENDANCE_REGISTER_FAILED)
    }

    return root?.firstString("messaggio", "message")?.takeIf { it.isNotBlank() }
        ?: localized(Res.string.backend_attendance_register_success)
}

internal suspend fun UniBackendEngine.fetchAttendanceHistory(
    user: BackendUser,
): List<AttendanceRecord> {
    val payload = loadAttendancePayload(user) ?: return emptyList()
    return parseAttendanceHistory(payload)
}

internal fun UniBackendEngine.parseAttendanceHistory(
    payload: JsonElement?,
): List<AttendanceRecord> {
    return extractAttendanceObjects(payload).mapNotNull { item ->
        val info = item.objectOrNull("info")
        val teaching =
            info?.objectOrNull("insegnamento")
                ?: item.objectOrNull("insegnamento")
                ?: item.objectOrNull("teaching")
                ?: item.objectOrNull("course")
        val lesson =
            info?.objectOrNull("lezione")
                ?: item.objectOrNull("lezione")
                ?: item.objectOrNull("lesson")
        val teacher =
            info?.objectOrNull("docente")
                ?: item.objectOrNull("docente")
                ?: item.objectOrNull("teacher")
        val courseName =
            teaching?.firstString("adDes", "ad_des", "description", "des", "nome", "name")
                ?: info?.firstString("insegnamento", "materia", "adDes", "description", "nome")
                ?: item.firstString("insegnamento", "materia", "adDes", "description", "nome")
                ?: return@mapNotNull null

        AttendanceRecord(
            id = item.firstString("id", "idPresenza", "id_presenza", "attendanceId"),
            teachingActivityId =
                item.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID")
                    ?: teaching?.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID"),
            courseName = courseName,
            status =
                item.firstString("stato", "status", "esito", "result")
                    ?: info?.firstString("stato", "status", "esito", "result"),
            occurredAt =
                item.firstString("attendanceDateTime", "dataPresenza", "data_presenza", "data", "date", "timestamp")
                    ?: info?.firstString("attendanceDateTime", "dataPresenza", "data_presenza", "data", "date", "timestamp")
                    ?: lesson?.firstString("dataLezione", "data_lezione", "data", "date", "dataInizio"),
            startTime = lesson?.firstString("oraInizio", "ora_inizio", "orarioInizio", "inizio", "startTime"),
            endTime = lesson?.firstString("oraFine", "ora_fine", "orarioFine", "fine", "endTime"),
            teacherName = buildTeacherName(teacher),
            room =
                lesson?.firstString("aula", "aula_nome", "nomeAula", "room", "luogo", "sede", "edificio")
                    ?: info?.firstString("aula", "aula_nome", "nomeAula", "room", "luogo", "sede", "edificio"),
            note = item.firstString("note", "messaggio", "message") ?: info?.firstString("note", "messaggio", "message"),
            durationHours = parseDecimalHours(lesson?.firstString("durata_ore", "durataOre", "durata", "duration")),
            courseTotalHours = parseDecimalHours(teaching?.firstString("ore", "oreTotali", "ore_totali", "hours")),
            locationVerified =
                item.firstBoolean("locationVerified", "isLocationVerified", "verifiedLocation")
                    ?: info?.firstBoolean("locationVerified", "isLocationVerified", "verifiedLocation"),
            locationCode =
                item.firstString("locationCode", "codicePosizione", "locationStatus")
                    ?: info?.firstString("locationCode", "codicePosizione", "locationStatus"),
        )
    }
}

internal suspend fun UniBackendEngine.loadAttendancePayload(user: BackendUser): JsonElement? {
    val token = user.token ?: return null
    val password = user.password ?: return null
    val payload = buildJsonObject {
        put("token", token)
        put("pass", password)
    }

    val attendanceResponse =
        optionalRemoteValue {
            postJson(ApiConfig.attendanceEndpoint, payload).also { response ->
                val failure = response.backendFailure(UniSdkErrorCode.REMOTE_REQUEST_FAILED)
                if (failure?.errorCode in setOf(UniSdkErrorCode.SESSION_INVALID, UniSdkErrorCode.PASSWORD_INVALID)) {
                    throw failure!!
                }
            }
        }
    val locationResponse =
        optionalRemoteValue { postJson(ApiConfig.locationEndpoint, payload) }

    if (attendanceResponse == null && locationResponse == null) {
        return null
    }

    val attendancePayload =
        attendanceResponse?.takeIf { it.statusCode in 200..299 }?.payload
    val locationPayload =
        locationResponse?.takeIf { it.statusCode in 200..299 }?.payload

    if (attendancePayload == null && locationPayload == null) {
        return null
    }

    return buildJsonObject {
        attendancePayload?.let { put("attendancePayload", it) }
        locationPayload?.let { put("locationPayload", it) }
    }
}

private fun UniBackendEngine.extractAttendanceObjects(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    fun addCandidate(item: JsonObject) {
        val info = item.objectOrNull("info")
        val teaching = item.objectOrNull("insegnamento")
        val lesson = item.objectOrNull("lezione")
        val teacher = item.objectOrNull("docente")
        val infoTeaching = info?.objectOrNull("insegnamento")
        val infoLesson = info?.objectOrNull("lezione")
        val infoTeacher = info?.objectOrNull("docente")
        val hasNestedAttendance =
            teaching != null ||
                    lesson != null ||
                    teacher != null ||
                    infoTeaching != null ||
                    infoLesson != null ||
                    infoTeacher != null
        val hasFlatTitle =
            item.firstString(
                "insegnamento",
                "materia",
                "adDes",
                "ad_des",
                "description",
                "nome",
                "name",
                "modulo",
                "des",
            ) != null ||
                    info?.firstString(
                        "insegnamento",
                        "materia",
                        "adDes",
                        "ad_des",
                        "description",
                        "nome",
                        "name",
                        "modulo",
                        "des",
                    ) != null ||
                    infoTeaching?.firstString(
                        "adDes",
                        "ad_des",
                        "description",
                        "des",
                        "nome",
                        "name",
                        "insegnamento",
                        "materia",
                    ) != null ||
                    item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString("adDes", "des") != null
        val hasDate =
            item.firstString(
                "attendanceDateTime",
                "dataPresenza",
                "data_presenza",
                "data",
                "date",
                "timestamp",
            ) != null ||
                    info?.firstString(
                        "attendanceDateTime",
                        "dataPresenza",
                        "data_presenza",
                        "data",
                        "date",
                        "timestamp",
                    ) != null ||
                    lesson?.firstString(
                        "dataLezione",
                        "data_lezione",
                        "data",
                        "date",
                        "dataInizio",
                        "data_inizio",
                        "inizio",
                    ) != null ||
                    infoLesson?.firstString(
                        "dataLezione",
                        "data_lezione",
                        "data",
                        "date",
                        "dataInizio",
                        "data_inizio",
                        "inizio",
                    ) != null
        val hasStatus =
            item.firstString(
                "stato",
                "status",
                "esito",
                "result",
                "locationCode",
                "location_code",
            ) != null ||
                    info?.firstString(
                        "stato",
                        "status",
                        "esito",
                        "result",
                        "locationCode",
                        "location_code",
                    ) != null ||
                    item.firstBoolean(
                        "locationVerified",
                        "isLocationVerified",
                        "verifiedLocation"
                    ) != null ||
                    info?.firstBoolean(
                        "locationVerified",
                        "isLocationVerified",
                        "verifiedLocation",
                    ) != null

        if (!hasNestedAttendance && !(hasFlatTitle && (hasDate || hasStatus))) {
            return
        }

        val dedupeDate =
            item.firstString(
                "attendanceDateTime",
                "dataPresenza",
                "data_presenza",
                "data",
                "date",
                "timestamp",
            )
                ?: info?.firstString(
                    "attendanceDateTime",
                    "dataPresenza",
                    "data_presenza",
                    "data",
                    "date",
                    "timestamp",
                )
                ?: lesson?.firstString(
                    "dataLezione",
                    "data_lezione",
                    "data",
                    "date",
                    "dataInizio",
                    "data_inizio",
                    "inizio",
                )
                ?: infoLesson?.firstString(
                    "dataLezione",
                    "data_lezione",
                    "data",
                    "date",
                    "dataInizio",
                    "data_inizio",
                    "inizio",
                )
        val dedupeCourse =
            infoTeaching?.firstString(
                "adCod",
                "ad_cod",
                "adDes",
                "ad_des",
                "des",
            )
                ?: teaching?.firstString(
                    "adCod",
                    "ad_cod",
                    "adDes",
                    "ad_des",
                    "des",
                )
                ?: item.firstString(
                    "adCod",
                    "ad_cod",
                    "adDes",
                    "ad_des",
                    "insegnamento",
                    "materia",
                )
        val dedupeStart =
            lesson?.firstString(
                "oraInizio",
                "ora_inizio",
                "orarioInizio",
                "inizio",
                "startTime",
            )
                ?: infoLesson?.firstString(
                    "oraInizio",
                    "ora_inizio",
                    "orarioInizio",
                    "inizio",
                    "startTime",
                )
        val dedupeEnd =
            lesson?.firstString(
                "oraFine",
                "ora_fine",
                "orarioFine",
                "fine",
                "endTime",
            )
                ?: infoLesson?.firstString(
                    "oraFine",
                    "ora_fine",
                    "orarioFine",
                    "fine",
                    "endTime",
                )
        val dedupeKey =
            listOfNotNull(
                dedupeDate,
                dedupeCourse,
                dedupeStart,
                dedupeEnd,
                item.firstString(
                    "id",
                    "idPresenza",
                    "id_presenza",
                    "attendanceId"
                ),
            )
                .joinToString("|")
                .ifBlank { item.toString() }
        if (seen.add(dedupeKey)) {
            collected += item
        }
    }

    fun walk(element: JsonElement?) {
        when (element) {
            is JsonObject -> {
                addCandidate(element)
                element.values.forEach(::walk)
            }

            is JsonArray -> element.forEach(::walk)
            is JsonPrimitive -> {
                val content = element.contentOrNull?.trim() ?: return
                if (content.startsWith("{") || content.startsWith("[")) {
                    walk(parseJson(content))
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return if (collected.isNotEmpty()) {
        collected
    } else {
        extractObjects(payload)
    }
}

private fun UniBackendEngine.buildTeacherName(teacher: JsonObject?): String? {
    if (teacher == null) {
        return null
    }
    return listOfNotNull(
        teacher.firstString("nome", "name"),
        teacher.firstString("cognome", "surname"),
    )
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .ifBlank { null }
}

private fun UniBackendEngine.parseDecimalHours(raw: String?): Double? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return value.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0.0 }
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
