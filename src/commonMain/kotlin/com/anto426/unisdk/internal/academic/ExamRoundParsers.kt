package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.internal.engine.BookedExamRoundParams
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.forEachJsonObjectDeep
import com.anto426.unisdk.internal.network.mergeDateAndTime
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.professor.normalizeExamRoundTypeCode
import com.anto426.unisdk.model.ExamRound
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
internal fun UniBackendEngine.extractBookedExamRoundParams(
    payload: JsonElement?,
    fallbackCdsId: String? = null,
): List<BookedExamRoundParams> {
    val paramsByKey = linkedMapOf<String, BookedExamRoundParams>()

    fun addCandidate(item: JsonObject) {
        val params = toBookedExamRoundParams(item, fallbackCdsId = fallbackCdsId) ?: return
        val key = "${params.cdsId}|${params.adId}|${params.appId}"
        if (!paramsByKey.containsKey(key)) {
            paramsByKey[key] = params
        }
    }

    forEachJsonObjectDeep(payload, ::addCandidate)
    return paramsByKey.values.toList()
}

internal fun UniBackendEngine.toBookedExamRoundParams(
    item: JsonObject,
    fallbackCdsId: String? = null,
): BookedExamRoundParams? {
    val cdsId = item.firstString("cdsId", "CDS_ID", "cds_id", "idCds", "ID_CDS") ?: fallbackCdsId
    val adId =
        item.firstString("adId", "AD_ID", "ad_id", "idAd", "ID_AD")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adId", "AD_ID", "ad_id")
    val appId =
        item.firstString(
            "appId",
            "APP_ID",
            "app_id",
            "idApp",
            "ID_APP",
            "idAppello",
            "ID_APPELLO",
            "id_appello",
        )
    if (cdsId.isNullOrBlank() || adId.isNullOrBlank() || appId.isNullOrBlank()) {
        return null
    }

    val status =
        item.objectOrNull("statoAdsce")?.firstString("value", "description")
            ?: item.firstString("status", "stato", "STATO", "stato_adsce")
    val position = item.firstString("posizApp", "position", "POSIZ_APP", "posiz_app")
    val adsceId =
        item.firstString("adsceId", "ADSCE_ID", "adsce_id", "idAdsce", "ID_ADSCE")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adsceId", "ADSCE_ID", "adsce_id")

    return BookedExamRoundParams(
        cdsId = cdsId,
        adId = adId,
        appId = appId,
        status = status,
        position = position,
        adsceId = adsceId,
    )
}

internal fun UniBackendEngine.isBookedStatusConfirmed(status: String?): Boolean {
    val normalized = status?.trim()?.uppercase() ?: return false
    return normalized == "F" ||
            normalized.contains("CONFER") ||
            normalized.contains("PRENOT")
}


internal fun UniBackendEngine.toExamRound(
    item: JsonObject,
    forcedOpen: Boolean? = null,
    booked: Boolean = false,
    fallbackCdsId: String? = null,
): ExamRound? {
    val name =
        item.firstString(
            "adDes",
            "description",
            "DESCRIZIONE",
            "des",
            "adDescr",
            "insegnamentoDes",
            "teaching",
            "INSEGNAMENTO",
        )
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adDes", "des")
    if (name.isNullOrBlank()) {
        return null
    }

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
    val time = item.firstString("oraEsa", "ora_esa", "examTime", "ora", "hour", "ORA")
    val statusValue =
        item.objectOrNull("statoAdsce")?.firstString("value", "description")
            ?: item.firstString(
                "status",
                "stato",
                "statoDes",
                "desStatus",
                "DES_STATO"
            )
    val registrationStartingDate =
            item.firstString(
                "DATA_INIZIO_ISCR",
                "data_inizio_iscr",
                "registrationStartingDate",
                "dataInizioPrenotazioni",
                "dataInizioIscr",
                "bookingStartDate",
            )?.trim()?.takeIf(String::isNotBlank)
    val registrationEndingDate =
            item.firstString(
                "DATA_FINE_ISCR",
                "data_fine_iscr",
                "registrationEndingDate",
                "dataFinePrenotazioni",
                "dataFineIscr",
                "bookingEndDate",
            )?.trim()?.takeIf(String::isNotBlank)
    val typeCode =
        normalizeExamRoundTypeCode(
            item.firstString(
                "typeCode",
                "TYPE_CODE",
                "type",
                "TIPO_APPELLO",
                "TIPO_ESAME",
                "tipoAppello",
                "tipoAppelloDes",
                "bookingType",
                "examType",
                "examTypeDes",
                "typeDescription",
                "registrationTypeDes",
            )
        )
    val teacher =
        item.objectOrNull("docente")
            ?: item.objectOrNull("teacher")
            ?: item.objectOrNull("presidente")
    val presidentName =
        teacher?.firstString("nome", "name", "firstName")
            ?: item.firstString(
                "presidenteNome",
                "presidentName",
                "nomePresidente",
                "PRESIDENTE_NOME",
            )
    val presidentSurname =
        teacher?.firstString("cognome", "surname", "lastName")
            ?: item.firstString(
                "presidenteCognome",
                "presidentSurname",
                "cognomePresidente",
                "PRESIDENTE_COGNOME",
            )
    val totalRegistrations =
        item.firstInt(
            "registrations",
            "totalRegistrations",
            "registrazioni",
            "numRegistrazioni",
            "numeroRegistrazioni",
            "prenotati",
            "numeroPrenotati",
            "booked",
            "bookingsCount",
            "reservations",
            "PRENOTAZIONI",
            "numIscritti",
        )
    val notes =
        item.firstString(
            "notes",
            "note",
            "NOTES",
            "NOTE",
            "nota",
            "messaggio",
            "message",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val courseStatus = item.firstString("courseStatus")?.trim()?.lowercase()
    val normalizedStatus = statusValue?.trim()?.lowercase()
    val statusSuggestsClosed =
        courseStatus == "planned" ||
            normalizedStatus?.contains("chius") == true ||
            normalizedStatus?.contains("scad") == true ||
            normalizedStatus?.contains("futur") == true ||
            normalizedStatus?.contains("aprir") == true ||
            normalizedStatus?.contains("non prenotabil") == true
    val explicitlyBookable = item.firstBoolean("prenotabile", "flgPrenotabile", "FLG_PRENOTABILE", "isBookable", "bookingOpen", "open")
    val open = forcedOpen ?: (explicitlyBookable ?: !statusSuggestsClosed)
    val adId =
        item.firstString(
            "adId",
            "AD_ID",
            "ad_id",
        )
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adId", "AD_ID", "ad_id")
    val appId =
        item.firstString(
            "appId",
            "APP_ID",
            "app_id",
            "idAppello",
            "ID_APPELLO",
            "id_appello",
            "idApp",
            "appelloId",
            "id",
            "ID",
        )
    val cdsId = item.firstString("cdsId", "CDS_ID", "cds_id") ?: fallbackCdsId
    val adsceId =
        item.firstString("adsceId", "ADSCE_ID", "adsce_id")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adsceId", "ADSCE_ID", "adsce_id")

    return ExamRound(
        courseName = name,
        dateTime = mergeDateAndTime(date, time),
        room =
            item.firstString(
                "aula",
                "aulaDes",
                "room",
                "sede",
                "aulaCod",
                "AULA"
            )
                ?: "Aula da definire",
        availableSlots =
            item.firstInt(
                "postiDisponibili",
                "availableSlots",
                "numPosti",
                "postiLiberi",
                "postiPrenotabili",
                "reservations",
                "PRENOTAZIONI",
            )
                ?: item.firstInt("numIscritti") ?: 0,
        open = open,
        booked = booked,
        adId = adId,
        appId = appId,
        cdsId = cdsId,
        adsceId = adsceId,
        presidentName = presidentName,
        presidentSurname = presidentSurname,
        registrationStartingDate = registrationStartingDate,
        registrationEndingDate = registrationEndingDate,
        typeCode = typeCode,
        notes = notes,
        totalRegistrations = totalRegistrations,
    )
}

