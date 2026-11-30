package com.anto426.unisdk.internal.engine

import com.anto426.unisdk.errors.UniSdkErrorCode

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
internal val backend_exam_booking_course_id_missing = StringResource(UniSdkErrorCode.EXAM_BOOKING_COURSE_ID_MISSING.value)
internal val backend_exam_booking_round_id_missing = StringResource(UniSdkErrorCode.EXAM_BOOKING_ROUND_ID_MISSING.value)
internal val backend_exam_booking_cds_id_missing = StringResource(UniSdkErrorCode.EXAM_BOOKING_CDS_ID_MISSING.value)
internal val backend_exam_booking_success = StringResource("Prenotazione appello effettuata con successo.")
internal val backend_exam_cancel_success = StringResource("Prenotazione appello cancellata con successo.")
internal val backend_ana_id_missing = StringResource(UniSdkErrorCode.ANA_ID_MISSING.value)
internal val backend_survey_page_not_found = StringResource(UniSdkErrorCode.SURVEY_PAGE_NOT_FOUND.value)
internal val backend_token_session_not_available = StringResource(UniSdkErrorCode.TOKEN_SESSION_NOT_AVAILABLE.value)
internal val backend_attendance_qr_required = StringResource(UniSdkErrorCode.ATTENDANCE_QR_REQUIRED.value)
internal val backend_attendance_location_too_far = StringResource(UniSdkErrorCode.ATTENDANCE_LOCATION_TOO_FAR.value)
internal val backend_attendance_register_success = StringResource("Presenza registrata con successo.")
internal val backend_device_token_invalid = StringResource(UniSdkErrorCode.DEVICE_TOKEN_INVALID.value)
internal val backend_device_disconnect_success = StringResource("Dispositivo disconnesso con successo.")
internal val backend_device_disconnect_all_none = StringResource("Nessun altro dispositivo da disconnettere.")
internal val backend_device_disconnect_all_single = StringResource("Disconnesso 1 altro dispositivo.")
internal val backend_device_disconnect_all_success = StringResource("Disconnessi %1\$d altri dispositivi.")
internal val backend_survey_adcod_invalid = StringResource(UniSdkErrorCode.SURVEY_ADCOD_INVALID.value)
internal val backend_survey_course_id_invalid = StringResource(UniSdkErrorCode.SURVEY_COURSE_ID_INVALID.value)
internal val backend_survey_save_completed = StringResource("Questionario salvato con successo.")

internal object Res {
    object string {
        val backend_mat_id_missing = com.anto426.unisdk.internal.engine.backend_mat_id_missing
        val backend_career_status_regular = com.anto426.unisdk.internal.engine.backend_career_status_regular
        val backend_contribution_university = com.anto426.unisdk.internal.engine.backend_contribution_university
        val backend_course_name_default = com.anto426.unisdk.internal.engine.backend_course_name_default
        val backend_course_syllabus_not_available = com.anto426.unisdk.internal.engine.backend_course_syllabus_not_available
        val backend_exam_booking_course_id_missing = com.anto426.unisdk.internal.engine.backend_exam_booking_course_id_missing
        val backend_exam_booking_round_id_missing = com.anto426.unisdk.internal.engine.backend_exam_booking_round_id_missing
        val backend_exam_booking_cds_id_missing = com.anto426.unisdk.internal.engine.backend_exam_booking_cds_id_missing
        val backend_exam_booking_success = com.anto426.unisdk.internal.engine.backend_exam_booking_success
        val backend_exam_cancel_success = com.anto426.unisdk.internal.engine.backend_exam_cancel_success
        val backend_ana_id_missing = com.anto426.unisdk.internal.engine.backend_ana_id_missing
        val backend_survey_page_not_found = com.anto426.unisdk.internal.engine.backend_survey_page_not_found
        val backend_token_session_not_available = com.anto426.unisdk.internal.engine.backend_token_session_not_available
        val backend_attendance_qr_required = com.anto426.unisdk.internal.engine.backend_attendance_qr_required
        val backend_attendance_location_too_far = com.anto426.unisdk.internal.engine.backend_attendance_location_too_far
        val backend_attendance_register_success = com.anto426.unisdk.internal.engine.backend_attendance_register_success
        val backend_device_token_invalid = com.anto426.unisdk.internal.engine.backend_device_token_invalid
        val backend_device_disconnect_success = com.anto426.unisdk.internal.engine.backend_device_disconnect_success
        val backend_device_disconnect_all_none = com.anto426.unisdk.internal.engine.backend_device_disconnect_all_none
        val backend_device_disconnect_all_single = com.anto426.unisdk.internal.engine.backend_device_disconnect_all_single
        val backend_device_disconnect_all_success = com.anto426.unisdk.internal.engine.backend_device_disconnect_all_success
        val backend_survey_adcod_invalid = com.anto426.unisdk.internal.engine.backend_survey_adcod_invalid
        val backend_survey_course_id_invalid = com.anto426.unisdk.internal.engine.backend_survey_course_id_invalid
        val backend_survey_save_completed = com.anto426.unisdk.internal.engine.backend_survey_save_completed
    }
}
