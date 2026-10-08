package com.anto426.unisdk.backend.remote.legacy

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.backend.remote.migration.LegacyFeatureItem
import com.anto426.unisdk.backend.remote.migration.extractGenericFeatureItems
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.logging.AppLog
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.AttendanceRecord
import com.anto426.unisdk.backend.model.CareerExamData
import com.anto426.unisdk.backend.model.ExamRoundBookingState
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.SurveyAnswerBodyDto
import com.anto426.unisdk.backend.model.SurveyAnswerOptionData
import com.anto426.unisdk.backend.model.SurveyFirstPageData
import com.anto426.unisdk.backend.model.SurveyPageData
import com.anto426.unisdk.backend.model.SurveyQuestionData
import com.anto426.unisdk.backend.model.SurveySaveRequest
import com.anto426.unisdk.backend.model.UniversityContact
import com.anto426.unisdk.backend.model.UniversityNews
import com.anto426.unisdk.transport.TransportBooking
import com.anto426.unisdk.backend.model.resolveExamRoundBookingState
import com.anto426.unisdk.platform.APP_CHANNEL_STABLE
import com.anto426.unisdk.platform.APP_TRACK_DEBUG
import com.anto426.unisdk.platform.APP_TRACK_RELEASE
import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.cachePushSessionToken
import com.anto426.unisdk.platform.currentDeviceAuthorizationUid
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentEpochMillis
import com.anto426.unisdk.platform.currentOsVersionLabel
import com.anto426.unisdk.platform.currentPushNotificationsToken
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.cookies.cookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.math.abs

internal suspend fun RemoteUniBackendServiceEngine.loadAttendanceHistoryByCategory(
    user: BackendUser,
): List<AttendanceRecord> {
    val payload = loadAttendancePayload(user) ?: return emptyList()
    return parseAttendanceHistory(payload)
}

internal fun RemoteUniBackendServiceEngine.parseAttendanceHistory(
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

internal suspend fun RemoteUniBackendServiceEngine.loadUniversityContactsByCategory(
    user: BackendUser,
): List<UniversityContact> {
    return parseUniversityContacts(getSyncJson(user, SyncServiceId.CONTACTS))
}

internal fun RemoteUniBackendServiceEngine.parseUniversityContacts(
    payload: JsonElement?,
): List<UniversityContact> {
    return extractContactObjects(payload).mapNotNull { item ->
        val firstName = item.firstString("nome", "name")?.trim()?.takeIf { it.isNotBlank() }
        val lastName = item.firstString("cognome", "surname")?.trim()?.takeIf { it.isNotBlank() }
        val email = item.firstString("email_utente", "email", "mail", "emailAddress")?.trim()?.takeIf { it.isNotBlank() }
        val organization = item.firstString("struttura", "structure", "organization", "afferenza")?.trim()?.takeIf { it.isNotBlank() }
        val displayName = listOfNotNull(firstName, lastName).joinToString(" ").ifBlank {
            item.firstString("fullname", "fullName", "displayName")?.trim().orEmpty()
        }.ifBlank {
            organization ?: email ?: return@mapNotNull null
        }
        UniversityContact(
            id = item.firstString("id", "contactId", "userId")?.trim(),
            firstName = firstName,
            lastName = lastName,
            displayName = displayName,
            email = email,
            phones = contactPhoneNumbers(item),
            organization = organization,
            address = item.firstString("indirizzo", "address")?.trim(),
            building = item.firstString("edificio", "building", "sede", "office")?.trim(),
            city = item.firstString("citta", "city", "localita")?.trim(),
            role = item.firstString("ruolo", "qualifica", "role")?.trim(),
            officeHours = item.firstString("orarioRicevimento", "ricevimento", "officeHours")?.trim(),
        )
    }.distinctBy { contact ->
        // Compare complete records so repeated wrappers do not hide additional
        // numbers, locations or people with a shared email. Phone order is not
        // part of identity; retain the first record's display order.
        contact.copy(phones = contact.phones.sorted())
    }
}

private fun RemoteUniBackendServiceEngine.contactPhoneNumbers(item: JsonObject): List<String> {
    val fields = listOfNotNull(
        item.firstString("externalTelephone"), item.firstString("telefonoEsterno"), item.firstString("telEsterno"),
        item.firstString("tel1"), item.firstString("tel2"),
        item.firstString("tel3"), item.firstString("tel4"),
        item.firstString("telefono"), item.firstString("telephone"), item.firstString("phone"),
        item.firstString("phoneNumber"), item.firstString("numeroTelefono"),
        item.firstString("mobile"), item.firstString("cellulare"), item.firstString("mobilePhone"),
        item.firstString("internalTelephone"), item.firstString("telefonoInterno"),
        item.firstString("telInterno"), item.firstString("interno"),
    ) + listOfNotNull(item["phones"], item["phoneNumbers"]).flatMap { value ->
        (value as? JsonArray)?.mapNotNull { entry ->
            when (entry) {
                is JsonPrimitive -> entry.contentOrNull()
                is JsonObject -> entry.firstString("number", "value", "phone")
                else -> null
            }
        }.orEmpty()
    }
    val numbers = fields.flatMap { field ->
        field.split(';', '\n').flatMap { part ->
            val slashParts = part.split(" / ")
            if (slashParts.size > 1 && slashParts.all { value -> value.count(Char::isDigit) >= 6 }) slashParts
            else listOf(part)
        }
    }.map(String::trim).filter(String::isNotBlank).distinct()
    // A short extension is useful in the details, but must not displace a
    // complete public number as the primary call action.
    val (complete, extensions) = numbers.partition { it.count(Char::isDigit) >= 7 }
    return complete + extensions
}

internal suspend fun RemoteUniBackendServiceEngine.loadUniversityNewsByCategory(
    user: BackendUser,
): List<UniversityNews> {
    val payload = loadNewsPayload(user) ?: return emptyList()
    return parseUniversityNews(payload)
}

internal fun RemoteUniBackendServiceEngine.parseUniversityNews(
    payload: JsonElement?,
): List<UniversityNews> {
    return extractObjectsDeep(payload).mapNotNull { item ->
        val title =
            normalizeNewsText(item.firstString("title", "titolo", "newsTitle"))
                ?: normalizeNewsText(item.firstString("messaggio", "message"))
                ?: return@mapNotNull null
        UniversityNews(
            id = item.firstString("id", "newsId"),
            title = title,
            summary = normalizeNewsText(item.firstString("descrizione", "description", "summary")),
            content = normalizeNewsText(item.firstString("contenuto", "content", "messaggio", "message")),
            publishedAt = item.firstString("data", "date", "dataPubblicazione"),
            category = newsTypeLabel(item.firstString("tipo", "type", "categoria", "newsType"))
                ?: newsTypeLabel(item.firstString("__newsSourceType"))
                ?: item.firstString("tipo", "type", "categoria", "newsType"),
            sourceUrl = item.firstString("link", "url"),
        )
    }.distinctBy { listOf(it.id, it.title, it.publishedAt).joinToString("|") }
}

internal suspend fun RemoteUniBackendServiceEngine.loadAttendancePayload(user: BackendUser): JsonElement? {
    val token = user.token ?: return null
    val password = user.password ?: return null
    val payload = buildJsonObject {
        put("token", token)
        put("pass", password)
    }

    val attendanceResponse =
        runCatching { postJson(ApiConfig.attendanceEndpoint, payload) }.getOrNull()
    val locationResponse =
        runCatching { postJson(ApiConfig.locationEndpoint, payload) }.getOrNull()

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

internal fun RemoteUniBackendServiceEngine.extractAttendanceItems(payload: JsonElement?): List<LegacyFeatureItem> {
    val root = payload as? JsonObject
    val attendancePayload = root?.get("attendancePayload") ?: payload
    val items =
        extractAttendanceObjects(attendancePayload).mapIndexedNotNull { _, item ->
            val info = item.objectOrNull("info")
            val teaching =
                info?.objectOrNull("insegnamento")
                    ?: item.objectOrNull("insegnamento")
                    ?: item.objectOrNull("teaching")
                    ?: item.objectOrNull("course")
                    ?: item.objectOrNull("corso")
            val lesson =
                info?.objectOrNull("lezione")
                    ?: item.objectOrNull("lezione")
                    ?: item.objectOrNull("lesson")
            val teacher =
                info?.objectOrNull("docente")
                    ?: item.objectOrNull("docente")
                    ?: item.objectOrNull("teacher")

            val title =
                teaching?.firstString(
                    "adDes",
                    "ad_des",
                    "description",
                    "des",
                    "nome",
                    "name",
                    "insegnamento",
                    "materia",
                )
                    ?: info?.firstString(
                        "insegnamento",
                        "materia",
                        "adDes",
                        "ad_des",
                        "description",
                        "nome",
                        "name",
                        "modulo",
                        "des",
                    )
                    ?: item.firstString(
                        "insegnamento",
                        "materia",
                        "adDes",
                        "ad_des",
                        "description",
                        "nome",
                        "name",
                        "modulo",
                        "des",
                    )
                    ?: item.objectOrNull(
                        "chiaveADContestualizzata"
                    )
                        ?.firstString("adDes", "des")
            if (title.isNullOrBlank()) {
                return@mapIndexedNotNull null
            }

            val locationStatus =
                resolveAttendanceLocationStatus(item)
                    ?: info?.let { resolveAttendanceLocationStatus(it) }
            val status =
                item.firstString("stato", "status", "esito", "result")
                    ?: info?.firstString(
                        "stato",
                        "status",
                        "esito",
                        "result",
                    )
                    ?: locationStatus

            val date =
                normalizeDateTime(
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
                        ),
                )
            val timeRange = buildAttendanceTimeRange(lesson)
            val teacherName = buildTeacherName(teacher)

            val subtitle =
                listOfNotNull(
                    status,
                    date,
                    timeRange,
                    teacherName?.let { "Docente: $it" },
                )
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
                    .ifBlank { null }

            val room =
                lesson?.firstString(
                    "aula",
                    "aula_nome",
                    "nomeAula",
                    "room",
                    "luogo",
                    "sede",
                    "edificio",
                    "location"
                )
                    ?: info?.firstString(
                        "aula",
                        "aula_nome",
                        "nomeAula",
                        "room",
                        "luogo",
                        "sede",
                        "edificio",
                        "location",
                    )
                    ?: item.firstString(
                        "aula",
                        "aula_nome",
                        "nomeAula",
                        "room",
                        "luogo",
                        "sede",
                        "edificio",
                        "location"
                    )
            val note =
                item.firstString("note", "messaggio", "message")
                    ?: info?.firstString(
                        "note",
                        "messaggio",
                        "message",
                    )
            val attendanceId =
                item.firstString(
                    "id",
                    "idPresenza",
                    "id_presenza",
                    "attendanceId",
                )
            val durationHours =
                parseDecimalHours(
                    lesson?.firstString(
                        "durata_ore",
                        "durataOre",
                        "durata",
                        "duration"
                    ),
                )
            val courseTotalHours =
                parseDecimalHours(
                    teaching?.firstString(
                        "ore",
                        "oreTotali",
                        "ore_totali",
                        "hours"
                    )
                        ?: item.firstString(
                            "ore",
                            "oreTotali",
                            "ore_totali",
                            "hours"
                        ),
                )
            val detail =
                listOfNotNull(
                    room,
                    durationHours?.let {
                        "Durata ${formatHours(it)}h"
                    },
                    courseTotalHours?.let {
                        "Ore corso ${formatHours(it)}h"
                    },
                    locationStatus?.takeIf { it != status },
                    note,
                    attendanceId?.let { "ID $it" },
                )
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                    .ifBlank { null }

            LegacyFeatureItem(
                title = title,
                subtitle = subtitle,
                detail = detail,
                adsceId =
                    item.firstString(
                        "adsceId",
                        "ADSCE_ID",
                        "adId",
                        "AD_ID"
                    )
                        ?: teaching?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adId",
                            "AD_ID",
                        )
                        ?: item.objectOrNull(
                            "chiaveADContestualizzata"
                        )
                            ?.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                            ),
            )
        }
    // Do not fallback to generic feature parsing here, otherwise UI shows
    // placeholder titles like "Elemento 1" for invalid/raw survey payloads.
    return items
}

private fun RemoteUniBackendServiceEngine.extractAttendanceObjects(payload: JsonElement?): List<JsonObject> {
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
                val content = element.contentOrNull()?.trim() ?: return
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

private fun RemoteUniBackendServiceEngine.resolveAttendanceLocationStatus(item: JsonObject): String? {
    val verified =
        item.firstBoolean(
            "locationVerified",
            "isLocationVerified",
            "verifiedLocation"
        )
    val locationCode =
        item.firstString("locationCode", "codicePosizione", "locationStatus")
    if (verified == false || locationCode == "0") {
        return "Posizione non verificata"
    }
    if (verified == true || !locationCode.isNullOrBlank()) {
        return if (locationCode == "2") {
            "Posizione validata in aula"
        } else {
            "Posizione verificata"
        }
    }
    return null
}

private fun RemoteUniBackendServiceEngine.buildAttendanceTimeRange(lesson: JsonObject?): String? {
    val start =
        normalizeClockValue(
            lesson?.firstString(
                "oraInizio",
                "ora_inizio",
                "orarioInizio",
                "inizio",
                "startTime",
            ),
        )
    val end =
        normalizeClockValue(
            lesson?.firstString(
                "oraFine",
                "ora_fine",
                "orarioFine",
                "fine",
                "endTime",
            ),
        )

    return when {
        start != null && end != null -> "$start-$end"
        start != null -> start
        end != null -> end
        else -> null
    }
}

private fun RemoteUniBackendServiceEngine.buildTeacherName(teacher: JsonObject?): String? {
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

private fun RemoteUniBackendServiceEngine.parseDecimalHours(raw: String?): Double? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return value.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0.0 }
}

private fun RemoteUniBackendServiceEngine.formatHours(value: Double): String {
    val intValue = value.toInt().toDouble()
    return if (abs(value - intValue) < 0.0001) {
        intValue.toInt().toString()
    } else {
        value.toString()
    }
}

internal fun RemoteUniBackendServiceEngine.extractContactItems(payload: JsonElement?): List<LegacyFeatureItem> {
    val contactObjects = extractContactObjects(payload)
    val items =
        contactObjects.mapIndexed { index, item ->
            val fullName =
                listOf(
                    item.firstString("cognome", "surname"),
                    item.firstString("nome", "name"),
                )
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" ")
                    .trim()

            val title =
                if (fullName.isNotBlank()) {
                    fullName
                } else {
                    item.firstString(
                        "struttura",
                        "structure",
                        "email_utente",
                        "email"
                    )
                        ?: "Contatto ${index + 1}"
                }

            val subtitle =
                item.firstString("email_utente", "email")
                    ?: listOfNotNull(
                        item.firstString(
                            "tel1",
                            "tel2",
                            "tel3",
                            "tel4",
                            "telefono",
                            "phone",
                            "mobile",
                        ),
                        item.firstString(
                            "edificio",
                            "building"
                        ),
                        item.firstString("citta", "city"),
                    )
                        .filter { it.isNotBlank() }
                        .joinToString(" - ")
                        .ifBlank { null }

            val phones =
                listOfNotNull(
                    item.firstString("tel1"),
                    item.firstString("tel2"),
                    item.firstString("tel3"),
                    item.firstString("tel4"),
                    item.firstString("telefono"),
                    item.firstString("phone"),
                    item.firstString("mobile"),
                )
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()

            val phoneDetail =
                phones
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(separator = " | ", prefix = "Tel: ")

            val detail =
                listOfNotNull(
                    item.firstString("struttura", "structure"),
                    item.firstString("indirizzo", "address"),
                    phoneDetail,
                )
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                    .ifBlank { null }

            LegacyFeatureItem(
                title = title,
                subtitle = subtitle,
                detail = detail,
                adsceId =
                    item.firstString(
                        "adsceId",
                        "ADSCE_ID",
                        "adId",
                        "AD_ID",
                        "idRigaLibretto",
                        "adCod",
                    )
                        ?: item.objectOrNull(
                            "chiaveADContestualizzata"
                        )
                            ?.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "adCod",
                                "id",
                            ),
            )
        }
    return items
}

private fun RemoteUniBackendServiceEngine.extractContactObjects(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()

    fun addContactCandidate(item: JsonObject) {
        // Every valid contact needs a name, organization or email. Recognize the
        // same aliases here as in the domain parser; deduplicate after mapping.
        val hasContactFields =
            item.firstString(
                "nome",
                "name",
                "cognome",
                "surname",
                "email_utente",
                "email",
                "struttura",
                "structure",
                "fullname",
                "fullName",
                "displayName",
                "organization",
            ) != null
        if (hasContactFields) {
            collected += item
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonObject -> {
                addContactCandidate(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if (content.startsWith("{") || content.startsWith("[")) {
                    val nested = parseJson(content)
                    walk(nested)
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return collected
}

internal fun RemoteUniBackendServiceEngine.extractNewsItems(payload: JsonElement?): List<LegacyFeatureItem> {
    val seen = mutableSetOf<String>()
    val items =
        extractObjectsDeep(payload)
            .mapNotNull { item ->
                val normalizedTitle =
                    normalizeNewsText(
                        item.firstString(
                            "title",
                            "titolo",
                            "newsTitle",
                        )
                    )
                val normalizedMessage =
                    normalizeNewsText(
                        item.firstString(
                            "messaggio",
                            "message",
                        )
                    )
                val normalizedContent =
                    normalizeNewsText(
                        item.firstString(
                            "contenuto",
                            "content",
                        )
                    )
                val summary =
                    normalizeNewsText(
                        item.firstString(
                            "descrizione",
                            "description",
                        )
                    )

                // Legacy app preview extraction: title -> message ->
                // content,
                // but skip URL-only values that would render as broken
                // preview text.
                val previewSource =
                    firstNonLinkNewsText(
                        normalizedTitle,
                        normalizedMessage,
                        normalizedContent,
                        summary,
                    )
                        ?: return@mapNotNull null
                val previewText = previewSource.take(120)

                val dateRaw =
                    item.firstString(
                        "data",
                        "date",
                        "dataPubblicazione"
                    )
                val date = normalizeDateTime(dateRaw)
                val typeLabel =
                    newsTypeLabel(
                        item.firstString(
                            "tipo",
                            "type",
                            "__newsSourceType",
                            "categoria",
                            "newsType",
                        ),
                    )
                val subtitle =
                    listOfNotNull(typeLabel, date)
                        .filter { it.isNotBlank() }
                        .joinToString(" - ")
                        .ifBlank { null }

                val link = item.firstString("link", "url")
                val fullSource =
                    firstNonLinkNewsText(
                        normalizedContent,
                        normalizedMessage,
                        normalizedTitle,
                        summary,
                    )
                val fullText = formatNewsText(fullSource)
                val detail =
                    buildString {
                        if (!summary.isNullOrBlank() &&
                            summary != fullText
                        ) {
                            append(summary)
                            append("\n\n")
                        }
                        append(fullText)
                        if (!link.isNullOrBlank()) {
                            append("\n\nFonte: ")
                            append(link)
                        }
                    }
                        .trim()
                        .ifBlank { null }

                val dedupeKey =
                    listOf(
                        item.firstString("id")
                            ?.trim()
                            .orEmpty(),
                        typeLabel.orEmpty(),
                        date.orEmpty(),
                        previewText,
                    )
                        .joinToString("|")
                if (!seen.add(dedupeKey)) {
                    return@mapNotNull null
                }

                val sortKey = parseDateTimeForSort(dateRaw)
                sortKey to
                        LegacyFeatureItem(
                            title = previewText,
                            subtitle = subtitle,
                            detail = detail,
                        )
            }
            .sortedByDescending { it.first }
            .map { it.second }
    return if (items.isNotEmpty()) items else extractGenericFeatureItems(payload)
}

internal suspend fun RemoteUniBackendServiceEngine.loadNewsPayload(user: BackendUser): JsonElement? =
    coroutineScope {
        val ateneoDeferred = async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS) }
        val departmentDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_DEPARTMENT) }
        val courseDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_COURSE) }
        val ateneoArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_UNIVERSITY)
            }
        val departmentArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_DEPARTMENT)
            }
        val courseArchiveDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_COURSE) }
        val latestDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.LATEST_NEWS) }

        val ateneo = ateneoDeferred.await()
        val department = departmentDeferred.await()
        val course = courseDeferred.await()
        val ateneoArchive = ateneoArchiveDeferred.await()
        val departmentArchive = departmentArchiveDeferred.await()
        val courseArchive = courseArchiveDeferred.await()
        val latest = latestDeferred.await()

        val allNewsObjects =
            (collectNewsObjects(ateneo, "Ateneo") +
                    collectNewsObjects(department, "Dipartimento") +
                    collectNewsObjects(course, "Corso di studi") +
                    collectNewsObjects(ateneoArchive, "Ateneo") +
                    collectNewsObjects(departmentArchive, "Dipartimento") +
                    collectNewsObjects(courseArchive, "Corso di studi") +
                    collectNewsObjects(latest, null))
                .distinctBy { item ->
                    listOf(
                        item.firstString("id")?.trim().orEmpty(),
                        item.firstString(
                            "title",
                            "titolo",
                            "newsTitle"
                        )
                            ?.trim()
                            .orEmpty(),
                        item.firstString(
                            "data",
                            "date",
                            "dataPubblicazione"
                        )
                            ?.trim()
                            .orEmpty(),
                        item.firstString(
                            "tipo",
                            "type",
                            "__newsSourceType",
                        )
                            ?.trim()
                            .orEmpty(),
                    )
                        .joinToString("|")
                }

        if (allNewsObjects.isEmpty()) {
            return@coroutineScope null
        }
        return@coroutineScope JsonArray(allNewsObjects)
    }

private suspend fun RemoteUniBackendServiceEngine.loadNewsPayloadFromSync(
    user: BackendUser,
    serviceId: Int,
): JsonElement? {
    // Asset legacy: sync NEWS requests are sent with `params: null`.
    return withTimeoutOrNull(8_000) {
        runCatching { loadFeatureFromSyncWithNullParams(user, serviceId) }.getOrNull()
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadFeatureFromSyncWithNullParams(
    user: BackendUser,
    serviceId: Int,
): JsonElement? {
    val token =
        user.token ?: throw UniSdkException(UniSdkErrorCode.TOKEN_MISSING.value)
    val password =
        user.password
            ?: throw UniSdkException(UniSdkErrorCode.PASSWORD_MISSING.value)
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uuid"
    val payload = buildJsonObject {
        put("token", token)
        put("uuid", deviceUid)
        put("id_servizio", serviceId)
        put("pass", password)
        put("params", JsonNull)
    }

    val response = postJson(ApiConfig.syncServiceEndpoint, payload)
    if (response.statusCode !in 200..299) {
        return null
    }
    return response.payload
}

private fun RemoteUniBackendServiceEngine.collectNewsObjects(
    payload: JsonElement?,
    fallbackType: String?,
): List<JsonObject> {
    return extractObjectsDeep(payload).map { item ->
        val explicitType =
            item.firstString(
                "tipo",
                "type",
                "__newsSourceType",
                "categoria",
                "newsType",
            )
        if (newsTypeLabel(explicitType) != null || fallbackType.isNullOrBlank()) {
            return@map item
        }
        val mutable = item.toMutableMap()
        mutable["__newsSourceType"] = JsonPrimitive(fallbackType)
        JsonObject(mutable)
    }
}

private fun RemoteUniBackendServiceEngine.newsTypeLabel(raw: String?): String? {
    val normalized = raw?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    val numeric = normalized.toDoubleOrNull()?.toInt()
    return when {
        numeric in setOf(1, 6, 16, 28) ||
                normalized in
                setOf(
                    "1",
                    "6",
                    "16",
                    "28",
                    "ateneo",
                    "university",
                    "uni",
                ) -> "Ateneo"

        numeric in setOf(2, 14, 26) ||
                normalized in
                setOf(
                    "2",
                    "14",
                    "26",
                    "dip",
                    "dipartimento",
                    "department",
                    "dept",
                ) -> "Dipartimento"

        numeric in setOf(3, 15, 27) ||
                normalized in
                setOf(
                    "3",
                    "15",
                    "27",
                    "cds",
                    "corso",
                    "corso di studi",
                    "course",
                ) -> "Corso di studi"

        else -> null
    }
}

private fun RemoteUniBackendServiceEngine.firstNonLinkNewsText(vararg candidates: String?): String? {
    return candidates
        .asSequence()
        .mapNotNull { it?.trim()?.takeIf { value -> value.isNotBlank() } }
        .firstOrNull { candidate -> !isLikelyUrlOnly(candidate) }
        ?: candidates
            .asSequence()
            .mapNotNull { it?.trim()?.takeIf { value -> value.isNotBlank() } }
            .firstOrNull()
}

private fun RemoteUniBackendServiceEngine.isLikelyUrlOnly(value: String): Boolean {
    val compact = value.trim()
    if (compact.contains(' ')) {
        return false
    }
    return compact.startsWith("http://", ignoreCase = true) ||
            compact.startsWith("https://", ignoreCase = true) ||
            compact.startsWith("www.", ignoreCase = true)
}

private fun RemoteUniBackendServiceEngine.normalizeNewsText(raw: String?): String? {
    val input = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val withLines =
        input.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\r\n", "\n")
    val withoutTags = withLines.replace(Regex("<[^>]+>"), " ")
    val normalized =
        withoutTags
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'", ignoreCase = true)
            .replace(Regex("[\\t ]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    return normalized.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.formatNewsText(raw: String?): String {
    val normalized = normalizeNewsText(raw)
    return normalized?.takeIf { it.isNotBlank() }
        ?: backendString(Res.string.backend_content_not_available)
}
