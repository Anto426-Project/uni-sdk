package com.anto426.unisdk.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

private val EXAM_TIME_TOKEN_REGEX = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""")

/** Parses the date formats currently returned by Cineca/Esse3 for exam rounds. */
fun parseExamRoundDateOrNull(raw: String?): LocalDate? =
    parseExamRoundRegistrationDate(raw)

/** Parses the exam date and optional time, defaulting missing time to midnight for sorting. */
fun parseExamRoundDateTimeOrNull(raw: String?): LocalDateTime? {
    val value = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
    runCatching { Instant.parse(value).toLocalDateTime(TimeZone.of("Europe/Rome")) }.getOrNull()?.let { return it }
    runCatching { LocalDateTime.parse(value.replace(' ', 'T')) }.getOrNull()?.let { return it }
    val date = parseExamRoundDateOrNull(value) ?: return null
    val timeToken = when {
        'T' in value -> value.substringAfter('T')
        ' ' in value -> value.substringAfter(' ')
        else -> ""
    }
    if (timeToken.isBlank()) return LocalDateTime(date, LocalTime(0, 0))
    val match = EXAM_TIME_TOKEN_REGEX.matchEntire(timeToken.trim()) ?: return null
    val hour = match.groupValues[1].toInt()
    val minute = match.groupValues[2].toInt()
    val second = match.groupValues[3].toIntOrNull() ?: 0
    return runCatching { LocalDateTime(date, LocalTime(hour, minute, second)) }.getOrNull()
}

fun ExamRound.examDateTimeOrNull(): LocalDateTime? =
    parseExamRoundDateTimeOrNull(dateTime)

/** A round becomes historical only after its calendar date has passed. */
fun ExamRound.isPastExamRound(
    today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault()),
): Boolean = parseExamRoundDateOrNull(dateTime)?.let { it < today } == true
