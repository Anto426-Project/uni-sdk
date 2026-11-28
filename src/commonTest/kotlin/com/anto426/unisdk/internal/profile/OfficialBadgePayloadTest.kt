package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.internal.session.BackendUser
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OfficialBadgePayloadTest {
    @Test
    fun officialFieldOrderPreservesCompoundNamesCaseAndLeadingZeroes() {
        assertEquals(
            "001234|DE ROSSI|Anna Maria|Scienze e Tecnologie",
            officialBadgePayload(buildJsonObject {
                put("matricola", "001234")
                put("cognome", "DE ROSSI")
                put("nome", "Anna Maria")
                put("nome_cds", "Scienze e Tecnologie")
            }),
        )
    }

    @Test
    fun missingStructuredFieldsNeverFallBackToTheDisplayName() {
        assertNull(
            officialBadgePayload(buildJsonObject {
                put("matricola", "001234")
                put("displayName", "Invented Name")
            }),
        )
    }

    @Test
    fun profileFromAnotherCareerCannotProduceTheBadge() {
        val user = BackendUser("user", "UI alias", false, "Informatica", matricola = "001234", cdsId = "10")
        assertNull(
            officialBadgePayloadForUser(
                buildJsonObject {
                    put("matricola", "001234")
                    put("cognome", "ROSSI")
                    put("nome", "Anna")
                    put("nome_cds", "Matematica")
                    put("cds_id", "11")
                },
                user,
            ),
        )
    }
}
