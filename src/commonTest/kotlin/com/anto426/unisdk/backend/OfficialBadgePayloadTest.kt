package com.anto426.unisdk.backend

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.*
import com.anto426.unisdk.backend.model.BackendUser
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest

class OfficialBadgePayloadTest {
    @Test fun officialFieldOrderPreservesCompoundNamesCaseAndLeadingZeroes() {
        assertEquals("001234|DE ROSSI|Anna Maria|Scienze e Tecnologie", officialBadgePayload(buildJsonObject {
            put("matricola", "001234"); put("cognome", "DE ROSSI"); put("nome", "Anna Maria"); put("nome_cds", "Scienze e Tecnologie")
        }))
    }

    @Test fun missingStructuredFieldsNeverFallBackToTheDisplayName() {
        assertNull(officialBadgePayload(buildJsonObject { put("matricola", "001234"); put("displayName", "Invented Name") }))
    }

    @Test fun oldSessionRecoversStructuredBadgeFromAuthenticatedProfile() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/3_0/api/getSession.php", request.url.encodedPath)
            respond("""{"profilo":{"matricola":"001234","nome":"Anna Maria","cognome":"DE ROSSI","nome_cds":"Informatica","cds_id":"10","token":"fixture"}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val user = BackendUser("user", "UI alias must not be used", false, "Informatica", matricola = "001234", cdsId = "10", token = "fixture")
            assertEquals("001234|DE ROSSI|Anna Maria|Informatica", RemoteUniBackendServiceEngine(client).loadOfficialBadgeFromSession(user))
        } finally { client.close() }
    }

    @Test fun profileFromAnotherCareerCannotProduceTheBadge() {
        val user = BackendUser("user", "UI alias", false, "Informatica", matricola = "001234", cdsId = "10")
        assertNull(officialBadgePayloadForUser(buildJsonObject {
            put("matricola", "001234"); put("cognome", "ROSSI"); put("nome", "Anna"); put("nome_cds", "Matematica"); put("cds_id", "11")
        }, user))
    }
}
