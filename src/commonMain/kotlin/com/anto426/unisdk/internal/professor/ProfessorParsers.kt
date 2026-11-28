package com.anto426.unisdk.internal.professor

import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun UniBackendEngine.extractProfessorTeachingsItems(payload: JsonElement?): List<ProfessorContentItem> {
    val items =
        extractLegacyProfessorObjects(
            payload = payload,
            predicate = ::isLegacyProfessorTeachingObject,
        )
            .mapNotNull { item ->
                val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
                val title =
                    (
                        item.firstString("DES_AD", "AD_DES", "ad_des", "adDes", "des")
                            ?: contextualizedKey?.firstString("AD_DES", "adDes", "ad_des", "DES_AD")
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null

                val courseOfStudy =
                    (
                        item.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
                            ?: contextualizedKey?.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val academicYear =
                    normalizeProfessorAcademicYear(
                        item.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId")
                            ?: contextualizedKey?.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId"),
                    )
                val code =
                    (
                        item.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
                            ?: contextualizedKey?.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val adId =
                    (
                        item.firstString(
                            "AD_ID",
                            "ad_id",
                            "adId",
                            "id_insegnamento",
                            "ID_INSEGNAMENTO",
                            "idInsegnamento",
                        )
                        ?: contextualizedKey?.firstString(
                            "AD_ID",
                            "ad_id",
                            "adId",
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                        )
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val type =
                    normalizeProfessorTeachingTypeLabel(
                        item.firstString(
                            "TIPO_CRE_COD",
                            "TYPE_CRE_CODE",
                            "typeCreCode",
                            "TIPO_CRE_DES",
                            "typeCreDes",
                            "TIPO",
                            "type",
                        ),
                    )
                val typeCode =
                    item.firstString(
                        "TIPO_CRE_COD",
                        "TYPE_CRE_CODE",
                        "typeCreCode",
                    )?.trim()?.takeIf { it.isNotBlank() }
                val hours =
                    normalizeProfessorHours(
                        item.firstString("ORE", "ore", "hours")
                            ?: contextualizedKey?.firstString("ORE", "ore", "hours"),
                    )
                val syllabusId =
                    (
                        contextualizedKey?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                            "idAdsce",
                            "ID_ADSCE",
                        )
                        ?: item.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                            "idAdsce",
                            "ID_ADSCE",
                        )
                        ?: adId
                        ?: code
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val hasIdentity =
                    !code.isNullOrBlank() ||
                        !adId.isNullOrBlank() ||
                        !syllabusId.isNullOrBlank()
                val hasLegacyShape =
                    !courseOfStudy.isNullOrBlank() ||
                        !academicYear.isNullOrBlank() ||
                        !type.isNullOrBlank() ||
                        !hours.isNullOrBlank()
                if (!hasIdentity || !hasLegacyShape) {
                    return@mapNotNull null
                }
                val subtitle =
                    listOfNotNull(
                        courseOfStudy?.trim()?.takeIf { it.isNotBlank() },
                        academicYear?.trim()?.takeIf { it.isNotBlank() }?.let { "AA $it" },
                    )
                        .joinToString(" | ")
                        .ifBlank { null }
                val detail =
                    buildProfessorDetailText(
                        "Insegnamento" to title,
                        "AD ID" to adId,
                        "Codice" to code,
                        "CdS" to courseOfStudy,
                        "Anno accademico" to academicYear,
                        "Tipo codice" to typeCode,
                        "Tipologia" to type,
                        "Ore" to hours,
                    )

                ProfessorContentItem(
                    title = title,
                    subtitle = subtitle,
                    detail = detail,
                    id = syllabusId,
                    code = code,
                    date = academicYear,
                    fields =
                        professorDetailFields(
                            "Insegnamento" to title,
                            "AD ID" to adId,
                            "Codice" to code,
                            "CdS" to courseOfStudy,
                            "Anno accademico" to academicYear,
                            "Tipo codice" to typeCode,
                            "Tipologia" to type,
                            "Ore" to hours,
                        ),
                )
            }
            .sortedWith(
                compareBy<ProfessorContentItem>(
                    { it.detail.orEmpty().substringAfter("CdS:", "").substringBefore('\n').trim().lowercase() },
                    {
                        parseAcademicYearForProfessorSort(
                            it.detail.orEmpty().substringAfter("Anno accademico:", "").substringBefore('\n').trim(),
                        )
                    },
                    { it.title.lowercase() },
                ),
            )

    return resolveProfessorLegacyItemsOrFallback(payload, items)
}

internal fun UniBackendEngine.extractProfessorThesisItems(payload: JsonElement?): List<ProfessorContentItem> {
    val items =
        extractObjectsDeep(payload)
            .mapNotNull { item ->
                val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
                val surname =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "COGNOME",
                            "cognome",
                            "surname",
                            "studentSurname",
                            "tesistaCognome",
                        ),
                    )
                val name =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "NOME",
                            "nome",
                            "name",
                            "studentName",
                            "tesistaNome",
                        ),
                    )
                val studentName =
                    listOfNotNull(
                        surname,
                        name,
                    )
                        .joinToString(" ")
                        .ifBlank { null }
                val thesisTitle =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "TITOLO_TESI",
                            "titoloTesi",
                            "thesisTitle",
                            "title",
                            "titolo",
                            "thesis",
                        ),
                    )
                val serialCode =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "MATRICOLA",
                            "matricola",
                            "serialCode",
                            "studentSerialCode",
                            "tesistaMatricola",
                        ),
                    )
                val courseType =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "PERCORSO",
                            "percorso",
                            "courseType",
                            "tipoPercorso",
                            "tipoCorso",
                        ),
                    )
                val course =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "DES_CDS",
                            "CDS",
                            "cds",
                            "course",
                            "corso",
                            "degreeCourse",
                            "cdsDes",
                            "corsoDiStudi",
                        ),
                    )
                val subject =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "ARGOMENTO",
                            "argomento",
                            "subject",
                            "topic",
                        ),
                    )
                val thesisDate =
                    normalizeDate(
                        item.firstString(
                            "DATA_TESI",
                            "thesisDate",
                            "dataTesi",
                            "dataDiscussione",
                            "date",
                            "discussionDate",
                        ),
                    )
                val rating =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "VOTO",
                            "voto",
                            "rating",
                            "vote",
                            "finalVote",
                        ),
                    )
                val degreeBase =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "BASE",
                            "base",
                            "degreeBase",
                            "graduationBase",
                            "baseLaurea",
                        ),
                    )
                val honors =
                    normalizeProfessorThesisHonors(
                        item.firstString(
                            "LODE",
                            "lode",
                            "honors",
                            "conLode",
                        ),
                    )
                val advisor =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "RELATORE",
                            "advisor",
                            "relatore",
                            "supervisor",
                            "docente",
                        ),
                    )
                val coAdvisor =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "CORRELATORE",
                            "coAdvisor",
                            "correlatore",
                            "coRelatore",
                            "coSupervisor",
                        ),
                    )
                val thesisSignals =
                    listOfNotNull(
                        studentName,
                        thesisTitle,
                        serialCode,
                        course,
                        thesisDate,
                        subject,
                        rating,
                        advisor,
                    ).size
                if (thesisSignals < 2) {
                    return@mapNotNull null
                }
                val title = studentName ?: thesisTitle ?: return@mapNotNull null
                val subtitle =
                    listOfNotNull(
                        course,
                        thesisDate?.let { "Discussione: $it" },
                    )
                        .joinToString(" | ")
                        .ifBlank { null }
                val detail =
                    buildProfessorDetailText(
                        "Cognome" to surname,
                        "Nome" to name,
                        "Matricola" to serialCode,
                        "Percorso" to courseType,
                        "CdS" to course,
                        "Argomento" to subject,
                        "Titolo tesi" to thesisTitle,
                        "Discussione" to thesisDate,
                        "Voto" to rating,
                        "Base di laurea" to degreeBase,
                        "Lode" to honors,
                        "Relatore" to advisor,
                        "Correlatore" to coAdvisor,
                    )

                ProfessorContentItem(
                    title = title,
                    subtitle = subtitle,
                    detail = detail,
                    id =
                        contextualizedKey?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                            "idAdsce",
                            "ID_ADSCE",
                        )
                            ?: item.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "adCod",
                                "AD_COD",
                            ),
                    code = serialCode,
                    date = thesisDate,
                    fields =
                        professorDetailFields(
                            "Cognome" to surname,
                            "Nome" to name,
                            "Matricola" to serialCode,
                            "Percorso" to courseType,
                            "CdS" to course,
                            "Argomento" to subject,
                            "Titolo tesi" to thesisTitle,
                            "Discussione" to thesisDate,
                            "Voto" to rating,
                            "Base di laurea" to degreeBase,
                            "Lode" to honors,
                            "Relatore" to advisor,
                            "Correlatore" to coAdvisor,
                        ),
                )
            }
            .sortedWith(
                compareByDescending<ProfessorContentItem> {
                    parseDateForProfessorSort(
                        it.subtitle
                            ?.substringAfter("Discussione:", "")
                            ?.trim(),
                    )
                }.thenBy { it.title.lowercase() },
            )

    return items.ifEmpty { extractGenericProfessorItems(payload) }
}

internal fun UniBackendEngine.extractProfessorReportsItems(payload: JsonElement?): List<ProfessorContentItem> {
    val items =
        extractLegacyProfessorObjects(
            payload = payload,
            predicate = ::isLegacyProfessorReportObject,
        )
            .mapNotNull { item ->
                val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
                val surname = item.firstString("COGNOME", "cognome", "surname")
                val name = item.firstString("NOME", "nome", "name")
                val fullName =
                    listOfNotNull(
                        surname?.trim()?.takeIf { it.isNotBlank() },
                        name?.trim()?.takeIf { it.isNotBlank() },
                    )
                        .joinToString(" ")
                        .ifBlank { null }
                val teaching =
                    item.firstString(
                        "AD_STU",
                        "INSEGNAMENTO",
                        "AD_DES",
                        "DES_AD",
                        "ad_des",
                        "adStu",
                        "adDes",
                        "insegnamento",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: contextualizedKey
                            ?.firstString("adDes", "AD_DES", "ad_des", "description", "des")
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                val examDate =
                    normalizeDateTime(
                        item.firstString(
                            "DATA_APP",
                            "DATA_APPELLO",
                            "data_app",
                            "dataApp",
                            "dataAppello",
                            "DATA_INIZIO_APP",
                            "dataInizioApp",
                            "date",
                            "examDate",
                        ),
                    )
                val registrationDate =
                    normalizeDateTime(
                        item.firstString(
                            "DATA_ESA",
                            "dataEsa",
                            "registrationDate",
                            "dataRegistrazione",
                            "registrationAt",
                        ),
                    )
                val matricola =
                    item.firstString("MATRICOLA", "matricola")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val cfu =
                    item.firstString("CFU", "cfu")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val role =
                    item.firstString("RUOLO", "ruolo", "role")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val rawStatusCode =
                    item.firstString("STATO", "stato")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val rawBatchStatusCode =
                    item.firstString("STATO_LOTTO", "statoLotto")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val reportStatus = resolveProfessorReportStatusLabel(item)
                val batchStatus = resolveProfessorBatchStatusLabel(item)
                val grade =
                    resolveProfessorReportGradeLabel(
                        rawVote =
                            item.firstString(
                                "VOTO",
                                "ESITO_VOTO",
                                "TIPO_GIUD_COD",
                                "voto",
                                "esitoVoto",
                                "tipoGiudCod",
                                "rating",
                            ),
                        causale = item.firstString("CAUSALE", "causale"),
                        causaleCode = item.firstString("CAUSALE_COD", "causaleCod"),
                    )
                val reportSignals =
                    listOfNotNull(
                        teaching,
                        fullName?.takeIf { it.isNotBlank() },
                        matricola,
                        examDate,
                        registrationDate,
                        grade,
                        reportStatus,
                        rawStatusCode,
                        rawBatchStatusCode,
                    ).distinct()
                if (reportSignals.size < 2) {
                    return@mapNotNull null
                }
                val studentName = fullName?.trim()?.takeIf { it.isNotBlank() }
                val title =
                    teaching
                        ?: studentName
                        ?: matricola
                        ?: return@mapNotNull null
                val subtitle =
                    listOfNotNull(
                        studentName?.takeIf { !it.equals(title, ignoreCase = true) },
                        examDate?.let { "Appello: $it" },
                    )
                        .joinToString(" | ")
                        .ifBlank { null }
                val detail =
                    buildProfessorDetailText(
                        "Insegnamento" to teaching,
                        "Studente" to studentName,
                        "Cognome" to surname,
                        "Nome" to name,
                        "Matricola" to matricola,
                        "CFU" to cfu,
                        "Data appello" to examDate,
                        "Registrazione" to registrationDate,
                        "Voto" to grade,
                        "Ruolo" to role,
                        "Stato verbale" to reportStatus,
                        "Stato lotto" to batchStatus,
                        "Causale" to item.firstString("CAUSALE", "causale"),
                    )

                ProfessorContentItem(
                    title = title,
                    subtitle = subtitle,
                    detail = detail,
                    id =
                        contextualizedKey?.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "adCod", "AD_COD")
                            ?: item.firstString("ADSCE_ID", "adsceId", "AD_ID", "adId", "adCod", "AD_COD"),
                    code = matricola,
                    date = examDate,
                    fields =
                        professorDetailFields(
                            "Insegnamento" to teaching,
                            "Studente" to studentName,
                            "Cognome" to surname,
                            "Nome" to name,
                            "Matricola" to matricola,
                            "CFU" to cfu,
                            "Data appello" to examDate,
                            "Registrazione" to registrationDate,
                            "Voto" to grade,
                            "Ruolo" to role,
                            "Stato verbale" to reportStatus,
                            "Stato lotto" to batchStatus,
                            "Causale" to item.firstString("CAUSALE", "causale"),
                        ),
                )
            }
            .sortedWith(
                compareByDescending<ProfessorContentItem> {
                    parseDateForProfessorSort(
                        it.subtitle
                            ?.substringAfter("Appello:", "")
                            ?.trim(),
                    )
                }.thenBy { it.title.lowercase() },
            )

    return resolveProfessorLegacyItemsOrFallback(payload, items)
}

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

private fun UniBackendEngine.professorDetailFields(
    vararg fields: Pair<String, String?>,
): List<ProfessorDetailField> =
    fields.mapNotNull { (label, value) ->
        value?.trim()?.takeIf(String::isNotBlank)?.let { ProfessorDetailField(label, it) }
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

private fun UniBackendEngine.buildProfessorDetailText(vararg fields: Pair<String, String?>): String? {
    return fields
        .mapNotNull { (label, value) ->
            value
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { "$label: $it" }
        }
        .joinToString("\n")
        .ifBlank { null }
}

private fun UniBackendEngine.normalizeProfessorAcademicYear(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val startYear = value.take(4).toIntOrNull()
    if (value.length == 4 && startYear != null && startYear in 1900..2999) {
        return "$startYear/${startYear + 1}"
    }
    return value
}

private fun UniBackendEngine.normalizeProfessorHours(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized = value.removeSuffix(".0")
    return if (normalized.any { it.isDigit() } && !normalized.contains("ore", ignoreCase = true)) {
        "$normalized ore"
    } else {
        normalized
    }
}

private fun UniBackendEngine.parseAcademicYearForProfessorSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    return value.take(4).toLongOrNull() ?: Long.MIN_VALUE
}

private fun UniBackendEngine.parseDateForProfessorSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        val day = value.substring(0, 2).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(3, 5).toLongOrNull() ?: return Long.MIN_VALUE
        val year = value.substring(6, 10).toLongOrNull() ?: return Long.MIN_VALUE
        return (year * 10_000L) + (month * 100L) + day
    }
    return parseDateTimeForSort(value)
}

private fun UniBackendEngine.normalizeProfessorTeachingTypeLabel(raw: String?): String? {
    return when (raw?.trim()?.uppercase()) {
        "LEZ" -> "Lezione"
        "LAB" -> "Laboratorio"
        "SEM" -> "Seminario"
        else -> raw?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun UniBackendEngine.normalizeProfessorThesisValue(raw: String?): String? {
    return raw
        ?.trim()
        ?.removeSuffix(".0")
        ?.takeIf { it.isNotBlank() }
}

private fun UniBackendEngine.normalizeProfessorThesisHonors(raw: String?): String? {
    return when (raw?.trim()?.uppercase()) {
        "1", "S", "SI", "Y", "YES", "TRUE", "L", "LODE" -> "e lode"
        "0", "N", "NO", "FALSE" -> null
        else -> raw?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun UniBackendEngine.resolveProfessorReportGradeLabel(
    rawVote: String?,
    causale: String?,
    causaleCode: String?,
): String? {
    val normalizedVote =
        rawVote
            ?.trim()
            ?.removeSuffix(".0")
            ?.takeIf { it.isNotBlank() }

    return when (normalizedVote) {
        "31" -> "30L"
        "999", "IDO" -> "IDO"
        "SUP" -> "Superato"
        "994" -> "INS"
        "0" ->
            when (causaleCode?.trim()) {
                "1" -> "RIT"
                "2" -> "ASS"
                else ->
                    causale
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.take(3)
                        ?.uppercase()
                        ?: "ASS"
            }

        else -> normalizedVote
    }
}

private fun UniBackendEngine.resolveProfessorReportStatusLabel(item: JsonObject): String? {
    item.firstString("DES_STATO", "STATO_DES", "statoDes", "statusDescription")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }

    return when (item.firstString("STATO", "stato")?.trim()) {
        "4" -> "Caricato"
        "5" -> "Annullato"
        "2" -> "Importato"
        else -> item.firstString("STATO", "stato")?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun UniBackendEngine.resolveProfessorBatchStatusLabel(item: JsonObject): String? {
    return when (item.firstString("STATO_LOTTO", "statoLotto")?.trim()?.uppercase()) {
        "A" -> "Archiviato"
        "G" -> "Generato"
        "S" -> "Sospeso"
        "X" -> "Annullato"
        else -> item.firstString("STATO_LOTTO", "statoLotto")?.trim()?.takeIf { it.isNotBlank() }
    }
}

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

private fun UniBackendEngine.extractLegacyProfessorObjects(
    payload: JsonElement?,
    predicate: (JsonObject) -> Boolean,
): List<JsonObject> {
    val directCandidates = extractObjects(payload).filter(predicate)
    if (directCandidates.isNotEmpty() || hasExplicitProfessorLegacyCollection(payload)) {
        return directCandidates
    }
    return extractObjectsDeep(payload).filter(predicate)
}

private fun UniBackendEngine.resolveProfessorLegacyItemsOrFallback(
    payload: JsonElement?,
    items: List<ProfessorContentItem>,
): List<ProfessorContentItem> {
    if (items.isNotEmpty()) {
        return items
    }
    if (hasExplicitProfessorLegacyCollection(payload)) {
        return emptyList()
    }
    return extractGenericProfessorItems(payload)
}

internal fun UniBackendEngine.extractGenericProfessorItems(payload: JsonElement?): List<ProfessorContentItem> {
    val objects = extractObjects(payload)
    if (objects.isNotEmpty()) {
        return objects.mapIndexed { index, item -> buildProfessorFeatureItem(item, index) }
    }

    return when (payload) {
        is JsonArray ->
            payload.mapIndexedNotNull { index, item ->
                when (item) {
                    is JsonObject -> buildProfessorFeatureItem(item, index)
                    is JsonPrimitive ->
                        item.contentOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { value ->
                                ProfessorContentItem(
                                    title = value,
                                )
                            }

                    else -> null
                }
            }

        is JsonObject -> listOf(buildProfessorFeatureItem(payload, 0))
        is JsonPrimitive ->
            payload.contentOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { value -> listOf(ProfessorContentItem(title = value)) }
                .orEmpty()

        else -> emptyList()
    }
}

private fun UniBackendEngine.buildProfessorFeatureItem(
    item: JsonObject,
    index: Int,
): ProfessorContentItem {
    val title =
        item.firstString(
            "titolo",
            "title",
            "des",
            "description",
            "adDes",
            "nome",
            "name",
            "insegnamento",
            "materia",
            "subject",
            "course",
            "newsTitle",
            "oggetto",
            "messaggio",
            "message",
            "contenuto",
            "content",
            "descrizione",
            "desApp",
        )
            ?: "Elemento ${index + 1}"

    val subtitle =
        item.firstString(
            "sottotitolo",
            "subtitle",
            "stato",
            "status",
            "desStatus",
            "data",
            "date",
            "dataPubblicazione",
            "dataInizioApp",
            "oraEsa",
            "formattedDate",
            "ultimo_accesso",
            "lastLogin",
            "email_utente",
        )

    val detail =
        item.firstString(
            "testo",
            "text",
            "contenuto",
            "content",
            "message",
            "messaggio",
            "detail",
            "email",
            "email_utente",
            "indirizzo",
            "address",
            "struttura",
            "structure",
            "tel1",
            "tel2",
            "tel3",
            "tel4",
            "aula",
            "room",
            "model",
            "device",
        )
            ?: summarizeProfessorObject(item)

    return ProfessorContentItem(
        title = title,
        subtitle = subtitle,
        detail = detail,
    )
}

private fun summarizeProfessorObject(item: JsonObject): String? {
    val ignoredKeys = setOf("id", "ids", "uuid", "token", "password", "pass")
    val preview =
        item.entries
            .asSequence()
            .filter { (key, _) -> key !in ignoredKeys }
            .mapNotNull { (key, value) ->
                val rendered =
                    when (value) {
                        is JsonPrimitive ->
                            value.contentOrNull()

                        is JsonObject ->
                            value.firstString(
                                "value",
                                "description",
                                "label",
                                "name",
                            )

                        else -> null
                    }
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "null" }
                if (rendered == null) null else "$key: $rendered"
            }
            .take(3)
            .toList()
            .joinToString(" | ")
    return preview.takeIf { it.isNotBlank() }
}

private fun hasExplicitProfessorLegacyCollection(payload: JsonElement?): Boolean {
    return when (payload) {
        is JsonArray -> true
        is JsonObject ->
            listOf("items", "data", "result", "results", "list", "elenco", "output")
                .any { key -> payload[key] is JsonArray }

        else -> false
    }
}

private fun isLegacyProfessorTeachingObject(item: JsonObject): Boolean {
    val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
    val title =
        (
            item.firstString("DES_AD", "AD_DES", "ad_des", "adDes", "des")
                ?: contextualizedKey?.firstString("DES_AD", "AD_DES", "ad_des", "adDes", "des")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val courseOfStudy =
        (
            item.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
                ?: contextualizedKey?.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val academicYear =
        (
            item.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId")
                ?: contextualizedKey?.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val code =
        (
            item.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
                ?: contextualizedKey?.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val adId =
        (
            item.firstString("AD_ID", "ad_id", "adId", "id_insegnamento", "ID_INSEGNAMENTO", "idInsegnamento")
                ?: contextualizedKey?.firstString("AD_ID", "ad_id", "adId", "adsceId", "ADSCE_ID", "adsce_id")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val typeCode =
        (
            item.firstString("TIPO_CRE_COD", "TYPE_CRE_CODE", "typeCreCode")
                ?: contextualizedKey?.firstString("TIPO_CRE_COD", "TYPE_CRE_CODE", "typeCreCode")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    return !title.isNullOrBlank() &&
        (
            !courseOfStudy.isNullOrBlank() ||
                !academicYear.isNullOrBlank() ||
                !code.isNullOrBlank() ||
                !adId.isNullOrBlank() ||
                !typeCode.isNullOrBlank()
        )
}

private fun isLegacyProfessorReportObject(item: JsonObject): Boolean {
    val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
    val teaching =
        (
            item.firstString(
                "AD_STU",
                "INSEGNAMENTO",
                "AD_DES",
                "DES_AD",
                "ad_des",
                "adStu",
                "adDes",
                "insegnamento",
            )
                ?: contextualizedKey?.firstString("adDes", "AD_DES", "ad_des", "description", "des")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val matricola =
        item.firstString("MATRICOLA", "matricola")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val surname =
        item.firstString("COGNOME", "cognome", "surname")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val name =
        item.firstString("NOME", "nome", "name")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val examDate =
        item.firstString(
            "DATA_APP",
            "DATA_APPELLO",
            "data_app",
            "dataApp",
            "dataAppello",
            "DATA_INIZIO_APP",
            "dataInizioApp",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val registrationDate =
        item.firstString(
            "DATA_ESA",
            "dataEsa",
            "registrationDate",
            "dataRegistrazione",
            "registrationAt",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val status =
        item.firstString("STATO", "stato", "STATO_DES", "statoDes", "STATO_LOTTO", "statoLotto")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val vote =
        item.firstString("VOTO", "ESITO_VOTO", "TIPO_GIUD_COD", "voto", "esitoVoto", "tipoGiudCod", "rating")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val causale =
        item.firstString("CAUSALE", "causale")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val hasStudentIdentity = !matricola.isNullOrBlank() || !surname.isNullOrBlank() || !name.isNullOrBlank()
    val hasReportPayload =
        !examDate.isNullOrBlank() ||
            !registrationDate.isNullOrBlank() ||
            !status.isNullOrBlank() ||
            !vote.isNullOrBlank() ||
            !causale.isNullOrBlank()

    return !teaching.isNullOrBlank() && hasStudentIdentity && hasReportPayload
}
