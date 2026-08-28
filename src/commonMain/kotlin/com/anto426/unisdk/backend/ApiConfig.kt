package com.anto426.unisdk.backend

internal object ApiConfig {
    // App Base URLs
    const val appBase = "https://app.unimol.it/3_0/api"
    const val imagesBaseUrl = "https://app.unimol.it/3_0/img/"
    const val examReservationEndpoint = "https://app.unimol.it/3_0/rest-api/prenotaAppello.php"

    // Cineca Base URLs
    const val cinecaBase = "https://unimol.esse3.cineca.it/e3rest/api"
    const val taxesEndpoint = "$cinecaBase/tasse-service-v1/lista-fatture"
    const val averagesEndpoint = "$cinecaBase/libretto-service-v2/libretti/{matId}/medie"
    const val linesEndpoint = "$cinecaBase/libretto-service-v2/libretti/{matId}/righe"
    const val verboseInfoEndpoint =
        "$cinecaBase/libretto-service-v2/libretti/{matId}/righe/{adsceId}/syllabus/AD"
    const val examRoundsEndpoint = "$cinecaBase/libretto-service-v2/libretti/{matId}/appelli"
    const val appelliPrenotatiEndpoint = "$cinecaBase/calesa-service-v1/prenotazioni/{matId}"
    const val appelliInfoPrenotatiEndpoint =
        "$cinecaBase/calesa-service-v1/appelli/{cdsId}/{adId}/{appId}"
    const val studyPlanMetadataEndpoint = "$cinecaBase/piani-service-v1/piani/{stuId}"
    const val pianoCompletoEndpoint = "$cinecaBase/piani-service-v1/piani/{stuId}/{pianoId}"
    const val cfuEndpoint = "$cinecaBase/struttura-service-v1/corsi/{cdsId}/ordinamenti"
    const val badgeEndpoint = "$cinecaBase/badge-service-v1/badges"
    const val offersEndpoint = "$cinecaBase/offerta-service-v1/offerte"
    const val professorsCourseEndpoint =
        "$cinecaBase/offerta-service-v1/offerte/{aaOffId}/{cdsOffId}/docentiPerUD"
    const val surveyStatusEndpoint =
        "$cinecaBase/questionari-service-v1/questionari/libretto/{matId}"

    // Sync Proxy Base URLs
    const val syncProxyBase = "https://sync.faufas.it/api/v1"
    const val surveyListProxyEndpoint = "$syncProxyBase/surveys"
    const val surveyFirstPageProxyEndpoint = "$syncProxyBase/surveys/{courseId}"
    const val surveyCompilationStatusProxyEndpoint = "$syncProxyBase/surveys/status/{adCod}"
    const val surveySaveProxyEndpoint = "$syncProxyBase/surveys/save/{courseId}"
    const val notificationTokenProxyEndpoint = "$syncProxyBase/notificationToken"

    // Moodle URLs
    const val moodleBase = "https://learn.unimol.it"
    const val moodleTokenEndpoint = "$moodleBase/login/token.php"
    const val moodleRestEndpoint = "$moodleBase/webservice/rest/server.php"
    const val moodleMyEndpoint = "$moodleBase/my/"
    const val moodleAjaxEndpoint = "$moodleBase/lib/ajax/service.php"
    const val moodleMobileService = "moodle_mobile_app"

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
    const val creditsCreatorUsername = "Anto426"
    const val appUpdateManifestEndpoint =
        "https://raw.githubusercontent.com/Anto426-Project/UniappUpstream/refs/heads/main/update.json"

    // UniApp public gateway. The mobile client never calls the private UniApp Server
    // listener and never carries its server-side credential. The gateway is responsible
    // for authenticating the caller, replacing identity headers and forwarding feedback.
    const val uniappGatewayBase = "https://uniaappauthorization.antobot.info"
    const val deviceAuthorizationEndpoint = "$uniappGatewayBase/"
    const val feedbackGatewayEndpoint = "$uniappGatewayBase/api/v1/feedback"
}
