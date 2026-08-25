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
import com.anto426.uniapp.platform.RuntimeLogFilePayload

interface UniBackendService :
    TransportDataBackendService,
    TransportBookingBackendService {
    suspend fun login(
        username: String,
        password: String,
        selectedCareer: LoginCareerOption? = null,
    ): LoginOutcome
    suspend fun isSessionValid(user: BackendUser): Boolean

    fun loadHome(user: BackendUser): HomeData

    suspend fun loadCareer(user: BackendUser): CareerData

    suspend fun loadExamRounds(user: BackendUser): List<ExamRoundData>
    suspend fun loadCourseSyllabus(user: BackendUser, adsceId: String): CourseSyllabusData
    suspend fun bookExamRound(user: BackendUser, round: ExamRoundData): String
    suspend fun cancelExamRound(user: BackendUser, round: ExamRoundData): String

    suspend fun loadTaxes(user: BackendUser): TaxesData

    suspend fun loadStudentDetails(user: BackendUser): StudentDetailsData

    suspend fun loadConnectedDevices(user: BackendUser): List<ConnectedDeviceData>
    suspend fun disconnectDevice(user: BackendUser, targetToken: String): String
    suspend fun disconnectAllOtherDevices(user: BackendUser): String

    fun loadSettings(user: BackendUser): SettingsData

    fun saveSettings(user: BackendUser, settings: SettingsData)

    suspend fun loadFeature(user: BackendUser, route: AppRoute): FeatureData
    suspend fun loadProfessorFeature(user: BackendUser, route: AppRoute): ProfessorFeatureData

    suspend fun loadSurveyFirstPage(
        user: BackendUser,
        courseId: String,
        tagList: String,
    ): SurveyFirstPageData

    suspend fun loadSurveyQuestions(
        user: BackendUser,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyFirstPageData

    suspend fun loadSurveyCompilationStatus(user: BackendUser, adCod: String): Boolean

    suspend fun saveSurvey(
        user: BackendUser,
        courseId: String,
        request: SurveySaveRequest,
    ): String

    suspend fun registerAttendance(
        user: BackendUser,
        qrCode: String,
        deviceLatitude: Double? = null,
        deviceLongitude: Double? = null,
        deviceAccuracyMeters: Double? = null,
    ): String

    suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        deviceUid: String,
        userId: String? = null,
        preferredUpdateChannel: String? = null,
    ): AppUpdateInfo?

    suspend fun submitBetaEnrollment(
        appId: String,
        firstName: String,
        lastName: String,
    ): String

    suspend fun loadBetaAuthorizationStatus(appId: String): BetaAuthorizationStatus?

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
