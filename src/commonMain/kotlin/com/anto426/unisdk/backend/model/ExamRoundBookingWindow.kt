package com.anto426.unisdk.backend.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

enum class ExamRoundBookingState {
    BOOKABLE,
    FUTURE,
    CLOSED,
}

fun resolveExamRoundBookingState(
    registrationStartingDate: String?,
    registrationEndingDate: String?,
    fallbackOpen: Boolean,
    today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault()),
): ExamRoundBookingState {
    val start = parseExamRoundRegistrationDate(registrationStartingDate)
    val end = parseExamRoundRegistrationDate(registrationEndingDate)

    if (start != null && today < start) {
        return ExamRoundBookingState.FUTURE
    }
    if (end != null && today > end) {
        return ExamRoundBookingState.CLOSED
    }
    if (start != null || end != null) {
        val started = start == null || today >= start
        val notEnded = end == null || today <= end
        return if (started && notEnded) {
            ExamRoundBookingState.BOOKABLE
        } else {
            ExamRoundBookingState.CLOSED
        }
    }

    return if (fallbackOpen) {
        ExamRoundBookingState.BOOKABLE
    } else {
        ExamRoundBookingState.CLOSED
    }
}

internal fun parseExamRoundRegistrationDate(raw: String?): LocalDate? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized =
        when {
            value.length >= 10 && value[4] == '-' && value[7] == '-' -> value.substring(0, 10)
            value.length >= 10 && value[2] == '/' && value[5] == '/' ->
                "${value.substring(6, 10)}-${value.substring(3, 5)}-${value.substring(0, 2)}"
            else -> return null
        }

    return runCatching { LocalDate.parse(normalized) }.getOrNull()
}
