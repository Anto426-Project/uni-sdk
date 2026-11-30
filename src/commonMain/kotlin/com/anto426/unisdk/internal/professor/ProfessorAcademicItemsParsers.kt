package com.anto426.unisdk.internal.professor

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.normalizeDateTime
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.model.ProfessorContentItem
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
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
