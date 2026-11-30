package com.anto426.unisdk.internal.session

import com.anto426.unisdk.UniClient
import com.anto426.unisdk.UniClientConfig
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.session.AuthenticationResult
import com.anto426.unisdk.session.SessionResumeResult
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import com.anto426.unisdk.session.UniSessionTicket
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AccountSwitchSessionRenewalTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun switchingAccountsAfterTokenRotationPreservesResumableSessionAndUsesDistinctDeviceUuids() = runTest {
        val deviceUuidsByToken = mutableMapOf<String, String>()
        var accountAActiveToken = "tok-a-1"
        val accountBActiveToken = "tok-b-1"
        var accountATokenExpiredOnce = false
        val ticketsBySession = mutableMapOf<UniSession, UniSessionTicket>()

        val mockClient = HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                val authHeader = request.headers[HttpHeaders.Authorization]
                val bearer = authHeader?.removePrefix("Bearer ")?.trim()
                val bodyText = request.body.toByteArray().decodeToString()
                val body = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()

                val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

                when {
                    path.endsWith("/sessione/attestazione/challenge") -> respond(
                        content = """{"data":{"verification_enabled":false}}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )

                    path.endsWith("/sessione/registra") -> {
                        val inner = json.parseToJsonElement(body!!["payload_json"]!!.jsonPrimitive.content).jsonObject
                        val user = inner["user"]!!.jsonPrimitive.content
                        if (user.startsWith("mario")) {
                            respond(
                                content = """{"data":{"profilo":{"username":"mario.rossi","nome":"Mario","cognome":"Rossi","matricola":"100001","mat_id":"101","ana_id":"901","cds_id":"10","dip_id":"1","nome_cds":"Informatica","token":"$accountAActiveToken","ttl":86400}}}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        } else {
                            respond(
                                content = """{"data":{"profilo":{"username":"luisa.bianchi","nome":"Luisa","cognome":"Bianchi","matricola":"200002","mat_id":"202","ana_id":"902","cds_id":"20","dip_id":"2","nome_cds":"Economia","token":"$accountBActiveToken","ttl":86400}}}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        }
                    }

                    path.endsWith("/sessione/aggiornaDeviceInfo") -> {
                        val uuid = body?.get("uuid")?.jsonPrimitive?.content
                        if (bearer != null && uuid != null) {
                            deviceUuidsByToken[bearer] = uuid
                        }
                        respond(content = """{"data":{"ok":true}}""", status = HttpStatusCode.OK, headers = jsonHeaders)
                    }

                    path.endsWith("/profilo/fototessera") -> respond(
                        content = """{"data":""}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )

                    path.endsWith("/carriera/tasse") -> {
                        if (bearer == "tok-a-1" && !accountATokenExpiredOnce) {
                            accountATokenExpiredOnce = true
                            respond(
                                content = """{"error":"TOKEN_EXPIRED","codice":-14}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = jsonHeaders,
                            )
                        } else if (bearer == accountAActiveToken) {
                            respond(
                                content = """{"data":{"tasse":[]}}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        } else {
                            respond(
                                content = """{"error":"SESSION_INVALID","codice":-9}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = jsonHeaders,
                            )
                        }
                    }

                    path.endsWith("/sessione/rinnovaSessione") -> {
                        val oldToken = body?.get("token")?.jsonPrimitive?.content
                        if (oldToken == "tok-a-1") {
                            accountAActiveToken = "tok-a-2"
                            // Server returns bare Cineca username even when user logged in with full email.
                            respond(
                                content = """{"data":{"username":"mario.rossi","token":"$accountAActiveToken","ttl":86400}}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        } else {
                            respond(
                                content = """{"error":"SESSION_INVALID","codice":-9}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = jsonHeaders,
                            )
                        }
                    }

                    path.endsWith("/sessione/dispositivi") -> {
                        if (bearer == accountAActiveToken || bearer == accountBActiveToken) {
                            respond(
                                content = """{"data":[{"id":"dev-1","local":true,"model":"Pixel"}]}""",
                                status = HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        } else {
                            respond(
                                content = """{"error":"SESSION_INVALID","codice":-9}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = jsonHeaders,
                            )
                        }
                    }

                    else -> respond(
                        content = """{"error":"NOT_FOUND"}""",
                        status = HttpStatusCode.NotFound,
                        headers = jsonHeaders,
                    )
                }
            },
        )

        val client = UniClient(
            UniClientConfig(
                httpClient = mockClient,
                onSessionTicketUpdated = { session, ticket ->
                    ticketsBySession[session] = ticket
                },
            ),
        )

        val credsA = UniCredentials("mario.rossi@studenti.unimol.it", "secret-a")
        val credsB = UniCredentials("luisa.bianchi@studenti.unimol.it", "secret-b")

        // 1. Login Account A
        val authA = assertIs<AuthenticationResult.Authenticated>(client.auth.login(credsA))
        var persistedTicketA = authA.ticket

        // 2. Trigger token rotation on Account A (tok-a-1 -> tok-a-2)
        client.taxes.loadTaxes(authA.session, credsA)
        val callbackTicketA = assertNotNull(ticketsBySession[authA.session])
        val exportedTicketA = client.auth.exportTicket(authA.session)
        assertEquals("tok-a-2", UniSessionTicketCodec.decode(callbackTicketA).token)
        assertEquals("tok-a-2", UniSessionTicketCodec.decode(exportedTicketA).token)
        assertEquals("tok-a-2", UniSessionTicketCodec.decode(exportedTicketA).careers.single().token)
        persistedTicketA = callbackTicketA

        // 3. Switch to Account B (closing Account A in-memory session)
        client.auth.closeSession(authA.session)
        val authB = assertIs<AuthenticationResult.Authenticated>(client.auth.login(credsB))

        // Distinct per-account UUIDs sent to aggiornaDeviceInfo
        val uuidA = assertNotNull(deviceUuidsByToken["tok-a-1"])
        val uuidB = assertNotNull(deviceUuidsByToken["tok-b-1"])
        assertNotEquals(uuidA, uuidB)

        // 4. Switch back to Account A using persisted rotated ticket (old tok-a-1 would fail with 401!)
        client.auth.closeSession(authB.session)
        val resumedA = assertIs<SessionResumeResult.Resumed>(client.auth.resumeSession(persistedTicketA, credsA))
        assertEquals(authA.profile.id, resumedA.profile.id)
        assertTrue(client.auth.isSessionValid(resumedA.session, credsA))

        // 5. Switch back to Account B using its stored ticket
        client.auth.closeSession(resumedA.session)
        val resumedB = assertIs<SessionResumeResult.Resumed>(client.auth.resumeSession(authB.ticket, credsB))
        assertEquals(authB.profile.id, resumedB.profile.id)
    }

    @Test
    fun requestSentWithReplacedTokenRetriesWithCurrentTokenInsteadOfSessionInvalid() = runTest {
        val seenBearers = mutableListOf<String>()
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        lateinit var raceEngine: UniBackendEngine
        var flipped = false
        val flipClient = HttpClient(
            MockEngine { request ->
                val bearer = request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")?.trim().orEmpty()
                seenBearers += bearer
                if (!flipped && bearer == "tok-1") {
                    flipped = true
                    raceEngine.recordReplacedToken("tok-1", "tok-2")
                    raceEngine.activeTokenOverride = "tok-2"
                    respond(
                        content = """{"error":"SESSION_INVALID","codice":-9}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                } else if (bearer == "tok-2") {
                    respond(
                        content = """{"data":{"tasse":[]}}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                } else {
                    respond(
                        content = """{"error":"SESSION_INVALID","codice":-9}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                }
            },
        )
        raceEngine = UniBackendEngine(flipClient)
        val user = BackendUser(
            id = "u1",
            displayName = "Mario Rossi",
            degreeName = "CS",
            isGuest = false,
            token = "tok-1",
            username = "175001",
            password = "secret",
        )
        val data = raceEngine.postV1Data(
            url = "https://app.unimol.it/api/v1/carriera/tasse",
            user = user,
        )
        assertNotNull(data)
        assertEquals(listOf("tok-1", "tok-2"), seenBearers)
        flipClient.close()
    }

    @Test
    fun transientUnauthorizedOnRenewalMapsToCinecaUnavailableAndNumericMatricolaAcceptsUsername() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        var transientFailure = true
        val mockClient = HttpClient(
            MockEngine {
                if (transientFailure) {
                    transientFailure = false
                    respond(
                        content = """{"msg":"Gateway timeout upstream"}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = jsonHeaders,
                    )
                } else {
                    respond(
                        content = """{"data":{"username":"m.rossi","token":"tok-renewed","ttl":3600}}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
            },
        )
        val engine = UniBackendEngine(mockClient)
        val userWithMatricolaLogin = BackendUser(
            id = "175001",
            displayName = "Mario Rossi",
            degreeName = "Informatica",
            isGuest = false,
            token = "tok-initial",
            username = "175001",
            password = "secret",
        )

        val err = assertFailsWith<UniSdkException> {
            engine.renewSessionToken(userWithMatricolaLogin, "tok-initial")
        }
        assertEquals(UniSdkErrorCode.CINECA_UNAVAILABLE, err.errorCode)

        val renewed = engine.renewSessionToken(userWithMatricolaLogin, "tok-initial")
        assertEquals("tok-renewed", renewed)
        mockClient.close()
    }
}
