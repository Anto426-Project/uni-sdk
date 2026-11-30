package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.content.isTrustedBackendDocumentUrl
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.Res
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.backendString
import com.anto426.unisdk.internal.network.arrayOrNull
import com.anto426.unisdk.internal.network.backendFailure
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.formatMoneyFromCents
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.normalizeMoney
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.network.parseMoneyToCents
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.network.postV1Raw
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.Career
import com.anto426.unisdk.model.CourseSyllabus
import com.anto426.unisdk.model.ExamRound
import com.anto426.unisdk.model.ExamStatisticRecord
import com.anto426.unisdk.model.MoodleCourse
import com.anto426.unisdk.model.MoodleCourseLookup
import com.anto426.unisdk.model.PagoPaInfo
import com.anto426.unisdk.model.StudyPlan
import com.anto426.unisdk.model.TaxDetail
import com.anto426.unisdk.model.TaxDetailItem
import com.anto426.unisdk.model.TaxInstallment
import com.anto426.unisdk.model.TaxPaymentInfo
import com.anto426.unisdk.model.Taxes
import com.anto426.unisdk.model.mergeExamRoundSnapshots
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal suspend fun UniBackendEngine.fetchCareer(user: BackendUser): Career =
    streamCareer(user).last()

internal fun UniBackendEngine.streamCareer(user: BackendUser): Flow<Career> = flow {
    val matId = user.matId
        ?: throw UniSdkException(backendString(Res.string.backend_mat_id_missing))
    val (averagesJson, linesJson, initialCfuTarget) = coroutineScope {
        val averagesDeferred = async {
            getAcademicJson(
                endpointTemplate = ApiConfig.gradeAveragesEndpoint,
                user = user,
                pathParams = mapOf("matId" to matId),
            )
        }
        val linesDeferred = async {
            getAcademicJson(
                endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
                user = user,
                pathParams = mapOf("matId" to matId),
            )
        }
        val cfuTargetDeferred = async {
            optionalRemoteValue { extractCfuTarget(user) }?.takeIf { it > 0 }
        }
        Triple(averagesDeferred.await(), linesDeferred.await(), cfuTargetDeferred.await())
    }

    val averageObject = selectCareerAveragesObject(averagesJson)
    val lineItems = extractObjects(linesJson)
    val exams = lineItems.mapNotNull { toCareerExam(it) }
    val acquiredCfuFromLines = extractAcquiredCfu(lineItems)

    val cfuFromAveragesInitial = parseLikelyCfu(
        averageObject?.firstString(
            "cfuAcquisiti", "cfu_acquisiti", "cfu", "totCfu", "tot_cfu",
            "crediti", "cfuTotali", "cfu_totali", "cfuTot", "cfuAcq",
        ),
        cfuTarget = initialCfuTarget,
    )
    val averageValue = resolveCareerAverage(averageObject, lineItems)
    val degreeBaseValue = resolveCareerDegreeBase(averageObject, averageValue)
    val currentYear = averageObject?.firstString("annoCorso", "anno_corso", "year", "currentYear", "anno")
        ?: extractCareerYearFromLines(lineItems)
    val enrollmentDate = averageObject?.firstString(
        "dataImmatricolazione", "data_immatricolazione", "dataPrimaImmatricolazione",
        "data_prima_immatricolazione", "primaImmatricolazione", "prima_immatricolazione",
        "enrollmentDate", "enrollment_date", "firstEnrollmentDate", "first_enrollment_date",
        "dataIscrizione", "data_iscrizione", "annoImmatricolazione", "anno_immatricolazione",
        "aaImmatricolazione", "aa_immatricolazione",
    )
    val status = averageObject?.firstString("statoCarriera", "stato_carriera", "stato", "careerStatus")
        ?: backendString(Res.string.backend_career_status_regular)

    val initialCareer = Career(
        average = averageValue ?: "-",
        degreeBase = degreeBaseValue,
        cfu = (acquiredCfuFromLines ?: cfuFromAveragesInitial)?.toString() ?: "-",
        cfuTarget = initialCfuTarget,
        year = currentYear ?: "-",
        enrollmentDate = enrollmentDate,
        status = status,
        exams = exams,
    )
    emit(initialCareer)

    val needsStudyPlanFallback = acquiredCfuFromLines == null || initialCfuTarget == null
    if (!needsStudyPlanFallback) return@flow

    val (resolvedAcquiredCfu, resolvedCfuTarget) = coroutineScope {
        val acquiredDeferred = async {
            acquiredCfuFromLines ?: optionalRemoteValue { extractAcquiredCfuFromStudyPlan(user) }
        }
        val targetDeferred = async {
            initialCfuTarget ?: optionalRemoteValue { extractCfuTargetFromStudyPlan(user) }?.takeIf { it > 0 }
        }
        acquiredDeferred.await() to targetDeferred.await()
    }
    val cfuFromAveragesFinal = parseLikelyCfu(
        averageObject?.firstString(
            "cfuAcquisiti", "cfu_acquisiti", "cfu", "totCfu", "tot_cfu",
            "crediti", "cfuTotali", "cfu_totali", "cfuTot", "cfuAcq",
        ),
        cfuTarget = resolvedCfuTarget,
    )
    val finalCareer = initialCareer.copy(
        cfu = (resolvedAcquiredCfu ?: cfuFromAveragesFinal)?.toString() ?: "-",
        cfuTarget = resolvedCfuTarget,
    )
    if (finalCareer != initialCareer) {
        emit(finalCareer)
    }
}

internal suspend fun UniBackendEngine.fetchStudyPlan(user: BackendUser): StudyPlan {
    val payload = loadStudyPlanSummaryPayload(user)
    val courses = extractStudyPlanCourses(payload)
        .distinctBy { course ->
            listOf(course.adsceId, course.title, course.year?.toString()).joinToString("|")
        }
    return StudyPlan(courses)
}

internal suspend fun UniBackendEngine.fetchExamRounds(
    user: BackendUser,
): List<ExamRound> = streamExamRounds(user).last()

/**
 * UniMol 4.0.0 fetches available rounds from `/esami/appelliDisponibili` and already-enriched
 * booked rounds from `/esami/prenotazioni` (eliminating the legacy N+1 `1004` detail calls).
 */
internal fun UniBackendEngine.streamExamRounds(
    user: BackendUser,
): Flow<List<ExamRound>> = channelFlow {
    val matId = user.matId
        ?: throw UniSdkException(backendString(Res.string.backend_mat_id_missing))

    val availableJson = getAcademicJson(
        endpointTemplate = ApiConfig.examRoundsEndpoint,
        user = user,
        pathParams = mapOf("matId" to matId),
        queryParams = mapOf("q" to "APPELLI_PRENOTABILI_E_FUTURI"),
    )
    val available = extractObjects(availableJson).mapNotNull { item ->
        toExamRound(
            item = item,
            booked = false,
            fallbackCdsId = user.cdsId,
        )
    }

    var lastEmitted: List<ExamRound>? = null
    if (available.isNotEmpty()) {
        val initialAvailable = mergeExamRoundSnapshots(available)
        lastEmitted = initialAvailable
        send(initialAvailable)
    }

    val bookedRows = loadConfirmedExamReservations(user, matId)
    val booked = bookedRows.mapNotNull { row ->
        val item = row as? JsonObject ?: return@mapNotNull null
        toExamRound(
            item = item,
            forcedOpen = false,
            booked = true,
            fallbackCdsId = user.cdsId,
        )
    }

    val merged = mergeExamRoundSnapshots(booked + available)
    if (merged != lastEmitted) {
        send(merged)
    }
}

private suspend fun UniBackendEngine.loadConfirmedExamReservations(
    user: BackendUser,
    matId: String,
): JsonArray {
    val payload = getAcademicJson(
        endpointTemplate = ApiConfig.bookedExamReservationsEndpoint,
        user = user,
        pathParams = mapOf("matId" to matId),
    )
    val rows = extractObjects(payload)
    return JsonArray(
        rows.filter { item ->
            val params = toBookedExamRoundParams(item, fallbackCdsId = user.cdsId)
                ?: return@filter false
            // UniMol 4.0.0 `/esami/prenotazioni` returns only confirmed reservations (no `statoAdsce` field);
            // if a status field is present, still enforce confirmed status ("F").
            val explicitStatus = params.status?.trim()?.takeIf { it.isNotBlank() }
            explicitStatus == null || isBookedStatusConfirmed(explicitStatus)
        },
    )
}

internal fun bookedExamRoundParamKey(params: UniBackendEngine.BookedExamRoundParams): String =
    listOf(params.cdsId, params.adId, params.appId).joinToString("|") { value -> value.trim() }

internal suspend fun UniBackendEngine.resolveCancellableExamRoundParams(
    user: BackendUser,
    round: ExamRound,
): UniBackendEngine.BookedExamRoundParams? {
    val matId = user.matId ?: return null
    val bookedRows = loadConfirmedExamReservations(user, matId)
    val params = extractBookedExamRoundParams(bookedRows, fallbackCdsId = user.cdsId)

    val roundHasIds = !round.appId.isNullOrBlank() ||
        !round.adId.isNullOrBlank() ||
        !round.adsceId.isNullOrBlank()
    if (roundHasIds) {
        params.firstOrNull { candidate -> candidate.matchesRoundIds(round) }?.let { return it }
    }

    // Match by normalized course name + date from the enriched v1 booked items
    for (row in bookedRows) {
        val item = row as? JsonObject ?: continue
        val parsedRound = toExamRound(item = item, forcedOpen = false, booked = true, fallbackCdsId = user.cdsId) ?: continue
        if (matchesExamRound(parsedRound, round)) {
            return toBookedExamRoundParams(item, fallbackCdsId = user.cdsId)
        }
    }
    return null
}

private fun UniBackendEngine.BookedExamRoundParams.matchesRoundIds(
    round: ExamRound,
): Boolean {
    val appMatches = round.appId.isNullOrBlank() || appId == round.appId
    val adMatches = round.adId.isNullOrBlank() || adId == round.adId || adsceId == round.adId
    val adsceMatches = round.adsceId.isNullOrBlank() || adsceId == round.adsceId || adId == round.adsceId
    val cdsMatches = round.cdsId.isNullOrBlank() || cdsId == round.cdsId
    return appMatches && adMatches && adsceMatches && cdsMatches
}

internal suspend fun UniBackendEngine.fetchCourseSyllabus(
    user: BackendUser,
    adsceId: String,
): CourseSyllabus {
    val matId = user.matId
        ?: throw UniSdkException(backendString(Res.string.backend_mat_id_missing))
    val normalizedAdsceId = adsceId.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(backendString(Res.string.backend_exam_booking_course_id_missing))

    val payload = getAcademicJson(
        endpointTemplate = ApiConfig.courseSyllabusEndpoint,
        user = user,
        pathParams = mapOf("matId" to matId, "adsceId" to normalizedAdsceId),
    )

    val item = extractObjects(payload).firstOrNull()
        ?: throw UniSdkException(backendString(Res.string.backend_course_syllabus_not_available))

    val resolvedAdsceId = item.firstString("adsceId", "ADSCE_ID", "id", "adId")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?: normalizedAdsceId

    val expectedProfessorCourseIds = buildProfessorExpectedCourseIds(
        source = item,
        fallbackCourseId = resolvedAdsceId,
    )

    fun normalizedText(vararg keys: String): String? {
        return item.firstString(*keys)?.let { raw ->
            raw.replace("\\r\\n", "\n")
                .replace("\\n", "\n")
                .replace("\r\n", "\n")
                .trim()
                .takeIf { it.isNotBlank() }
        }
    }

    val professorNamesFromApi = optionalRemoteValue {
        loadCourseProfessorNames(
            user = user,
            adsceId = resolvedAdsceId,
            fallbackAaOffId = item.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff"),
            syllabusItem = item,
        )
    } ?: emptyList()
    val professorNamesFromAssets = extractProfessorNamesFromSyllabusAssets(
        payload = payload,
        expectedCourseIds = expectedProfessorCourseIds,
    )
    val professorNames = (professorNamesFromApi + professorNamesFromAssets).distinct()
    val professorsLabel = professorNames.joinToString(" ").ifBlank { null }

    val linesPayload = optionalRemoteValue {
        getAcademicJson(
            endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
        )
    }
    val matchedLine = linesPayload?.let { lines ->
        extractObjects(lines).firstOrNull { row ->
            val candidateIds = listOfNotNull(
                row.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "idRigaLibretto", "code", "adCod"),
                row.objectOrNull("chiaveADContestualizzata")?.firstString("adsceId", "adId", "adCod"),
            )
            resolvedAdsceId in candidateIds || candidateIds.any { it.equals(resolvedAdsceId, ignoreCase = true) }
        }
    }

    val cfuFromLine = matchedLine?.let { extractActivityCfu(it) } ?: matchedLine?.firstInt("cfu", "peso", "crediti")
    val settoreFromLine = matchedLine?.firstString("settCod", "settDes", "settore", "ssd", "settoreScientifico")
    val tipoAttivitaFromLine = matchedLine?.firstString("tipoAttDes", "tipoAttCod", "taf", "tipoAttivita")
    val linguaFromLine = matchedLine?.firstString("linguaDes", "linguaInsegnamento", "lingua", "language")
    val resolvedTitle = resolveCourseSyllabusTitle(syllabusItem = item, matchedLine = matchedLine)
        ?: backendString(Res.string.backend_course_name_default)
    val resolvedAaOffId = item.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
        ?: item.objectOrNull("chiaveADContestualizzata")?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
        ?: matchedLine?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
        ?: matchedLine?.objectOrNull("chiaveADContestualizzata")?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
    val resolvedCourseUrl = resolveCourseSyllabusUrl(
        syllabusItem = item,
        matchedLine = matchedLine,
        fallbackAaOffId = resolvedAaOffId,
        fallbackCdsId = user.cdsId,
    )
    val resolvedAdId = item.firstString("adId", "AD_ID", "ad_id")
        ?: item.objectOrNull("chiaveADContestualizzata")?.firstString("adId", "AD_ID", "ad_id")
        ?: matchedLine?.firstString("adId", "AD_ID", "ad_id")
        ?: matchedLine?.objectOrNull("chiaveADContestualizzata")?.firstString("adId", "AD_ID", "ad_id")
    val resolvedAdCod = item.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")
        ?: item.objectOrNull("chiaveADContestualizzata")?.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")
        ?: matchedLine?.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")
        ?: matchedLine?.objectOrNull("chiaveADContestualizzata")?.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")

    return CourseSyllabus(
        adsceId = resolvedAdsceId,
        aaOffId = resolvedAaOffId,
        adDes = resolvedTitle,
        professors = professorNames,
        professorsLabel = professorsLabel,
        contenuti = normalizedText("contents", "contenuti", "programma", "content", "descrizione"),
        obiettivi = normalizedText("educationalObjectives", "obiettivi", "objectives"),
        testiRiferimento = normalizedText("bookSuggested", "testiRiferimento", "testi", "bibliografia", "references"),
        metodiDidattici = normalizedText("teachingMethods", "metodiDidattici", "metodi"),
        modalitaVerifica = normalizedText("examMode", "modalitaVerifica", "modalitaEsame", "verifica"),
        prerequisiti = normalizedText("prerequisites", "prerequisiti", "propedeuticita"),
        settore = item.firstString("settCod", "settDes", "settore", "ssd", "settoreScientifico") ?: settoreFromLine,
        tipoAttivita = item.firstString("tipoAttDes", "tipoAttCod", "taf", "tipoAttivita") ?: tipoAttivitaFromLine,
        lingua = item.firstString("linguaInsegnamento", "linguaDes", "lingua", "language") ?: linguaFromLine,
        cfu = extractActivityCfu(item) ?: item.firstInt("cfu", "peso", "crediti") ?: cfuFromLine,
        courseUrl = resolvedCourseUrl,
        adId = resolvedAdId,
        adCod = resolvedAdCod,
    )
}

internal suspend fun UniBackendEngine.fetchExamStatistics(
    user: BackendUser,
): List<ExamStatisticRecord> {
    val payload = getAcademicJson(
        endpointTemplate = ApiConfig.examStatisticsEndpoint,
        user = user,
    )
    return extractObjects(payload).mapNotNull { item ->
        val courseCode = item.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val academicYear = item.firstInt("academicYear", "aaId", "annoAccademico", "anno")
            ?: item.firstString("academicYear", "aaId", "annoAccademico", "anno")
                ?.trim()
                ?.take(4)
                ?.toIntOrNull()
            ?: return@mapNotNull null
        val rawRating = item.firstInt("rating", "voto", "VOTO")
            ?: item.firstString("rating", "voto", "VOTO")?.trim()?.let { text ->
                when {
                    text.equals("30L", ignoreCase = true) || text.contains("lode", ignoreCase = true) -> 31
                    else -> text.toIntOrNull()
                }
            }
            ?: return@mapNotNull null
        if (rawRating !in 18..31 && rawRating != 999) {
            return@mapNotNull null
        }
        val count = item.firstInt("count", "conteggio", "numero", "num")
            ?.takeIf { it > 0 }
            ?: return@mapNotNull null
        val delay = (item.firstInt("delay", "ritardo", "anniRitardo") ?: 0).coerceAtLeast(0)
        ExamStatisticRecord(
            courseCode = courseCode,
            academicYear = academicYear,
            rating = rawRating,
            count = count,
            delay = delay,
        )
    }
}

internal fun resolveCourseSyllabusTitle(
    syllabusItem: JsonObject?,
    matchedLine: JsonObject? = null,
): String? {
    val sources = listOfNotNull(
        syllabusItem,
        syllabusItem?.objectOrNull("chiaveADContestualizzata"),
        syllabusItem?.objectOrNull("chiaveAdContestualizzata"),
        matchedLine,
        matchedLine?.objectOrNull("chiaveADContestualizzata"),
        matchedLine?.objectOrNull("chiaveAdContestualizzata"),
    )
    for (source in sources) {
        val candidate = source.firstString(
            "description", "adDes", "adDesIt", "des", "descrizione", "nome", "name",
        )?.trim()
        if (!candidate.isNullOrBlank() &&
            !candidate.equals("Attivita Didattica", ignoreCase = true) &&
            !candidate.equals("Attività Didattica", ignoreCase = true)
        ) {
            return candidate
        }
    }
    return null
}

internal fun resolveCourseSyllabusUrl(
    syllabusItem: JsonObject?,
    matchedLine: JsonObject? = null,
    fallbackAaOffId: String? = null,
    fallbackCdsId: String? = null,
): String? {
    fun JsonObject?.normalizedHttpsUrl(vararg keys: String): String? {
        val raw = this?.firstString(*keys)?.trim() ?: return null
        return raw.takeIf {
            it.startsWith("https://", ignoreCase = true) && it.length > 8 && it.none(Char::isWhitespace)
        }
    }

    fun pickField(vararg keys: String): String? {
        val sources = listOfNotNull(
            syllabusItem,
            syllabusItem?.objectOrNull("chiaveADContestualizzata"),
            syllabusItem?.objectOrNull("chiaveAdContestualizzata"),
            matchedLine,
            matchedLine?.objectOrNull("chiaveADContestualizzata"),
            matchedLine?.objectOrNull("chiaveAdContestualizzata"),
        )
        for (source in sources) {
            val value = source.firstString(*keys)?.trim()
            if (!value.isNullOrBlank() && value != "0" && !value.equals("null", ignoreCase = true)) {
                return value
            }
        }
        return null
    }

    val explicitUrl = syllabusItem.normalizedHttpsUrl("courseUrl", "syllabusUrl", "urlSitoWeb", "urlCorsoMoodle", "url")
        ?: matchedLine.normalizedHttpsUrl("courseUrl", "syllabusUrl", "urlSitoWeb", "urlCorsoMoodle", "url")
    if (explicitUrl != null) return explicitUrl

    val aaOffId = pickField("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
        ?: fallbackAaOffId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    val cdsId = pickField("cdsOffId", "cdsId", "CDS_OFF_ID", "CDS_ID")
        ?: fallbackCdsId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    val adId = pickField("adId", "AD_ID")
    val aaOrdId = pickField("aaOrdId", "AA_ORD_ID", "ordinamentoAa", "ordinamento_aa")
    val pdsId = pickField("pdsId", "PDS_ID")

    return buildCourseCatalogueUrl(
        aaOffId = aaOffId,
        cdsId = cdsId,
        adId = adId,
        aaOrdId = aaOrdId,
        pdsId = pdsId,
    )
}

internal fun buildCourseCatalogueUrl(
    aaOffId: String,
    cdsId: String,
    adId: String? = null,
    aaOrdId: String? = null,
    pdsId: String? = null,
): String {
    val base = ApiConfig.courseCatalogueBase
    val cleanAa = aaOffId.trim()
    val cleanCds = cdsId.trim()
    val cleanAd = adId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
    val cleanOrd = aaOrdId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
    val cleanPds = pdsId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
    return if (cleanAd != null && cleanOrd != null && cleanPds != null) {
        "$base/corsi/$cleanAa/$cleanCds/insegnamenti/$cleanAa/$cleanAd/$cleanOrd/$cleanPds"
    } else if (cleanOrd != null) {
        "$base/corsi/$cleanAa/$cleanCds?annoOrdinamento=$cleanOrd"
    } else {
        "$base/corsi/$cleanAa/$cleanCds"
    }
}

internal suspend fun UniBackendEngine.submitExamRoundBooking(
    user: BackendUser,
    round: ExamRound,
): String {
    val resolvedRound = if (round.appId.isNullOrBlank() || round.adId.isNullOrBlank()) {
        resolveBookableExamRound(user, round)
    } else {
        null
    }

    val adId = round.adId?.takeIf(String::isNotBlank)
        ?: resolvedRound?.adId?.takeIf(String::isNotBlank)
        ?: throw UniSdkException(backendString(Res.string.backend_exam_booking_course_id_missing))
    val appId = round.appId?.takeIf(String::isNotBlank)
        ?: resolvedRound?.appId?.takeIf(String::isNotBlank)
        ?: throw UniSdkException(backendString(Res.string.backend_exam_booking_round_id_missing))
    val cdsId = round.cdsId?.takeIf(String::isNotBlank)
        ?: resolvedRound?.cdsId?.takeIf(String::isNotBlank)
        ?: user.cdsId?.takeIf(String::isNotBlank)
        ?: throw UniSdkException(backendString(Res.string.backend_exam_booking_cds_id_missing))
    val adsceId = round.adsceId?.takeIf(String::isNotBlank)
        ?: resolvedRound?.adsceId?.takeIf(String::isNotBlank)
        ?: adId

    val payload = buildExamBookingPayload(
        cdsId = cdsId,
        adId = adId,
        appId = appId,
        adsceId = adsceId,
    )
    val response = postV1Raw(ApiConfig.examReservationEndpoint, user, payload)
    response.backendFailure(UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE)?.let { failure ->
        if (failure.errorCode != UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE) throw failure
    }
    val message = extractBookingMessage(response.payload)
    if (response.statusCode in 200..299 && isBookingSuccessfulPayload(response.payload, message)) {
        return message ?: backendString(Res.string.backend_exam_booking_success)
    }
    throw UniSdkException(UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE, httpStatus = response.statusCode)
}

internal suspend fun UniBackendEngine.submitExamRoundCancellation(
    user: BackendUser,
    round: ExamRound,
): String {
    val resolvedParams = resolveCancellableExamRoundParams(user, round)
        ?: throw UniSdkException(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE)

    val adId = resolvedParams.adId
    val appId = resolvedParams.appId
    val cdsId = resolvedParams.cdsId
    val adsceId = resolvedParams.adsceId ?: round.adsceId
        ?: throw UniSdkException(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE)

    val payload = buildExamCancellationPayload(
        cdsId = cdsId,
        adId = adId,
        appId = appId,
        adsceId = adsceId,
    )
    val response = postV1Raw(ApiConfig.deleteReservationEndpoint, user, payload)
    response.backendFailure(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE)?.let { failure ->
        if (failure.errorCode != UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE) throw failure
    }
    val message = extractExamResponseMessage(response)
    if (response.statusCode in 200..299 && isCancellationSuccessfulPayload(response.payload, message)) {
        return backendString(Res.string.backend_exam_cancel_success)
    }
    throw UniSdkException(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE, httpStatus = response.statusCode)
}

private fun UniBackendEngine.extractExamResponseMessage(
    response: UniBackendEngine.HttpJsonResponse,
): String? = extractBookingMessage(response.payload)
    ?: response.rawBody?.trim()?.takeIf { it.isNotBlank() && it != "null" }

internal suspend fun UniBackendEngine.fetchTaxes(user: BackendUser): Taxes {
    val registryId = user.anaId
        ?: throw UniSdkException(backendString(Res.string.backend_ana_id_missing))
    val taxesJson = getAcademicJson(
        endpointTemplate = ApiConfig.taxesEndpoint,
        user = user,
        queryParams = mapOf("persId" to registryId),
    )

    val installments = extractObjects(taxesJson).mapNotNull { item ->
        val amountRaw = item.firstString("amount", "importoFattura")
        val dueDateRaw = item.firstString("expirationDate", "scadFattura")
        val paid = item.firstBoolean("paid", "pagatoFlg") ?: false

        val amount = normalizeMoney(amountRaw) ?: return@mapNotNull null
        val invoiceId = item.firstString("invoiceId", "fattId", "idFattura")?.trim()?.takeIf(String::isNotBlank)
        val academicYear = item.firstInt("academicYear", "aaId")
        val debitDate = item.firstString("debitDate", "dataAddebito")?.let { normalizeDate(it) ?: it }
        val paymentDate = item.firstString("paymentDate", "dataPagamento")?.let { normalizeDate(it) ?: it }
        TaxInstallment(
            title = item.firstString("description", "desMav1")
                ?: backendString(Res.string.backend_contribution_university),
            amount = amount,
            deadline = normalizeDate(dueDateRaw) ?: "-",
            paid = paid,
            invoiceId = invoiceId,
            academicYear = academicYear,
            debitDate = debitDate,
            paymentDate = paymentDate,
        )
    }

    val dueCents = installments.filterNot { it.paid }.sumOf {
        parseMoneyToCents(it.amount) ?: 0L
    }

    return Taxes(
        dueAmount = formatMoneyFromCents(dueCents),
        installments = installments,
    )
}

internal suspend fun UniBackendEngine.fetchTaxDetail(
    user: BackendUser,
    invoiceId: String,
): TaxDetail {
    val cleanId = invoiceId.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)

    val data = postV1Data(
        url = ApiConfig.taxDetailEndpoint,
        user = user,
        payload = buildJsonObject {
            val numericId = cleanId.toLongOrNull()
            if (numericId != null) put("invoiceId", numericId) else put("invoiceId", cleanId)
        },
        fallbackError = UniSdkErrorCode.CONTENT_NOT_AVAILABLE,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.CONTENT_NOT_AVAILABLE)

    val paymentObj = data.objectOrNull("payment")
    val payment = paymentObj?.let { p ->
        TaxPaymentInfo(
            amount = p.firstString("amount")?.let { normalizeMoney(it) ?: it },
            date = p.firstString("date")?.let { normalizeDate(it) ?: it },
            creditDate = p.firstString("creditDate")?.let { normalizeDate(it) ?: it },
            method = p.firstString("method")?.trim()?.takeIf(String::isNotBlank),
            receiptId = p.firstString("receiptId")?.trim()?.takeIf(String::isNotBlank),
        )
    }

    val pagoPaObj = data.objectOrNull("pagoPa")
    val pagoPa = pagoPaObj?.let { p ->
        PagoPaInfo(
            reason = p.firstString("reason")?.trim()?.takeIf(String::isNotBlank),
            amount = p.firstString("amount")?.let { normalizeMoney(it) ?: it },
            noticeCode = p.firstString("noticeCode")?.trim()?.takeIf(String::isNotBlank),
            creditorTaxCode = p.firstString("creditorTaxCode")?.trim()?.takeIf(String::isNotBlank),
            iuv = p.firstString("iuv")?.trim()?.takeIf(String::isNotBlank),
            qrCode = p.firstString("qrCode")?.trim()?.takeIf(String::isNotBlank),
            loadedDate = p.firstString("loadedDate")?.let { normalizeDate(it) ?: it },
            paymentNotificationDate = p.firstString("paymentNotificationDate")?.let { normalizeDate(it) ?: it },
        )
    }

    val items = (data.arrayOrNull("items") ?: JsonArray(emptyList())).mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        TaxDetailItem(
            tax = obj.firstString("tax")?.trim()?.takeIf(String::isNotBlank),
            item = obj.firstString("item")?.trim()?.takeIf(String::isNotBlank),
            installment = obj.firstString("installment")?.trim()?.takeIf(String::isNotBlank),
            dueDate = obj.firstString("dueDate")?.let { normalizeDate(it) ?: it },
            notes = obj.firstString("notes")?.trim()?.takeIf(String::isNotBlank),
            amount = obj.firstString("amount")?.let { normalizeMoney(it) ?: it },
        )
    }

    return TaxDetail(
        invoiceId = data.firstString("invoiceId")?.trim()?.takeIf(String::isNotBlank) ?: cleanId,
        description = data.firstString("description")?.trim()?.takeIf(String::isNotBlank),
        amount = data.firstString("amount")?.let { normalizeMoney(it) ?: it },
        academicYear = data.firstInt("academicYear"),
        debitDate = data.firstString("debitDate")?.let { normalizeDate(it) ?: it },
        expirationDate = data.firstString("expirationDate")?.let { normalizeDate(it) ?: it },
        paid = data.firstBoolean("paid") ?: false,
        notes = data.firstString("notes")?.trim()?.takeIf(String::isNotBlank),
        additionalInfo = data.firstString("additionalInfo")?.trim()?.takeIf(String::isNotBlank),
        receiptAvailable = data.firstBoolean("receiptAvailable") ?: false,
        payment = payment,
        pagoPa = pagoPa,
        items = items,
    )
}

internal suspend fun UniBackendEngine.fetchTaxReceiptUrl(
    user: BackendUser,
    invoiceId: String,
    language: String = "it",
): String {
    val cleanId = invoiceId.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    val lang = if (language.trim().equals("it", ignoreCase = true)) "it" else "en"

    val data = postV1Data(
        url = ApiConfig.taxReceiptEndpoint,
        user = user,
        payload = buildJsonObject {
            val numericId = cleanId.toLongOrNull()
            if (numericId != null) put("invoiceId", numericId) else put("invoiceId", cleanId)
            put("lang", lang)
        },
        fallbackError = UniSdkErrorCode.CONTENT_NOT_AVAILABLE,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.CONTENT_NOT_AVAILABLE)

    val url = data.firstString("url")?.trim()
    if (!isTrustedBackendDocumentUrl(url)) {
        throw UniSdkException(UniSdkErrorCode.CONTENT_NOT_AVAILABLE)
    }
    return url!!
}

internal suspend fun UniBackendEngine.fetchMoodleCourses(
    user: BackendUser,
    courseCode: String,
    academicYear: Int? = null,
    unitCode: String? = null,
): MoodleCourseLookup {
    val cleanCode = courseCode.trim().takeIf(String::isNotBlank)
        ?: throw UniSdkArgumentException(UniSdkErrorCode.INVALID_ARGUMENT)
    val cleanUnit = unitCode?.trim()?.takeIf(String::isNotBlank)

    val data = postV1Data(
        url = ApiConfig.moodleCourseEndpoint,
        user = user,
        payload = buildJsonObject {
            put("code", cleanCode)
            if (academicYear != null && academicYear > 0) {
                put("academicYear", academicYear)
            }
            if (cleanUnit != null) {
                put("unitCode", cleanUnit)
            }
        },
        fallbackError = UniSdkErrorCode.CONTENT_NOT_AVAILABLE,
    ) as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)

    val coursesArray = data.arrayOrNull("courses")
        ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)

    val courses = coursesArray.mapNotNull { node ->
        val obj = node as? JsonObject ?: return@mapNotNull null
        val url = obj.firstString("url")?.trim()?.takeIf(::isSafeWebUrl) ?: return@mapNotNull null
        val name = obj.firstString("name")?.trim().orEmpty()
        val fullName = obj.firstString("fullName")?.trim()?.takeIf(String::isNotBlank) ?: name
        MoodleCourse(
            name = name.ifBlank { fullName },
            fullName = fullName,
            url = url,
            unitCode = obj.firstString("unitCode")?.trim()?.takeIf(String::isNotBlank),
        )
    }

    val searchUrl = data.firstString("searchUrl")?.trim()?.takeIf(::isSafeWebUrl)
        ?: "https://learn.unimol.it/course/search.php?search=${encodeQueryValue(cleanCode)}"

    return MoodleCourseLookup(
        courses = courses,
        academicYear = data.firstInt("academicYear"),
        searchUrl = searchUrl,
    )
}

private fun isSafeWebUrl(value: String): Boolean =
    value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)

private fun encodeQueryValue(value: String): String = buildString(value.length) {
    for (byte in value.encodeToByteArray()) {
        val ch = byte.toInt() and 0xFF
        val isUnreserved = (ch in 'A'.code..'Z'.code) ||
            (ch in 'a'.code..'z'.code) ||
            (ch in '0'.code..'9'.code) ||
            ch == '-'.code || ch == '_'.code || ch == '.'.code || ch == '~'.code
        if (isUnreserved) {
            append(ch.toChar())
        } else {
            append('%')
            append(ch.toString(16).uppercase().padStart(2, '0'))
        }
    }
}
