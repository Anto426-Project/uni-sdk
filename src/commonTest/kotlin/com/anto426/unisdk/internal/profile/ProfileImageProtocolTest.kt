package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.uniSdkErrorCode
import com.anto426.unisdk.internal.engine.UniBackendEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProfileImageProtocolTest {
    @Test
    fun loadsBase64DataUriImage() = runTest {
        val client = HttpClient(MockEngine { error("No HTTP request expected") })
        try {
            val bytes = UniBackendEngine(client).loadProfileImageBySource("data:image/png;base64,iVBORw0K")
            assertContentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10), bytes)
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectsOversizedImagePayload() = runTest {
        val oversized = ByteArray(3 * 1024 * 1024 + 1)
        val client = HttpClient(MockEngine {
            respond(
                content = oversized,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
            )
        })
        try {
            val error = assertFailsWith<IllegalArgumentException> {
                UniBackendEngine(client).loadProfileImageBySource("https://app.unimol.it/photo.jpg")
            }
            assertEquals(UniSdkErrorCode.PROFILE_IMAGE_TOO_LARGE, error.uniSdkErrorCode())
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectsRedirectToUntrustedHost() = runTest {
        val client = HttpClient(MockEngine { request ->
            when (request.url.host) {
                "app.unimol.it" -> respond(
                    content = "",
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://evil.example.com/avatar.jpg"),
                )
                "evil.example.com" -> respond(
                    content = byteArrayOf(1, 2, 3, 4),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
                )
                else -> error("Unexpected host: ${request.url.host}")
            }
        }) {
            followRedirects = true
        }
        try {
            val error = assertFailsWith<IllegalArgumentException> {
                UniBackendEngine(client).loadProfileImageBySource("https://app.unimol.it/photo.jpg")
            }
            assertEquals(UniSdkErrorCode.PROFILE_IMAGE_HOST_UNTRUSTED, error.uniSdkErrorCode())
        } finally {
            client.close()
        }
    }
}
