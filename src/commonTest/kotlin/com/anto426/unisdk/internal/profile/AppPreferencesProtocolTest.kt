package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.CloudPreferencesSaveResult
import com.anto426.unisdk.model.CloudPreferencesUpdate
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

class AppPreferencesProtocolTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(
        id = "u1",
        displayName = "Test User",
        degreeName = "CS",
        isGuest = false,
        token = "session-token",
        username = "student",
        password = "secret",
    )

    @Test
    fun fetchCloudPreferencesUsesV1PreferenzeEndpointWithLeggiAction() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/app/preferenze", request.url.encodedPath)
            assertEquals("Bearer session-token", request.headers[HttpHeaders.Authorization])
            assertEquals("2", request.headers[ApiConfig.sessionProtocolHeader])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("leggi", body["azione"]?.jsonPrimitive?.content)
            assertNull(body["token"])
            respond(
                """{"data":{"aggiornato_il":1730000123,"preferenze":{"tema":"dark","lingua":"en","news_da_leggere":true}}}""",
                headers = headers,
            )
        })
        try {
            val snapshot = UniBackendEngine(client).fetchCloudPreferences(user)
            assertEquals(1730000123L, snapshot.version)
            assertEquals("dark", snapshot.theme)
            assertEquals("en", snapshot.language)
            assertEquals("true", snapshot.extraValues["news_da_leggere"])
        } finally {
            client.close()
        }
    }

    @Test
    fun saveCloudPreferencesSendsBaseGestiteAndOmitsSystemDefaults() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/app/preferenze", request.url.encodedPath)
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("salva", body["azione"]?.jsonPrimitive?.content)
            assertEquals("42", body["base"]?.jsonPrimitive?.content)
            assertFalse(body["base"]?.jsonPrimitive?.isString ?: true, "base must be a JSON integer")
            assertEquals(
                listOf("tema", "lingua"),
                body["gestite"]?.jsonArray?.map { it.jsonPrimitive.content },
            )
            val prefs = body["preferenze"]!!.jsonObject
            assertEquals("dark", prefs["tema"]?.jsonPrimitive?.content)
            assertNull(prefs["lingua"])
            respond("""{"data":{"aggiornato_il":99}}""", headers = headers)
        })
        try {
            val result = UniBackendEngine(client).saveCloudPreferences(
                user,
                CloudPreferencesUpdate(
                    baseVersion = 42L,
                    theme = "dark",
                    language = "system",
                ),
            )
            val saved = assertIs<CloudPreferencesSaveResult.Saved>(result)
            assertEquals(99L, saved.version)
        } finally {
            client.close()
        }
    }

    @Test
    fun saveCloudPreferencesReturnsConflictSnapshotOnHttp409() = runTest {
        val client = HttpClient(MockEngine {
            respond(
                """{"error":"CONFLICT","data":{"aggiornato_il":150,"preferenze":{"tema":"light","lingua":"it"}}}""",
                HttpStatusCode.Conflict,
                headers,
            )
        })
        try {
            val result = UniBackendEngine(client).saveCloudPreferences(
                user,
                CloudPreferencesUpdate(baseVersion = 42L, theme = "dark", language = "en"),
            )
            val conflict = assertIs<CloudPreferencesSaveResult.Conflict>(result)
            assertEquals(150L, conflict.serverSnapshot.version)
            assertEquals("light", conflict.serverSnapshot.theme)
            assertEquals("it", conflict.serverSnapshot.language)
        } finally {
            client.close()
        }
    }
}
