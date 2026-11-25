package com.anto426.unisdk.internal.engine

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.sdkCall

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
import com.anto426.unisdk.session.SessionResumeResult
import com.anto426.unisdk.session.UniUserProfile
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

internal class UniBackendEngine(
    internal val client: HttpClient = createDefaultBackendHttpClient(),
    internal val registrationAttestationProvider: RegistrationAttestationProvider? = null,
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
            val sessionEngine = UniBackendEngine(createDefaultBackendHttpClient(), registrationAttestationProvider)
            return try {
                when (
                    val outcome =
                        sessionEngine.performLogin(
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
            val sessionEngine = UniBackendEngine(createDefaultBackendHttpClient(), registrationAttestationProvider)
            val callUser =
                storedUser.copy(
                    username = credentials.username,
                    password = credentials.password,
                )
            return try {
                if (!sessionEngine.validateSession(callUser)) {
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
            return resolved.engine.validateSession(resolved.user)
        }
    }

    override suspend fun closeSession(session: UniSession) {
        return sdkCall {
            transportSessionVault.invalidateOwnedBy(session).forEach(TransportConnection::close)
            uniSessionVault.invalidate(session).close()
        }
    }

    override suspend fun revokeSession(session: UniSession) {
        return sdkCall {
            transportSessionVault.invalidateOwnedBy(session).forEach(TransportConnection::close)
            val record = uniSessionVault.invalidate(session)
            try {
                val token = record.user.token?.trim()?.takeIf { it.isNotBlank() }
                if (token != null) {
                    record.engine.performSelfSessionDisconnect(token)
                }
            } finally {
                record.close()
            }
        }
    }

    override suspend fun revokeSessionTicket(ticket: UniSessionTicket) {
        return sdkCall {
            val storedUser = UniSessionTicketCodec.decode(ticket)
            val token = storedUser.token?.trim()?.takeIf { it.isNotBlank() } ?: return@sdkCall
            performSelfSessionDisconnect(token)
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
    ): Career {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchCareer(resolved.user)
        }
    }

    override fun observeCareer(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<Career> = flow {
        sdkCall {
            val resolved = resolveSession(session, credentials)
            resolved.engine.streamCareer(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun loadProfessorDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): ProfessorDashboard {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchProfessorDashboard(resolved.user)
        }
    }

    override fun observeProfessorDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<ProfessorDashboard> = flow {
        sdkCall {
            val resolved = resolveSession(session, credentials)
            resolved.engine.streamProfessorDashboard(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun loadStudyPlan(
        session: UniSession,
        credentials: UniCredentials,
    ): StudyPlan {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchStudyPlan(resolved.user)
        }
    }

    override suspend fun loadExamRounds(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ExamRound> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchExamRounds(resolved.user)
        }
    }

    override fun observeExamRounds(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<List<ExamRound>> = flow {
        sdkCall {
            val resolved = resolveSession(session, credentials)
            resolved.engine.streamExamRounds(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun loadCourseSyllabus(
        session: UniSession,
        credentials: UniCredentials,
        adsceId: String
    ): CourseSyllabus {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchCourseSyllabus(resolved.user, adsceId)
        }
    }

    override suspend fun bookExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.submitExamRoundBooking(resolved.user, round)
        }
    }

    override suspend fun cancelExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.submitExamRoundCancellation(resolved.user, round)
        }
    }

    override suspend fun loadTaxes(
        session: UniSession,
        credentials: UniCredentials,
    ): Taxes {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchTaxes(resolved.user)
        }
    }

    override suspend fun openTransportSession(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportSession {
        return sdkCall {
            val parent = resolveSession(session, credentials)
            val isolatedEngine = UniBackendEngine(createDefaultBackendHttpClient(), registrationAttestationProvider)
            return try {
                val connection =
                    TransportConnection(
                        owner = session,
                        engine = isolatedEngine,
                        sessionHandle =
                            isolatedEngine.openTransportBookingSession(parent.user),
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
            return connection.engine.fetchTransportData(connection.sessionHandle)
        }
    }

    override fun observeTransportData(session: TransportSession): Flow<TransportData> = flow {
        sdkCall {
            val connection = transportSessionVault.resolve(session)
            connection.engine.streamTransportData(connection.sessionHandle).collect { emit(it) }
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
            return connection.engine.submitTransportBooking(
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
            return connection.engine.submitTransportBookingDeletion(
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
    ): StudentDetails {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchStudentDetails(resolved.user)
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
    ): List<ConnectedDevice> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchConnectedDevices(resolved.user)
        }
    }

    override suspend fun disconnectDevice(
        session: UniSession,
        credentials: UniCredentials,
        targetToken: String,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.submitDeviceDisconnection(resolved.user, targetToken)
        }
    }

    override suspend fun disconnectAllOtherDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): String {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.submitAllOtherDevicesDisconnection(resolved.user)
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
            return resolved.engine.submitAttendanceRegistration(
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
            return resolved.engine.fetchAttendanceHistory(resolved.user)
        }
    }

    override suspend fun loadUniversityNews(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityNews> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchUniversityNews(resolved.user)
        }
    }

    override fun observeUniversityNews(
        session: UniSession,
        credentials: UniCredentials,
        includeArchives: Boolean,
    ): Flow<List<UniversityNews>> = flow {
        sdkCall {
            val resolved = resolveSession(session, credentials)
            resolved.engine.streamUniversityNews(
                user = resolved.user,
                includeArchives = includeArchives,
            ).collect { emit(it) }
        }
    }

    override suspend fun loadUniversityContacts(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityContact> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchUniversityContacts(resolved.user)
        }
    }

    override suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        preferredUpdateChannel: String?,
    ): AppUpdateInfo? =
        fetchAppUpdateInfo(
            currentVersion = currentVersion,
            currentVersionCode = currentVersionCode,
            preferredUpdateChannel = preferredUpdateChannel,
        )

    override suspend fun loadSurveyFirstPage(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        tagList: String,
    ): SurveyForm {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchSurveyFirstPage(
                resolved.user,
                courseId,
                tagList,
            )
        }
    }

    override suspend fun loadSurveyCourses(
        session: UniSession,
        credentials: UniCredentials,
    ): List<SurveyCourse> {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchSurveyCourses(resolved.user)
        }
    }

    override suspend fun loadSurveyQuestions(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyForm {
        return sdkCall {
            val resolved = resolveSession(session, credentials)
            return resolved.engine.fetchSurveyQuestions(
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
            return resolved.engine.fetchSurveyCompilationStatus(resolved.user, adCod)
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
            return resolved.engine.submitSurveyAnswers(resolved.user, courseId, request)
        }
    }

}
