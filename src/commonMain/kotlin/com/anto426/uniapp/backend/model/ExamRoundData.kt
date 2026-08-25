package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class ExamRoundData(
    val courseName: String,
    val dateTime: String, // Formato "dd/MM/yyyy HH:mm"
    val room: String,
    val availableSlots: Int,
    val open: Boolean,
    val booked: Boolean = false,
    val adId: String? = null,
    val appId: String? = null,
    val cdsId: String? = null,
    val adsceId: String? = null,
    // Nuovi campi per migliorare l'analisi
    val presidentName: String? = null,
    val presidentSurname: String? = null,
    val registrationStartingDate: String? = null,
    val registrationEndingDate: String? = null,
    val typeCode: String? = null, // S, O, SO
    val notes: String? = null,
    val totalRegistrations: Int? = null,
) {
    val presidentFullName: String?
        get() =
            if (presidentName != null && presidentSurname != null)
                "$presidentName $presidentSurname"
            else null

    val registrationTypeDescription: String
        get() =
            when (typeCode?.uppercase()) {
                "S" -> "Scritto"
                "O" -> "Orale"
                "SO", "OS" -> "Scritto e Orale"
                else -> "N/D"
            }

    val bookingState: ExamRoundBookingState
        get() =
            resolveExamRoundBookingState(
                registrationStartingDate = registrationStartingDate,
                registrationEndingDate = registrationEndingDate,
                fallbackOpen = open,
            )

    val isBookable: Boolean
        get() = bookingState == ExamRoundBookingState.BOOKABLE
}

fun mergeExamRoundSnapshots(rounds: List<ExamRoundData>): List<ExamRoundData> {
    if (rounds.size < 2) return rounds

    val mergedByKey = linkedMapOf<String, ExamRoundData>()
    rounds.forEach { round ->
        val key = examRoundStableKey(round)
        mergedByKey[key] =
            mergedByKey[key]?.let { current -> mergeExamRoundSnapshot(current, round) } ?: round
    }
    return mergedByKey.values.toList()
}

fun mergeExamRoundSnapshot(current: ExamRoundData, incoming: ExamRoundData): ExamRoundData {
    val booked = current.booked || incoming.booked
    val mergedRegistrations =
        maxOf(current.totalRegistrations ?: 0, incoming.totalRegistrations ?: 0)
            .takeIf { it > 0 }
            ?: current.totalRegistrations
            ?: incoming.totalRegistrations

    return ExamRoundData(
        courseName = preferExamRoundText(current.courseName, incoming.courseName),
        dateTime =
            preferExamRoundText(
                current.dateTime,
                incoming.dateTime,
                placeholderTokens = setOf("-"),
            ),
        room = preferExamRoundRoom(current.room, incoming.room),
        availableSlots = maxOf(current.availableSlots, incoming.availableSlots),
        open = if (booked) false else current.open || incoming.open,
        booked = booked,
        adId = preferExamRoundToken(current.adId, incoming.adId),
        appId = preferExamRoundToken(current.appId, incoming.appId),
        cdsId = preferExamRoundToken(current.cdsId, incoming.cdsId),
        adsceId = preferExamRoundToken(current.adsceId, incoming.adsceId),
        presidentName = preferExamRoundToken(current.presidentName, incoming.presidentName),
        presidentSurname = preferExamRoundToken(current.presidentSurname, incoming.presidentSurname),
        registrationStartingDate =
            preferExamRoundToken(
                current.registrationStartingDate,
                incoming.registrationStartingDate,
            ),
        registrationEndingDate =
            preferExamRoundToken(
                current.registrationEndingDate,
                incoming.registrationEndingDate,
            ),
        typeCode = preferExamRoundToken(current.typeCode, incoming.typeCode),
        notes = preferExamRoundLongText(current.notes, incoming.notes),
        totalRegistrations = mergedRegistrations,
    )
}

fun examRoundStableKey(round: ExamRoundData): String {
    return listOf(
        round.appId.normalizedExamRoundToken().ifBlank { "-" },
        round.adId.normalizedExamRoundToken().ifBlank { "-" },
        round.courseName.trim().lowercase(),
        round.dateTime.trim(),
    ).joinToString("|")
}

private fun String?.normalizedExamRoundToken(): String = this?.trim().orEmpty()

private fun preferExamRoundRoom(first: String, second: String): String =
    preferExamRoundText(
        first = first,
        second = second,
        placeholderTokens = setOf("-", "Aula da definire"),
    )

private fun preferExamRoundLongText(first: String?, second: String?): String? {
    val normalizedFirst = first?.trim().orEmpty()
    val normalizedSecond = second?.trim().orEmpty()
    return when {
        normalizedFirst.isBlank() && normalizedSecond.isBlank() -> null
        normalizedFirst.isBlank() -> normalizedSecond
        normalizedSecond.isBlank() -> normalizedFirst
        normalizedSecond.length > normalizedFirst.length -> normalizedSecond
        else -> normalizedFirst
    }
}

private fun preferExamRoundToken(first: String?, second: String?): String? {
    val normalizedFirst = first?.trim().orEmpty()
    val normalizedSecond = second?.trim().orEmpty()
    return when {
        normalizedFirst.isNotBlank() -> normalizedFirst
        normalizedSecond.isNotBlank() -> normalizedSecond
        else -> null
    }
}

private fun preferExamRoundText(
    first: String,
    second: String,
    placeholderTokens: Set<String> = emptySet(),
): String {
    val normalizedFirst = first.trim()
    val normalizedSecond = second.trim()
    val firstUseful = normalizedFirst.isNotBlank() && normalizedFirst !in placeholderTokens
    val secondUseful = normalizedSecond.isNotBlank() && normalizedSecond !in placeholderTokens

    return when {
        firstUseful && secondUseful ->
            if (normalizedSecond.length > normalizedFirst.length) normalizedSecond else normalizedFirst
        firstUseful -> normalizedFirst
        secondUseful -> normalizedSecond
        normalizedFirst.isNotBlank() -> normalizedFirst
        else -> normalizedSecond
    }
}
