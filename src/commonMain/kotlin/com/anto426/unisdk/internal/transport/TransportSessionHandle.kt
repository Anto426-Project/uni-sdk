package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.update.*

import io.ktor.http.URLBuilder
import io.ktor.http.Url

private const val TRANSPORT_SID_SESSION_PREFIX = "__transport_sid_home__:"

internal fun transportHttpCookieHeaderOrNull(sessionHandle: String): String? {
    val trimmed = sessionHandle.trim()
    if (trimmed.startsWith("PHPSESSID=", ignoreCase = true) &&
        trimmed.substringAfter('=').isNotBlank()
    ) {
        return trimmed
    }
    if (trimmed.contains("|cookie:")) {
        val cookiePart = trimmed.substringAfter("|cookie:").trim()
        if (cookiePart.startsWith("PHPSESSID=", ignoreCase = true) &&
            cookiePart.substringAfter('=').isNotBlank()
        ) {
            return cookiePart
        }
    }
    return null
}

internal fun transportSessionAwareUrl(sessionHandle: String, rawUrl: String): String {
    val absoluteUrl = transportAbsoluteUrlOrNull(rawUrl) ?: return rawUrl.trim()
    val trimmedHandle = sessionHandle.trim()
    val handleWithoutCookie = if (trimmedHandle.contains("|cookie:")) {
        trimmedHandle.substringBefore("|cookie:")
    } else {
        trimmedHandle
    }
    if (!handleWithoutCookie.startsWith(TRANSPORT_SID_SESSION_PREFIX)) {
        return absoluteUrl
    }

    val homeUrl =
        handleWithoutCookie.removePrefix(TRANSPORT_SID_SESSION_PREFIX)
            .trim()
            .takeIf { it.isNotBlank() }
            ?: return absoluteUrl
    val sessionUrl = runCatching { Url(homeUrl) }.getOrNull() ?: return absoluteUrl
    val sid = sessionUrl.parameters["sid"]?.trim().takeIf { !it.isNullOrBlank() } ?: return absoluteUrl
    val username = sessionUrl.parameters["username"]?.trim().takeIf { !it.isNullOrBlank() }

    val targetBuilder = runCatching { URLBuilder(absoluteUrl) }.getOrNull() ?: return absoluteUrl
    val transportHost = runCatching { Url(ApiConfig.transportBase).host }.getOrNull()
    if (!transportHost.isNullOrBlank() &&
        !targetBuilder.host.equals(transportHost, ignoreCase = true)
    ) {
        return absoluteUrl
    }

    if (targetBuilder.parameters["sid"].isNullOrBlank()) {
        targetBuilder.parameters.append("sid", sid)
    }
    if (!username.isNullOrBlank() && targetBuilder.parameters["username"].isNullOrBlank()) {
        targetBuilder.parameters.append("username", username)
    }
    return targetBuilder.buildString()
}

internal fun transportFormUrl(rawUrl: String): String {
    return transportAbsoluteUrlOrNull(rawUrl) ?: rawUrl.trim()
}

private fun transportAbsoluteUrlOrNull(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) {
        return null
    }
    return when {
        trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed

        trimmed.startsWith("/") -> "${ApiConfig.transportBase}$trimmed"
        else -> "${ApiConfig.transportBase}/${trimmed.trimStart('/')}"
    }
}
