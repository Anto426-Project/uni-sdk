package com.anto426.unisdk.internal.client

import com.anto426.unisdk.UniClient
import com.anto426.unisdk.UniClientConfig
import com.anto426.unisdk.api.AuthApi
import com.anto426.unisdk.api.CareerApi
import com.anto426.unisdk.api.ContentApi
import com.anto426.unisdk.api.DocumentsApi
import com.anto426.unisdk.api.ExamsApi
import com.anto426.unisdk.api.LibraryApi
import com.anto426.unisdk.api.ProfessorApi
import com.anto426.unisdk.api.ProfileApi
import com.anto426.unisdk.api.SurveysApi
import com.anto426.unisdk.api.TaxesApi
import com.anto426.unisdk.api.TransportApi
import com.anto426.unisdk.errors.sdkCall
import com.anto426.unisdk.internal.academic.fetchCareer
import com.anto426.unisdk.internal.academic.fetchCourseSyllabus
import com.anto426.unisdk.internal.academic.fetchExamRounds
import com.anto426.unisdk.internal.academic.fetchExamStatistics
import com.anto426.unisdk.internal.academic.fetchMoodleCourses
import com.anto426.unisdk.internal.academic.fetchStudyPlan
import com.anto426.unisdk.internal.academic.fetchTaxDetail
import com.anto426.unisdk.internal.academic.fetchTaxReceiptUrl
import com.anto426.unisdk.internal.academic.fetchTaxes
import com.anto426.unisdk.internal.academic.streamCareer
import com.anto426.unisdk.internal.academic.streamExamRounds
import com.anto426.unisdk.internal.academic.submitExamRoundBooking
import com.anto426.unisdk.internal.academic.submitExamRoundCancellation
import com.anto426.unisdk.internal.content.fetchAttendanceHistory
import com.anto426.unisdk.internal.content.fetchUniversityContacts
import com.anto426.unisdk.internal.content.fetchUniversityNews
import com.anto426.unisdk.internal.content.searchUniversityDocuments
import com.anto426.unisdk.internal.content.streamUniversityNews
import com.anto426.unisdk.internal.content.submitAttendanceRegistration
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.library.SebinaLibraryClient
import com.anto426.unisdk.internal.library.createLibraryHttpClient
import com.anto426.unisdk.internal.network.createDefaultBackendHttpClient
import com.anto426.unisdk.internal.professor.fetchProfessorDashboard
import com.anto426.unisdk.internal.professor.streamProfessorDashboard
import com.anto426.unisdk.internal.profile.fetchConnectedDevices
import com.anto426.unisdk.internal.profile.fetchStudentDetails
import com.anto426.unisdk.internal.profile.loadProfileImageBySource
import com.anto426.unisdk.internal.profile.performSelfSessionDisconnect
import com.anto426.unisdk.internal.profile.submitAllOtherDevicesDisconnection
import com.anto426.unisdk.internal.profile.submitDeviceDisconnection
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.LoginOutcome
import com.anto426.unisdk.internal.session.UniSessionTicketCodec
import com.anto426.unisdk.internal.session.performLogin
import com.anto426.unisdk.internal.session.validateSession
import com.anto426.unisdk.internal.survey.fetchSurveyCompilationStatus
import com.anto426.unisdk.internal.survey.fetchSurveyCourses
import com.anto426.unisdk.internal.survey.fetchSurveyFirstPage
import com.anto426.unisdk.internal.survey.fetchSurveyQuestions
import com.anto426.unisdk.internal.survey.submitSurveyAnswers
import com.anto426.unisdk.internal.transport.cancelTransportApplicationV1
import com.anto426.unisdk.internal.transport.fetchTransportCalendarV1
import com.anto426.unisdk.internal.transport.fetchTransportDataV1
import com.anto426.unisdk.internal.transport.fetchTransportNotificationsV1
import com.anto426.unisdk.internal.transport.fetchTransportRequirementsV1
import com.anto426.unisdk.internal.transport.fetchTransportSubscriptionPdfUrlV1
import com.anto426.unisdk.internal.transport.requestTransportSubscriptionV1
import com.anto426.unisdk.internal.transport.saveTransportNotificationPreferencesV1
import com.anto426.unisdk.internal.transport.setTransportSeatAlertV1
import com.anto426.unisdk.internal.transport.streamTransportDataV1
import com.anto426.unisdk.internal.transport.submitTransportApplicationV1
import com.anto426.unisdk.internal.transport.submitTransportBookingDeletionV1
import com.anto426.unisdk.internal.transport.submitTransportBookingV1
import com.anto426.unisdk.internal.transport.submitTransportTripsBookingV1
import com.anto426.unisdk.model.AttendanceRecord
import com.anto426.unisdk.model.Career
import com.anto426.unisdk.model.ConnectedDevice
import com.anto426.unisdk.model.CourseSyllabus
import com.anto426.unisdk.model.ExamRound
import com.anto426.unisdk.model.ExamStatisticRecord
import com.anto426.unisdk.model.LoginCareerOption
import com.anto426.unisdk.model.MoodleCourseLookup
import com.anto426.unisdk.model.ProfessorDashboard
import com.anto426.unisdk.model.StudentDetails
import com.anto426.unisdk.model.StudyPlan
import com.anto426.unisdk.model.SurveyCourse
import com.anto426.unisdk.model.SurveyForm
import com.anto426.unisdk.model.SurveySaveRequest
import com.anto426.unisdk.model.TaxDetail
import com.anto426.unisdk.model.Taxes
import com.anto426.unisdk.model.TransportActionResult
import com.anto426.unisdk.model.TransportApplicationSubmission
import com.anto426.unisdk.model.TransportBookingRequest
import com.anto426.unisdk.model.TransportCalendar
import com.anto426.unisdk.model.TransportData
import com.anto426.unisdk.model.TransportDirection
import com.anto426.unisdk.model.TransportNotificationPreferences
import com.anto426.unisdk.model.TransportNotificationsState
import com.anto426.unisdk.model.TransportRequirements
import com.anto426.unisdk.model.TransportSeatAlert
import com.anto426.unisdk.model.TransportSubscriptionRecord
import com.anto426.unisdk.model.TransportTripBookingOutcome
import com.anto426.unisdk.model.TransportTripSelection
import com.anto426.unisdk.model.UniversityContact
import com.anto426.unisdk.model.UniversityDocumentPage
import com.anto426.unisdk.model.UniversityDocumentSort
import com.anto426.unisdk.model.UniversityNews
import kotlinx.datetime.LocalDate
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.SessionResumeResult
import com.anto426.unisdk.session.UniCareerProfile
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import com.anto426.unisdk.session.UniUserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

internal class DefaultUniClient(
    config: UniClientConfig,
) : UniClient {
    private val ownsHttpClient: Boolean = config.httpClient == null
    private val engine: UniBackendEngine = UniBackendEngine(
        client = config.httpClient ?: createDefaultBackendHttpClient(),
        registrationAttestationProvider = config.attestationProvider,
        onSessionTicketUpdated = config.onSessionTicketUpdated,
        clientInfo = config.clientInfo,
        pushTokenProvider = config.pushTokenProvider,
        endpointsConfig = config.endpoints,
        debugLogging = config.debugLogging,
    )
    private val libraryClient: SebinaLibraryClient = SebinaLibraryClient(
        clientFactory = config.libraryHttpClientFactory ?: ::createLibraryHttpClient,
        libraryBase = config.endpoints.libraryBase,
        loginTimeoutMillis = config.endpoints.libraryLoginTimeoutMillis,
    )

    override val auth: AuthApi = AuthApiImpl(engine, ownsHttpClient)
    override val career: CareerApi = CareerApiImpl(engine)
    override val exams: ExamsApi = ExamsApiImpl(engine)
    override val taxes: TaxesApi = TaxesApiImpl(engine)
    override val surveys: SurveysApi = SurveysApiImpl(engine)
    override val profile: ProfileApi = ProfileApiImpl(engine)
    override val content: ContentApi = ContentApiImpl(engine)
    override val documents: DocumentsApi = DocumentsApiImpl(engine)
    override val professor: ProfessorApi = ProfessorApiImpl(engine)
    override val transport: TransportApi = TransportApiImpl(engine)
    override val library: LibraryApi = libraryClient

    override suspend fun close() {
        sdkCall {
            try {
                engine.closeAndInvalidateAllSessions()
            } finally {
                try {
                    libraryClient.close()
                } finally {
                    if (ownsHttpClient) {
                        engine.client.close()
                    }
                }
            }
        }
    }
}

private class AuthApiImpl(
    private val engine: UniBackendEngine,
    private val createPerSessionClient: Boolean,
) : AuthApi {
    private fun createSessionEngine(): UniBackendEngine =
        if (createPerSessionClient) {
            UniBackendEngine(
                client = createDefaultBackendHttpClient(),
                registrationAttestationProvider = engine.registrationAttestationProvider,
                ownsClient = true,
                clientInfo = engine.clientInfo,
                pushTokenProvider = engine.pushTokenProvider,
                endpointsConfig = engine.endpoints.config,
                debugLogging = engine.debugLogging,
            )
        } else {
            UniBackendEngine(
                client = engine.client,
                registrationAttestationProvider = engine.registrationAttestationProvider,
                ownsClient = false,
                clientInfo = engine.clientInfo,
                pushTokenProvider = engine.pushTokenProvider,
                endpointsConfig = engine.endpoints.config,
                debugLogging = engine.debugLogging,
            )
        }

    override suspend fun login(
        credentials: UniCredentials,
        selectedCareer: LoginCareerOption?,
    ): AuthenticationResult = sdkCall {
        engine.ensureVaultOpen()
        val sessionEngine = createSessionEngine()
        try {
            when (
                val outcome = sessionEngine.performLogin(
                    username = credentials.username,
                    password = credentials.password,
                    selectedCareer = selectedCareer,
                )
            ) {
                is LoginOutcome.CareerSelectionRequired -> {
                    sessionEngine.closeOwnedClient()
                    AuthenticationResult.CareerSelectionRequired(outcome.careers)
                }

                is LoginOutcome.Authenticated -> {
                    val storedUser = outcome.user.copy(username = null, password = null)
                    val session = engine.registerSession(storedUser, sessionEngine)
                    AuthenticationResult.Authenticated(
                        session = session,
                        ticket = UniSessionTicketCodec.encode(storedUser),
                        profile = storedUser.toPublicProfile(),
                    )
                }
            }
        } catch (error: Throwable) {
            sessionEngine.closeOwnedClient()
            throw error
        }
    }

    override suspend fun resumeSession(
        ticket: UniSessionTicket,
        credentials: UniCredentials,
    ): SessionResumeResult = sdkCall {
        engine.ensureVaultOpen()
        val storedUser = UniSessionTicketCodec.decode(ticket)
        val sessionEngine = createSessionEngine()
        val callUser = storedUser.copy(
            username = credentials.username,
            password = credentials.password,
        )
        try {
            if (!sessionEngine.validateSession(callUser)) {
                sessionEngine.closeOwnedClient()
                SessionResumeResult.ReauthenticationRequired
            } else {
                val refreshedToken = sessionEngine.activeTokenOverride
                val finalUser = if (!refreshedToken.isNullOrBlank() && refreshedToken != storedUser.token) {
                    val refreshedVerifiedAt = sessionEngine.tokenVerifiedAtOverride
                        ?: storedUser.tokenVerifiedAtEpochMillis
                    val refreshedTtl = sessionEngine.tokenTtlOverride ?: storedUser.tokenTtlSeconds
                    val refreshedCareers = storedUser.careers.map { career ->
                        if (career.key == storedUser.resolvedActiveCareerKey) {
                            career.copy(
                                token = refreshedToken,
                                tokenVerifiedAtEpochMillis = refreshedVerifiedAt,
                                tokenTtlSeconds = refreshedTtl,
                            )
                        } else {
                            career
                        }
                    }
                    storedUser.copy(
                        token = refreshedToken,
                        tokenVerifiedAtEpochMillis = refreshedVerifiedAt,
                        tokenTtlSeconds = refreshedTtl,
                        careers = refreshedCareers,
                    )
                } else {
                    storedUser
                }
                val session = engine.registerSession(finalUser, sessionEngine)
                SessionResumeResult.Resumed(
                    session = session,
                    ticket = UniSessionTicketCodec.encode(finalUser),
                    profile = finalUser.toPublicProfile(),
                )
            }
        } catch (error: Throwable) {
            sessionEngine.closeOwnedClient()
            throw error
        }
    }

    override suspend fun isSessionValid(
        session: UniSession,
        credentials: UniCredentials,
    ): Boolean = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.validateSession(resolved.user)
    }

    override suspend fun exportTicket(session: UniSession): UniSessionTicket = sdkCall {
        UniSessionTicketCodec.encode(engine.sessionProfile(session))
    }

    override suspend fun closeSession(session: UniSession) = sdkCall {
        engine.invalidateSession(session).engine.closeOwnedClient()
    }

    override suspend fun revokeSession(session: UniSession) = sdkCall {
        val record = engine.invalidateSession(session)
        try {
            val token = (record.engine.activeTokenOverride ?: record.user.token)?.trim()?.takeIf { it.isNotBlank() }
            if (token != null) {
                record.engine.performSelfSessionDisconnect(token)
            }
        } finally {
            record.engine.closeOwnedClient()
        }
    }

    override suspend fun revokeSessionTicket(ticket: UniSessionTicket) = sdkCall {
        val storedUser = UniSessionTicketCodec.decode(ticket)
        val token = storedUser.token?.trim()?.takeIf { it.isNotBlank() } ?: return@sdkCall
        engine.performSelfSessionDisconnect(token)
    }
}

private class CareerApiImpl(private val engine: UniBackendEngine) : CareerApi {
    override suspend fun loadCareer(session: UniSession, credentials: UniCredentials): Career = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchCareer(resolved.user)
    }

    override fun observeCareer(session: UniSession, credentials: UniCredentials): Flow<Career> = flow {
        sdkCall {
            val resolved = engine.resolveSession(session, credentials)
            resolved.engine.streamCareer(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun loadStudyPlan(session: UniSession, credentials: UniCredentials): StudyPlan = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchStudyPlan(resolved.user)
    }

    override suspend fun loadCourseSyllabus(
        session: UniSession,
        credentials: UniCredentials,
        adsceId: String,
    ): CourseSyllabus = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchCourseSyllabus(resolved.user, adsceId)
    }

    override suspend fun loadExamStatistics(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ExamStatisticRecord> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchExamStatistics(resolved.user)
    }

    override suspend fun findMoodleCourses(
        session: UniSession,
        credentials: UniCredentials,
        courseCode: String,
        academicYear: Int?,
        unitCode: String?,
    ): MoodleCourseLookup = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchMoodleCourses(
            user = resolved.user,
            courseCode = courseCode,
            academicYear = academicYear,
            unitCode = unitCode,
        )
    }
}

private class ExamsApiImpl(private val engine: UniBackendEngine) : ExamsApi {
    override suspend fun loadExamRounds(session: UniSession, credentials: UniCredentials): List<ExamRound> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchExamRounds(resolved.user)
    }

    override fun observeExamRounds(session: UniSession, credentials: UniCredentials): Flow<List<ExamRound>> = flow {
        sdkCall {
            val resolved = engine.resolveSession(session, credentials)
            resolved.engine.streamExamRounds(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun bookExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitExamRoundBooking(resolved.user, round)
    }

    override suspend fun cancelExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitExamRoundCancellation(resolved.user, round)
    }
}

private class TaxesApiImpl(private val engine: UniBackendEngine) : TaxesApi {
    override suspend fun loadTaxes(session: UniSession, credentials: UniCredentials): Taxes = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTaxes(resolved.user)
    }

    override suspend fun loadTaxDetail(
        session: UniSession,
        credentials: UniCredentials,
        invoiceId: String,
    ): TaxDetail = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTaxDetail(resolved.user, invoiceId)
    }

    override suspend fun loadTaxReceiptUrl(
        session: UniSession,
        credentials: UniCredentials,
        invoiceId: String,
        language: String,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTaxReceiptUrl(resolved.user, invoiceId, language)
    }
}

private class DocumentsApiImpl(private val engine: UniBackendEngine) : DocumentsApi {
    override suspend fun search(
        session: UniSession,
        credentials: UniCredentials,
        query: String,
        offset: Int,
        limit: Int,
        sort: UniversityDocumentSort,
    ): UniversityDocumentPage = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.searchUniversityDocuments(
            user = resolved.user,
            query = query,
            offset = offset,
            limit = limit,
            sort = sort,
        )
    }
}

private class SurveysApiImpl(private val engine: UniBackendEngine) : SurveysApi {
    override suspend fun loadCourses(session: UniSession, credentials: UniCredentials): List<SurveyCourse> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchSurveyCourses(resolved.user)
    }

    override suspend fun loadFirstPage(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        tagList: String,
    ): SurveyForm = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchSurveyFirstPage(resolved.user, courseId, tagList)
    }

    override suspend fun loadQuestions(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyForm = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchSurveyQuestions(resolved.user, courseId, request)
    }

    override suspend fun loadCompilationStatus(
        session: UniSession,
        credentials: UniCredentials,
        adCod: String,
    ): Boolean = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchSurveyCompilationStatus(resolved.user, adCod)
    }

    override suspend fun submit(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitSurveyAnswers(resolved.user, courseId, request)
    }
}

private class ProfileApiImpl(private val engine: UniBackendEngine) : ProfileApi {
    override suspend fun loadStudentDetails(session: UniSession, credentials: UniCredentials): StudentDetails = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchStudentDetails(resolved.user)
    }

    override suspend fun loadProfileImage(
        session: UniSession,
        credentials: UniCredentials,
        source: String,
    ): ByteArray = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.loadProfileImageBySource(source)
    }

    override suspend fun loadConnectedDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ConnectedDevice> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchConnectedDevices(resolved.user)
    }

    override suspend fun disconnectDevice(
        session: UniSession,
        credentials: UniCredentials,
        deviceId: String,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitDeviceDisconnection(resolved.user, deviceId)
    }

    override suspend fun disconnectAllOtherDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitAllOtherDevicesDisconnection(resolved.user)
    }
}

private class ContentApiImpl(private val engine: UniBackendEngine) : ContentApi {
    override suspend fun loadNews(session: UniSession, credentials: UniCredentials): List<UniversityNews> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchUniversityNews(resolved.user)
    }

    override fun observeNews(session: UniSession, credentials: UniCredentials): Flow<List<UniversityNews>> = flow {
        sdkCall {
            val resolved = engine.resolveSession(session, credentials)
            resolved.engine.streamUniversityNews(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun loadContacts(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityContact> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchUniversityContacts(resolved.user)
    }

    override suspend fun loadAttendanceHistory(
        session: UniSession,
        credentials: UniCredentials,
    ): List<AttendanceRecord> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchAttendanceHistory(resolved.user)
    }

    override suspend fun registerAttendance(
        session: UniSession,
        credentials: UniCredentials,
        qrCode: String,
        deviceLatitude: Double?,
        deviceLongitude: Double?,
        deviceAccuracyMeters: Double?,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitAttendanceRegistration(
            user = resolved.user,
            qrCode = qrCode,
            deviceLatitude = deviceLatitude,
            deviceLongitude = deviceLongitude,
            deviceAccuracyMeters = deviceAccuracyMeters,
        )
    }
}

private class ProfessorApiImpl(private val engine: UniBackendEngine) : ProfessorApi {
    override suspend fun loadDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): ProfessorDashboard = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchProfessorDashboard(resolved.user)
    }

    override fun observeDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<ProfessorDashboard> = flow {
        sdkCall {
            val resolved = engine.resolveSession(session, credentials)
            resolved.engine.streamProfessorDashboard(resolved.user).collect { emit(it) }
        }
    }
}

private class TransportApiImpl(private val engine: UniBackendEngine) : TransportApi {
    override suspend fun loadData(session: UniSession, credentials: UniCredentials): TransportData = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTransportDataV1(resolved.user)
    }

    override fun observeData(session: UniSession, credentials: UniCredentials): Flow<TransportData> = flow {
        sdkCall {
            val resolved = engine.resolveSession(session, credentials)
            resolved.engine.streamTransportDataV1(resolved.user).collect { emit(it) }
        }
    }

    override suspend fun book(
        session: UniSession,
        credentials: UniCredentials,
        request: TransportBookingRequest,
    ): TransportActionResult = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitTransportBookingV1(resolved.user, request)
    }

    override suspend fun bookTrips(
        session: UniSession,
        credentials: UniCredentials,
        routeCode: String,
        trips: List<TransportTripSelection>,
    ): List<TransportTripBookingOutcome> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitTransportTripsBookingV1(resolved.user, routeCode, trips)
    }

    override suspend fun cancelBooking(
        session: UniSession,
        credentials: UniCredentials,
        bookingId: String,
    ): TransportActionResult = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitTransportBookingDeletionV1(resolved.user, bookingId)
    }

    override suspend fun loadCalendar(
        session: UniSession,
        credentials: UniCredentials,
        routeCode: String,
    ): TransportCalendar = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTransportCalendarV1(resolved.user, routeCode)
    }

    override suspend fun requestSubscription(
        session: UniSession,
        credentials: UniCredentials,
        routeId: String,
    ): TransportSubscriptionRecord = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.requestTransportSubscriptionV1(resolved.user, routeId)
    }

    override suspend fun loadSubscriptionPdfUrl(
        session: UniSession,
        credentials: UniCredentials,
        subscriptionId: String,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTransportSubscriptionPdfUrlV1(resolved.user, subscriptionId)
    }

    override suspend fun loadRequirements(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportRequirements = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTransportRequirementsV1(resolved.user)
    }

    override suspend fun submitApplication(
        session: UniSession,
        credentials: UniCredentials,
        submission: TransportApplicationSubmission,
    ): String = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.submitTransportApplicationV1(resolved.user, submission)
    }

    override suspend fun cancelApplication(
        session: UniSession,
        credentials: UniCredentials,
        applicationNumber: String,
    ) = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.cancelTransportApplicationV1(resolved.user, applicationNumber)
    }

    override suspend fun loadNotifications(
        session: UniSession,
        credentials: UniCredentials,
    ): TransportNotificationsState = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.fetchTransportNotificationsV1(resolved.user)
    }

    override suspend fun saveNotificationPreferences(
        session: UniSession,
        credentials: UniCredentials,
        preferences: TransportNotificationPreferences,
    ): TransportNotificationPreferences = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.saveTransportNotificationPreferencesV1(resolved.user, preferences)
    }

    override suspend fun setSeatAlert(
        session: UniSession,
        credentials: UniCredentials,
        routeCode: String,
        date: LocalDate,
        direction: TransportDirection,
        active: Boolean,
    ): List<TransportSeatAlert> = sdkCall {
        val resolved = engine.resolveSession(session, credentials)
        resolved.engine.setTransportSeatAlertV1(resolved.user, routeCode, date, direction, active)
    }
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
        profiles = careers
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
