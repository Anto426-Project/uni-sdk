package com.anto426.unisdk.backend.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** Parses the date formats currently returned by Cineca/Esse3 for exam rounds. */
fun parseExamRoundDateOrNull(raw: String?): LocalDate? =
    parseExamRoundRegistrationDate(raw)

/** Parses the exam date and optional time, defaulting missing time to midnight for sorting. */
fun parseExamRoundDateTimeOrNull(raw: String?): LocalDateTime? {
    val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
    val date = parseExamRoundDateOrNull(value) ?: return null
    val timeToken = when {
        'T' in value -> value.substringAfter('T')
        ' ' in value -> value.substringAfter(' ')
        else -> ""
    }
    val match = Regex("""(\d{1,2}):(\d{2})""").find(timeToken)
    val hour = match?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..23 } ?: 0
    val minute = match?.groupValues?.getOrNull(2)?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0
    return LocalDateTime(date, LocalTime(hour, minute))
}

fun ExamRoundData.examDateTimeOrNull(): LocalDateTime? =
    parseExamRoundDateTimeOrNull(dateTime)

/** A round becomes historical only after its calendar date has passed. */
fun ExamRoundData.isPastExamRound(
    today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault()),
): Boolean = parseExamRoundDateOrNull(dateTime)?.let { it < today } == true
