package com.anto426.unisdk.internal.engine

import com.anto426.unisdk.UniEndpoints
import io.ktor.http.URLProtocol
import io.ktor.http.Url

internal class ResolvedEndpoints(
    val config: UniEndpoints = UniEndpoints(),
) {
    val libraryBase: String = config.libraryBase.trimEnd('/')
    val libraryLoginTimeoutMillis: Long = config.libraryLoginTimeoutMillis

    val appOrigin: String = config.appOrigin.trimEnd('/')
    val apiV1Base: String = "$appOrigin/api/v1"
    val courseCatalogueBase: String = config.courseCatalogueBase.trimEnd('/')
    val moodleBase: String = config.moodleBase.trimEnd('/')
    val newsUploadsBase: String = config.newsUploadsBase.trimEnd('/') + "/"
    val newsSiteBase: String = config.newsSiteBase.trimEnd('/') + "/"
    val teacherBadgeBase: String = config.teacherBadgeBase.trimEnd('/')
    val protocolAppVersion: String = config.protocolAppVersion

    private val appOriginHost: String? = runCatching { Url(appOrigin).host.lowercase() }.getOrNull()
    private val normalizedTrustedSuffixes: Set<String> = config.trustedDomainSuffixes
        .map { it.trim().trimStart('.').lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()
    val allowedProfileImageHosts: Set<String> = buildSet {
        config.trustedProfileImageHosts
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .forEach(::add)
        appOriginHost?.let(::add)
    }

    // Session & Attestation
    val registrationEndpoint: String = "$apiV1Base/sessione/registra"
    val registrationAttestationBase: String = "$apiV1Base/sessione/attestazione"
    val registrationChallengeEndpoint: String = "$registrationAttestationBase/challenge"
    val renewSessionEndpoint: String = "$apiV1Base/sessione/rinnovaSessione"
    val logoutEndpoint: String = "$apiV1Base/sessione/disconnetti"
    val updateDeviceInfoEndpoint: String = "$apiV1Base/sessione/aggiornaDeviceInfo"
    val updateNotificationsTokenEndpoint: String = "$apiV1Base/sessione/aggiornaTokenNotifiche"
    val connectedDevicesEndpoint: String = "$apiV1Base/sessione/dispositivi"

    // Career
    val academicRecordLinesEndpoint: String = "$apiV1Base/carriera/libretto"
    val gradeAveragesEndpoint: String = "$apiV1Base/carriera/medie"
    val taxesEndpoint: String = "$apiV1Base/carriera/tasse"
    val studyPlanMetadataEndpoint: String = "$apiV1Base/carriera/piani"
    val completeStudyPlanEndpoint: String = "$apiV1Base/carriera/pianoCompleto"
    val courseCreditRequirementsEndpoint: String = "$apiV1Base/carriera/ordinamenti"
    val courseSyllabusEndpoint: String = "$apiV1Base/carriera/syllabus"
    val courseTeachingStaffEndpoint: String = "$apiV1Base/carriera/docentiInsegnamento"
    val propaedeuticsEndpoint: String = "$apiV1Base/carriera/propedeuticita"
    val examStatisticsEndpoint: String = "$apiV1Base/carriera/statisticheEsami"
    val surveyStatusEndpoint: String = "$apiV1Base/carriera/questionari"

    // Exams
    val examRoundsEndpoint: String = "$apiV1Base/esami/appelliDisponibili"
    val bookedExamReservationsEndpoint: String = "$apiV1Base/esami/prenotazioni"
    val examReservationEndpoint: String = "$apiV1Base/esami/prenotaAppello"
    val deleteReservationEndpoint: String = "$apiV1Base/esami/cancellaPrenotazione"
    val examRoundDetailEndpoint: String = "$apiV1Base/esami/dettaglioAppello"
    val moodleCourseEndpoint: String = "$apiV1Base/esami/corsoMoodle"

    // Taxes detail & receipts
    val taxDetailEndpoint: String = "$apiV1Base/tasse/dettaglio"
    val taxReceiptEndpoint: String = "$apiV1Base/tasse/quietanza"

    // Surveys
    val surveysEndpoint: String = "$apiV1Base/questionari/elenco"
    val surveyCompilationEndpoint: String = "$apiV1Base/questionari/compilazione"

    // Transport
    val transportEndpoint: String = "$apiV1Base/trasporti/trasporti"
    val transportSubscriptionPdfEndpoint: String = "$apiV1Base/trasporti/moduloAbbonamento"

    // Content & Profile
    val newsEndpoint: String = "$apiV1Base/contenuti/news"
    val contactsEndpoint: String = "$apiV1Base/contenuti/rubrica"
    val profilePhotoIdEndpoint: String = "$apiV1Base/profilo/fototessera"
    val documentsEndpoint: String = "$apiV1Base/documenti/elenco"

    // Attendance
    val attendanceEndpoint: String = "$apiV1Base/presenze/presenzeUtente"
    val locationEndpoint: String = "$apiV1Base/presenze/getLocation"
    val registerAttendanceEndpoint: String = "$apiV1Base/presenze/registraPresenza"

    // Professor
    val teacherExamRoundsEndpoint: String = "$apiV1Base/docente/appelli"
    val teacherTeachingsEndpoint: String = "$apiV1Base/docente/insegnamenti"
    val teacherThesisEndpoint: String = "$apiV1Base/docente/tesi"
    val teacherReportsEndpoint: String = "$apiV1Base/docente/verbali"
    val teacherCoursesOfStudyEndpoint: String = "$apiV1Base/docente/corsiDiStudio"

    fun matchesTrustedDomain(host: String): Boolean {
        val normalized = host.trim().lowercase()
        if (normalized.isEmpty()) return false
        if (appOriginHost != null && normalized == appOriginHost) return true
        return normalizedTrustedSuffixes.any { suffix ->
            normalized == suffix || normalized.endsWith(".$suffix")
        }
    }

    fun isTrustedUniversityUrl(raw: String?): Boolean {
        val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return false
        val parsed = runCatching { Url(value) }.getOrNull() ?: return false
        if (parsed.protocol != URLProtocol.HTTPS && parsed.protocol != URLProtocol.HTTP) return false
        return matchesTrustedDomain(parsed.host)
    }

    fun isTrustedBackendDocumentUrl(raw: String?): Boolean {
        val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return false
        val parsed = runCatching { Url(value) }.getOrNull() ?: return false
        if (parsed.protocol != URLProtocol.HTTPS) return false
        val host = parsed.host.lowercase()
        return host == appOriginHost || matchesTrustedDomain(host)
    }
}

internal object ApiConfig {
    const val sessionProtocolHeader = "X-Session-Protocol"
    const val sessionProtocolVersion = "2"
    const val appVersionHeader = "X-App-Version"
    const val appPlatformHeader = "X-App-Platform"

    val defaultEndpoints: ResolvedEndpoints = ResolvedEndpoints()

    // Default endpoint references for internal tests and default-configured callers.
    val libraryBase: String get() = defaultEndpoints.libraryBase
    val libraryLoginTimeoutMillis: Long get() = defaultEndpoints.libraryLoginTimeoutMillis
    val appOrigin: String get() = defaultEndpoints.appOrigin
    val apiV1Base: String get() = defaultEndpoints.apiV1Base
    val courseCatalogueBase: String get() = defaultEndpoints.courseCatalogueBase
    val protocolAppVersion: String get() = defaultEndpoints.protocolAppVersion

    val registrationEndpoint: String get() = defaultEndpoints.registrationEndpoint
    val registrationChallengeEndpoint: String get() = defaultEndpoints.registrationChallengeEndpoint
    val renewSessionEndpoint: String get() = defaultEndpoints.renewSessionEndpoint
    val logoutEndpoint: String get() = defaultEndpoints.logoutEndpoint
    val updateDeviceInfoEndpoint: String get() = defaultEndpoints.updateDeviceInfoEndpoint
    val updateNotificationsTokenEndpoint: String get() = defaultEndpoints.updateNotificationsTokenEndpoint
    val connectedDevicesEndpoint: String get() = defaultEndpoints.connectedDevicesEndpoint

    val academicRecordLinesEndpoint: String get() = defaultEndpoints.academicRecordLinesEndpoint
    val gradeAveragesEndpoint: String get() = defaultEndpoints.gradeAveragesEndpoint
    val taxesEndpoint: String get() = defaultEndpoints.taxesEndpoint
    val studyPlanMetadataEndpoint: String get() = defaultEndpoints.studyPlanMetadataEndpoint
    val completeStudyPlanEndpoint: String get() = defaultEndpoints.completeStudyPlanEndpoint
    val courseCreditRequirementsEndpoint: String get() = defaultEndpoints.courseCreditRequirementsEndpoint
    val courseSyllabusEndpoint: String get() = defaultEndpoints.courseSyllabusEndpoint
    val courseTeachingStaffEndpoint: String get() = defaultEndpoints.courseTeachingStaffEndpoint
    val propaedeuticsEndpoint: String get() = defaultEndpoints.propaedeuticsEndpoint
    val examStatisticsEndpoint: String get() = defaultEndpoints.examStatisticsEndpoint
    val surveyStatusEndpoint: String get() = defaultEndpoints.surveyStatusEndpoint

    val examRoundsEndpoint: String get() = defaultEndpoints.examRoundsEndpoint
    val bookedExamReservationsEndpoint: String get() = defaultEndpoints.bookedExamReservationsEndpoint
    val examReservationEndpoint: String get() = defaultEndpoints.examReservationEndpoint
    val deleteReservationEndpoint: String get() = defaultEndpoints.deleteReservationEndpoint
    val examRoundDetailEndpoint: String get() = defaultEndpoints.examRoundDetailEndpoint
    val moodleCourseEndpoint: String get() = defaultEndpoints.moodleCourseEndpoint

    val taxDetailEndpoint: String get() = defaultEndpoints.taxDetailEndpoint
    val taxReceiptEndpoint: String get() = defaultEndpoints.taxReceiptEndpoint
    val surveysEndpoint: String get() = defaultEndpoints.surveysEndpoint
    val surveyCompilationEndpoint: String get() = defaultEndpoints.surveyCompilationEndpoint
    val transportEndpoint: String get() = defaultEndpoints.transportEndpoint
    val transportSubscriptionPdfEndpoint: String get() = defaultEndpoints.transportSubscriptionPdfEndpoint
    val newsEndpoint: String get() = defaultEndpoints.newsEndpoint
    val contactsEndpoint: String get() = defaultEndpoints.contactsEndpoint
    val profilePhotoIdEndpoint: String get() = defaultEndpoints.profilePhotoIdEndpoint
    val documentsEndpoint: String get() = defaultEndpoints.documentsEndpoint
    val attendanceEndpoint: String get() = defaultEndpoints.attendanceEndpoint
    val locationEndpoint: String get() = defaultEndpoints.locationEndpoint
    val registerAttendanceEndpoint: String get() = defaultEndpoints.registerAttendanceEndpoint
    val teacherExamRoundsEndpoint: String get() = defaultEndpoints.teacherExamRoundsEndpoint
    val teacherTeachingsEndpoint: String get() = defaultEndpoints.teacherTeachingsEndpoint
    val teacherThesisEndpoint: String get() = defaultEndpoints.teacherThesisEndpoint
    val teacherReportsEndpoint: String get() = defaultEndpoints.teacherReportsEndpoint
    val teacherCoursesOfStudyEndpoint: String get() = defaultEndpoints.teacherCoursesOfStudyEndpoint
}
