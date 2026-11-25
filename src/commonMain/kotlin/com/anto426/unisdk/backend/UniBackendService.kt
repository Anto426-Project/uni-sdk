package com.anto426.unisdk.backend

import com.anto426.unisdk.model.AppUpdateInfo
import com.anto426.unisdk.model.AttendanceRecord
import com.anto426.unisdk.model.Career
import com.anto426.unisdk.model.ConnectedDevice
import com.anto426.unisdk.model.CourseSyllabus
import com.anto426.unisdk.model.ExamRound
import com.anto426.unisdk.model.LoginCareerOption
import com.anto426.unisdk.model.ProfessorDashboard
import com.anto426.unisdk.model.StudentDetails
import com.anto426.unisdk.model.StudyPlan
import com.anto426.unisdk.model.SurveyCourse
import com.anto426.unisdk.model.SurveyForm
import com.anto426.unisdk.model.SurveySaveRequest
import com.anto426.unisdk.model.Taxes
import com.anto426.unisdk.model.UniversityContact
import com.anto426.unisdk.model.UniversityNews
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.SessionResumeResult
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import com.anto426.unisdk.transport.TransportService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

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
    suspend fun revokeSession(session: UniSession) {
        closeSession(session)
    }
    suspend fun revokeSessionTicket(ticket: UniSessionTicket) {}

    suspend fun loadCareer(session: UniSession, credentials: UniCredentials): Career
    fun observeCareer(session: UniSession, credentials: UniCredentials): Flow<Career> = flow {
        emit(loadCareer(session, credentials))
    }
    suspend fun loadStudyPlan(session: UniSession, credentials: UniCredentials): StudyPlan
    suspend fun loadProfessorDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): ProfessorDashboard
    fun observeProfessorDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<ProfessorDashboard> = flow {
        emit(loadProfessorDashboard(session, credentials))
    }

    suspend fun loadExamRounds(session: UniSession, credentials: UniCredentials): List<ExamRound>
    fun observeExamRounds(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<List<ExamRound>> = flow {
        emit(loadExamRounds(session, credentials))
    }
    suspend fun loadCourseSyllabus(
        session: UniSession,
        credentials: UniCredentials,
        adsceId: String,
    ): CourseSyllabus
    suspend fun bookExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String
    suspend fun cancelExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String

    suspend fun loadTaxes(session: UniSession, credentials: UniCredentials): Taxes

    suspend fun loadStudentDetails(
        session: UniSession,
        credentials: UniCredentials,
    ): StudentDetails
    suspend fun loadProfileImage(
        session: UniSession,
        credentials: UniCredentials,
        source: String,
    ): ByteArray

    suspend fun loadConnectedDevices(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ConnectedDevice>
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
    ): SurveyForm

    suspend fun loadSurveyCourses(
        session: UniSession,
        credentials: UniCredentials,
    ): List<SurveyCourse>

    suspend fun loadSurveyQuestions(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyForm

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
    fun observeUniversityNews(
        session: UniSession,
        credentials: UniCredentials,
        includeArchives: Boolean = true,
    ): Flow<List<UniversityNews>> = flow {
        emit(loadUniversityNews(session, credentials))
    }

    suspend fun loadUniversityContacts(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityContact>

    suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        preferredUpdateChannel: String? = null,
    ): AppUpdateInfo?
}
