package com.anto426.unisdk.internal.session

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.model.CareerType
import com.anto426.unisdk.model.LoginCareerOption
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CareerSelectionTest {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val challengeDisabled = """{"data":{"verification_enabled":false}}"""
    private val response = """{"data":{
        "carriere": [
            {"matricola":"001234","cds_id":"10","nome_cds":"Informatica"},
            {"matricola":"001234","cds_id":"11","nome_cds":"Matematica"}
        ],
        "profilo": {
            "matricola":"001234","cds_id":"11","nome_cds":"Matematica",
            "nome":"Anna","cognome":"Rossi","token":"fixture","ttl":86400
        }
    }}"""

    @Test
    fun selectedCareerUsesMatchingAuthenticatedProfileEvenWhenCatalogIsPresent() = runTest {
        val client = HttpClient(MockEngine {
            respond(
                if (it.url.encodedPath.endsWith("/challenge")) challengeDisabled else response,
                headers = headers,
            )
        })
        try {
            val selected = LoginCareerOption(
                displayName = "Anna Rossi",
                degreeName = "Matematica",
                matricola = "001234",
                cdsId = "11",
            )
            val result = UniBackendEngine(client).authenticateProfile(
                username = "anna",
                password = "secret",
                selectedCareer = selected,
            )
            assertEquals("11", assertIs<RemoteAuthenticationOutcome.Profile>(result).profile["cds_id"]?.toString()?.trim('"'))
        } finally {
            client.close()
        }
    }

    @Test
    fun initialLoginStillRequestsCareerSelection() = runTest {
        val client = HttpClient(MockEngine {
            respond(
                if (it.url.encodedPath.endsWith("/challenge")) challengeDisabled else response,
                headers = headers,
            )
        })
        try {
            val result = UniBackendEngine(client).authenticateProfile(
                username = "anna",
                password = "secret",
            )
            assertEquals(2, assertIs<RemoteAuthenticationOutcome.CareerSelectionRequired>(result).careers.size)
        } finally {
            client.close()
        }
    }

    @Test
    fun mismatchedCareerCannotBeActivatedWithoutMatchingServerProfile() = runTest {
        var requests = 0
        val selected = LoginCareerOption(
            displayName = "Anna Rossi", degreeName = "Matematica", matricola = "001234", cdsId = "11",
        )
        val firstResponse = """{"data":{
            "carriere": [
                {"matricola":"001234","cds_id":"10","nome_cds":"Informatica"},
                {"matricola":"001234","cds_id":"11","nome_cds":"Matematica"}
            ],
            "profilo": {
                "matricola":"001234","cds_id":"10","nome_cds":"Informatica",
                "nome":"Anna","cognome":"Rossi","token":"fixture"
            }
        }}"""
        val client = HttpClient(MockEngine {
            val challenge = it.url.encodedPath.endsWith("/challenge")
            if (!challenge) requests++
            respond(
                if (challenge) challengeDisabled else firstResponse,
                headers = headers,
            )
        })
        try {
            val result = UniBackendEngine(client).authenticateProfile(
                username = "anna", password = "secret", selectedCareer = selected,
            )
            assertIs<RemoteAuthenticationOutcome.CareerSelectionRequired>(result)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun professorIdentityIgnoresPortalLabelChanges() = runTest {
        var requests = 0
        val professorResponse = """{"data":{
            "carriere": [
                {"matricola":"001234","cds_id":"10","nome_cds":"Informatica"},
                {"id_docente":"42","dip_id":"7","nome_cds":"Docenza"}
            ],
            "profilo": {
                "id_docente":"42","dip_id":"7","nome_cds":"Insegnamento",
                "nome_dip":"Dipartimento rinominato","nome":"Anna","cognome":"Rossi",
                "token":"fixture"
            }
        }}"""
        val client = HttpClient(MockEngine {
            val challenge = it.url.encodedPath.endsWith("/challenge")
            if (!challenge) requests++
            respond(
                if (challenge) challengeDisabled else professorResponse,
                headers = headers,
            )
        })
        try {
            val selected = LoginCareerOption(
                displayName = "Anna Rossi", degreeName = "Docenza", teacherId = "42", dipId = "7",
                type = CareerType.PROFESSOR,
            )
            val result = UniBackendEngine(client).authenticateProfile(
                username = "anna", password = "secret", selectedCareer = selected,
            )
            assertEquals(1, requests)
            assertEquals("42", assertIs<RemoteAuthenticationOutcome.Profile>(result).profile["id_docente"]?.toString()?.trim('"'))
        } finally {
            client.close()
        }
    }
}
