package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray

internal suspend fun UniBackendEngine.fetchCareer(user: BackendUser): Career =
    streamCareer(user).last()

internal fun UniBackendEngine.streamCareer(user: BackendUser): Flow<Career> = flow {
    val matId =
        user.matId
            ?: throw UniSdkException(
                localized(Res.string.backend_mat_id_missing)
            )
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

    val cfuFromAveragesInitial =
        parseLikelyCfu(
            averageObject?.firstString(
                "cfuAcquisiti",
                "cfu_acquisiti",
                "cfu",
                "totCfu",
                "tot_cfu",
                "crediti",
                "cfuTotali",
                "cfu_totali",
                "cfuTot",
                "cfuAcq",
            ),
            cfuTarget = initialCfuTarget,
        )
    val averageValue = resolveCareerAverage(averageObject, lineItems)
    val degreeBaseValue = resolveCareerDegreeBase(averageObject, averageValue)
    val currentYear =
        averageObject?.firstString(
            "annoCorso",
            "anno_corso",
            "year",
            "currentYear",
            "anno",
        )
            ?: extractCareerYearFromLines(lineItems)
    val enrollmentDate =
        averageObject?.firstString(
            "dataImmatricolazione",
            "data_immatricolazione",
            "dataPrimaImmatricolazione",
            "data_prima_immatricolazione",
            "primaImmatricolazione",
            "prima_immatricolazione",
            "enrollmentDate",
            "enrollment_date",
            "firstEnrollmentDate",
            "first_enrollment_date",
            "dataIscrizione",
            "data_iscrizione",
            "annoImmatricolazione",
            "anno_immatricolazione",
            "aaImmatricolazione",
            "aa_immatricolazione",
        )
    val status =
        averageObject?.firstString(
            "statoCarriera",
            "stato_carriera",
            "stato",
            "careerStatus",
        )
            ?: localized(Res.string.backend_career_status_regular)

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
    val cfuFromAveragesFinal =
        parseLikelyCfu(
            averageObject?.firstString(
                "cfuAcquisiti",
                "cfu_acquisiti",
                "cfu",
                "totCfu",
                "tot_cfu",
                "crediti",
                "cfuTotali",
                "cfu_totali",
                "cfuTot",
                "cfuAcq",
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
    val courses =
        extractStudyPlanCourses(payload)
            .distinctBy { course ->
                listOf(course.adsceId, course.title, course.year?.toString()).joinToString("|")
            }
    return StudyPlan(courses)
}

internal suspend fun UniBackendEngine.fetchExamRounds(
    user: BackendUser,
): List<ExamRound> = streamExamRounds(user).last()

internal fun UniBackendEngine.streamExamRounds(
    user: BackendUser,
): Flow<List<ExamRound>> = channelFlow {
    val matId =
        user.matId
            ?: throw UniSdkException(
                localized(Res.string.backend_mat_id_missing)
            )
    val availableJson =
        getAcademicJson(
            endpointTemplate = ApiConfig.examRoundsEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
            queryParams = mapOf("q" to "APPELLI_PRENOTABILI_E_FUTURI"),
        )
    val available =
        extractObjectsDeep(availableJson)
            .mapNotNull { item ->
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

    val bookedPayloads = listOf(
        BookedPayloadSnapshot(
            payload = loadConfirmedExamReservations(user, matId),
            strictBooked = true,
        ),
    )

    val confirmedBookedParams =
        resolveConfirmedBookedExamRoundParams(
            bookedPayloads.map { snapshot -> snapshot.payload to snapshot.strictBooked },
        )
    val confirmedBookedKeys = confirmedBookedParams.map(::bookedExamRoundParamKey).toSet()

    val bookedFallback =
        bookedPayloads
            .flatMap { snapshot ->
                extractObjectsDeep(snapshot.payload).mapNotNull { item ->
                    if (
                        !shouldTreatBookedFallbackItemAsBooked(
                            item = item,
                            strictBookedPayload = snapshot.strictBooked,
                            confirmedBookedKeys = confirmedBookedKeys,
                        )
                    ) {
                        return@mapNotNull null
                    }
                    toExamRound(
                        item = item,
                        forcedOpen = false,
                        booked = true,
                        fallbackCdsId = user.cdsId,
                    )
                }
            }

    val mergedWithFallback = mergeExamRoundSnapshots(bookedFallback + available)
    if (mergedWithFallback != lastEmitted) {
        lastEmitted = mergedWithFallback
        send(mergedWithFallback)
    }

    if (confirmedBookedParams.isEmpty()) return@channelFlow

    val lock = Mutex()
    val bookedFromInfo = mutableListOf<ExamRound>()
    coroutineScope {
        confirmedBookedParams.forEach { params ->
            launch {
                val detail = optionalRemoteValue { loadBookedExamRoundFromInfo(user, params) } ?: return@launch
                val nextSnapshot = lock.withLock {
                    bookedFromInfo += detail
                    val booked = mergeExamRoundSnapshots(bookedFromInfo + bookedFallback)
                    val merged = mergeExamRoundSnapshots(booked + available)
                    if (merged != lastEmitted) {
                        lastEmitted = merged
                        merged
                    } else {
                        null
                    }
                }
                if (nextSnapshot != null) {
                    send(nextSnapshot)
                }
            }
        }
    }
}

private data class BookedPayloadSnapshot(
    val payload: JsonElement,
    val strictBooked: Boolean,
)

private suspend fun UniBackendEngine.loadConfirmedExamReservations(
    user: BackendUser,
    matId: String,
): JsonArray {
    val payload = getAcademicJson(
        endpointTemplate = ApiConfig.bookedExamReservationsEndpoint,
        user = user,
        pathParams = mapOf("matId" to matId),
    ) as? JsonArray ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
    return JsonArray(payload.filter { row ->
        val item = row as? JsonObject ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
        val params = toBookedExamRoundParams(item) ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
        val status = params.status?.trim()?.takeIf { it.isNotBlank() }
            ?: throw UniSdkException(UniSdkErrorCode.RESPONSE_INVALID)
        status == "F"
    })
}

internal fun bookedExamRoundParamKey(params: UniBackendEngine.BookedExamRoundParams): String =
    listOf(params.cdsId, params.adId, params.appId).joinToString("|") { value -> value.trim() }

internal fun UniBackendEngine.resolveConfirmedBookedExamRoundParams(
    payloads: List<Pair<JsonElement, Boolean>>,
): List<UniBackendEngine.BookedExamRoundParams> {
    val strictBookedParams =
        payloads
            .filter { (_, strictBooked) -> strictBooked }
            .flatMap { (payload, _) -> extractBookedExamRoundParams(payload) }

    val ambiguousConfirmedParams =
        payloads
            .filterNot { (_, strictBooked) -> strictBooked }
            .flatMap { (payload, _) -> extractBookedExamRoundParams(payload) }
            .filter { params -> isBookedStatusConfirmed(params.status) }

    return (strictBookedParams + ambiguousConfirmedParams).distinctBy(::bookedExamRoundParamKey)
}

internal fun UniBackendEngine.shouldTreatBookedFallbackItemAsBooked(
    item: JsonObject,
    strictBookedPayload: Boolean,
    confirmedBookedKeys: Set<String>,
): Boolean {
    if (strictBookedPayload) {
        return true
    }

    val params = toBookedExamRoundParams(item) ?: return false
    return isBookedStatusConfirmed(params.status) ||
        bookedExamRoundParamKey(params) in confirmedBookedKeys
}

internal suspend fun UniBackendEngine.resolveCancellableExamRoundParams(
    user: BackendUser,
    round: ExamRound,
): UniBackendEngine.BookedExamRoundParams? {
    val matId = user.matId ?: return null
    val bookedPayloads = listOf(
        BookedPayloadSnapshot(
            payload = loadConfirmedExamReservations(user, matId),
            strictBooked = true,
        ),
    )

    val params =
        resolveConfirmedBookedExamRoundParams(
            bookedPayloads.map { snapshot -> snapshot.payload to snapshot.strictBooked },
        )
    val roundHasIds =
        !round.appId.isNullOrBlank() ||
                !round.adId.isNullOrBlank() ||
                !round.adsceId.isNullOrBlank()
    if (roundHasIds) {
        params.firstOrNull { candidate -> candidate.matchesRoundIds(round) }?.let {
            return it
        }
    }

    return params.firstOrNull { candidate ->
        val resolvedRound = optionalRemoteValue { loadBookedExamRoundFromInfo(user, candidate) }
        resolvedRound != null && matchesExamRound(resolvedRound, round)
    }
}

private fun UniBackendEngine.BookedExamRoundParams.matchesRoundIds(
    round: ExamRound,
): Boolean {
    val appMatches = round.appId.isNullOrBlank() || appId == round.appId
    val adMatches =
        round.adId.isNullOrBlank() ||
                adId == round.adId ||
                adsceId == round.adId
    val adsceMatches =
        round.adsceId.isNullOrBlank() ||
                adsceId == round.adsceId ||
                adId == round.adsceId
    val cdsMatches = round.cdsId.isNullOrBlank() || cdsId == round.cdsId
    return appMatches && adMatches && adsceMatches && cdsMatches
}

internal suspend fun UniBackendEngine.fetchCourseSyllabus(
    user: BackendUser,
    adsceId: String,
): CourseSyllabus {
    val matId =
        user.matId
            ?: throw UniSdkException(
                localized(Res.string.backend_mat_id_missing)
            )
    val normalizedAdsceId =
        adsceId.trim().takeIf { it.isNotBlank() }
            ?: throw UniSdkArgumentException(
                localized(Res.string.backend_exam_booking_course_id_missing)
            )

    val payload =
        getAcademicJson(
            endpointTemplate = ApiConfig.courseSyllabusEndpoint,
            user = user,
            pathParams =
                mapOf(
                    "matId" to matId,
                    "adsceId" to normalizedAdsceId,
                ),
        )

    val item =
        extractObjects(payload).firstOrNull()
            ?: throw UniSdkException(
                localized(Res.string.backend_course_syllabus_not_available)
            )

    val resolvedAdsceId =
        item.firstString("adsceId", "ADSCE_ID", "id", "adId")?.trim()?.takeIf {
            it.isNotBlank()
        }
            ?: normalizedAdsceId

    val expectedProfessorCourseIds =
        buildProfessorExpectedCourseIds(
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

    val professorNamesFromApi =
        optionalRemoteValue {
            loadCourseProfessorNames(
                user = user,
                adsceId = resolvedAdsceId,
                fallbackAaOffId =
                    item.firstString(
                        "aaOffId",
                        "AA_OFF_ID",
                        "annoOfferta",
                        "aaOff",
                    ),
                syllabusItem = item,
            )
        }
            ?: emptyList()
    val professorNamesFromAssets =
        extractProfessorNamesFromSyllabusAssets(
            payload = payload,
            expectedCourseIds = expectedProfessorCourseIds,
        )
    val professorNames =
        (professorNamesFromApi + professorNamesFromAssets).distinct()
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
                row.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "idRigaLibretto", "adCod"),
                row.objectOrNull("chiaveADContestualizzata")?.firstString("adsceId", "adId", "adCod"),
            )
            resolvedAdsceId in candidateIds || candidateIds.any { it.equals(resolvedAdsceId, ignoreCase = true) }
        }
    }

    val cfuFromLine = matchedLine?.let { extractActivityCfu(it) } ?: matchedLine?.firstInt("peso", "cfu", "crediti")
    val settoreFromLine = matchedLine?.firstString("settCod", "settDes", "settore", "ssd", "settoreScientifico")
    val tipoAttivitaFromLine = matchedLine?.firstString("tipoAttDes", "tipoAttCod", "taf", "tipoAttivita")
    val linguaFromLine = matchedLine?.firstString("linguaDes", "linguaInsegnamento", "lingua", "language")
    val resolvedTitle =
        resolveCourseSyllabusTitle(
            syllabusItem = item,
            matchedLine = matchedLine,
        ) ?: localized(Res.string.backend_course_name_default)
    val resolvedAaOffId =
        item.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
            ?: matchedLine?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
            ?: matchedLine?.objectOrNull("chiaveADContestualizzata")
                ?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
    val resolvedCourseUrl = resolveCourseSyllabusUrl(
        syllabusItem = item,
        matchedLine = matchedLine,
        fallbackAaOffId = resolvedAaOffId,
        fallbackCdsId = user.cdsId,
    )

    return CourseSyllabus(
        adsceId = resolvedAdsceId,
        aaOffId = resolvedAaOffId,
        adDes = resolvedTitle,
        professors = professorNames,
        professorsLabel = professorsLabel,
        contenuti =
            normalizedText("contenuti", "programma", "content", "descrizione"),
        obiettivi = normalizedText("obiettivi", "objectives"),
        testiRiferimento =
            normalizedText(
                "testiRiferimento",
                "testi",
                "bibliografia",
                "references",
            ),
        metodiDidattici =
            normalizedText("metodiDidattici", "metodi", "teachingMethods"),
        modalitaVerifica =
            normalizedText(
                "modalitaVerifica",
                "modalitaEsame",
                "verifica",
                "examMode",
            ),
        prerequisiti = normalizedText("prerequisiti", "propedeuticita", "prerequisites"),
        settore = item.firstString("settCod", "settDes", "settore", "ssd", "settoreScientifico") ?: settoreFromLine,
        tipoAttivita = item.firstString("tipoAttDes", "tipoAttCod", "taf", "tipoAttivita") ?: tipoAttivitaFromLine,
        lingua = item.firstString("linguaInsegnamento", "linguaDes", "lingua", "language") ?: linguaFromLine,
        cfu = extractActivityCfu(item) ?: item.firstInt("peso", "cfu", "crediti") ?: cfuFromLine,
        courseUrl = resolvedCourseUrl,
    )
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
            "adDes",
            "adDesIt",
            "des",
            "descrizione",
            "description",
            "nome",
            "name",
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

    val explicitUrl =
        syllabusItem.normalizedHttpsUrl("courseUrl", "syllabusUrl", "urlSitoWeb", "urlCorsoMoodle", "url")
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
    val token =
        user.token ?: throw UniSdkException(localized(Res.string.backend_token_missing))
    val password =
        user.password
            ?: throw UniSdkException(localized(Res.string.backend_password_missing))
    val matId =
        user.matId
            ?: throw UniSdkException(
                localized(Res.string.backend_mat_id_missing)
            )
    val resolvedRound =
        if (round.appId.isNullOrBlank() || round.adId.isNullOrBlank()) {
            resolveBookableExamRound(user, round)
        } else {
            null
        }

    val adId =
        round.adId?.takeIf(String::isNotBlank)
            ?: resolvedRound?.adId?.takeIf(String::isNotBlank)
            ?: throw UniSdkException(
                localized(Res.string.backend_exam_booking_course_id_missing)
            )
    val appId =
        round.appId?.takeIf(String::isNotBlank)
            ?: resolvedRound?.appId?.takeIf(String::isNotBlank)
            ?: throw UniSdkException(
                localized(Res.string.backend_exam_booking_round_id_missing)
            )
    val cdsId =
        round.cdsId?.takeIf(String::isNotBlank)
            ?: resolvedRound?.cdsId?.takeIf(String::isNotBlank) ?: user.cdsId?.takeIf(String::isNotBlank)
            ?: throw UniSdkException(
                localized(Res.string.backend_exam_booking_cds_id_missing)
            )

    val payloadCandidates =
        buildExamBookingPayloadCandidates(
            token = token,
            password = password,
            matId = matId,
            cdsId = cdsId,
            adId = adId,
            appId = appId,
            adsceId = round.adsceId?.takeIf(String::isNotBlank) ?: resolvedRound?.adsceId?.takeIf(String::isNotBlank) ?: adId,
        )

    for (payload in payloadCandidates) {
        val response = postJson(ApiConfig.examReservationEndpoint, payload)
        response.backendFailure(UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE)?.let {
            if (it.errorCode != UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE) throw it
        }
        val message = extractBookingMessage(response.payload)

        if (response.statusCode in 200..299 &&
            isBookingSuccessfulPayload(response.payload, message)
        ) {
            return message ?: localized(Res.string.backend_exam_booking_success)
        }

        if (!message.isNullOrBlank()) {
            if (!isLikelyPayloadMismatch(message)) {
                break
            }
        }
    }

    throw UniSdkException(
        localized(Res.string.backend_exam_booking_unavailable)
    )
}

internal suspend fun UniBackendEngine.submitExamRoundCancellation(
    user: BackendUser,
    round: ExamRound,
): String {
    val token =
        user.token ?: throw UniSdkException(localized(Res.string.backend_token_missing))
    val matId =
        user.matId
            ?: throw UniSdkException(
                localized(Res.string.backend_mat_id_missing)
            )
    val resolvedParams = resolveCancellableExamRoundParams(user, round)
        ?: throw UniSdkException(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE)

    val adId = resolvedParams.adId
    val appId = resolvedParams.appId
    val cdsId = resolvedParams.cdsId
    val adsceId = resolvedParams.adsceId ?: round.adsceId
        ?: throw UniSdkException(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE)

    val payloadCandidates =
        buildExamCancellationPayloadCandidates(
            token = token,
            matId = matId,
            cdsId = cdsId,
            adId = adId,
            appId = appId,
            adsceId = adsceId,
            position = resolvedParams.position,
        )

    for (payload in payloadCandidates) {
        val response = postJson(ApiConfig.deleteReservationEndpoint, payload)
        response.backendFailure(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE)?.let {
            if (it.errorCode != UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE) throw it
        }
        val message = extractExamResponseMessage(response)

        if (response.statusCode in 200..299 &&
            isCancellationSuccessfulPayload(response.payload, message)
        ) {
            return localized(Res.string.backend_exam_cancel_success)
        }

        if (!message.isNullOrBlank()) {
            if (!isLikelyPayloadMismatch(message)) {
                break
            }
        }
    }

    throw UniSdkException(
        localized(Res.string.backend_exam_cancel_unavailable)
    )
}

private fun UniBackendEngine.extractExamResponseMessage(
    response: UniBackendEngine.HttpJsonResponse,
): String? =
    extractBookingMessage(response.payload)
        ?: response.rawBody
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "null" }

internal suspend fun UniBackendEngine.fetchTaxes(user: BackendUser): Taxes {
    val registryId =
        user.anaId
            ?: throw UniSdkException(
                localized(Res.string.backend_ana_id_missing)
            )
    val taxesJson =
        getAcademicJson(
            endpointTemplate = ApiConfig.taxesEndpoint,
            user = user,
            queryParams = mapOf("persId" to registryId),
        )

    val installments =
        extractObjects(taxesJson).mapNotNull { item ->
            val amountRaw = item.firstString("importoFattura", "amount")
            val dueDateRaw = item.firstString("scadFattura", "expirationDate")
            val paid = item.firstBoolean("pagatoFlg", "paid") ?: false

            val amount = normalizeMoney(amountRaw) ?: return@mapNotNull null
            TaxInstallment(
                title = item.firstString("desMav1", "description")
                    ?: localized(Res.string.backend_contribution_university),
                amount = amount,
                deadline = normalizeDate(dueDateRaw) ?: "-",
                paid = paid,
            )
        }

    val dueCents =
        installments.filterNot { it.paid }.sumOf {
            parseMoneyToCents(it.amount) ?: 0L
        }

    return Taxes(
        dueAmount = formatMoneyFromCents(dueCents),
        installments = installments,
    )
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
