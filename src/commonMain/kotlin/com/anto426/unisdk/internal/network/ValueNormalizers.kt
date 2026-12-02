package com.anto426.unisdk.internal.network

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.model.parseExamRoundDateTimeOrNull
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.math.roundToLong

private val INLINE_TIME_COMPONENT_REGEX = Regex("""(?:T|\s)\d{1,2}:\d{2}""")

internal fun UniBackendEngine.normalizeDateTime(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 16 && value[2] == '/' && value[5] == '/') {
        return value.take(16)
    }
    if (value.length >= 16 && value[4] == '-' && value[7] == '-') {
        val date =
            "${value.substring(8, 10)}/${value.substring(5, 7)}/${value.substring(0, 4)}"
        val time = value.substring(11, 16)
        return "$date $time"
    }
    return normalizeDate(value)
}

internal fun UniBackendEngine.parseDateTimeForSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        val day = value.substring(0, 2).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(3, 5).toLongOrNull() ?: return Long.MIN_VALUE
        val year = value.substring(6, 10).toLongOrNull() ?: return Long.MIN_VALUE
        val hour = if (value.length >= 16) value.substring(11, 13).toLongOrNull() ?: 0L else 0L
        val minute = if (value.length >= 16) value.substring(14, 16).toLongOrNull() ?: 0L else 0L
        return (((year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute
    }
    if (value.length >= 10 && value[4] == '-' && value[7] == '-') {
        val year = value.substring(0, 4).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(5, 7).toLongOrNull() ?: return Long.MIN_VALUE
        val day = value.substring(8, 10).toLongOrNull() ?: return Long.MIN_VALUE
        val hour = if (value.length >= 16) value.substring(11, 13).toLongOrNull() ?: 0L else 0L
        val minute = if (value.length >= 16) value.substring(14, 16).toLongOrNull() ?: 0L else 0L
        return (((year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute
    }
    return Long.MIN_VALUE
}

internal fun UniBackendEngine.buildDisplayName(
    profile: JsonObject,
    fallback: String,
): String {
    val name = profile.firstString("nome", "name").orEmpty()
    val surname = profile.firstString("cognome", "surname").orEmpty()
    val fullName =
        listOf(name, surname).filter { it.isNotBlank() }.joinToString(" ").trim()

    return if (fullName.isBlank()) {
        fallback.substringBefore("@")
    } else {
        fullName
    }
}

internal fun UniBackendEngine.normalizeDate(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 10 && value[4] == '-' && value[7] == '-') {
        return "${value.substring(8, 10)}/${value.substring(5, 7)}/${value.substring(0, 4)}"
    }
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        return value.substring(0, 10)
    }
    return value.take(16)
}

internal fun UniBackendEngine.mergeDateAndTime(date: String?, time: String?): String {
    val normalizedDate = normalizeDate(date) ?: "-"
    val cleanTime =
        time?.trim()?.takeIf { it.isNotBlank() }?.let {
            if (it.length >= 5) it.takeLast(8).take(5) else it
        }
    if (!cleanTime.isNullOrBlank()) return "$normalizedDate $cleanTime"
    if (date != null && INLINE_TIME_COMPONENT_REGEX.containsMatchIn(date)) {
        val parsed = parseExamRoundDateTimeOrNull(date) ?: return date
        return "${normalizeDate(parsed.date.toString())} ${parsed.time}"
    }
    return normalizedDate
}

internal fun UniBackendEngine.normalizeMoney(raw: String?): String? {
    val cents = parseMoneyToCents(raw) ?: return null
    return formatMoneyFromCents(cents)
}

internal fun UniBackendEngine.parseMoneyToCents(raw: String?): Long? {
    val original = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val cleaned =
        original.replace("EUR", "", ignoreCase = true)
            .replace("\u20AC", "")
            .replace(" ", "")
            .replace("\u00A0", "")
    if (cleaned.isBlank()) {
        return null
    }

    val normalized =
        when {
            cleaned.contains('.') && cleaned.contains(',') -> {
                if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
                    // European format: 1.234,56
                    cleaned.replace(".", "").replace(",", ".")
                } else {
                    // US/international format: 1,234.56
                    cleaned.replace(",", "")
                }
            }

            cleaned.contains(',') -> cleaned.replace(",", ".")
            else -> cleaned
        }

    val value = normalized.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return (value * 100.0).roundToLong()
}

internal fun UniBackendEngine.formatMoneyFromCents(cents: Long): String {
    val absolute = abs(cents)
    val units = absolute / 100
    val decimals = (absolute % 100).toString().padStart(2, '0')
    val sign = if (cents < 0) "-" else ""
    return "EUR $sign$units.$decimals"
}
