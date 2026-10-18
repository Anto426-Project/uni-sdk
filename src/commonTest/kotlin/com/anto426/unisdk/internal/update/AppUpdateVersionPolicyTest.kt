package com.anto426.unisdk.internal.update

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
import com.anto426.unisdk.internal.transport.*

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
    private val engine = UniBackendEngine(HttpClient(MockEngine { respondOk() }))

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
    @Test
    fun legacyBetaPreferenceMigratesToSingleReleaseWithoutDowngrading() = runTest {
        val client = HttpClient(MockEngine { respond("""{
          "channels": {
            "stable": {"release": {"latestVersion":"1.8.9", "latestVersionCode":199,
              "minSupportedVersion":"1.8.5", "minSupportedVersionCode":195, "mandatory":true}}
          }
        }""", HttpStatusCode.OK) })
        val service = RemoteUniBackendService(client)
        try {
            val outdated = service.loadAppUpdateInfo("1.8.8-beta", 198, "beta")!!
            assertEquals("stable", outdated.channel)
            assertTrue(outdated.isUpdateAvailable)
            assertTrue(outdated.isMandatory)
            val newer = service.loadAppUpdateInfo("2.0", 200, "beta")!!
            assertFalse(newer.isUpdateAvailable)
            assertFalse(newer.isMandatory)
        } finally { service.close(); client.close() }
    }

    @Test
    fun minimumBuildCodeTakesPriorityOverMarketingVersion() = runTest {
        val client = HttpClient(MockEngine { respond("""{
          "latestVersion":"3.0", "latestVersionCode":201, "minSupportedVersion":"2.5",
          "minSupportedVersionCode":195, "mandatory":false
        }""", HttpStatusCode.OK) })
        val service = RemoteUniBackendService(client)
        try {
            val info = service.loadAppUpdateInfo("2.0", 200, "stable")!!
            assertTrue(info.isUpdateAvailable)
            assertFalse(info.isMandatory)
        } finally { service.close(); client.close() }
    }

}
