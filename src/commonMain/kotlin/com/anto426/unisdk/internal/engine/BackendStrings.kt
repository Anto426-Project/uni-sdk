package com.anto426.unisdk.internal.engine

/** Default non-error fallback labels and success confirmations returned by protocol operations. */
internal object BackendMessages {
    const val CAREER_STATUS_REGULAR = "Regolare"
    const val CONTRIBUTION_UNIVERSITY = "Contributo Universitario"
    const val COURSE_NAME_DEFAULT = "Attivita Didattica"
    const val EXAM_BOOKING_SUCCESS = "Prenotazione appello effettuata con successo."
    const val EXAM_CANCEL_SUCCESS = "Prenotazione appello cancellata con successo."
    const val ATTENDANCE_REGISTER_SUCCESS = "Presenza registrata con successo."
    const val DEVICE_DISCONNECT_SUCCESS = "Dispositivo disconnesso con successo."
    const val DEVICE_DISCONNECT_ALL_NONE = "Nessun altro dispositivo da disconnettere."
    const val DEVICE_DISCONNECT_ALL_SINGLE = "Disconnesso 1 altro dispositivo."
    const val SURVEY_SAVE_COMPLETED = "Questionario salvato con successo."

    fun deviceDisconnectAllCount(count: Int): String = "Disconnessi $count altri dispositivi."
}
