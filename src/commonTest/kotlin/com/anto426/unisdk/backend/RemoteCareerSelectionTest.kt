package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.remote.auth.authenticateProfile
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RemoteCareerSelectionTest {
    private val response = """{
        "carriere": [
            {"matricola":"001234","cds_id":"10","nome_cds":"Informatica"},
            {"matricola":"001234","cds_id":"11","nome_cds":"Matematica"}
        ],
        "profilo": {
            "matricola":"001234","cds_id":"11","nome_cds":"Matematica",
            "nome":"Anna","cognome":"Rossi","token":"fixture"
        }
    }"""

    @Test
    fun selectedCareerUsesMatchingAuthenticatedProfileEvenWhenCatalogIsPresent() = runTest {
        val client = HttpClient(MockEngine {
            respond(response, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val selected = LoginCareerOption(
                displayName = "Anna Rossi",
                degreeName = "Matematica",
                matricola = "001234",
                cdsId = "11",
            )
            val result = RemoteUniBackendServiceEngine(client).authenticateProfile(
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
            respond(response, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val result = RemoteUniBackendServiceEngine(client).authenticateProfile(
                username = "anna",
                password = "secret",
            )
            assertEquals(2, assertIs<RemoteAuthenticationOutcome.CareerSelectionRequired>(result).careers.size)
        } finally {
            client.close()
        }
    }

    @Test
    fun selectedCareerContinuesPastCatalogToTheActivatedProfile() = runTest {
        var requests = 0
        val selected = LoginCareerOption(
            displayName = "Anna Rossi", degreeName = "Matematica", matricola = "001234", cdsId = "11",
        )
        val firstResponse = """{
            "carriere": [
                {"matricola":"001234","cds_id":"10","nome_cds":"Informatica"},
                {"matricola":"001234","cds_id":"11","nome_cds":"Matematica"}
            ],
            "profilo": {
                "matricola":"001234","cds_id":"10","nome_cds":"Informatica",
                "nome":"Anna","cognome":"Rossi","token":"fixture"
            }
        }"""
        val client = HttpClient(MockEngine {
            requests++
            respond(
                if (requests == 1) firstResponse else response,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        try {
            val result = RemoteUniBackendServiceEngine(client).authenticateProfile(
                username = "anna", password = "secret", selectedCareer = selected,
            )
            assertEquals(2, requests)
            assertEquals("11", assertIs<RemoteAuthenticationOutcome.Profile>(result).profile["cds_id"]?.toString()?.trim('"'))
        } finally {
            client.close()
        }
    }

    @Test
    fun professorIdentityIgnoresPortalLabelChanges() = runTest {
        var requests = 0
        val response = """{
            "carriere": [
                {"matricola":"001234","cds_id":"10","nome_cds":"Informatica"},
                {"id_docente":"42","dip_id":"7","nome_cds":"Docenza"}
            ],
            "profilo": {
                "id_docente":"42","dip_id":"7","nome_cds":"Insegnamento",
                "nome_dip":"Dipartimento rinominato","nome":"Anna","cognome":"Rossi",
                "token":"fixture"
            }
        }"""
        val client = HttpClient(MockEngine {
            requests++
            respond(response, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val selected = LoginCareerOption(
                displayName = "Anna Rossi", degreeName = "Docenza", teacherId = "42", dipId = "7",
                type = com.anto426.unisdk.backend.model.BackendCareerType.PROFESSOR,
            )
            val result = RemoteUniBackendServiceEngine(client).authenticateProfile(
                username = "anna", password = "secret", selectedCareer = selected,
            )
            assertEquals(1, requests)
            assertEquals("42", assertIs<RemoteAuthenticationOutcome.Profile>(result).profile["id_docente"]?.toString()?.trim('"'))
        } finally {
            client.close()
        }
    }
}
