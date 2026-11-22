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
    fun recognizesBooleanAndLocalizedCurrentSessionMarkers() {
        assertTrue(json("""{"isCurrent":true}""").isExplicitCurrentDevice())
        assertTrue(json("""{"corrente":1}""").isExplicitCurrentDevice())
        assertTrue(json("""{"stato":"attuale"}""").isExplicitCurrentDevice())
    }

    @Test
    fun doesNotTreatOrdinaryActiveSessionAsCurrent() {
        assertFalse(json("""{"isCurrent":false,"stato":"active"}""").isExplicitCurrentDevice())
        assertEquals(false, json("""{"locale":false}""").explicitCurrentDeviceVerdict())
    }

    @Test
    fun fetchConnectedDevicesExtractsDeviceIdAndRespectsLocaleFlag() = runTest {
        val currentId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val remoteId = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val client = HttpClient(MockEngine { request ->
            assertEquals("/3_0/api/sincronizza.php", request.url.encodedPath)
            respond(
                """{
                    "timestamp": 123,
                    "data": [
                        {"device_id": "$currentId", "model": "Pixel 9", "platform": "android", "os_version": "15", "locale": true, "ultimo_accesso": "2026-11-21 15:00:00"},
                        {"device_id": "$remoteId", "model": "Pixel 9", "platform": "android", "os_version": "15", "locale": false, "ultimo_accesso": "2026-11-20 10:00:00"}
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
    fun disconnectAllOtherDevicesRevokesOnlyNonCurrentDeviceIdsWithTokenAndPassword() = runTest {
        val currentId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val remoteId = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val disconnectBodies = mutableListOf<JsonObject>()
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/3_0/api/sincronizza.php" -> respond(
                    """{
                        "timestamp": 123,
                        "data": [
                            {"device_id": "$currentId", "model": "Pixel 9", "locale": true},
                            {"device_id": "$remoteId", "model": "Galaxy S24", "locale": false}
                        ]
                    }""",
                    headers = headers,
                )
                "/3_0/api/disconnetti.php" -> {
                    val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                    disconnectBodies += body
                    respond("""{"esito":"ok"}""", HttpStatusCode.OK, headers)
                }
                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            UniBackendEngine(client).submitAllOtherDevicesDisconnection(user)
            assertEquals(1, disconnectBodies.size)
            val req = disconnectBodies.single()
            assertEquals("local-session-token", req["token"]?.jsonPrimitive?.content)
            assertEquals(remoteId, req["device_id"]?.jsonPrimitive?.content)
            assertEquals("secret-password", req["pass"]?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    @Test
    fun revokeSessionTicketCallsDisconnectEndpointWithSessionToken() = runTest {
        val disconnectBodies = mutableListOf<JsonObject>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("/3_0/api/disconnetti.php", request.url.encodedPath)
            disconnectBodies += Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            respond("""{"esito":"ok"}""", HttpStatusCode.OK, headers)
        })
        try {
            val storedUser = user.copy(username = null, password = null)
            val ticket = UniSessionTicketCodec.encode(storedUser)
            UniBackendEngine(client).revokeSessionTicket(ticket)
            assertEquals(1, disconnectBodies.size)
            assertEquals("local-session-token", disconnectBodies.single()["token"]?.jsonPrimitive?.content)
        } finally {
            client.close()
        }
    }

    private fun json(value: String): JsonObject = Json.parseToJsonElement(value) as JsonObject
}
