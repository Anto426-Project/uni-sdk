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

import com.anto426.unisdk.errors.*

import io.ktor.client.request.prepareGet
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlin.io.encoding.Base64

private const val MAX_TICKET_BYTES = 3 * 1024 * 1024

/** Keeps cookies/SID inside the transport origin, including redirects and HTML image links. */
internal suspend fun UniBackendEngine.downloadTransportTicketImage(
    sessionHandle: String,
    source: String,
): ByteArray {
    require(source.isNotBlank()) { UniSdkErrorCode.TICKET_IMAGE_SOURCE_MISSING.value }
    val ticketClient = client.config { followRedirects = false }
    try {
        var target = ticketImageUrl(ApiConfig.transportBase + "/", source)
        repeat(6) {
            if (target.startsWith("data:image/")) return decodeTicketDataUri(target)
            validateTicketUrl(target)
            var image: ByteArray? = null
            ticketClient.prepareGet(transportSessionAwareUrl(sessionHandle, target)) {
                transportHttpCookieHeaderOrNull(sessionHandle)?.let { header(HttpHeaders.Cookie, it) }
            }.execute { response ->
                if (response.status.value in 300..399) {
                    val location = response.headers[HttpHeaders.Location]
                        ?: error(UniSdkErrorCode.TICKET_REDIRECT_LOCATION_MISSING.value)
                    target = ticketImageUrl(target, location)
                } else {
                    check(response.status.isSuccess()) { UniSdkErrorCode.TICKET_DOWNLOAD_FAILED.value }
                    val bytes = response.bodyAsChannel().readRemaining((MAX_TICKET_BYTES + 1).toLong()).readByteArray()
                    require(bytes.size in 1..MAX_TICKET_BYTES) { UniSdkErrorCode.TICKET_IMAGE_SIZE_INVALID.value }
                    if (isTicketImage(bytes)) {
                        image = bytes
                    } else {
                        val contentType = response.headers[HttpHeaders.ContentType].orEmpty()
                        check(contentType.startsWith("text/html", ignoreCase = true)) { UniSdkErrorCode.TICKET_IMAGE_FORMAT_INVALID.value }
                        val images = ticketHtmlImageSources(bytes.decodeToString())
                        // Do not mistake a portal logo or an arbitrary image for the actual ticket.
                        check(images.size == 1) { UniSdkErrorCode.TICKET_IMAGE_AMBIGUOUS.value }
                        target = ticketImageUrl(target, images.single())
                    }
                }
            }
            image?.let { return it }
        }
        error(UniSdkErrorCode.TICKET_REDIRECT_LIMIT_EXCEEDED.value)
    } finally {
        ticketClient.close()
    }
}

internal fun ticketHtmlImageSources(html: String): List<String> =
    Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { tag ->
        Regex("""(?:\s|^)src\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
            .find(tag.value)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
            ?.replace("&amp;", "&")?.replace("&#38;", "&")
    }.distinct().toList()

private fun ticketImageUrl(base: String, source: String): String {
    if (source.startsWith("data:image/")) return source
    return URLBuilder(base).apply { takeFrom(source) }.buildString().also(::validateTicketUrl)
}

private fun validateTicketUrl(value: String) {
    val url = Url(value)
    require(url.protocol.name == "https" && url.host == Url(ApiConfig.transportBase).host &&
        url.port == 443 && url.user == null && url.password == null) { UniSdkErrorCode.TICKET_IMAGE_URL_UNTRUSTED.value }
}

private fun decodeTicketDataUri(value: String): ByteArray {
    require(value.length <= MAX_TICKET_BYTES * 4 / 3 + 100) { UniSdkErrorCode.TICKET_IMAGE_TOO_LARGE.value }
    require(value.substringBefore(',').endsWith(";base64")) { UniSdkErrorCode.TICKET_DATA_URI_UNSUPPORTED.value }
    return Base64.decode(value.substringAfter(',')).also {
        require(it.size in 1..MAX_TICKET_BYTES && isTicketImage(it)) { UniSdkErrorCode.TICKET_IMAGE_INVALID.value }
    }
}

internal fun isTicketImage(bytes: ByteArray): Boolean {
    fun has(vararg prefix: Int) = bytes.size >= prefix.size && prefix.indices.all { bytes[it].toInt() and 255 == prefix[it] }
    return has(137, 80, 78, 71, 13, 10, 26, 10) || has(255, 216, 255) ||
        has(71, 73, 70, 56) || (has(82, 73, 70, 70) && bytes.size >= 12 && bytes.copyOfRange(8, 12).decodeToString() == "WEBP")
}
