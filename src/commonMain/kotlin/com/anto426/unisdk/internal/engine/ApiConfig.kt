package com.anto426.unisdk.internal.engine

internal object ApiConfig {
    // Library / Sebina CAS origin. Credentials and cookies stay within this HTTPS origin.
    const val libraryBase = "https://opac.regione.molise.it"
    // The library CAS backend can take over a minute to validate university credentials.
    const val libraryLoginTimeoutMillis = 90_000L

    // UniMol 4.0.0 API v1 Base & Wire Protocol v2 Headers
    const val appOrigin = "https://app.unimol.it"
    const val apiV1Base = "$appOrigin/api/v1"
    const val courseCatalogueBase = "https://unimol.coursecatalogue.cineca.it"

    const val sessionProtocolHeader = "X-Session-Protocol"
    const val sessionProtocolVersion = "2"
    const val appVersionHeader = "X-App-Version"
    const val appPlatformHeader = "X-App-Platform"
    const val protocolAppVersion = "4.0.0"

    // Session & Attestation
    const val registrationEndpoint = "$apiV1Base/sessione/registra"
    const val registrationAttestationBase = "$apiV1Base/sessione/attestazione"
    const val registrationChallengeEndpoint = "$registrationAttestationBase/challenge"
    const val renewSessionEndpoint = "$apiV1Base/sessione/rinnovaSessione"
    const val logoutEndpoint = "$apiV1Base/sessione/disconnetti"
    const val deleteDataEndpoint = "$apiV1Base/sessione/cancellaDati"
    const val updateDeviceInfoEndpoint = "$apiV1Base/sessione/aggiornaDeviceInfo"
    const val updateNotificationsTokenEndpoint = "$apiV1Base/sessione/aggiornaTokenNotifiche"
    const val personalTopicsEndpoint = "$apiV1Base/sessione/topicNotifiche"
    const val connectedDevicesEndpoint = "$apiV1Base/sessione/dispositivi"

    // Career
    const val academicRecordLinesEndpoint = "$apiV1Base/carriera/libretto"
    const val gradeAveragesEndpoint = "$apiV1Base/carriera/medie"
    const val taxesEndpoint = "$apiV1Base/carriera/tasse"
    const val studyPlanMetadataEndpoint = "$apiV1Base/carriera/piani"
    const val completeStudyPlanEndpoint = "$apiV1Base/carriera/pianoCompleto"
    const val courseCreditRequirementsEndpoint = "$apiV1Base/carriera/ordinamenti"
    const val courseSyllabusEndpoint = "$apiV1Base/carriera/syllabus"
    const val courseTeachingStaffEndpoint = "$apiV1Base/carriera/docentiInsegnamento"
    const val propaedeuticsEndpoint = "$apiV1Base/carriera/propedeuticita"
    const val examStatisticsEndpoint = "$apiV1Base/carriera/statisticheEsami"
    const val surveyStatusEndpoint = "$apiV1Base/carriera/questionari"

    // Exams
    const val examRoundsEndpoint = "$apiV1Base/esami/appelliDisponibili"
    const val bookedExamReservationsEndpoint = "$apiV1Base/esami/prenotazioni"
    const val examReservationEndpoint = "$apiV1Base/esami/prenotaAppello"
    const val deleteReservationEndpoint = "$apiV1Base/esami/cancellaPrenotazione"
    const val examRoundDetailEndpoint = "$apiV1Base/esami/dettaglioAppello"
    const val cdsExamRoundsEndpoint = "$apiV1Base/esami/appelliCds"
    const val examRoundStudentsPdfEndpoint = "$apiV1Base/esami/listaIscrittiPdf"
    const val currentYearEndpoint = "$apiV1Base/esami/annoCorrente"
    const val infoCourseEndpoint = "$apiV1Base/esami/getInfoCorso"

    // Taxes detail & receipts
    const val taxDetailEndpoint = "$apiV1Base/tasse/dettaglio"
    const val taxReceiptEndpoint = "$apiV1Base/tasse/quietanza"

    // Surveys (native UniMol 4.0.0)
    const val surveysEndpoint = "$apiV1Base/questionari/elenco"
    const val surveyCompilationEndpoint = "$apiV1Base/questionari/compilazione"

    // Transport (native UniMol 4.0.0)
    const val transportEndpoint = "$apiV1Base/trasporti/trasporti"
    const val transportSubscriptionPdfEndpoint = "$apiV1Base/trasporti/moduloAbbonamento"

    // Content & Profile
    const val newsEndpoint = "$apiV1Base/contenuti/news"
    const val contactsEndpoint = "$apiV1Base/contenuti/rubrica"
    const val profilePhotoIdEndpoint = "$apiV1Base/profilo/fototessera"
    const val customProfilePhotoEndpoint = "$apiV1Base/app/fotoProfilo"

    // Attendance
    const val attendanceEndpoint = "$apiV1Base/presenze/presenzeUtente"
    const val locationEndpoint = "$apiV1Base/presenze/getLocation"
    const val registerAttendanceEndpoint = "$apiV1Base/presenze/registraPresenza"
    const val lessonsWithStudentsEndpoint = "$apiV1Base/presenze/lezioniConPresenti"

    // Professor
    const val teacherExamRoundsEndpoint = "$apiV1Base/docente/appelli"
    const val teacherArchiveExamRoundsEndpoint = "$apiV1Base/docente/archivioAppelli"
    const val teacherTeachingsEndpoint = "$apiV1Base/docente/insegnamenti"
    const val teacherThesisEndpoint = "$apiV1Base/docente/tesi"
    const val teacherReportsEndpoint = "$apiV1Base/docente/verbali"
    const val teacherCoursesOfStudyEndpoint = "$apiV1Base/docente/corsiDiStudio"

    // App Metadata & Features
    const val preferencesEndpoint = "$apiV1Base/app/preferenze"
    const val featuresEndpoint = "$apiV1Base/app/features"
    const val versionStatusEndpoint = "$apiV1Base/app/versione"
    const val lastVersionEndpoint = "$apiV1Base/app/ultimaVersione"
    const val legalDocumentsEndpoint = "$apiV1Base/app/documentiLegali"
    const val noticeBoardEndpoint = "$apiV1Base/app/bacheca"
    const val documentsEndpoint = "$apiV1Base/documenti/elenco"
    const val reminderEndpoint = "$apiV1Base/notifiche/promemoria"

    // GitHub & Credits
    const val githubApiBase = "https://api.github.com"
    const val creditsCreatorUsername = com.anto426.unisdk.platform.ProjectInfo.authorLogin
    const val appUpdateManifestEndpoint =
        "https://raw.githubusercontent.com/Anto426-Project/UniappUpstream/refs/heads/main/update.json"
}
