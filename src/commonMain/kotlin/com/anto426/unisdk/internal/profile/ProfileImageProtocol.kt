@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.anto426.unisdk.internal.profile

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
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlin.io.encoding.Base64

private const val MAX_PROFILE_IMAGE_BYTES = 3 * 1024 * 1024

internal suspend fun UniBackendEngine.loadProfileImageBySource(source: String): ByteArray {
    val normalized = source.trim()
    require(normalized.isNotEmpty()) { UniSdkErrorCode.PROFILE_IMAGE_SOURCE_MISSING.value }

    if (normalized.startsWith("data:image/", ignoreCase = true)) {
        val separator = normalized.indexOf(',')
        require(separator > 0 && normalized.substring(0, separator).contains(";base64", ignoreCase = true)) {
            UniSdkErrorCode.PROFILE_IMAGE_DATA_URI_UNSUPPORTED.value
        }
        return Base64.decode(normalized.substring(separator + 1)).also(::validateProfileImageSize)
    }

    val url = Url(normalized)
    require(url.protocol.name.equals("https", ignoreCase = true)) { UniSdkErrorCode.PROFILE_IMAGE_HTTPS_REQUIRED.value }
    require(url.host.lowercase() in ALLOWED_PROFILE_IMAGE_HOSTS) { UniSdkErrorCode.PROFILE_IMAGE_HOST_UNTRUSTED.value }

    val response = client.get(url)
    check(response.status.isSuccess()) { UniSdkErrorCode.PROFILE_IMAGE_REQUEST_FAILED.value }
    response.headers["Content-Type"]?.let { contentType ->
        require(contentType.substringBefore(';').trim().startsWith("image/", ignoreCase = true)) {
            UniSdkErrorCode.PROFILE_IMAGE_CONTENT_TYPE_INVALID.value
        }
    }
    return response.bodyAsBytes().also(::validateProfileImageSize)
}

private fun validateProfileImageSize(bytes: ByteArray) {
    require(bytes.isNotEmpty()) { UniSdkErrorCode.PROFILE_IMAGE_EMPTY.value }
    require(bytes.size <= MAX_PROFILE_IMAGE_BYTES) { UniSdkErrorCode.PROFILE_IMAGE_TOO_LARGE.value }
}

private val ALLOWED_PROFILE_IMAGE_HOSTS =
    setOf(
        "app.unimol.it",
        "unimol.esse3.cineca.it",
    )
