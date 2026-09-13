package com.anto426.unisdk.backend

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
internal suspend fun RemoteUniBackendServiceEngine.downloadTransportTicketImage(
    sessionHandle: String,
    source: String,
): ByteArray {
    require(source.isNotBlank()) { "Ticket image source is missing" }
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
                        ?: error("Ticket redirect is missing its location")
                    target = ticketImageUrl(target, location)
                } else {
                    check(response.status.isSuccess()) { "Ticket download failed (${response.status.value})" }
                    val bytes = response.bodyAsChannel().readRemaining((MAX_TICKET_BYTES + 1).toLong()).readByteArray()
                    require(bytes.size in 1..MAX_TICKET_BYTES) { "Ticket image is empty or too large" }
                    if (isTicketImage(bytes)) {
                        image = bytes
                    } else {
                        val contentType = response.headers[HttpHeaders.ContentType].orEmpty()
                        check(contentType.startsWith("text/html", ignoreCase = true)) { "Ticket response is not an image" }
                        val images = ticketHtmlImageSources(bytes.decodeToString())
                        // Do not mistake a portal logo or an arbitrary image for the actual ticket.
                        check(images.size == 1) { "Ticket page does not contain a single identifiable image" }
                        target = ticketImageUrl(target, images.single())
                    }
                }
            }
            image?.let { return it }
        }
        error("Too many ticket redirects or nested pages")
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
        url.port == 443 && url.user == null && url.password == null) { "Untrusted ticket image URL" }
}

private fun decodeTicketDataUri(value: String): ByteArray {
    require(value.length <= MAX_TICKET_BYTES * 4 / 3 + 100) { "Ticket image is too large" }
    require(value.substringBefore(',').endsWith(";base64")) { "Unsupported ticket image data URI" }
    return Base64.decode(value.substringAfter(',')).also {
        require(it.size in 1..MAX_TICKET_BYTES && isTicketImage(it)) { "Invalid ticket image" }
    }
}

internal fun isTicketImage(bytes: ByteArray): Boolean {
    fun has(vararg prefix: Int) = bytes.size >= prefix.size && prefix.indices.all { bytes[it].toInt() and 255 == prefix[it] }
    return has(137, 80, 78, 71, 13, 10, 26, 10) || has(255, 216, 255) ||
        has(71, 73, 70, 56) || (has(82, 73, 70, 70) && bytes.size >= 12 && bytes.copyOfRange(8, 12).decodeToString() == "WEBP")
}
