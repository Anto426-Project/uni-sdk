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

import com.anto426.unisdk.errors.*

// Compatibility resources. Failure values resolve to the single UniSdkErrorCode catalogue.
// SDK success/data defaults remain unchanged.

internal class StringResource internal constructor(val defaultText: String)

internal fun getString(resource: StringResource, vararg args: Any): String {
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

internal val backend_mat_id_missing = StringResource(UniSdkErrorCode.MAT_ID_MISSING.value)
internal val backend_career_status_regular = StringResource("Regolare")
internal val backend_contribution_university = StringResource("Contributo Universitario")
internal val backend_course_name_default = StringResource("Attivita Didattica")
internal val backend_course_syllabus_not_available = StringResource(UniSdkErrorCode.COURSE_SYLLABUS_NOT_AVAILABLE.value)
internal val backend_token_missing = StringResource(UniSdkErrorCode.TOKEN_MISSING.value)
internal val backend_password_missing = StringResource(UniSdkErrorCode.PASSWORD_MISSING.value)
internal val backend_exam_booking_course_id_missing = StringResource(UniSdkErrorCode.EXAM_BOOKING_COURSE_ID_MISSING.value)
internal val backend_exam_booking_round_id_missing = StringResource(UniSdkErrorCode.EXAM_BOOKING_ROUND_ID_MISSING.value)
internal val backend_exam_booking_cds_id_missing = StringResource(UniSdkErrorCode.EXAM_BOOKING_CDS_ID_MISSING.value)
internal val backend_exam_booking_success = StringResource("Prenotazione appello effettuata con successo.")
internal val backend_exam_booking_error = StringResource(UniSdkErrorCode.EXAM_BOOKING_ERROR.value)
internal val backend_exam_booking_unavailable = StringResource(UniSdkErrorCode.EXAM_BOOKING_UNAVAILABLE.value)
internal val backend_exam_cancel_success = StringResource("Prenotazione appello cancellata con successo.")
internal val backend_exam_cancel_unavailable = StringResource(UniSdkErrorCode.EXAM_CANCEL_UNAVAILABLE.value)
internal val backend_ana_id_missing = StringResource(UniSdkErrorCode.ANA_ID_MISSING.value)
internal val backend_transport_booking_error_http = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ERROR_HTTP.value)
internal val backend_transport_session_expired_retry = StringResource(UniSdkErrorCode.TRANSPORT_SESSION_EXPIRED_RETRY.value)
internal val backend_transport_session_expired_login_again = StringResource(UniSdkErrorCode.TRANSPORT_SESSION_EXPIRED_LOGIN_AGAIN.value)
internal val backend_survey_page_not_found = StringResource(UniSdkErrorCode.SURVEY_PAGE_NOT_FOUND.value)
internal val backend_content_not_available = StringResource(UniSdkErrorCode.CONTENT_NOT_AVAILABLE.value)
internal val backend_sync_error = StringResource(UniSdkErrorCode.SYNC_ERROR.value)
internal val backend_login_failed_check_credentials = StringResource(UniSdkErrorCode.AUTH_INVALID_CREDENTIALS.value)
internal val backend_login_failed_http = StringResource(UniSdkErrorCode.LOGIN_FAILED_HTTP.value)
internal val backend_update_cineca_error = StringResource(UniSdkErrorCode.UPDATE_CINECA_ERROR.value)
internal val backend_update_survey_proxy_error = StringResource(UniSdkErrorCode.UPDATE_SURVEY_PROXY_ERROR.value)
internal val backend_token_session_not_available = StringResource(UniSdkErrorCode.TOKEN_SESSION_NOT_AVAILABLE.value)
internal val backend_attendance_qr_required = StringResource(UniSdkErrorCode.ATTENDANCE_QR_REQUIRED.value)
internal val backend_attendance_location_too_far = StringResource(UniSdkErrorCode.ATTENDANCE_LOCATION_TOO_FAR.value)
internal val backend_attendance_register_network_error = StringResource(UniSdkErrorCode.ATTENDANCE_REGISTER_NETWORK_ERROR.value)
internal val backend_attendance_register_failed = StringResource(UniSdkErrorCode.ATTENDANCE_REGISTER_FAILED.value)
internal val backend_attendance_register_success = StringResource("Presenza registrata con successo.")
internal val backend_device_token_invalid = StringResource(UniSdkErrorCode.DEVICE_TOKEN_INVALID.value)
internal val backend_device_disconnect_success = StringResource("Dispositivo disconnesso con successo.")
internal val backend_device_disconnect_all_none = StringResource("Nessun altro dispositivo da disconnettere.")
internal val backend_device_disconnect_all_single = StringResource("Disconnesso 1 altro dispositivo.")
internal val backend_device_disconnect_all_success = StringResource("Disconnessi %1\$d altri dispositivi.")
internal val backend_survey_adcod_invalid = StringResource(UniSdkErrorCode.SURVEY_ADCOD_INVALID.value)
internal val backend_survey_course_id_invalid = StringResource(UniSdkErrorCode.SURVEY_COURSE_ID_INVALID.value)
internal val backend_survey_empty_payload = StringResource(UniSdkErrorCode.SURVEY_EMPTY_PAYLOAD.value)
internal val backend_survey_save_completed = StringResource("Questionario salvato con successo.")
internal val backend_survey_student_id_missing = StringResource(UniSdkErrorCode.SURVEY_STUDENT_ID_MISSING.value)
internal val backend_transport_booking_success = StringResource("Prenotazione trasporto effettuata con successo.")
internal val backend_transport_booking_deleted = StringResource("Prenotazione trasporto cancellata.")
internal val backend_transport_booking_not_found = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_NOT_FOUND.value)
internal val backend_transport_booking_empty_name = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_EMPTY_NAME.value)
internal val backend_transport_booking_invalid_date = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_INVALID_DATE.value)
internal val backend_transport_stops_not_found = StringResource(UniSdkErrorCode.TRANSPORT_STOPS_NOT_FOUND.value)
internal val backend_transport_ticket_expired = StringResource(UniSdkErrorCode.TRANSPORT_TICKET_EXPIRED.value)
internal val backend_transport_booking_delete_unsuccessful = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_DELETE_UNSUCCESSFUL.value)
internal val backend_transport_booking_delete_failed = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_DELETE_FAILED.value)
internal val backend_transport_booking_already_exists = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ALREADY_EXISTS.value)
internal val backend_transport_booking_already_exists_roundtrip = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ALREADY_EXISTS_ROUNDTRIP.value)
internal val backend_transport_booking_roundtrip_success = StringResource("Prenotazione andata e ritorno effettuata con successo.")
internal val backend_transport_booking_route_code_invalid = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_CODE_INVALID.value)
internal val backend_transport_booking_route_iid_unresolved = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_IID_UNRESOLVED.value)
internal val backend_transport_booking_unsuccessful = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL.value)
internal val backend_transport_booking_unsuccessful_generic = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_UNSUCCESSFUL_GENERIC.value)
internal val backend_transport_company_default = StringResource("Autolinee")
internal val backend_transport_sid_not_available = StringResource(UniSdkErrorCode.TRANSPORT_SID_NOT_AVAILABLE.value)
internal val backend_transport_student_id_not_available = StringResource(UniSdkErrorCode.TRANSPORT_STUDENT_ID_NOT_AVAILABLE.value)
internal val backend_transport_username_not_available = StringResource(UniSdkErrorCode.TRANSPORT_USERNAME_NOT_AVAILABLE.value)
internal val backend_transport_booking_delete_network_error = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_DELETE_NETWORK_ERROR.value)
internal val backend_transport_booking_delete_success = StringResource("Prenotazione trasporto cancellata con successo.")
internal val backend_update_mandatory_title = StringResource("Aggiornamento obbligatorio")
internal val backend_update_mandatory_message = StringResource("E necessario aggiornare l'applicazione alla versione %1\$s per continuare.")
internal val backend_update_available_title = StringResource("Aggiornamento disponibile")
internal val backend_update_available_message = StringResource("E disponibile la nuova versione %1\$s di UniApp.")
internal val backend_bug_report_sent = StringResource("Segnalazione bug inviata con successo.")
internal val backend_bug_report_failed = StringResource(UniSdkErrorCode.BUG_REPORT_FAILED.value)
internal val backend_bug_report_submit_success = StringResource("Segnalazione inviata con successo.")
internal val backend_bug_report_submit_failed = StringResource(UniSdkErrorCode.BUG_REPORT_SUBMIT_FAILED.value)
internal val backend_bug_report_title_too_long = StringResource(UniSdkErrorCode.BUG_REPORT_TITLE_TOO_LONG.value)
internal val backend_bug_report_description_too_long = StringResource(UniSdkErrorCode.BUG_REPORT_DESCRIPTION_TOO_LONG.value)
internal val backend_bug_report_title_required = StringResource(UniSdkErrorCode.BUG_REPORT_TITLE_REQUIRED.value)
internal val backend_bug_report_description_too_short = StringResource(UniSdkErrorCode.BUG_REPORT_DESCRIPTION_TOO_SHORT.value)
internal val backend_app_availability_checking = StringResource("Verifica disponibilita servizio in corso...")
internal val backend_app_availability_disabled_remote_flag = StringResource(UniSdkErrorCode.APP_AVAILABILITY_DISABLED_REMOTE_FLAG.value)
internal val backend_app_availability_update_required = StringResource(UniSdkErrorCode.APP_AVAILABILITY_UPDATE_REQUIRED.value)
internal val backend_app_availability_blocked_policy = StringResource(UniSdkErrorCode.APP_AVAILABILITY_BLOCKED_POLICY.value)
internal val backend_app_availability_policy_unreachable = StringResource(UniSdkErrorCode.APP_AVAILABILITY_POLICY_UNREACHABLE.value)
internal val backend_account_invalid = StringResource(UniSdkErrorCode.ACCOUNT_INVALID.value)
internal val backend_account_not_available = StringResource(UniSdkErrorCode.ACCOUNT_NOT_AVAILABLE.value)
internal val backend_session_not_available = StringResource(UniSdkErrorCode.SESSION_NOT_AVAILABLE.value)
internal val backend_session_expired_login_again = StringResource(UniSdkErrorCode.SESSION_EXPIRED_LOGIN_AGAIN.value)
internal val backend_transport_booking_id_invalid = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ID_INVALID.value)
internal val backend_transport_booking_route_missing = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_ROUTE_MISSING.value)
internal val backend_transport_booking_direction_invalid = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_DIRECTION_INVALID.value)
internal val backend_transport_booking_date_invalid = StringResource(UniSdkErrorCode.TRANSPORT_BOOKING_DATE_INVALID.value)
internal val backend_transport_session_not_available = StringResource(UniSdkErrorCode.TRANSPORT_SESSION_NOT_AVAILABLE.value)
internal val backend_error_not_available = StringResource(UniSdkErrorCode.ERROR_NOT_AVAILABLE.value)
internal val backend_feature_load_timeout = StringResource(UniSdkErrorCode.FEATURE_LOAD_TIMEOUT.value)

internal object Res {
    object string {
        val backend_mat_id_missing = com.anto426.unisdk.internal.engine.backend_mat_id_missing
        val backend_career_status_regular = com.anto426.unisdk.internal.engine.backend_career_status_regular
        val backend_contribution_university = com.anto426.unisdk.internal.engine.backend_contribution_university
        val backend_course_name_default = com.anto426.unisdk.internal.engine.backend_course_name_default
        val backend_course_syllabus_not_available = com.anto426.unisdk.internal.engine.backend_course_syllabus_not_available
        val backend_token_missing = com.anto426.unisdk.internal.engine.backend_token_missing
        val backend_password_missing = com.anto426.unisdk.internal.engine.backend_password_missing
        val backend_exam_booking_course_id_missing = com.anto426.unisdk.internal.engine.backend_exam_booking_course_id_missing
        val backend_exam_booking_round_id_missing = com.anto426.unisdk.internal.engine.backend_exam_booking_round_id_missing
        val backend_exam_booking_cds_id_missing = com.anto426.unisdk.internal.engine.backend_exam_booking_cds_id_missing
        val backend_exam_booking_success = com.anto426.unisdk.internal.engine.backend_exam_booking_success
        val backend_exam_booking_error = com.anto426.unisdk.internal.engine.backend_exam_booking_error
        val backend_exam_booking_unavailable = com.anto426.unisdk.internal.engine.backend_exam_booking_unavailable
        val backend_exam_cancel_success = com.anto426.unisdk.internal.engine.backend_exam_cancel_success
        val backend_exam_cancel_unavailable = com.anto426.unisdk.internal.engine.backend_exam_cancel_unavailable
        val backend_ana_id_missing = com.anto426.unisdk.internal.engine.backend_ana_id_missing
        val backend_transport_booking_error_http = com.anto426.unisdk.internal.engine.backend_transport_booking_error_http
        val backend_transport_session_expired_retry = com.anto426.unisdk.internal.engine.backend_transport_session_expired_retry
        val backend_transport_session_expired_login_again = com.anto426.unisdk.internal.engine.backend_transport_session_expired_login_again
        val backend_survey_page_not_found = com.anto426.unisdk.internal.engine.backend_survey_page_not_found
        val backend_content_not_available = com.anto426.unisdk.internal.engine.backend_content_not_available
        val backend_sync_error = com.anto426.unisdk.internal.engine.backend_sync_error
        val backend_login_failed_check_credentials = com.anto426.unisdk.internal.engine.backend_login_failed_check_credentials
        val backend_login_failed_http = com.anto426.unisdk.internal.engine.backend_login_failed_http
        val backend_update_cineca_error = com.anto426.unisdk.internal.engine.backend_update_cineca_error
        val backend_update_survey_proxy_error = com.anto426.unisdk.internal.engine.backend_update_survey_proxy_error
        val backend_token_session_not_available = com.anto426.unisdk.internal.engine.backend_token_session_not_available
        val backend_attendance_qr_required = com.anto426.unisdk.internal.engine.backend_attendance_qr_required
        val backend_attendance_location_too_far = com.anto426.unisdk.internal.engine.backend_attendance_location_too_far
        val backend_attendance_register_network_error = com.anto426.unisdk.internal.engine.backend_attendance_register_network_error
        val backend_attendance_register_failed = com.anto426.unisdk.internal.engine.backend_attendance_register_failed
        val backend_attendance_register_success = com.anto426.unisdk.internal.engine.backend_attendance_register_success
        val backend_device_token_invalid = com.anto426.unisdk.internal.engine.backend_device_token_invalid
        val backend_device_disconnect_success = com.anto426.unisdk.internal.engine.backend_device_disconnect_success
        val backend_device_disconnect_all_none = com.anto426.unisdk.internal.engine.backend_device_disconnect_all_none
        val backend_device_disconnect_all_single = com.anto426.unisdk.internal.engine.backend_device_disconnect_all_single
        val backend_device_disconnect_all_success = com.anto426.unisdk.internal.engine.backend_device_disconnect_all_success
        val backend_survey_adcod_invalid = com.anto426.unisdk.internal.engine.backend_survey_adcod_invalid
        val backend_survey_course_id_invalid = com.anto426.unisdk.internal.engine.backend_survey_course_id_invalid
        val backend_survey_empty_payload = com.anto426.unisdk.internal.engine.backend_survey_empty_payload
        val backend_survey_save_completed = com.anto426.unisdk.internal.engine.backend_survey_save_completed
        val backend_survey_student_id_missing = com.anto426.unisdk.internal.engine.backend_survey_student_id_missing
        val backend_transport_booking_success = com.anto426.unisdk.internal.engine.backend_transport_booking_success
        val backend_transport_booking_deleted = com.anto426.unisdk.internal.engine.backend_transport_booking_deleted
        val backend_transport_booking_not_found = com.anto426.unisdk.internal.engine.backend_transport_booking_not_found
        val backend_transport_booking_empty_name = com.anto426.unisdk.internal.engine.backend_transport_booking_empty_name
        val backend_transport_booking_invalid_date = com.anto426.unisdk.internal.engine.backend_transport_booking_invalid_date
        val backend_transport_stops_not_found = com.anto426.unisdk.internal.engine.backend_transport_stops_not_found
        val backend_transport_ticket_expired = com.anto426.unisdk.internal.engine.backend_transport_ticket_expired
        val backend_transport_booking_delete_unsuccessful = com.anto426.unisdk.internal.engine.backend_transport_booking_delete_unsuccessful
        val backend_transport_booking_delete_failed = com.anto426.unisdk.internal.engine.backend_transport_booking_delete_failed
        val backend_transport_booking_already_exists = com.anto426.unisdk.internal.engine.backend_transport_booking_already_exists
        val backend_transport_booking_already_exists_roundtrip = com.anto426.unisdk.internal.engine.backend_transport_booking_already_exists_roundtrip
        val backend_transport_booking_roundtrip_success = com.anto426.unisdk.internal.engine.backend_transport_booking_roundtrip_success
        val backend_transport_booking_route_code_invalid = com.anto426.unisdk.internal.engine.backend_transport_booking_route_code_invalid
        val backend_transport_booking_route_iid_unresolved = com.anto426.unisdk.internal.engine.backend_transport_booking_route_iid_unresolved
        val backend_transport_booking_unsuccessful = com.anto426.unisdk.internal.engine.backend_transport_booking_unsuccessful
        val backend_transport_booking_unsuccessful_generic = com.anto426.unisdk.internal.engine.backend_transport_booking_unsuccessful_generic
        val backend_transport_company_default = com.anto426.unisdk.internal.engine.backend_transport_company_default
        val backend_transport_sid_not_available = com.anto426.unisdk.internal.engine.backend_transport_sid_not_available
        val backend_transport_student_id_not_available = com.anto426.unisdk.internal.engine.backend_transport_student_id_not_available
        val backend_transport_username_not_available = com.anto426.unisdk.internal.engine.backend_transport_username_not_available
        val backend_transport_booking_delete_network_error = com.anto426.unisdk.internal.engine.backend_transport_booking_delete_network_error
        val backend_transport_booking_delete_success = com.anto426.unisdk.internal.engine.backend_transport_booking_delete_success
        val backend_update_mandatory_title = com.anto426.unisdk.internal.engine.backend_update_mandatory_title
        val backend_update_mandatory_message = com.anto426.unisdk.internal.engine.backend_update_mandatory_message
        val backend_update_available_title = com.anto426.unisdk.internal.engine.backend_update_available_title
        val backend_update_available_message = com.anto426.unisdk.internal.engine.backend_update_available_message
        val backend_bug_report_sent = com.anto426.unisdk.internal.engine.backend_bug_report_sent
        val backend_bug_report_failed = com.anto426.unisdk.internal.engine.backend_bug_report_failed
        val backend_bug_report_submit_success = com.anto426.unisdk.internal.engine.backend_bug_report_submit_success
        val backend_bug_report_submit_failed = com.anto426.unisdk.internal.engine.backend_bug_report_submit_failed
        val backend_bug_report_title_too_long = com.anto426.unisdk.internal.engine.backend_bug_report_title_too_long
        val backend_bug_report_description_too_long = com.anto426.unisdk.internal.engine.backend_bug_report_description_too_long
        val backend_bug_report_title_required = com.anto426.unisdk.internal.engine.backend_bug_report_title_required
        val backend_bug_report_description_too_short = com.anto426.unisdk.internal.engine.backend_bug_report_description_too_short
        val backend_app_availability_checking = com.anto426.unisdk.internal.engine.backend_app_availability_checking
        val backend_app_availability_disabled_remote_flag = com.anto426.unisdk.internal.engine.backend_app_availability_disabled_remote_flag
        val backend_app_availability_update_required = com.anto426.unisdk.internal.engine.backend_app_availability_update_required
        val backend_app_availability_blocked_policy = com.anto426.unisdk.internal.engine.backend_app_availability_blocked_policy
        val backend_app_availability_policy_unreachable = com.anto426.unisdk.internal.engine.backend_app_availability_policy_unreachable
        val backend_account_invalid = com.anto426.unisdk.internal.engine.backend_account_invalid
        val backend_account_not_available = com.anto426.unisdk.internal.engine.backend_account_not_available
        val backend_session_not_available = com.anto426.unisdk.internal.engine.backend_session_not_available
        val backend_session_expired_login_again = com.anto426.unisdk.internal.engine.backend_session_expired_login_again
        val backend_transport_booking_id_invalid = com.anto426.unisdk.internal.engine.backend_transport_booking_id_invalid
        val backend_transport_booking_route_missing = com.anto426.unisdk.internal.engine.backend_transport_booking_route_missing
        val backend_transport_booking_direction_invalid = com.anto426.unisdk.internal.engine.backend_transport_booking_direction_invalid
        val backend_transport_booking_date_invalid = com.anto426.unisdk.internal.engine.backend_transport_booking_date_invalid
        val backend_transport_session_not_available = com.anto426.unisdk.internal.engine.backend_transport_session_not_available
        val backend_error_not_available = com.anto426.unisdk.internal.engine.backend_error_not_available
        val backend_feature_load_timeout = com.anto426.unisdk.internal.engine.backend_feature_load_timeout
    }
}
