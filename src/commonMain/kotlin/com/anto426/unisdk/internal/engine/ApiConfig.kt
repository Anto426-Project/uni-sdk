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

internal object ApiConfig {
    // Library / Sebina CAS origin. Credentials and cookies stay within this HTTPS origin.
    const val libraryBase = "https://opac.regione.molise.it"
    // The library CAS backend can take over a minute to validate university credentials.
    const val libraryLoginTimeoutMillis = 90_000L

    // App Base URLs
    const val appBase = "https://app.unimol.it/3_0/api"
    const val imagesBaseUrl = "https://app.unimol.it/3_0/img/"
    const val examReservationEndpoint = "https://app.unimol.it/3_0/rest-api/prenotaAppello.php"

    // Cineca Base URLs
    const val cinecaBase = "https://unimol.esse3.cineca.it/e3rest/api"
    const val courseCatalogueBase = "https://unimol.coursecatalogue.cineca.it"
    const val taxesEndpoint = "$cinecaBase/tasse-service-v1/lista-fatture"
    const val gradeAveragesEndpoint = "$cinecaBase/libretto-service-v2/libretti/{matId}/medie"
    const val academicRecordLinesEndpoint = "$cinecaBase/libretto-service-v2/libretti/{matId}/righe"
    const val courseSyllabusEndpoint =
        "$cinecaBase/libretto-service-v2/libretti/{matId}/righe/{adsceId}/syllabus/AD"
    const val examRoundsEndpoint = "$cinecaBase/libretto-service-v2/libretti/{matId}/appelli"
    const val bookedExamReservationsEndpoint = "$cinecaBase/calesa-service-v1/prenotazioni/{matId}"
    const val bookedExamDetailsEndpoint =
        "$cinecaBase/calesa-service-v1/appelli/{cdsId}/{adId}/{appId}"
    const val studyPlanMetadataEndpoint = "$cinecaBase/piani-service-v1/piani/{stuId}"
    const val completeStudyPlanEndpoint = "$cinecaBase/piani-service-v1/piani/{stuId}/{pianoId}"
    const val courseCreditRequirementsEndpoint = "$cinecaBase/struttura-service-v1/corsi/{cdsId}/ordinamenti"
    const val studentBadgeEndpoint = "$cinecaBase/badge-service-v1/badges"
    const val offersEndpoint = "$cinecaBase/offerta-service-v1/offerte"
    const val courseTeachingStaffEndpoint =
        "$cinecaBase/offerta-service-v1/offerte/{aaOffId}/{cdsOffId}/docentiPerUD"
    const val surveyStatusEndpoint =
        "$cinecaBase/questionari-service-v1/questionari/libretto/{matId}"

    // Sync Proxy Base URLs
    const val syncProxyBase = "https://sync.faufas.it/api/v1"
    const val surveyListProxyEndpoint = "$syncProxyBase/surveys"
    const val surveyFirstPageProxyEndpoint = "$syncProxyBase/surveys/{courseId}"
    const val surveyCompilationStatusProxyEndpoint = "$syncProxyBase/surveys/status/"
    const val surveySaveProxyEndpoint = "$syncProxyBase/surveys/save/{courseId}"
    const val notificationTokenProxyEndpoint = "$syncProxyBase/notificationToken"

    // Transport URLs
    const val transportBase = "https://trasporti.unimol.it"
    const val transportHomeEndpoint = "$transportBase/"
    const val transportPortalHomeEndpoint = "$transportBase/home.php"
    const val transportLoginEndpoint = "$transportBase/login.php"
    const val transportBookingsEndpoint = "$transportBase/table/aj_prenotazioni.php"
    const val transportTempCreateBookingEndpoint =
        "$transportBase/table/aj_tmp_crea_prenotazioni.php"
    const val transportBookingsPageEndpoint = "$transportBase/prenotazioni.php"
    const val transportTicketEndpoint = "$transportBase/vis_prenot.php"
    const val transportCreateBookingEndpoint = "$transportBase/crea_prenotazioni.php"
    const val transportFinalizeBookingEndpoint = "$transportBase/prenota.php"
    const val transportCancelBookingEndpoint = "$transportBase/cancella.php"
    const val transportDeleteBookingEndpoint = "$transportBase/elimina_prenotazione.php"
    const val transportDeleteBookingsEndpoint = "$transportBase/elimina_prenotazioni.php"
    const val transportRequestsEndpoint = "$transportBase/richieste.php"

    // App Endpoints
    const val syncServiceEndpoint = "$appBase/sincronizza.php"
    const val registrationEndpoint = "$appBase/registra.php"
    const val registrationChallengeEndpoint = "$appBase/attestation/challenge.php"
    const val loginCheckEndpoint = "$appBase/loginCheck.php"
    const val updateDeviceInfoEndpoint = "$appBase/aggiornaDeviceInfo.php"
    const val updateNotificationsTokenEndpoint = "$appBase/aggiornaTokenNotifiche.php"
    const val notificationManagerEndpoint = "$appBase/gestioneNotifica.php"
    const val notificationTestEndpoint = "$appBase/testNotifica.php"
    const val logoutInfoEndpoint = "$appBase/disconnetti.php"
    const val infoCourseEndpoint = "$appBase/getInfoCorso.php"
    const val reminderEndpoint = "$appBase/promemoria.php"
    const val examRoundDetailEndpoint = "$appBase/dettaglioAppello.php"
    const val sessionEndpoint = "$appBase/getSession.php"
    const val deleteReservationEndpoint = "$appBase/cancellaPrenotazione.php"
    const val attendanceEndpoint = "$appBase/presenze/presenzeUtente.php"
    const val locationEndpoint = "$appBase/presenze/getLocation.php"
    const val registerAttendanceEndpoint = "$appBase/presenze/registraPresenza.php"

    // GitHub & Credits
    const val githubApiBase = "https://api.github.com"
    const val creditsCreatorUsername = com.anto426.unisdk.platform.ProjectInfo.authorLogin
    const val appUpdateManifestEndpoint =
        "https://raw.githubusercontent.com/Anto426-Project/UniappUpstream/refs/heads/main/update.json"

}
