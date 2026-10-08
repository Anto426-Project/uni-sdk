package com.anto426.unisdk.backend

import com.anto426.unisdk.errors.sdkCall

import com.anto426.unisdk.backend.remote.auth.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.legacy.*
import com.anto426.unisdk.backend.remote.profile.*
import com.anto426.unisdk.backend.model.AppUpdateInfo
import com.anto426.unisdk.backend.model.AttendanceRecord
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.CareerData
import com.anto426.unisdk.backend.model.ConnectedDeviceData
import com.anto426.unisdk.backend.model.CourseSyllabusData
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.LoginOutcome
import com.anto426.unisdk.backend.model.StudyPlanData
import com.anto426.unisdk.backend.model.SurveyCourseData
import com.anto426.unisdk.backend.model.StudentDetailsData
import com.anto426.unisdk.backend.model.SurveyFirstPageData
import com.anto426.unisdk.backend.model.SurveySaveRequest
import com.anto426.unisdk.backend.model.TaxesData
import com.anto426.unisdk.backend.model.UniversityContact
import com.anto426.unisdk.backend.model.UniversityNews
import com.anto426.unisdk.transport.TransportActionResult
import com.anto426.unisdk.transport.TransportBookingRequest
import com.anto426.unisdk.transport.TransportData
import com.anto426.unisdk.transport.TransportDirection
import com.anto426.unisdk.transport.TransportSession
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import com.anto426.unisdk.session.UniCareerProfile
import com.anto426.unisdk.backend.model.ProfessorDashboardData
import com.anto426.unisdk.backend.remote.professor.loadProfessorDashboardByCategory
import com.anto426.unisdk.session.SessionResumeResult
import com.anto426.unisdk.session.UniUserProfile
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class RemoteUniBackendServiceEngine(
    internal val client: HttpClient = createDefaultBackendHttpClient(),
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

    internal val transportDeleteUrlByBookingId = mutableMapOf<String, String>()
    internal val transportCookieByHomeUrl = mutableMapOf<String, String>()
    internal val transportContextBySessionCookie =
        mutableMapOf<String, TransportSessionBookingContext>()
    private val transportSessionVault = TransportSessionVault()
    private val uniSessionVault = UniSessionVault()

    override suspend fun login(
        credentials: UniCredentials,
        selectedCareer: LoginCareerOption?,
    ): AuthenticationResult {
        return sdkCall {
            val sessionEngine = RemoteUniBackendServiceEngine(createDefaultBackendHttpClient())
            return try {
                when (
                    val outcome =
                        sessionEngine.loginByCategory(
                        username = credentials.username,
                        password = credentials.password,
                        selectedCareer = selectedCareer,
                    )
                ) {
                    is LoginOutcome.CareerSelectionRequired -> {
                        sessionEngine.client.close()
                        AuthenticationResult.CareerSelectionRequired(outcome.careers)
                    }

                    is LoginOutcome.Authenticated -> {
                        val storedUser = outcome.user.copy(username = null, password = null)
                        val session = uniSessionVault.register(storedUser, sessionEngine)
                        AuthenticationResult.Authenticated(
                            session = session,
                            ticket = UniSessionTicketCodec.encode(storedUser),
                            profile = storedUser.toPublicProfile(),
                        )
                    }
                }
            } catch (error: Throwable) {
                sessionEngine.client.close()
                throw error
            }
        }
    }

    override suspend fun resumeSession(
        ticket: UniSessionTicket,
        credentials: UniCredentials,
    ): SessionResumeResult {
        return sdkCall {
            val storedUser = UniSessionTicketCodec.decode(ticket)
            val sessionEngine = RemoteUniBackendServiceEngine(createDefaultBackendHttpClient())
            val callUser =
                storedUser.copy(
                    username = credentials.username,
                    password = credentials.password,
                )
            return try {
                if (!sessionEngine.isSessionValidByCategory(callUser)) {
                    sessionEngine.client.close()
                    SessionResumeResult.ReauthenticationRequired
                } else {
                    val session = uniSessionVault.register(storedUser, sessionEngine)
                    SessionResumeResult.Resumed(
                        session = session,
                        ticket = UniSessionTicketCodec.encode(storedUser),
                        profile = storedUser.toPublicProfile(),
                    )
                }
            } catch (error: Throwable) {
                sessionEngine.client.close()
                throw error
            }
        }
    }

    override suspend fun isSessionValid(
        session: UniSession,
        credentials: UniCredentials,
    ): Boolean {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.isSessionValidByCategory(resolved.user)
        }
    }

    override suspend fun closeSession(session: UniSession) {
        return sdkCall {
            transportSessionVault.invalidateOwnedBy(session).forEach(TransportConnection::close)
            uniSessionVault.invalidate(session).close()
        }
    }

    private suspend fun resolveSession(
        session: UniSession,
        credentials: UniCredentials,
    ): ResolvedUniSession = uniSessionVault.resolve(session, credentials)

    private suspend fun UniSessionRecord.close() {
        engine.invalidateAllTransportSessions()
        engine.client.close()
    }

    private fun BackendUser.toPublicProfile(): UniUserProfile =
        UniUserProfile(
            id = id,
            displayName = displayName,
            degreeName = degreeName,
            matricola = matricola,
            email = email,
            photoUrl = photoUrl,
            isGuest = isGuest,
            activeProfileId = resolvedActiveCareerKey,
            profiles =
                careers
                    .ifEmpty { listOf(currentCareerSession()) }
                    .map { career ->
                        UniCareerProfile(
                            profileId = career.key,
                            displayName = career.displayName,
                            degreeName = career.degreeName,
                            matricola = career.matricola,
                            matId = career.matId,
                            stuId = career.stuId,
                            anaId = career.anaId,
                            cdsId = career.cdsId,
                            dipId = career.dipId,
                            departmentName = career.departmentName,
                            teacherId = career.teacherId,
                            type = career.type,
                        )
                    },
            activeProfileType = activeCareerType,
        )

    override suspend fun loadCareer(
        session: UniSession,
        credentials: UniCredentials,
    ): CareerData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadCareerByCategory(resolved.user)
        }
    }

    override suspend fun loadProfessorDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): ProfessorDashboardData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadProfessorDashboardByCategory(resolved.user)
        }
    }

    override suspend fun loadStudyPlan(
        session: UniSession,
        credentials: UniCredentials,
    ): StudyPlanData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadStudyPlanByCategory(resolved.user)
        }
    }

    override suspend fun loadExamRounds(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ExamRoundData> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadExamRoundsByCategory(resolved.user)
        }
    }

    override suspend fun loadCourseSyllabus(
        session: UniSession,
        credentials: UniCredentials,
        adsceId: String
    ): CourseSyllabusData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadCourseSyllabusByCategory(resolved.user, adsceId)
        }
    }

    override suspend fun bookExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRoundData,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.bookExamRoundByCategory(resolved.user, round)
        }
    }

    override suspend fun cancelExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRoundData,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.cancelExamRoundByCategory(resolved.user, round)
        }
    }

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
                        endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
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
                            ApiConfig.courseTeachingStaffEndpoint,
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

    override suspend fun loadTaxes(
        session: UniSession,
        credentials: UniCredentials,
    ): TaxesData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadTaxesByCategory(resolved.user)
        }
    }

    override suspend fun openTransportSession(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportSession {
        return sdkCall {
            val parent = resolveSession(session, credentials)
            val isolatedEngine = RemoteUniBackendServiceEngine(createDefaultBackendHttpClient())
            return try {
                val connection =
                    TransportConnection(
                        owner = session,
                        engine = isolatedEngine,
                        sessionHandle =
                            isolatedEngine.createTransportBookingSessionByCategory(parent.user),
                    )
                transportSessionVault.register(connection)
            } catch (error: Throwable) {
                isolatedEngine.client.close()
                throw error
            }
        }
    }

    override suspend fun loadTransportData(session: TransportSession): TransportData {
        return sdkCall {
            val connection = transportSessionVault.resolve(session)
            return connection.engine.loadTransportDataByCategory(connection.sessionHandle)
        }
    }

    override suspend fun loadTransportTicketImage(session: TransportSession, source: String): ByteArray {
        return sdkCall {
            val connection = transportSessionVault.resolve(session)
            return connection.engine.downloadTransportTicketImage(connection.sessionHandle, source)
        }
    }

    override suspend fun bookTransport(
        session: TransportSession,
        request: TransportBookingRequest,
    ): TransportActionResult {
        return sdkCall {
            val connection = transportSessionVault.resolve(session)
            return connection.engine.bookTransportByCategory(
                sessionHandle = connection.sessionHandle,
                routeCode = request.routeCode,
                date = request.date.toString(),
                direction = request.direction.toBackendValue(),
            )
        }
    }

    override suspend fun deleteTransportBooking(
        session: TransportSession,
        bookingId: String,
    ): TransportActionResult {
        return sdkCall {
            val connection = transportSessionVault.resolve(session)
            return connection.engine.deleteTransportBookingByCategory(
                sessionHandle = connection.sessionHandle,
                bookingId = bookingId,
            )
        }
    }

    override suspend fun closeTransportSession(session: TransportSession) {
        return sdkCall {
            transportSessionVault.invalidate(session).close()
        }
    }

    internal suspend fun invalidateAllTransportSessions() {
        transportSessionVault.invalidateAll().forEach(TransportConnection::close)
    }

    internal suspend fun invalidateAllSessions() {
        invalidateAllTransportSessions()
        uniSessionVault.invalidateAll().forEach { record -> record.close() }
    }

    private fun TransportDirection.toBackendValue(): String =
        when (this) {
            TransportDirection.OUTBOUND -> "1"
            TransportDirection.RETURN -> "2"
            TransportDirection.ROUND_TRIP -> "3"
        }

    override suspend fun loadStudentDetails(
        session: UniSession,
        credentials: UniCredentials,
    ): StudentDetailsData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadStudentDetailsByCategory(resolved.user)
        }
    }

    override suspend fun loadProfileImage(
        session: UniSession,
        credentials: UniCredentials,
        source: String,
    ): ByteArray {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return loadProfileImageBySource(source)
        }
    }

    override suspend fun loadConnectedDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ConnectedDeviceData> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadConnectedDevicesByCategory(resolved.user)
        }
    }

    override suspend fun disconnectDevice(
        session: UniSession,
        credentials: UniCredentials,
        targetToken: String,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.disconnectDeviceByCategory(resolved.user, targetToken)
        }
    }

    override suspend fun disconnectAllOtherDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.disconnectAllOtherDevicesByCategory(resolved.user)
        }
    }

    override suspend fun registerAttendance(
        session: UniSession,
        credentials: UniCredentials,
        qrCode: String,
        deviceLatitude: Double?,
        deviceLongitude: Double?,
        deviceAccuracyMeters: Double?,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.registerAttendanceByCategory(
                user = resolved.user,
                qrCode = qrCode,
                deviceLatitude = deviceLatitude,
                deviceLongitude = deviceLongitude,
                deviceAccuracyMeters = deviceAccuracyMeters,
            )
        }
    }

    override suspend fun loadAttendanceHistory(
        session: UniSession,
        credentials: UniCredentials,
    ): List<AttendanceRecord> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadAttendanceHistoryByCategory(resolved.user)
        }
    }

    override suspend fun loadUniversityNews(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityNews> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadUniversityNewsByCategory(resolved.user)
        }
    }

    override suspend fun loadUniversityContacts(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityContact> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadUniversityContactsByCategory(resolved.user)
        }
    }

    override suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        preferredUpdateChannel: String?,
    ): AppUpdateInfo? =
        loadAppUpdateInfoByCategory(
            currentVersion = currentVersion,
            currentVersionCode = currentVersionCode,
            preferredUpdateChannel = preferredUpdateChannel,
        )

    internal suspend fun getGenericJson(url: String): JsonElement? {
        return sdkCall {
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
    }

    override suspend fun loadSurveyFirstPage(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        tagList: String,
    ): SurveyFirstPageData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadSurveyFirstPageByCategory(
                resolved.user,
                courseId,
                tagList,
            )
        }
    }

    override suspend fun loadSurveyCourses(
        session: UniSession,
        credentials: UniCredentials,
    ): List<SurveyCourseData> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadSurveyCoursesByCategory(resolved.user)
        }
    }

    override suspend fun loadSurveyQuestions(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyFirstPageData {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadSurveyQuestionsByCategory(
                resolved.user,
                courseId,
                request,
            )
        }
    }

    override suspend fun loadSurveyCompilationStatus(
        session: UniSession,
        credentials: UniCredentials,
        adCod: String
    ): Boolean {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.loadSurveyCompilationStatusByCategory(resolved.user, adCod)
        }
    }

    override suspend fun saveSurvey(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.saveSurveyByCategory(resolved.user, courseId, request)
        }
    }

}
