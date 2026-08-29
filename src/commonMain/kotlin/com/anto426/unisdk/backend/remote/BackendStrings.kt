package com.anto426.unisdk.backend

// Lightweight string fallback mappings for backend API responses without Compose UI dependencies

class StringResource internal constructor(val defaultText: String)

fun getString(resource: StringResource, vararg args: Any): String {
    if (args.isEmpty()) return resource.defaultText
    var result = resource.defaultText
    args.forEachIndexed { index, arg ->
        result = result.replace("%${index + 1}\$s", arg.toString())
            .replace("%${index + 1}\$d", arg.toString())
            .replace("%s", arg.toString())
            .replace("%d", arg.toString())
    }
    return result
}

internal fun backendString(resource: StringResource, vararg args: Any): String =
    getString(resource, *args)

val backend_mat_id_missing = StringResource("Matricola o ID studente mancante.")
val backend_career_status_regular = StringResource("Regolare")
val backend_contribution_university = StringResource("Contributo Universitario")
val backend_course_name_default = StringResource("Attivita Didattica")
val backend_course_syllabus_not_available = StringResource("Syllabus non disponibile.")
val backend_token_missing = StringResource("Token mancante.")
val backend_password_missing = StringResource("Password mancante.")
val backend_exam_booking_course_id_missing = StringResource("ID insegnamento mancante.")
val backend_exam_booking_round_id_missing = StringResource("ID appello mancante.")
val backend_exam_booking_cds_id_missing = StringResource("ID corso di studi mancante.")
val backend_exam_booking_success = StringResource("Prenotazione appello effettuata con successo.")
val backend_exam_booking_error = StringResource("Errore durante la prenotazione dell'appello: %1\$s")
val backend_exam_booking_unavailable = StringResource("Prenotazione non disponibile.")
val backend_exam_cancel_success = StringResource("Prenotazione appello cancellata con successo.")
val backend_exam_cancel_unavailable = StringResource("Cancellazione prenotazione non riuscita.")
val backend_ana_id_missing = StringResource("ID anagrafica mancante.")
val backend_moodle_no_data = StringResource("Nessun dato Moodle disponibile.")
val backend_transport_booking_error_http = StringResource("Errore trasporto HTTP: %1\$s")
val backend_transport_session_expired_retry = StringResource("Sessione trasporto scaduta, riprova.")
val backend_transport_session_expired_login_again = StringResource("Sessione trasporto scaduta, effettua nuovamente il login.")
val backend_survey_page_not_found = StringResource("Pagina questionario non trovata.")
val backend_content_not_available = StringResource("Contenuto non disponibile.")
val backend_sync_error = StringResource("Errore di sincronizzazione: %1\$s")
val backend_login_failed_check_credentials = StringResource("Accesso fallito. Verifica le credenziali inserite.")
val backend_login_failed_http = StringResource("Accesso fallito con codice HTTP %1\$s.")
val backend_update_cineca_error = StringResource("Errore aggiornamento Cineca: %1\$s")
val backend_update_survey_proxy_error = StringResource("Errore proxy questionari: %1\$s")
val backend_token_session_not_available = StringResource("Sessione token non disponibile.")
val backend_attendance_qr_required = StringResource("QR code presenza richiesto.")
val backend_attendance_location_too_far = StringResource("Posizione troppo lontana per la registrazione presenza.")
val backend_attendance_register_network_error = StringResource("Errore di rete durante la registrazione presenza.")
val backend_attendance_register_failed = StringResource("Registrazione presenza non riuscita.")
val backend_attendance_register_success = StringResource("Presenza registrata con successo.")
val backend_device_token_invalid = StringResource("Token dispositivo non valido.")
val backend_device_disconnect_success = StringResource("Dispositivo disconnesso con successo.")
val backend_device_disconnect_all_none = StringResource("Nessun altro dispositivo da disconnettere.")
val backend_device_disconnect_all_single = StringResource("Disconnesso 1 altro dispositivo.")
val backend_device_disconnect_all_success = StringResource("Disconnessi %1\$d altri dispositivi.")
val backend_survey_adcod_invalid = StringResource("Codice insegnamento questionario non valido.")
val backend_survey_course_id_invalid = StringResource("ID corso questionario non valido.")
val backend_survey_empty_payload = StringResource("Payload questionario vuoto.")
val backend_survey_save_completed = StringResource("Questionario salvato con successo.")
val backend_survey_student_id_missing = StringResource("ID studente questionario mancante.")
val backend_transport_booking_success = StringResource("Prenotazione trasporto effettuata con successo.")
val backend_transport_booking_deleted = StringResource("Prenotazione trasporto cancellata.")
val backend_transport_booking_not_found = StringResource("Prenotazione trasporto non trovata.")
val backend_transport_booking_empty_name = StringResource("Nome passeggero richiesto.")
val backend_transport_booking_invalid_date = StringResource("Data di prenotazione trasporto non valida.")
val backend_transport_stops_not_found = StringResource("Fermate trasporto non trovate.")
val backend_transport_ticket_expired = StringResource("Biglietto trasporto scaduto.")
val backend_transport_booking_delete_unsuccessful = StringResource("Cancellazione prenotazione trasporto non riuscita.")
val backend_transport_booking_delete_failed = StringResource("Errore durante la cancellazione della prenotazione: %1\$s")
val backend_transport_booking_already_exists = StringResource("Prenotazione trasporto gia esistente.")
val backend_transport_booking_already_exists_roundtrip = StringResource("Prenotazione andata e ritorno gia esistente.")
val backend_transport_booking_roundtrip_success = StringResource("Prenotazione andata e ritorno effettuata con successo.")
val backend_transport_booking_route_code_invalid = StringResource("Codice linea trasporto non valido.")
val backend_transport_booking_route_iid_unresolved = StringResource("Impossibile risolvere la corsa richiesta.")
val backend_transport_booking_unsuccessful = StringResource("Prenotazione trasporto non riuscita.")
val backend_transport_booking_unsuccessful_generic = StringResource("Errore durante la richiesta di prenotazione.")
val backend_transport_company_default = StringResource("Autolinee")
val backend_transport_sid_not_available = StringResource("Session ID trasporto non disponibile.")
val backend_transport_student_id_not_available = StringResource("ID studente trasporto non disponibile.")
val backend_transport_username_not_available = StringResource("Nome utente trasporto non disponibile.")
val backend_transport_booking_delete_network_error = StringResource("Errore di rete durante la cancellazione.")
val backend_transport_booking_delete_success = StringResource("Prenotazione trasporto cancellata con successo.")
val backend_update_mandatory_title = StringResource("Aggiornamento obbligatorio")
val backend_update_mandatory_message = StringResource("E necessario aggiornare l'applicazione alla versione %1\$s per continuare.")
val backend_update_available_title = StringResource("Aggiornamento disponibile")
val backend_update_available_message = StringResource("E disponibile la nuova versione %1\$s di UniApp.")
val backend_bug_report_sent = StringResource("Segnalazione bug inviata con successo.")
val backend_bug_report_failed = StringResource("Invio segnalazione bug non riuscito.")
val backend_bug_report_submit_success = StringResource("Segnalazione inviata con successo.")
val backend_bug_report_submit_failed = StringResource("Invio segnalazione fallito: %1\$s")
val backend_bug_report_title_too_long = StringResource("Titolo segnalazione troppo lungo.")
val backend_bug_report_description_too_long = StringResource("Descrizione segnalazione troppo lunga.")
val backend_bug_report_title_required = StringResource("Titolo segnalazione richiesto.")
val backend_bug_report_description_too_short = StringResource("Descrizione segnalazione troppo breve.")
val backend_app_availability_checking = StringResource("Verifica disponibilita servizio in corso...")
val backend_app_availability_disabled_remote_flag = StringResource("Servizio temporaneamente non disponibile.")
val backend_app_availability_update_required = StringResource("Aggiornamento obbligatorio richiesto.")
val backend_app_availability_blocked_policy = StringResource("Accesso bloccato dai criteri di sicurezza.")
val backend_app_availability_policy_unreachable = StringResource("Server di policy non raggiungibile.")
val backend_beta_authorized = StringResource("Accesso beta autorizzato.")
val backend_beta_authorization_denied = StringResource("Accesso beta non autorizzato.")
val backend_beta_enrollment_pending = StringResource("Richiesta iscrizione beta in attesa di approvazione.")
val backend_beta_enrollment_sent = StringResource("Richiesta iscrizione beta inviata.")
val backend_beta_enrollment_failed = StringResource("Invio richiesta iscrizione beta non riuscito.")
val backend_beta_name_required = StringResource("Nome richiesto per iscrizione beta.")
val backend_beta_rejected_default = StringResource("Richiesta iscrizione beta rifiutata.")
val backend_account_invalid = StringResource("Account non valido.")
val backend_account_not_available = StringResource("Account non disponibile.")
val backend_session_not_available = StringResource("Sessione non disponibile.")
val backend_session_expired_login_again = StringResource("Sessione scaduta. Effettua nuovamente il login.")
val backend_transport_booking_id_invalid = StringResource("ID prenotazione non valido.")
val backend_transport_booking_route_missing = StringResource("Linea di trasporto non selezionata.")
val backend_transport_booking_direction_invalid = StringResource("Direzione trasporto non valida.")
val backend_transport_booking_date_invalid = StringResource("Data corsa non valida.")
val backend_transport_session_not_available = StringResource("Sessione trasporto non disponibile.")
val backend_error_not_available = StringResource("Dati non disponibili al momento.")
val backend_feature_load_timeout = StringResource("Tempo scaduto per il caricamento dei dati.")

object Res {
    object string {
        val backend_mat_id_missing = com.anto426.unisdk.backend.backend_mat_id_missing
        val backend_career_status_regular = com.anto426.unisdk.backend.backend_career_status_regular
        val backend_contribution_university = com.anto426.unisdk.backend.backend_contribution_university
        val backend_course_name_default = com.anto426.unisdk.backend.backend_course_name_default
        val backend_course_syllabus_not_available = com.anto426.unisdk.backend.backend_course_syllabus_not_available
        val backend_token_missing = com.anto426.unisdk.backend.backend_token_missing
        val backend_password_missing = com.anto426.unisdk.backend.backend_password_missing
        val backend_exam_booking_course_id_missing = com.anto426.unisdk.backend.backend_exam_booking_course_id_missing
        val backend_exam_booking_round_id_missing = com.anto426.unisdk.backend.backend_exam_booking_round_id_missing
        val backend_exam_booking_cds_id_missing = com.anto426.unisdk.backend.backend_exam_booking_cds_id_missing
        val backend_exam_booking_success = com.anto426.unisdk.backend.backend_exam_booking_success
        val backend_exam_booking_error = com.anto426.unisdk.backend.backend_exam_booking_error
        val backend_exam_booking_unavailable = com.anto426.unisdk.backend.backend_exam_booking_unavailable
        val backend_exam_cancel_success = com.anto426.unisdk.backend.backend_exam_cancel_success
        val backend_exam_cancel_unavailable = com.anto426.unisdk.backend.backend_exam_cancel_unavailable
        val backend_ana_id_missing = com.anto426.unisdk.backend.backend_ana_id_missing
        val backend_moodle_no_data = com.anto426.unisdk.backend.backend_moodle_no_data
        val backend_transport_booking_error_http = com.anto426.unisdk.backend.backend_transport_booking_error_http
        val backend_transport_session_expired_retry = com.anto426.unisdk.backend.backend_transport_session_expired_retry
        val backend_transport_session_expired_login_again = com.anto426.unisdk.backend.backend_transport_session_expired_login_again
        val backend_survey_page_not_found = com.anto426.unisdk.backend.backend_survey_page_not_found
        val backend_content_not_available = com.anto426.unisdk.backend.backend_content_not_available
        val backend_sync_error = com.anto426.unisdk.backend.backend_sync_error
        val backend_login_failed_check_credentials = com.anto426.unisdk.backend.backend_login_failed_check_credentials
        val backend_login_failed_http = com.anto426.unisdk.backend.backend_login_failed_http
        val backend_update_cineca_error = com.anto426.unisdk.backend.backend_update_cineca_error
        val backend_update_survey_proxy_error = com.anto426.unisdk.backend.backend_update_survey_proxy_error
        val backend_token_session_not_available = com.anto426.unisdk.backend.backend_token_session_not_available
        val backend_attendance_qr_required = com.anto426.unisdk.backend.backend_attendance_qr_required
        val backend_attendance_location_too_far = com.anto426.unisdk.backend.backend_attendance_location_too_far
        val backend_attendance_register_network_error = com.anto426.unisdk.backend.backend_attendance_register_network_error
        val backend_attendance_register_failed = com.anto426.unisdk.backend.backend_attendance_register_failed
        val backend_attendance_register_success = com.anto426.unisdk.backend.backend_attendance_register_success
        val backend_device_token_invalid = com.anto426.unisdk.backend.backend_device_token_invalid
        val backend_device_disconnect_success = com.anto426.unisdk.backend.backend_device_disconnect_success
        val backend_device_disconnect_all_none = com.anto426.unisdk.backend.backend_device_disconnect_all_none
        val backend_device_disconnect_all_single = com.anto426.unisdk.backend.backend_device_disconnect_all_single
        val backend_device_disconnect_all_success = com.anto426.unisdk.backend.backend_device_disconnect_all_success
        val backend_survey_adcod_invalid = com.anto426.unisdk.backend.backend_survey_adcod_invalid
        val backend_survey_course_id_invalid = com.anto426.unisdk.backend.backend_survey_course_id_invalid
        val backend_survey_empty_payload = com.anto426.unisdk.backend.backend_survey_empty_payload
        val backend_survey_save_completed = com.anto426.unisdk.backend.backend_survey_save_completed
        val backend_survey_student_id_missing = com.anto426.unisdk.backend.backend_survey_student_id_missing
        val backend_transport_booking_success = com.anto426.unisdk.backend.backend_transport_booking_success
        val backend_transport_booking_deleted = com.anto426.unisdk.backend.backend_transport_booking_deleted
        val backend_transport_booking_not_found = com.anto426.unisdk.backend.backend_transport_booking_not_found
        val backend_transport_booking_empty_name = com.anto426.unisdk.backend.backend_transport_booking_empty_name
        val backend_transport_booking_invalid_date = com.anto426.unisdk.backend.backend_transport_booking_invalid_date
        val backend_transport_stops_not_found = com.anto426.unisdk.backend.backend_transport_stops_not_found
        val backend_transport_ticket_expired = com.anto426.unisdk.backend.backend_transport_ticket_expired
        val backend_transport_booking_delete_unsuccessful = com.anto426.unisdk.backend.backend_transport_booking_delete_unsuccessful
        val backend_transport_booking_delete_failed = com.anto426.unisdk.backend.backend_transport_booking_delete_failed
        val backend_transport_booking_already_exists = com.anto426.unisdk.backend.backend_transport_booking_already_exists
        val backend_transport_booking_already_exists_roundtrip = com.anto426.unisdk.backend.backend_transport_booking_already_exists_roundtrip
        val backend_transport_booking_roundtrip_success = com.anto426.unisdk.backend.backend_transport_booking_roundtrip_success
        val backend_transport_booking_route_code_invalid = com.anto426.unisdk.backend.backend_transport_booking_route_code_invalid
        val backend_transport_booking_route_iid_unresolved = com.anto426.unisdk.backend.backend_transport_booking_route_iid_unresolved
        val backend_transport_booking_unsuccessful = com.anto426.unisdk.backend.backend_transport_booking_unsuccessful
        val backend_transport_booking_unsuccessful_generic = com.anto426.unisdk.backend.backend_transport_booking_unsuccessful_generic
        val backend_transport_company_default = com.anto426.unisdk.backend.backend_transport_company_default
        val backend_transport_sid_not_available = com.anto426.unisdk.backend.backend_transport_sid_not_available
        val backend_transport_student_id_not_available = com.anto426.unisdk.backend.backend_transport_student_id_not_available
        val backend_transport_username_not_available = com.anto426.unisdk.backend.backend_transport_username_not_available
        val backend_transport_booking_delete_network_error = com.anto426.unisdk.backend.backend_transport_booking_delete_network_error
        val backend_transport_booking_delete_success = com.anto426.unisdk.backend.backend_transport_booking_delete_success
        val backend_update_mandatory_title = com.anto426.unisdk.backend.backend_update_mandatory_title
        val backend_update_mandatory_message = com.anto426.unisdk.backend.backend_update_mandatory_message
        val backend_update_available_title = com.anto426.unisdk.backend.backend_update_available_title
        val backend_update_available_message = com.anto426.unisdk.backend.backend_update_available_message
        val backend_bug_report_sent = com.anto426.unisdk.backend.backend_bug_report_sent
        val backend_bug_report_failed = com.anto426.unisdk.backend.backend_bug_report_failed
        val backend_bug_report_submit_success = com.anto426.unisdk.backend.backend_bug_report_submit_success
        val backend_bug_report_submit_failed = com.anto426.unisdk.backend.backend_bug_report_submit_failed
        val backend_bug_report_title_too_long = com.anto426.unisdk.backend.backend_bug_report_title_too_long
        val backend_bug_report_description_too_long = com.anto426.unisdk.backend.backend_bug_report_description_too_long
        val backend_bug_report_title_required = com.anto426.unisdk.backend.backend_bug_report_title_required
        val backend_bug_report_description_too_short = com.anto426.unisdk.backend.backend_bug_report_description_too_short
        val backend_app_availability_checking = com.anto426.unisdk.backend.backend_app_availability_checking
        val backend_app_availability_disabled_remote_flag = com.anto426.unisdk.backend.backend_app_availability_disabled_remote_flag
        val backend_app_availability_update_required = com.anto426.unisdk.backend.backend_app_availability_update_required
        val backend_app_availability_blocked_policy = com.anto426.unisdk.backend.backend_app_availability_blocked_policy
        val backend_app_availability_policy_unreachable = com.anto426.unisdk.backend.backend_app_availability_policy_unreachable
        val backend_beta_authorized = com.anto426.unisdk.backend.backend_beta_authorized
        val backend_beta_authorization_denied = com.anto426.unisdk.backend.backend_beta_authorization_denied
        val backend_beta_enrollment_pending = com.anto426.unisdk.backend.backend_beta_enrollment_pending
        val backend_beta_enrollment_sent = com.anto426.unisdk.backend.backend_beta_enrollment_sent
        val backend_beta_enrollment_failed = com.anto426.unisdk.backend.backend_beta_enrollment_failed
        val backend_beta_name_required = com.anto426.unisdk.backend.backend_beta_name_required
        val backend_beta_rejected_default = com.anto426.unisdk.backend.backend_beta_rejected_default
        val backend_account_invalid = com.anto426.unisdk.backend.backend_account_invalid
        val backend_account_not_available = com.anto426.unisdk.backend.backend_account_not_available
        val backend_session_not_available = com.anto426.unisdk.backend.backend_session_not_available
        val backend_session_expired_login_again = com.anto426.unisdk.backend.backend_session_expired_login_again
        val backend_transport_booking_id_invalid = com.anto426.unisdk.backend.backend_transport_booking_id_invalid
        val backend_transport_booking_route_missing = com.anto426.unisdk.backend.backend_transport_booking_route_missing
        val backend_transport_booking_direction_invalid = com.anto426.unisdk.backend.backend_transport_booking_direction_invalid
        val backend_transport_booking_date_invalid = com.anto426.unisdk.backend.backend_transport_booking_date_invalid
        val backend_transport_session_not_available = com.anto426.unisdk.backend.backend_transport_session_not_available
        val backend_error_not_available = com.anto426.unisdk.backend.backend_error_not_available
        val backend_feature_load_timeout = com.anto426.unisdk.backend.backend_feature_load_timeout
    }
}
