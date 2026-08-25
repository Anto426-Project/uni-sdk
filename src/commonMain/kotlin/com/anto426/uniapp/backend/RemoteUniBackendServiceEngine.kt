package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.AppRoute
import com.anto426.uniapp.backend.model.AppUpdateInfo
import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.BetaAuthorizationStatus
import com.anto426.uniapp.backend.model.CareerData
import com.anto426.uniapp.backend.model.ConnectedDeviceData
import com.anto426.uniapp.backend.model.CourseSyllabusData
import com.anto426.uniapp.backend.model.ExamRoundData
import com.anto426.uniapp.backend.model.FeatureData
import com.anto426.uniapp.backend.model.HomeData
import com.anto426.uniapp.backend.model.LoginCareerOption
import com.anto426.uniapp.backend.model.LoginOutcome
import com.anto426.uniapp.backend.model.ProfessorFeatureData
import com.anto426.uniapp.backend.model.SettingsData
import com.anto426.uniapp.backend.model.StudentDetailsData
import com.anto426.uniapp.backend.model.SurveyFirstPageData
import com.anto426.uniapp.backend.model.SurveySaveRequest
import com.anto426.uniapp.backend.model.TaxesData
import com.anto426.uniapp.backend.model.TransportData
import com.anto426.uniapp.platform.RuntimeLogFilePayload
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class RemoteUniBackendServiceEngine(
    internal val client: HttpClient = SharedBackendHttpClient.instance,
) : UniBackendService {
    internal data class HttpJsonResponse(
        val statusCode: Int,
        val payload: JsonElement?,
        val rawBody: String? = null,
    )

    internal data class TransportHttpResponse(
        val statusCode: Int,
        val body: String,
    )

    internal data class TransportDateVariants(
        val primary: String,
        val alternate: String,
    )

    internal data class TransportRouteOption(
        val code: String,
        val label: String,
        val internalRouteId: String? = null,
        val trattaDescription: String? = null,
        val companyDescription: String? = null,
        val routeDescription: String? = null,
        val selectionFormFields: Map<String, String> = emptyMap(),
    )

    internal data class TransportSessionBookingContext(
        val matricola: String?,
        val username: String?,
        val sid: String?,
        val routesByCode: Map<String, TransportRouteOption>,
        val discoveredDeleteEndpoint: String?,
    )

    internal data class BookedExamRoundParams(
        val cdsId: String,
        val adId: String,
        val appId: String,
        val status: String?,
        val position: String?,
        val adsceId: String?,
    )

    private data class CourseProfessorQueryContext(
        val aaOffId: String,
        val cdsOffId: String,
        val adCodeCandidates: List<String>,
    )

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal val settingsByUserId = mutableMapOf<String, SettingsData>()
    internal val transportDeleteUrlByBookingId = mutableMapOf<String, String>()
    internal val transportCookieByHomeUrl = mutableMapOf<String, String>()
    internal val transportContextBySessionCookie =
        mutableMapOf<String, TransportSessionBookingContext>()

    override suspend fun login(
        username: String,
        password: String,
        selectedCareer: LoginCareerOption?,
    ): LoginOutcome = loginByCategory(username, password, selectedCareer)

    override suspend fun isSessionValid(user: BackendUser): Boolean =
        isSessionValidByCategory(user)

    override fun loadHome(user: BackendUser): HomeData = loadHomeByCategory(user)

    override suspend fun loadCareer(user: BackendUser): CareerData = loadCareerByCategory(user)

    override suspend fun loadExamRounds(user: BackendUser): List<ExamRoundData> =
        loadExamRoundsByCategory(user)

    override suspend fun loadCourseSyllabus(
        user: BackendUser,
        adsceId: String
    ): CourseSyllabusData = loadCourseSyllabusByCategory(user, adsceId)

    override suspend fun bookExamRound(user: BackendUser, round: ExamRoundData): String =
        bookExamRoundByCategory(user, round)

    override suspend fun cancelExamRound(user: BackendUser, round: ExamRoundData): String =
        cancelExamRoundByCategory(user, round)

    internal suspend fun loadCourseProfessorNames(
        user: BackendUser,
        adsceId: String,
        fallbackAaOffId: String? = null,
        syllabusItem: JsonObject? = null,
    ): List<String> {
        val contextsByKey = linkedMapOf<String, CourseProfessorQueryContext>()

        fun addCandidateCode(container: LinkedHashSet<String>, value: String?) {
            val normalized = value?.trim()?.takeIf { it.isNotBlank() } ?: return
            container += normalized
        }

        fun buildAdCodeCandidates(source: JsonObject?): List<String> {
            val candidates = linkedSetOf<String>()
            if (source != null) {
                addCandidateCode(
                    candidates,
                    source.firstString(
                        "adCod",
                        "AD_COD",
                        "adId",
                        "AD_ID",
                        "adsceId",
                        "ADSCE_ID",
                        "code",
                        "codice",
                    ),
                )
                addCandidateCode(
                    candidates,
                    source.objectOrNull("chiaveADContestualizzata")
                        ?.firstString(
                            "adCod",
                            "AD_COD",
                            "adId",
                            "AD_ID",
                            "adsceId",
                            "ADSCE_ID",
                            "code",
                            "codice",
                        ),
                )
            }
            addCandidateCode(candidates, adsceId)
            return candidates.toList()
        }

        fun addQueryContext(
            aaOffId: String?,
            cdsOffId: String?,
            adCodes: List<String>,
        ) {
            val resolvedAaOffId =
                aaOffId?.trim()?.takeIf { it.isNotBlank() } ?: return
            val resolvedCdsOffId =
                cdsOffId?.trim()?.takeIf { it.isNotBlank() } ?: return
            val resolvedAdCodes =
                adCodes.mapNotNull { it.trim().takeIf(String::isNotBlank) }.distinct()
            val key =
                buildString {
                    append(resolvedAaOffId)
                    append("|")
                    append(resolvedCdsOffId)
                    append("|")
                    append(resolvedAdCodes.joinToString(","))
                }
            contextsByKey[key] =
                CourseProfessorQueryContext(
                    aaOffId = resolvedAaOffId,
                    cdsOffId = resolvedCdsOffId,
                    adCodeCandidates = resolvedAdCodes,
                )
        }

        val syllabusAaOffId =
            syllabusItem?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
                ?: fallbackAaOffId
        val syllabusCdsOffId =
            syllabusItem?.firstString("cdsOffId", "cdsId", "CDS_OFF_ID", "CDS_ID")
                ?: syllabusItem
                    ?.objectOrNull("chiaveADContestualizzata")
                    ?.firstString("cdsOffId", "cdsId", "CDS_OFF_ID", "CDS_ID")
                ?: user.cdsId
        addQueryContext(
            aaOffId = syllabusAaOffId,
            cdsOffId = syllabusCdsOffId,
            adCodes = buildAdCodeCandidates(syllabusItem),
        )

        val matId = user.matId
        if (!matId.isNullOrBlank()) {
            val linesPayload =
                runCatching {
                    getCinecaJson(
                        endpointTemplate = ApiConfig.linesEndpoint,
                        user = user,
                        pathParams = mapOf("matId" to matId),
                    )
                }
                    .getOrNull()
            val matchedItem =
                linesPayload?.let { lines ->
                    extractObjects(lines).firstOrNull { row ->
                        val candidateIds =
                            listOfNotNull(
                                row.firstString(
                                    "adsceId",
                                    "ADSCE_ID",
                                    "adId",
                                    "AD_ID",
                                    "idRigaLibretto",
                                    "id",
                                ),
                                row.objectOrNull(
                                    "chiaveADContestualizzata"
                                )
                                    ?.firstString(
                                        "adsceId",
                                        "ADSCE_ID",
                                        "adId",
                                        "AD_ID",
                                        "id",
                                    ),
                            )
                        candidateIds.any { candidate ->
                            areEquivalentCourseIds(candidate, adsceId)
                        }
                    }
                }

            if (matchedItem != null) {
                val aaOffId =
                    matchedItem.firstString(
                        "aaOffId",
                        "AA_OFF_ID",
                        "annoOfferta",
                        "aaOff"
                    )
                        ?: matchedItem
                            .objectOrNull("chiaveADContestualizzata")
                            ?.firstString(
                                "aaOffId",
                                "AA_OFF_ID",
                                "annoOfferta",
                                "aaOff",
                            )
                        ?: fallbackAaOffId
                val cdsOffId =
                    matchedItem.firstString(
                        "cdsOffId",
                        "cdsId",
                        "CDS_OFF_ID",
                        "CDS_ID",
                    )
                        ?: matchedItem
                            .objectOrNull("chiaveADContestualizzata")
                            ?.firstString(
                                "cdsOffId",
                                "cdsId",
                                "CDS_OFF_ID",
                                "CDS_ID",
                            )
                        ?: user.cdsId
                addQueryContext(
                    aaOffId = aaOffId,
                    cdsOffId = cdsOffId,
                    adCodes = buildAdCodeCandidates(matchedItem),
                )
            }
        }

        contextsByKey.values.forEach { context ->
            val names =
                fetchProfessorNamesForCourseContext(
                    user = user,
                    context = context,
                )
            if (names.isNotEmpty()) {
                return names
            }
        }
        return emptyList()
    }

    private suspend fun fetchProfessorNamesForCourseContext(
        user: BackendUser,
        context: CourseProfessorQueryContext,
    ): List<String> {
        val queryAttempts =
            buildList<Map<String, String?>> {
                add(emptyMap())
                context.adCodeCandidates.forEach { value ->
                    add(mapOf("adCod" to value))
                    add(mapOf("adId" to value))
                    add(mapOf("adsceId" to value))
                }
            }
                .distinctBy { attempt ->
                    attempt.entries.sortedBy { it.key }.joinToString("|") {
                        "${it.key}=${it.value.orEmpty()}"
                    }
                }

        queryAttempts.forEach { queryParams ->
            val payload =
                runCatching {
                    getCinecaJson(
                        endpointTemplate =
                            ApiConfig.professorsCourseEndpoint,
                        user = user,
                        pathParams =
                            mapOf(
                                "aaOffId" to context.aaOffId,
                                "cdsOffId" to context.cdsOffId,
                            ),
                        queryParams = queryParams,
                    )
                }
                    .getOrNull()
                    ?: return@forEach

            val names =
                extractProfessorNamesFromSyllabusAssets(
                    payload = payload,
                    expectedCourseIds = context.adCodeCandidates.toSet(),
                )
            if (names.isNotEmpty()) {
                return names
            }
        }

        return emptyList()
    }

    internal fun extractProfessorNamesFromSyllabusAssets(
        payload: JsonElement?,
        expectedCourseIds: Set<String> = emptySet(),
    ): List<String> {
        val names = linkedSetOf<String>()
        val normalizedExpectedCourseIds =
            expectedCourseIds.mapNotNull { raw ->
                raw.trim().takeIf { it.isNotBlank() }
            }.toSet()

        fun addRawName(value: String?) {
            val normalized = normalizeProfessorName(value) ?: return
            names += normalized
        }

        fun addFromTeacherObject(teacher: JsonObject?) {
            if (teacher == null) {
                return
            }
            val nome =
                teacher.firstString(
                    "nome",
                    "name",
                    "firstName",
                    "docenteNome",
                    "teacherName",
                )
            val cognome =
                teacher.firstString(
                    "cognome",
                    "surname",
                    "lastName",
                    "docenteCognome",
                    "teacherSurname",
                )
            val joined =
                listOfNotNull(cognome?.trim(), nome?.trim())
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .takeIf { it.isNotBlank() }
            addRawName(joined)
            addRawName(
                teacher.firstString(
                    "docente",
                    "teacher",
                    "professor",
                    "professore",
                    "nominativo",
                    "displayName",
                    "fullName",
                ),
            )
        }

        fun inspectObject(item: JsonObject) {
            if (!shouldInspectProfessorObject(item, normalizedExpectedCourseIds)) {
                return
            }
            addFromTeacherObject(item.objectOrNull("docente"))
            addFromTeacherObject(item.objectOrNull("teacher"))
            val nome =
                item.firstString(
                    "docenteNome",
                    "nomeDocente",
                    "teacherName",
                    "firstName",
                )
            val cognome =
                item.firstString(
                    "docenteCognome",
                    "cognomeDocente",
                    "teacherSurname",
                    "lastName",
                )
            val joined =
                listOfNotNull(cognome?.trim(), nome?.trim())
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .takeIf { it.isNotBlank() }
            addRawName(joined)
            addRawName(
                item.firstString(
                    "docente",
                    "teacher",
                    "professor",
                    "professore",
                    "nomeDocente",
                    "docenteDes",
                    "nominativoDocente",
                    "nominativo",
                ),
            )

            listOf("docenti", "professori", "teachers").forEach { key ->
                val array = item.arrayOrNull(key) ?: return@forEach
                array.forEach { element ->
                    when (element) {
                        is JsonObject -> addFromTeacherObject(element)
                        is JsonPrimitive -> addRawName(element.contentOrNull())
                        else -> Unit
                    }
                }
            }
        }

        extractObjectsDeep(payload).forEach(::inspectObject)
        return names.toList()
    }

    private fun shouldInspectProfessorObject(
        item: JsonObject,
        expectedCourseIds: Set<String>,
    ): Boolean {
        if (expectedCourseIds.isEmpty()) {
            return true
        }
        val candidates = item.extractProfessorCourseCandidates()
        if (candidates.isEmpty()) {
            return false
        }
        return candidates.any { candidate ->
            expectedCourseIds.any { expected ->
                areEquivalentCourseIds(candidate, expected)
            }
        }
    }

    internal fun buildProfessorExpectedCourseIds(
        source: JsonObject?,
        fallbackCourseId: String? = null,
    ): Set<String> {
        val candidates = linkedSetOf<String>()
        source?.extractProfessorCourseCandidates()?.forEach { candidates += it }
        fallbackCourseId?.trim()?.takeIf { it.isNotBlank() }?.let { candidates += it }
        return candidates
    }

    private fun JsonObject.extractProfessorCourseCandidates(): Set<String> {
        val candidates = linkedSetOf<String>()

        fun addCandidate(raw: String?) {
            raw?.trim()?.takeIf { it.isNotBlank() }?.let { candidates += it }
        }

        fun collectFrom(source: JsonObject?) {
            if (source == null) {
                return
            }
            addCandidate(
                source.firstString(
                    "adCod",
                    "AD_COD",
                    "adId",
                    "AD_ID",
                    "adsceId",
                    "ADSCE_ID",
                    "code",
                    "codice",
                ),
            )
        }

        collectFrom(this)
        collectFrom(objectOrNull("chiaveADContestualizzata"))
        collectFrom(objectOrNull("chiaveAdContestualizzata"))
        objectOrNull("chiaveUdContestualizzata")?.let { ud ->
            collectFrom(ud)
            collectFrom(ud.objectOrNull("chiaveADContestualizzata"))
            collectFrom(ud.objectOrNull("chiaveAdContestualizzata"))
        }

        return candidates
    }

    private fun normalizeProfessorName(raw: String?): String? {
        val cleaned =
            raw?.replace("\\s+".toRegex(), " ")
                ?.replace("|", " ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return null
        val lower = cleaned.lowercase()
        if (lower == "-" ||
            lower == "n/d" ||
            lower == "nd" ||
            lower.contains("da definire") ||
            lower.contains("assegnare")
        ) {
            return null
        }
        return cleaned.uppercase()
    }

    private fun areEquivalentCourseIds(left: String?, right: String?): Boolean {
        val a = left?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
        val b = right?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
        if (a == b) {
            return true
        }

        val onlyDigitsA = a.filter { it.isDigit() }
        val onlyDigitsB = b.filter { it.isDigit() }
        return onlyDigitsA.isNotBlank() && onlyDigitsA == onlyDigitsB
    }

    override suspend fun loadTaxes(user: BackendUser): TaxesData = loadTaxesByCategory(user)

    override suspend fun loadTransportData(user: BackendUser): TransportData =
        loadTransportDataByCategory(user)

    override suspend fun createTransportBookingSession(user: BackendUser): String =
        createTransportBookingSessionByCategory(user)

    override suspend fun bookTransport(
        sessionCookie: String,
        routeCode: String,
        date: String,
        direction: String,
    ): String = bookTransportByCategory(sessionCookie, routeCode, date, direction)

    override suspend fun deleteTransportBooking(
        sessionCookie: String,
        bookingId: String,
    ): String = deleteTransportBookingByCategory(sessionCookie, bookingId)

    override suspend fun loadStudentDetails(user: BackendUser): StudentDetailsData =
        loadStudentDetailsByCategory(user)

    override suspend fun loadConnectedDevices(user: BackendUser): List<ConnectedDeviceData> =
        loadConnectedDevicesByCategory(user)

    override suspend fun disconnectDevice(user: BackendUser, targetToken: String): String =
        disconnectDeviceByCategory(user, targetToken)

    override suspend fun disconnectAllOtherDevices(user: BackendUser): String =
        disconnectAllOtherDevicesByCategory(user)

    override fun loadSettings(user: BackendUser): SettingsData = loadSettingsByCategory(user)

    override fun saveSettings(user: BackendUser, settings: SettingsData) =
        saveSettingsByCategory(user, settings)

    override suspend fun loadFeature(user: BackendUser, route: AppRoute): FeatureData =
        loadFeatureByCategory(user, route)

    override suspend fun loadProfessorFeature(
        user: BackendUser,
        route: AppRoute,
    ): ProfessorFeatureData = loadProfessorFeatureByCategory(user, route)

    override suspend fun registerAttendance(
        user: BackendUser,
        qrCode: String,
        deviceLatitude: Double?,
        deviceLongitude: Double?,
        deviceAccuracyMeters: Double?,
    ): String =
        registerAttendanceByCategory(
            user = user,
            qrCode = qrCode,
            deviceLatitude = deviceLatitude,
            deviceLongitude = deviceLongitude,
            deviceAccuracyMeters = deviceAccuracyMeters,
        )

    override suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        deviceUid: String,
        userId: String?,
        preferredUpdateChannel: String?,
    ): AppUpdateInfo? =
        loadAppUpdateInfoByCategory(
            currentVersion = currentVersion,
            currentVersionCode = currentVersionCode,
            deviceUid = deviceUid,
            userId = userId,
            preferredUpdateChannel = preferredUpdateChannel,
        )

    override suspend fun submitBetaEnrollment(
        appId: String,
        firstName: String,
        lastName: String,
    ): String = submitBetaEnrollmentByCategory(appId, firstName, lastName)

    override suspend fun loadBetaAuthorizationStatus(appId: String): BetaAuthorizationStatus? =
        loadBetaAuthorizationStatusByCategory(appId)

    override suspend fun submitBugReport(
        appId: String,
        appVersion: String?,
        userId: String?,
        fullName: String?,
        title: String,
        description: String,
        runtimeLogs: String?,
        runtimeLogFile: RuntimeLogFilePayload?,
    ): String =
        submitBugReportByCategory(
            appId = appId,
            appVersion = appVersion,
            userId = userId,
            fullName = fullName,
            title = title,
            description = description,
            runtimeLogs = runtimeLogs,
            runtimeLogFile = runtimeLogFile,
        )

    internal suspend fun requestAuthorizationDecision(
        endpoint: String,
        deviceUid: String,
        userId: String?,
        appVersion: String?,
        channel: String,
        track: String,
    ): AuthorizationDecisionResponse? {
        val url =
            URLBuilder(endpoint)
                .apply {
                    parameters.append("uid", deviceUid)
                    parameters.append("device_uid", deviceUid)
                    userId?.takeIf { it.isNotBlank() }?.let {
                        parameters.append("userId", it)
                        parameters.append("user_id", it)
                    }
                    appVersion?.takeIf { it.isNotBlank() }?.let {
                        parameters.append("version", it)
                        parameters.append("app_version", it)
                    }
                    parameters.append("channel", channel)
                    parameters.append("track", track)
                }
                .buildString()

        val payload = getGenericJson(url) as? JsonObject ?: return null
        val decision =
            payload.firstBoolean(
                "authorized",
                "isAuthorized",
                "is_authorized",
                "allow",
                "allowed",
                "enabled",
            )
                ?: payload.firstString("status", "result", "esito")
                    ?.trim()
                    ?.lowercase()
                    ?.let {
                        it == "ok" ||
                                it == "authorized" ||
                                it == "allowed" ||
                                it == "allow" ||
                                it == "1" ||
                                it == "true"
                    }

        val message =
            payload.firstString(
                "message",
                "messaggio",
                "reason",
                "detail",
                "description",
            )

        return AuthorizationDecisionResponse(
            isAuthorized = decision,
            message = message,
        )
    }

    internal suspend fun getGenericJson(url: String): JsonElement? {
        val response =
            client.get(url) {
                header(HttpHeaders.Accept, "application/json")
                header(HttpHeaders.UserAgent, "UniApp")
            }

        if (response.status.value !in 200..299) {
            return null
        }
        return parseJson(response.bodyAsText())
    }

    internal data class AuthorizationDecisionResponse(
        val isAuthorized: Boolean?,
        val message: String?,
    )

    internal fun resolveFullNameParts(
        firstName: String?,
        lastName: String?,
        fullName: String?,
    ): Pair<String?, String?> {
        val normalizedFirst = firstName?.trim()?.takeIf { it.isNotBlank() }
        val normalizedLast = lastName?.trim()?.takeIf { it.isNotBlank() }
        if (normalizedFirst != null && normalizedLast != null) {
            return normalizedFirst to normalizedLast
        }

        val normalizedFull =
            fullName?.trim()?.takeIf { it.isNotBlank() } ?: return normalizedFirst to normalizedLast
        val parts = normalizedFull.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) {
            return normalizedFirst to normalizedLast
        }

        val parsedFirst = normalizedFirst ?: parts.firstOrNull()
        val parsedLast =
            normalizedLast ?: parts.drop(1).joinToString(" ").trim().takeIf { it.isNotBlank() }
        return parsedFirst to parsedLast
    }

    override suspend fun loadSurveyFirstPage(
        user: BackendUser,
        courseId: String,
        tagList: String,
    ): SurveyFirstPageData = loadSurveyFirstPageByCategory(user, courseId, tagList)

    override suspend fun loadSurveyQuestions(
        user: BackendUser,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyFirstPageData = loadSurveyQuestionsByCategory(user, courseId, request)

    override suspend fun loadSurveyCompilationStatus(
        user: BackendUser,
        adCod: String
    ): Boolean = loadSurveyCompilationStatusByCategory(user, adCod)

    override suspend fun saveSurvey(
        user: BackendUser,
        courseId: String,
        request: SurveySaveRequest,
    ): String = saveSurveyByCategory(user, courseId, request)

}

