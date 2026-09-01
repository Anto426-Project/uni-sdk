package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.model.AppUpdateInfo
import com.anto426.unisdk.backend.model.AttendanceRecord
import com.anto426.unisdk.backend.model.CareerData
import com.anto426.unisdk.backend.model.ConnectedDeviceData
import com.anto426.unisdk.backend.model.CourseSyllabusData
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.StudyPlanData
import com.anto426.unisdk.backend.model.SurveyCourseData
import com.anto426.unisdk.backend.model.StudentDetailsData
import com.anto426.unisdk.backend.model.SurveyFirstPageData
import com.anto426.unisdk.backend.model.SurveySaveRequest
import com.anto426.unisdk.backend.model.TaxesData
import com.anto426.unisdk.backend.model.UniversityContact
import com.anto426.unisdk.backend.model.UniversityNews
import com.anto426.unisdk.backend.model.ProfessorDashboardData
import com.anto426.unisdk.platform.RuntimeLogFilePayload
import com.anto426.unisdk.transport.TransportService
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import com.anto426.unisdk.session.SessionResumeResult

interface UniBackendService : TransportService {
    suspend fun login(
        credentials: UniCredentials,
        selectedCareer: LoginCareerOption? = null,
    ): AuthenticationResult
    suspend fun resumeSession(
        ticket: UniSessionTicket,
        credentials: UniCredentials,
    ): SessionResumeResult
    suspend fun isSessionValid(session: UniSession, credentials: UniCredentials): Boolean
    suspend fun closeSession(session: UniSession)

    suspend fun loadCareer(session: UniSession, credentials: UniCredentials): CareerData
    suspend fun loadStudyPlan(session: UniSession, credentials: UniCredentials): StudyPlanData
    suspend fun loadProfessorDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): ProfessorDashboardData

    suspend fun loadExamRounds(session: UniSession, credentials: UniCredentials): List<ExamRoundData>
    suspend fun loadCourseSyllabus(
        session: UniSession,
        credentials: UniCredentials,
        adsceId: String,
    ): CourseSyllabusData
    suspend fun bookExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRoundData,
    ): String
    suspend fun cancelExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRoundData,
    ): String

    suspend fun loadTaxes(session: UniSession, credentials: UniCredentials): TaxesData

    suspend fun loadStudentDetails(
        session: UniSession,
        credentials: UniCredentials,
    ): StudentDetailsData
    suspend fun loadProfileImage(
        session: UniSession,
        credentials: UniCredentials,
        source: String,
    ): ByteArray

    suspend fun loadConnectedDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ConnectedDeviceData>
    suspend fun disconnectDevice(
        session: UniSession,
        credentials: UniCredentials,
        targetToken: String,
    ): String
    suspend fun disconnectAllOtherDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): String

    suspend fun loadSurveyFirstPage(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        tagList: String,
    ): SurveyFirstPageData

    suspend fun loadSurveyCourses(
        session: UniSession,
        credentials: UniCredentials,
    ): List<SurveyCourseData>

    suspend fun loadSurveyQuestions(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyFirstPageData

    suspend fun loadSurveyCompilationStatus(
        session: UniSession,
        credentials: UniCredentials,
        adCod: String,
    ): Boolean

    suspend fun saveSurvey(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): String

    suspend fun registerAttendance(
        session: UniSession,
        credentials: UniCredentials,
        qrCode: String,
        deviceLatitude: Double? = null,
        deviceLongitude: Double? = null,
        deviceAccuracyMeters: Double? = null,
    ): String

    suspend fun loadAttendanceHistory(
        session: UniSession,
        credentials: UniCredentials,
    ): List<AttendanceRecord>

    suspend fun loadUniversityNews(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityNews>

    suspend fun loadUniversityContacts(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityContact>

    suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        preferredUpdateChannel: String? = null,
    ): AppUpdateInfo?

    suspend fun submitBugReport(
        appId: String,
        appVersion: String?,
        userId: String?,
        fullName: String?,
        title: String,
        description: String,
        runtimeLogs: String? = null,
        runtimeLogFile: RuntimeLogFilePayload? = null,
    ): String
}
