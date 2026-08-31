package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.remote.update.isInstalledVersionBelowMinimum
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class AppUpdateVersionPolicyTest {
    private val engine = RemoteUniBackendServiceEngine(HttpClient(MockEngine { respondOk() }))

    @Test
    fun semanticMinorVersionsAreComparedNumerically() {
        assertTrue(engine.isInstalledVersionBelowMinimum("1.9", "1.10"))
        assertFalse(engine.isInstalledVersionBelowMinimum("1.10", "1.9"))
    }

    @Test
    fun versionPrefixesAndMissingSegmentsAreSupported() {
        assertTrue(engine.isInstalledVersionBelowMinimum("v2.0", "2.0.1"))
        assertFalse(engine.isInstalledVersionBelowMinimum("2.1.0-beta", "2.1"))
    }

    @Test
    fun unknownVersionsNeverForceAnUpdate() {
        assertFalse(engine.isInstalledVersionBelowMinimum(null, "2.0"))
        assertFalse(engine.isInstalledVersionBelowMinimum("unknown", "2.0"))
    }

    @Test
    fun manifestWithoutVersionCodeFallsBackToSemanticVersion() = runTest {
        val client =
            HttpClient(
                MockEngine {
                    respond(
                        content =
                            """{
                              "channels": {"stable": {"release": {
                                "latestVersion": "1.5.1",
                                "minSupportedVersion": "1.1.0",
                                "minSupportedVersionCode": 7,
                                "mandatory": false,
                                "downloadUrl": "https://example.invalid/app.apk"
                              }}}
                            }""".trimIndent(),
                        status = HttpStatusCode.OK,
                    )
                },
            )
        val service = RemoteUniBackendService(client)

        val info = service.loadAppUpdateInfo("1.2.0", 5, "stable") ?: error("Missing update")

        assertTrue(info.isUpdateAvailable)
        assertEquals(7, info.minSupportedVersionCode)
        service.close()
        client.close()
    }
}
