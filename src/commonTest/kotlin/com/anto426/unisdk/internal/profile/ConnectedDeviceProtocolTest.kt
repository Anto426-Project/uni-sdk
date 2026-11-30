package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.UniClient
import com.anto426.unisdk.UniClientConfig
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.UniSessionTicketCodec
import com.anto426.unisdk.platform.AppInfo
import com.anto426.unisdk.platform.AppInfoProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectedDeviceProtocolTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(
        id = "u1",
        displayName = "Test User",
        degreeName = "CS",
        isGuest = false,
        token = "local-session-token",
        username = "student",
        password = "secret-password",
    )

    @Test
    fun recognizesV1LocalAndLegacyCurrentSessionMarkers() {
        assertTrue(json("""{"local":true}""").isExplicitCurrentDevice())
        assertTrue(json("""{"isCurrent":true}""").isExplicitCurrentDevice())
        assertTrue(json("""{"corrente":1}""").isExplicitCurrentDevice())
        assertTrue(json("""{"stato":"attuale"}""").isExplicitCurrentDevice())
    }

    @Test
    fun doesNotTreatOrdinaryActiveSessionAsCurrent() {
        assertFalse(json("""{"local":false,"stato":"active"}""").isExplicitCurrentDevice())
        assertEquals(false, json("""{"local":false}""").explicitCurrentDeviceVerdict())
    }

    @Test
    fun fetchConnectedDevicesUsesV1DispositiviEndpointWithBearerAuth() = runTest {
        val currentId = "dev-current-1"
        val remoteId = "dev-remote-2"
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/sessione/dispositivi", request.url.encodedPath)
            assertEquals("Bearer local-session-token", request.headers[HttpHeaders.Authorization])
            assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
            respond(
                """{
                    "data": [
                        {"id": "$currentId", "model": "Pixel 9", "platform": "android", "osVersion": "15", "appVersion": "4.0.0", "local": true, "lastLogin": "2026-11-28 11:00:00"},
                        {"id": "$remoteId", "model": "Galaxy S24", "platform": "android", "osVersion": "14", "appVersion": "4.0.0", "local": false, "lastLogin": "2026-11-20 10:00:00"}
                    ]
                }""",
                headers = headers,
            )
        })
        try {
            val devices = UniBackendEngine(client).fetchConnectedDevices(user)
            assertEquals(2, devices.size)
            val current = devices.first { it.isCurrentDevice }
            val remote = devices.first { !it.isCurrentDevice }
            assertEquals(currentId, current.token)
            assertEquals(remoteId, remote.token)
        } finally {
            client.close()
        }
    }

    @Test
    fun disconnectAllOtherDevicesRevokesOnlyNonCurrentDeviceIdsWithBearerAndNoPassword() = runTest {
        val currentId = 101L
        val remoteId = 202L
        val disconnectBodies = mutableListOf<JsonObject>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer local-session-token", request.headers[HttpHeaders.Authorization])
            when (request.url.encodedPath) {
                "/api/v1/sessione/dispositivi" -> respond(
                    """{
                        "data": [
                            {"id": $currentId, "model": "Pixel 9", "local": true},
                            {"id": $remoteId, "model": "Galaxy S24", "local": false}
                        ]
                    }""",
                    headers = headers,
                )
                "/api/v1/sessione/disconnetti" -> {
                    val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                    disconnectBodies += body
                    respond("""{"data":{"msg":"Disconnesso"}}""", HttpStatusCode.OK, headers)
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            UniBackendEngine(client).submitAllOtherDevicesDisconnection(user)
            assertEquals(1, disconnectBodies.size)
            val req = disconnectBodies.single()
            val deviceId = req["device_id"]?.jsonPrimitive
            assertEquals(remoteId.toString(), deviceId?.content)
            assertFalse(deviceId?.isString ?: true, "device_id must be serialized as JSON integer when numeric")
            assertNull(req["token"])
            assertNull(req["pass"])
            assertNull(req["uuid"])
        } finally {
            client.close()
        }
    }

    @Test
    fun revokeSessionTicketCallsV1DisconnettiWithBearerHeader() = runTest {
        val disconnectBodies = mutableListOf<JsonObject>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/sessione/disconnetti", request.url.encodedPath)
            assertEquals("Bearer local-session-token", request.headers[HttpHeaders.Authorization])
            disconnectBodies += Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond("""{"data":{"msg":"Disconnesso"}}""", HttpStatusCode.OK, headers)
        })
        try {
            val storedUser = user.copy(username = null, password = null)
            val ticket = UniSessionTicketCodec.encode(storedUser)
            val uniClient = UniClient(UniClientConfig(httpClient = client))
            try {
                uniClient.auth.revokeSessionTicket(ticket)
            } finally {
                uniClient.close()
            }
            assertEquals(1, disconnectBodies.size)
            assertNull(disconnectBodies.single()["token"])
        } finally {
            client.close()
        }
    }

    @Test
    fun updateDeviceInfoReportsProtocolAppVersionAndScopesUuidByApplicationId() = runTest {
        val previousInfo = AppInfoProvider.current
        val capturedPayloads = mutableListOf<JsonObject>()
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/api/v1/sessione/aggiornaDeviceInfo") {
                capturedPayloads += Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            }
            respond("""{"data":{"ok":true}}""", HttpStatusCode.OK, headers)
        })
        try {
            AppInfoProvider.initialize(
                AppInfo(versionName = "2.2.1", applicationId = "com.anto426.uniapp", isDebuggable = false),
            )
            UniBackendEngine(client).updateDeviceInfoIfNeeded(user)

            AppInfoProvider.initialize(
                AppInfo(versionName = "2.2.1-debug", applicationId = "com.anto426.uniapp.debug", isDebuggable = true),
            )
            UniBackendEngine(client).updateDeviceInfoIfNeeded(user)

            assertEquals(2, capturedPayloads.size)
            assertEquals(ApiConfig.protocolAppVersion, capturedPayloads[0]["appVersion"]?.jsonPrimitive?.content)
            assertEquals(ApiConfig.protocolAppVersion, capturedPayloads[1]["appVersion"]?.jsonPrimitive?.content)
            val releaseUuid = capturedPayloads[0]["uuid"]?.jsonPrimitive?.content
            val debugUuid = capturedPayloads[1]["uuid"]?.jsonPrimitive?.content
            assertNotEquals(releaseUuid, debugUuid)
        } finally {
            AppInfoProvider.initialize(previousInfo)
            client.close()
        }
    }

    private fun json(value: String): JsonObject = Json.parseToJsonElement(value) as JsonObject
}
