package com.anto426.unisdk.internal.logging

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.platform.currentEpochMillis

internal object AppLog {
    private const val PREFIX = "UNISDK"
    private val sensitiveKeyParts =
        listOf("authorization", "cookie", "credential", "password", "secret", "session", "sid", "token")

    var debugEnabled: Boolean = false

    fun d(tag: String, message: String, data: Map<String, Any?> = emptyMap()) {
        if (!debugEnabled) {
            return
        }
        print(level = "D", tag = tag, message = message, data = data)
    }

    fun i(tag: String, message: String, data: Map<String, Any?> = emptyMap()) {
        print(level = "I", tag = tag, message = message, data = data)
    }

    fun w(tag: String, message: String, data: Map<String, Any?> = emptyMap()) {
        print(level = "W", tag = tag, message = message, data = data)
    }

    fun e(
        tag: String,
        message: String,
        data: Map<String, Any?> = emptyMap(),
        error: Throwable? = null,
    ) {
        print(level = "E", tag = tag, message = message, data = data, error = error)
    }

    fun mask(value: String?): String {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) {
            return "-"
        }
        if (raw.length <= 4) {
            return "***"
        }
        if (raw.length <= 8) {
            return "${raw.take(1)}***${raw.takeLast(1)}"
        }
        return "${raw.take(2)}***${raw.takeLast(2)}"
    }

    private fun print(
        level: String,
        tag: String,
        message: String,
        data: Map<String, Any?>,
        error: Throwable? = null,
    ) {
        val payload =
            data.entries.joinToString(separator = " ") { (key, value) ->
                val rendered = if (key.isSensitive()) "[REDACTED]" else sanitize(value)
                "$key=$rendered"
            }
        val line =
            buildString {
                append("[")
                append(PREFIX)
                append("][")
                append(level)
                append("][")
                append(currentEpochMillis())
                append("][")
                append(tag)
                append("] ")
                append(sanitize(message))
                if (payload.isNotBlank()) {
                    append(" | ")
                    append(payload)
                }
            }
        writePlatformLog(level, PREFIX, line)
        if (error != null) {
            writePlatformLog(
                level,
                PREFIX,
                "[$PREFIX][$level][${currentEpochMillis()}][$tag] type=${sanitize(error::class.simpleName)}",
            )
        }
    }

    private fun sanitize(value: Any?): String {
        return value
            ?.toString()
            ?.replace("\n", "\\n")
            ?.replace("\r", "\\r")
            ?.replace(SENSITIVE_ASSIGNMENT) { match ->
                "${match.groupValues[1]}=[REDACTED]"
            }
            ?: "null"
    }

    private fun String.isSensitive(): Boolean {
        val normalized = lowercase()
        return sensitiveKeyParts.any(normalized::contains)
    }

    private val SENSITIVE_ASSIGNMENT =
        Regex("(?i)\\b(authorization|cookie|credential|password|secret|session|sid|token)\\s*[=:]\\s*[^\\s|,;]+")
}
