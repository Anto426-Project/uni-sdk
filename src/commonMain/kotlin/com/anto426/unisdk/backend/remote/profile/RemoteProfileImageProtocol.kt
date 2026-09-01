@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.anto426.unisdk.backend.remote.profile

import com.anto426.unisdk.backend.RemoteUniBackendServiceEngine
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlin.io.encoding.Base64

private const val MAX_PROFILE_IMAGE_BYTES = 3 * 1024 * 1024

internal suspend fun RemoteUniBackendServiceEngine.loadProfileImageBySource(source: String): ByteArray {
    val normalized = source.trim()
    require(normalized.isNotEmpty()) { "Profile image source cannot be blank" }

    if (normalized.startsWith("data:image/", ignoreCase = true)) {
        val separator = normalized.indexOf(',')
        require(separator > 0 && normalized.substring(0, separator).contains(";base64", ignoreCase = true)) {
            "Unsupported profile image data URI"
        }
        return Base64.decode(normalized.substring(separator + 1)).also(::validateProfileImageSize)
    }

    val url = Url(normalized)
    require(url.protocol.name.equals("https", ignoreCase = true)) { "Profile images require HTTPS" }
    require(url.host.lowercase() in ALLOWED_PROFILE_IMAGE_HOSTS) { "Untrusted profile image host" }

    val response = client.get(url)
    check(response.status.isSuccess()) { "Profile image request failed (${response.status.value})" }
    response.headers["Content-Type"]?.let { contentType ->
        require(contentType.substringBefore(';').trim().startsWith("image/", ignoreCase = true)) {
            "Profile image response has an invalid content type"
        }
    }
    return response.bodyAsBytes().also(::validateProfileImageSize)
}

private fun validateProfileImageSize(bytes: ByteArray) {
    require(bytes.isNotEmpty()) { "Profile image is empty" }
    require(bytes.size <= MAX_PROFILE_IMAGE_BYTES) { "Profile image is too large" }
}

private val ALLOWED_PROFILE_IMAGE_HOSTS =
    setOf(
        "app.unimol.it",
        "unimol.esse3.cineca.it",
    )
