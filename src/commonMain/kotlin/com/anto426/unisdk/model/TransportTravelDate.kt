package com.anto426.unisdk.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

private val TRANSPORT_LOCAL_DATE_REGEX = Regex("""(\d{1,2})/(\d{1,2})/(\d{4})""")
private val TRANSPORT_ISO_DATE_REGEX = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""")
private val TRANSPORT_TIME_REGEX = Regex("""\b([01]?\d|2[0-3]):[0-5]\d\b""")

/** Extracts the actual travel date from portal labels such as "lun 28/09/2026". */
data class TransportTravelDate(val date: LocalDate, val time: String?) {
    val displayDate: String
        get() = "${date.day.toString().padStart(2, '0')}/${date.month.number.toString().padStart(2, '0')}/${date.year}"

    val sortKey: Long
        get() = date.year.toLong() * 100_000_000L + date.month.number * 1_000_000L +
            date.day * 10_000L + (time?.substringBefore(':')?.toIntOrNull() ?: 0) * 100L +
            (time?.substringAfter(':')?.toIntOrNull() ?: 0)
}

fun parseTransportTravelDate(raw: String): TransportTravelDate? {
    val local = TRANSPORT_LOCAL_DATE_REGEX.find(raw)
    val iso = if (local == null) TRANSPORT_ISO_DATE_REGEX.find(raw) else null
    val date = runCatching {
        when {
            local != null -> LocalDate(local.groupValues[3].toInt(), local.groupValues[2].toInt(), local.groupValues[1].toInt())
            iso != null -> LocalDate(iso.groupValues[1].toInt(), iso.groupValues[2].toInt(), iso.groupValues[3].toInt())
            else -> return null
        }
    }.getOrNull() ?: return null
    val time = TRANSPORT_TIME_REGEX.find(raw)?.value
    return TransportTravelDate(date, time)
}
