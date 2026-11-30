package com.anto426.unisdk.internal.professor

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstDelimitedString
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.mergeDateAndTime
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.normalizeDateTime
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.parseDateTimeForSort
import com.anto426.unisdk.model.ProfessorCommissionMember
import com.anto426.unisdk.model.ProfessorContentItem
import com.anto426.unisdk.model.ProfessorExamBooking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
internal fun UniBackendEngine.extractProfessorExamRoundsItemsV2(payload: JsonElement?): List<ProfessorContentItem> {
    val items =
        extractObjectsDeep(payload)
            .mapNotNull { item ->
                val teachingTitle =
                    item.firstString(
                        "INSEGNAMENTO",
                        "DES_AD",
                        "ad_des",
                        "adDes",
                        "insegnamento",
                        "teaching",
                        "des",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val description =
                    item.firstString(
                        "description",
                        "DESCRIZIONE",
                        "adDescr",
                        "insegnamentoDes",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val title = teachingTitle ?: description ?: return@mapNotNull null
                val courseOfStudy =
                    item.firstString(
                        "DES_CDS",
                        "CORSO",
                        "cdsDes",
                        "CDS_DES",
                        "cds",
                        "corso",
                        "course",
                        "courseOfStudy",
                        "degreeCourse",
                        "cdsDescription",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val date =
                    item.firstString(
                        "dataInizioApp",
                        "data_inizio_app",
                        "date",
                        "dataApp",
                        "data",
                        "startingDate",
                        "DATA_INIZIO_APP",
                        "DATA",
                    )
                val time =
                    item.firstString(
                        "oraEsa",
                        "ora_esa",
                        "examTime",
                        "ora",
                        "hour",
                        "ORA",
                    )
                val dateTime =
                    mergeDateAndTime(date, time)
                        .trim()
                        .takeIf { it.isNotBlank() }
                val registrationStart =
                    normalizeDate(
                        item.firstString(
                            "DATA_INIZIO_ISCR",
                            "registrationStartingDate",
                            "dataInizioPrenotazioni",
                            "dataInizioIscr",
                            "bookingStartDate",
                        ),
                    )
                val registrationEnd =
                    normalizeDate(
                        item.firstString(
                            "DATA_FINE_ISCR",
                            "registrationEndingDate",
                            "dataFinePrenotazioni",
                            "dataFineIscr",
                            "bookingEndDate",
                        ),
                    )
                val bookableWindow =
                    listOfNotNull(registrationStart, registrationEnd)
                        .joinToString(" - ")
                        .ifBlank { null }
                val code =
                    item.firstString(
                        "COD_AD",
                        "COD",
                        "adCod",
                        "AD_COD",
                        "code",
                        "codice",
                        "courseCode",
                        "adId",
                        "AD_ID",
                    )
                        ?: item.objectOrNull("chiaveADContestualizzata")
                            ?.firstString(
                                "adCod",
                                "AD_COD",
                                "code",
                                "codice",
                                "adId",
                                "AD_ID",
                            )
                val role =
                    item.firstString(
                        "RUOLO",
                        "ruolo",
                        "roleDes",
                        "roleDescription",
                        "role",
                    )
                val verbalization =
                    item.firstString(
                        "TIPO_GESTIONE",
                        "verbalizzazione",
                        "verbalizzazioneDes",
                        "verbalization",
                        "verbalizationDes",
                        "verbalizationType",
                        "verbalizationTypeDes",
                        "tipoVerbalizzazione",
                        "tipoVerbalizzazioneDes",
                        "managementType",
                        "modalitaVerbalizzazione",
                    )
                val examType =
                    item.firstString(
                        "TIPO_APPELLO",
                        "TIPO_ESAME",
                        "tipoAppelloDes",
                        "tipoAppello",
                        "examType",
                        "examTypeDes",
                        "typeDescription",
                        "registrationTypeDes",
                    )
                        ?: resolveProfessorExamRoundTypeLabel(
                            item.firstString(
                                "typeCode",
                                "TYPE_CODE",
                                "type",
                            ),
                        )
                val status =
                    item.objectOrNull("statoAdsce")
                        ?.firstString("value", "description", "label")
                        ?: item.firstString(
                            "DES_STATO",
                            "STATO_DES",
                            "statoDes",
                            "statusDescription",
                            "status",
                            "stato",
                            "state",
                        )
                val totalRegistrations =
                    item.firstInt(
                        "totalRegistrations",
                        "registrazioni",
                        "PRENOTAZIONI",
                        "numRegistrazioni",
                        "numeroRegistrazioni",
                        "prenotati",
                        "numeroPrenotati",
                        "booked",
                        "bookingsCount",
                        "reservations",
                    ) ?: 0
                val totalReports =
                    item.firstInt(
                        "reportsNumber",
                        "totalReports",
                        "verbali",
                        "NR_VERBALI",
                        "numVerbali",
                        "numeroVerbali",
                        "verbalized",
                        "verbalizzati",
                        "reportCount",
                        "reportsCount",
                    ) ?: 0
                val commission =
                    item.firstDelimitedString(
                        "committee",
                        "commissione",
                        "commissioneDes",
                        "commissionDes",
                        "commission",
                        "commissionMembers",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: "Nessuna Commissione"
                val bookingDetail =
                    item.firstString(
                        "prenotazione",
                        "prenotazioni",
                        "booking",
                        "bookingDescription",
                        "reservation",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: if (totalRegistrations > 0) {
                            "$totalRegistrations prenotazioni"
                        } else {
                            "Nessuna Prenotazione"
                        }
                val notes = item.firstString("notes", "note", "NOTES")
                val structuredCommission = extractProfessorCommissionMembers(item, commission)
                val structuredBookings = extractProfessorExamBookings(item)
                val adsceId =
                    item.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "adCod", "AD_COD")
                        ?: item.objectOrNull("chiaveADContestualizzata")
                            ?.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "adCod",
                                "AD_COD",
                            )
                val sortKey =
                    parseDateTimeForSort(dateTime)
                        .let { if (it == Long.MIN_VALUE) Long.MAX_VALUE else it }

                Triple(
                    courseOfStudy.orEmpty(),
                    sortKey,
                    ProfessorContentItem(
                        title = title,
                        subtitle = courseOfStudy,
                        detail =
                            buildProfessorDetailText(
                                "Insegnamento" to title,
                                "Descrizione" to
                                    description?.takeUnless {
                                        it.equals(title, ignoreCase = true)
                                    },
                                "Codice" to code,
                                "CDS" to courseOfStudy,
                                "Ruolo" to role,
                                "Data" to dateTime,
                                "Prenotabile" to bookableWindow,
                                "Verbalizzazione" to verbalization,
                                "Tipo appello" to examType,
                                "Stato" to status,
                                "Prenotati" to totalRegistrations.toString(),
                                "Verbali" to totalReports.toString(),
                                "Commissione" to commission,
                                "Prenotazione" to bookingDetail,
                                "Note" to notes,
                            ),
                        id = adsceId,
                        code = code,
                        date = dateTime,
                        fields =
                            professorDetailFields(
                                "Insegnamento" to title,
                                "Descrizione" to
                                    description?.takeUnless { it.equals(title, ignoreCase = true) },
                                "Codice" to code,
                                "CdS" to courseOfStudy,
                                "Ruolo" to role,
                                "Data" to dateTime,
                                "Prenotabile" to bookableWindow,
                                "Verbalizzazione" to verbalization,
                                "Tipo appello" to examType,
                                "Stato" to status,
                                "Prenotati" to totalRegistrations.toString(),
                                "Verbali" to totalReports.toString(),
                                "Note" to notes,
                            ),
                        commission = structuredCommission,
                        bookings = structuredBookings,
                    ),
                )
            }
            .sortedWith(
                compareBy<Triple<String, Long, ProfessorContentItem>>(
                    { it.first.lowercase() },
                    { it.second },
                    { it.third.title.lowercase() },
                ),
            )
            .map { it.third }

    return items.ifEmpty { extractGenericProfessorItems(payload) }
}


private fun UniBackendEngine.extractProfessorCommissionMembers(
    item: JsonObject,
    fallback: String,
): List<ProfessorCommissionMember> {
    val nested =
        professorNestedObjects(
            item,
            "commissione",
            "commission",
            "commissionMembers",
            "membriCommissione",
            "commissioneMembri",
        )
            .mapNotNull { member ->
                val displayName =
                    member.firstString("displayName", "nominativo", "docente", "fullName", "nomeCompleto")
                        ?: listOfNotNull(
                            member.firstString("nome", "name", "firstName"),
                            member.firstString("cognome", "surname", "lastName"),
                        ).joinToString(" ").ifBlank { null }
                displayName?.trim()?.takeIf(String::isNotBlank)?.let { name ->
                    ProfessorCommissionMember(
                        displayName = name,
                        role = member.firstString("ruolo", "role", "roleDescription", "tipoMembro"),
                    )
                }
            }
            .distinctBy { member -> member.displayName.lowercase() to member.role.orEmpty().lowercase() }
    if (nested.isNotEmpty()) return nested
    if (fallback.equals("Nessuna Commissione", ignoreCase = true)) return emptyList()
    return fallback
        .split(Regex("[;\\n]+"))
        .map(String::trim)
        .filter(String::isNotBlank)
        .map { ProfessorCommissionMember(displayName = it) }
}

private fun UniBackendEngine.extractProfessorExamBookings(
    item: JsonObject,
): List<ProfessorExamBooking> =
    professorNestedObjects(
        item,
        "prenotazioni",
        "bookings",
        "reservations",
        "iscritti",
        "studentiPrenotati",
        "bookedStudents",
    )
        .mapNotNull { booking ->
            val matricola =
                booking.firstString("MATRICOLA", "matricola", "serialCode", "studentId")
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
            val studentName =
                booking.firstString("displayName", "nominativo", "studentName", "fullName")
                    ?: listOfNotNull(
                        booking.firstString("COGNOME", "cognome", "surname", "lastName"),
                        booking.firstString("NOME", "nome", "name", "firstName"),
                    ).joinToString(" ").ifBlank { null }
            val grade =
                booking.firstString("VOTO", "voto", "grade", "rating", "esito", "outcome")
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
            if (studentName.isNullOrBlank()) return@mapNotNull null
            ProfessorExamBooking(
                matricola = matricola,
                studentName = studentName.trim(),
                grade = grade,
            )
        }
        .distinctBy { booking -> booking.matricola.orEmpty() to booking.studentName.lowercase() }

private fun UniBackendEngine.professorNestedObjects(
    item: JsonObject,
    vararg keys: String,
): List<JsonObject> =
    keys.flatMap { key -> extractObjectsDeep(item[key]) }


private fun UniBackendEngine.resolveProfessorExamRoundTypeLabel(raw: String?): String? {
    return when (raw?.trim()?.uppercase()) {
        "S" -> "Scritto"
        "O" -> "Orale"
        "SO", "OS" -> "Scritto e orale"
        else -> null
    }
}

internal fun UniBackendEngine.normalizeExamRoundTypeCode(raw: String?): String? {
    val normalized = raw?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
    return when (normalized) {
        "S", "SCRITTO", "WRITTEN" -> "S"
        "O", "ORALE", "ORAL" -> "O"
        "SO", "OS", "SCRITTO E ORALE", "ORALE E SCRITTO", "WRITTENANDORAL", "WRITTEN_AND_ORAL", "WRITTEN AND ORAL" -> "SO"
        "PP", "PROVA PARZIALE", "PARZIALE", "PARTIAL" -> "PP"
        else -> normalized
    }
}

