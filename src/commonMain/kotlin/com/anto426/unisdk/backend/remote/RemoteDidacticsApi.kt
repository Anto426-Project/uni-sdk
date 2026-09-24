package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.cineca.*
import com.anto426.unisdk.backend.remote.migration.LegacyFeatureRoute
import com.anto426.unisdk.backend.remote.migration.extractFeatureItems
import com.anto426.unisdk.backend.remote.migration.loadStudyPlanSummaryPayload
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.CareerData
import com.anto426.unisdk.backend.model.CourseSyllabusData
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.TaxInstallmentData
import com.anto426.unisdk.backend.model.TaxesData
import com.anto426.unisdk.backend.model.StudyPlanCourseData
import com.anto426.unisdk.backend.model.StudyPlanData
import com.anto426.unisdk.backend.model.mergeExamRoundSnapshots
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal suspend fun RemoteUniBackendServiceEngine.loadCareerByCategory(user: BackendUser): CareerData {
    val matId =
        user.matId
            ?: throw IllegalStateException(
                localized(Res.string.backend_mat_id_missing)
            )
    val averagesJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.gradeAveragesEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
        )
    val linesJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
        )

    val averageObject = selectCareerAveragesObject(averagesJson)
    val lineItems = extractObjects(linesJson)
    val exams = lineItems.mapNotNull { toCareerExam(it) }
    val acquiredCfu =
        extractAcquiredCfu(lineItems)
            ?: runCatching { extractAcquiredCfuFromStudyPlan(user) }.getOrNull()

    val cfuTarget =
        runCatching { extractCfuTargetFromStudyPlan(user) }.getOrNull()?.takeIf { it > 0 }
            ?: runCatching { extractCfuTarget(user) }
                .getOrNull()
                ?.takeIf { it > 0 }

    val cfuFromAverages =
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
            cfuTarget = cfuTarget,
        )
    val cfuValue = acquiredCfu ?: cfuFromAverages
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

    return CareerData(
        average = averageValue ?: "-",
        degreeBase = degreeBaseValue,
        cfu = cfuValue?.toString() ?: "-",
        cfuTarget = cfuTarget,
        year = currentYear ?: "-",
        enrollmentDate = enrollmentDate,
        status =
            averageObject?.firstString(
                "statoCarriera",
                "stato_carriera",
                "stato",
                "careerStatus",
            )
                ?: localized(Res.string.backend_career_status_regular),
        exams = exams,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.loadStudyPlanByCategory(user: BackendUser): StudyPlanData {
    val payload = loadStudyPlanSummaryPayload(user)
    val courses =
        extractFeatureItems(payload, LegacyFeatureRoute.SUMMARY)
            .map { item ->
                StudyPlanCourseData(
                    title = item.title,
                    cfu = item.cfu,
                    year = item.year,
                    completed = item.completed == true,
                    adsceId = item.adsceId,
                    category = item.category,
                    completionDate = item.date,
                )
            }
            .distinctBy { course ->
                listOf(course.adsceId, course.title, course.year?.toString()).joinToString("|")
            }
    return StudyPlanData(courses)
}

internal suspend fun RemoteUniBackendServiceEngine.loadExamRoundsByCategory(
    user: BackendUser,
): List<ExamRoundData> {
    val matId =
        user.matId
            ?: throw IllegalStateException(
                localized(Res.string.backend_mat_id_missing)
            )
    val availableJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.examRoundsEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
            queryParams = mapOf("q" to "APPELLI_PRENOTABILI_E_FUTURI"),
        )
    val availableSyncPayload =
        runCatching {
            getSyncJson(
                user = user,
                serviceId = SyncServiceId.EXAM_ROUNDS_AVAILABLE,
            )
        }
            .getOrNull()

    val bookedPayloads =
        listOfNotNull(
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getSyncJson(
                            user = user,
                            serviceId =
                                SyncServiceId.EXAM_ROUNDS_BOOKED,
                        )
                    }
                        .getOrNull(),
                strictBooked = true,
            ),
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getCinecaJson(
                            endpointTemplate =
                                ApiConfig.bookedExamReservationsEndpoint,
                            user = user,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
                        .getOrNull(),
                strictBooked = true,
            ),
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getCinecaJson(
                            endpointTemplate =
                                ApiConfig.examRoundsEndpoint,
                            user = user,
                            pathParams = mapOf("matId" to matId),
                            queryParams =
                                mapOf("q" to "APPELLI_PRENOTATI"),
                        )
                    }
                        .getOrNull(),
                strictBooked = true,
            ),
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getCinecaJson(
                            endpointTemplate =
                                ApiConfig.examRoundsEndpoint,
                            user = user,
                            pathParams = mapOf("matId" to matId),
                            queryParams =
                                mapOf(
                                    "q" to
                                            "APPELLI_PRENOTATI_E_FUTURI"
                                ),
                        )
                    }
                        .getOrNull(),
                strictBooked = false,
            ),
        )

    val available =
        (extractObjectsDeep(availableSyncPayload) +
                extractObjectsDeep(availableJson))
            .mapNotNull { item ->
                toExamRound(
                    item = item,
                    booked = false,
                    fallbackCdsId = user.cdsId,
                )
            }
    val confirmedBookedParams =
        resolveConfirmedBookedExamRoundParams(
            bookedPayloads.map { snapshot -> snapshot.payload to snapshot.strictBooked },
        )
    val confirmedBookedKeys = confirmedBookedParams.map(::bookedExamRoundParamKey).toSet()

    val bookedFromInfo =
        confirmedBookedParams.mapNotNull { params ->
            runCatching { loadBookedExamRoundFromInfo(user, params) }
                .getOrNull()
        }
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
    val booked = mergeExamRoundSnapshots(bookedFromInfo + bookedFallback)

    return mergeExamRoundSnapshots(booked + available)
}

private data class BookedPayloadSnapshot(
    val payload: JsonElement,
    val strictBooked: Boolean,
)

private fun bookedPayloadSnapshot(
    payload: JsonElement?,
    strictBooked: Boolean,
): BookedPayloadSnapshot? = payload?.let { BookedPayloadSnapshot(it, strictBooked) }

internal fun bookedExamRoundParamKey(params: RemoteUniBackendServiceEngine.BookedExamRoundParams): String =
    listOf(params.cdsId, params.adId, params.appId).joinToString("|") { value -> value.trim() }

internal fun RemoteUniBackendServiceEngine.resolveConfirmedBookedExamRoundParams(
    payloads: List<Pair<JsonElement, Boolean>>,
): List<RemoteUniBackendServiceEngine.BookedExamRoundParams> {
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

internal fun RemoteUniBackendServiceEngine.shouldTreatBookedFallbackItemAsBooked(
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

internal suspend fun RemoteUniBackendServiceEngine.resolveCancellableExamRoundParams(
    user: BackendUser,
    round: ExamRoundData,
): RemoteUniBackendServiceEngine.BookedExamRoundParams? {
    val matId = user.matId ?: return null
    val bookedPayloads =
        listOfNotNull(
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getSyncJson(
                            user = user,
                            serviceId = SyncServiceId.EXAM_ROUNDS_BOOKED,
                        )
                    }
                        .getOrNull(),
                strictBooked = true,
            ),
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getCinecaJson(
                            endpointTemplate =
                                ApiConfig.bookedExamReservationsEndpoint,
                            user = user,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
                        .getOrNull(),
                strictBooked = true,
            ),
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getCinecaJson(
                            endpointTemplate =
                                ApiConfig.examRoundsEndpoint,
                            user = user,
                            pathParams = mapOf("matId" to matId),
                            queryParams =
                                mapOf("q" to "APPELLI_PRENOTATI"),
                        )
                    }
                        .getOrNull(),
                strictBooked = true,
            ),
            bookedPayloadSnapshot(
                payload =
                    runCatching {
                        getCinecaJson(
                            endpointTemplate =
                                ApiConfig.examRoundsEndpoint,
                            user = user,
                            pathParams = mapOf("matId" to matId),
                            queryParams =
                                mapOf(
                                    "q" to
                                            "APPELLI_PRENOTATI_E_FUTURI"
                                ),
                        )
                    }
                        .getOrNull(),
                strictBooked = false,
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
        val resolvedRound = runCatching { loadBookedExamRoundFromInfo(user, candidate) }
            .getOrNull()
        resolvedRound != null && matchesExamRound(resolvedRound, round)
    }
}

private fun RemoteUniBackendServiceEngine.BookedExamRoundParams.matchesRoundIds(
    round: ExamRoundData,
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

internal suspend fun RemoteUniBackendServiceEngine.loadCourseSyllabusByCategory(
    user: BackendUser,
    adsceId: String,
): CourseSyllabusData {
    val matId =
        user.matId
            ?: throw IllegalStateException(
                localized(Res.string.backend_mat_id_missing)
            )
    val normalizedAdsceId =
        adsceId.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException(
                localized(Res.string.backend_exam_booking_course_id_missing)
            )

    val payload =
        getCinecaJson(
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
            ?: throw IllegalStateException(
                localized(Res.string.backend_course_syllabus_not_available)
            )

    val resolvedAdsceId =
        item.firstString("adsceId", "ADSCE_ID", "id", "adId")?.trim()?.takeIf {
            it.isNotBlank()
        }
            ?: normalizedAdsceId

    val resolvedTitle =
        item.firstString("adDes", "description", "des", "nome", "name")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: localized(Res.string.backend_course_name_default)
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
        runCatching {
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
            .getOrDefault(emptyList())
    val professorNamesFromAssets =
        extractProfessorNamesFromSyllabusAssets(
            payload = payload,
            expectedCourseIds = expectedProfessorCourseIds,
        )
    val professorNames =
        (professorNamesFromApi + professorNamesFromAssets).distinct()
    val professorsLabel = professorNames.joinToString(" ").ifBlank { null }

    val linesPayload = runCatching {
        getCinecaJson(
            endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
            user = user,
            pathParams = mapOf("matId" to matId),
        )
    }.getOrNull()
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

    return CourseSyllabusData(
        adsceId = resolvedAdsceId,
        aaOffId = item.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff"),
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
    )
}

internal suspend fun RemoteUniBackendServiceEngine.bookExamRoundByCategory(
    user: BackendUser,
    round: ExamRoundData,
): String {
    val token =
        user.token ?: throw IllegalStateException(localized(Res.string.backend_token_missing))
    val password =
        user.password
            ?: throw IllegalStateException(localized(Res.string.backend_password_missing))
    val matId =
        user.matId
            ?: throw IllegalStateException(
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
            ?: throw IllegalStateException(
                localized(Res.string.backend_exam_booking_course_id_missing)
            )
    val appId =
        round.appId?.takeIf(String::isNotBlank)
            ?: resolvedRound?.appId?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException(
                localized(Res.string.backend_exam_booking_round_id_missing)
            )
    val cdsId =
        round.cdsId?.takeIf(String::isNotBlank)
            ?: resolvedRound?.cdsId?.takeIf(String::isNotBlank) ?: user.cdsId?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException(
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

    var bestError: String? = null
    for (payload in payloadCandidates) {
        val response = postJson(ApiConfig.examReservationEndpoint, payload)
        val message = extractBookingMessage(response.payload)

        if (response.statusCode in 200..299 &&
            isBookingSuccessfulPayload(response.payload, message)
        ) {
            return message ?: localized(Res.string.backend_exam_booking_success)
        }

        if (!message.isNullOrBlank()) {
            bestError = message
            if (!isLikelyPayloadMismatch(message)) {
                break
            }
        } else if (response.statusCode !in 200..299) {
            bestError = localized(Res.string.backend_exam_booking_error, response.statusCode)
        }
    }

    throw IllegalStateException(
        bestError ?: localized(Res.string.backend_exam_booking_unavailable)
    )
}

internal suspend fun RemoteUniBackendServiceEngine.cancelExamRoundByCategory(
    user: BackendUser,
    round: ExamRoundData,
): String {
    val token =
        user.token ?: throw IllegalStateException(localized(Res.string.backend_token_missing))
    val matId =
        user.matId
            ?: throw IllegalStateException(
                localized(Res.string.backend_mat_id_missing)
            )
    val resolvedParams = resolveCancellableExamRoundParams(user, round)

    val adId =
        resolvedParams?.adId
            ?: round.adId
            ?: round.adsceId
            ?: throw IllegalStateException(
                localized(Res.string.backend_exam_booking_course_id_missing)
            )
    val appId =
        resolvedParams?.appId
            ?: round.appId
            ?: throw IllegalStateException(
                localized(Res.string.backend_exam_booking_round_id_missing)
            )
    val cdsId =
        resolvedParams?.cdsId
            ?: round.cdsId
            ?: user.cdsId
            ?: throw IllegalStateException(
                localized(Res.string.backend_exam_booking_cds_id_missing)
            )
    val adsceId =
        resolvedParams?.adsceId
            ?: round.adsceId
            ?: adId

    val payloadCandidates =
        buildExamCancellationPayloadCandidates(
            token = token,
            matId = matId,
            cdsId = cdsId,
            adId = adId,
            appId = appId,
            adsceId = adsceId,
            position = resolvedParams?.position,
        )

    var bestError: String? = null
    for (payload in payloadCandidates) {
        val response = postJson(ApiConfig.deleteReservationEndpoint, payload)
        val message = extractExamResponseMessage(response)

        if (response.statusCode in 200..299 &&
            isCancellationSuccessfulPayload(response.payload, message)
        ) {
            return localized(Res.string.backend_exam_cancel_success)
        }

        if (!message.isNullOrBlank()) {
            bestError = message
            if (!isLikelyPayloadMismatch(message)) {
                break
            }
        } else if (response.statusCode !in 200..299) {
            bestError = localized(Res.string.backend_exam_cancel_unavailable)
        }
    }

    throw IllegalStateException(
        bestError ?: localized(Res.string.backend_exam_cancel_unavailable)
    )
}

private fun RemoteUniBackendServiceEngine.extractExamResponseMessage(
    response: RemoteUniBackendServiceEngine.HttpJsonResponse,
): String? =
    extractBookingMessage(response.payload)
        ?: response.rawBody
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "null" }

internal suspend fun RemoteUniBackendServiceEngine.loadTaxesByCategory(user: BackendUser): TaxesData {
    val registryId =
        user.anaId
            ?: throw IllegalStateException(
                localized(Res.string.backend_ana_id_missing)
            )
    val taxesJson =
        getCinecaJson(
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
            TaxInstallmentData(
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

    return TaxesData(
        dueAmount = formatMoneyFromCents(dueCents),
        installments = installments,
    )
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
