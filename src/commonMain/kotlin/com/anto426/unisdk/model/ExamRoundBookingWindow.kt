package com.anto426.unisdk.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

enum class ExamRoundBookingState {
    BOOKABLE,
    FUTURE,
    CLOSED,
}

/** Booking windows follow the university's timezone, including their opening/closing time. */
fun resolveExamRoundBookingStateAt(
    registrationStartingDate: String?,
    registrationEndingDate: String?,
    fallbackOpen: Boolean,
    now: LocalDateTime = Clock.System.now().toLocalDateTime(TimeZone.of("Europe/Rome")),
): ExamRoundBookingState {
    val start = parseBookingBoundary(registrationStartingDate, endOfDay = false)
    val end = parseBookingBoundary(registrationEndingDate, endOfDay = true)
    if (start != null && now < start) return ExamRoundBookingState.FUTURE
    if (end != null && now > end) return ExamRoundBookingState.CLOSED
    if (!fallbackOpen) return ExamRoundBookingState.CLOSED
    return ExamRoundBookingState.BOOKABLE
}

private fun parseBookingBoundary(raw: String?, endOfDay: Boolean): LocalDateTime? {
    val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
    // ISO timestamps may include an explicit UTC offset; compare them in university time.
    runCatching { Instant.parse(value).toLocalDateTime(TimeZone.of("Europe/Rome")) }.getOrNull()?.let { return it }
    val date = parseExamRoundRegistrationDate(value) ?: return null
    val hasTime = Regex("""(?:T|\s)\d{1,2}:\d{2}""").containsMatchIn(value)
    if (hasTime) return parseExamRoundDateTimeOrNull(value)
    return LocalDateTime(date, if (endOfDay) LocalTime(23, 59, 59, 999_999_999) else LocalTime(0, 0))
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
        return if (started && notEnded && fallbackOpen) {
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
