package com.anto426.unisdk.backend

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.*

class OfficialBadgePayloadTest {
    @Test fun officialFieldOrderPreservesCompoundNamesCaseAndLeadingZeroes() {
        assertEquals("001234|DE ROSSI|Anna Maria|Scienze e Tecnologie", officialBadgePayload(buildJsonObject {
            put("matricola", "001234"); put("cognome", "DE ROSSI"); put("nome", "Anna Maria"); put("nome_cds", "Scienze e Tecnologie")
        }))
    }

    @Test fun missingStructuredFieldsNeverFallBackToTheDisplayName() {
        assertNull(officialBadgePayload(buildJsonObject { put("matricola", "001234"); put("displayName", "Invented Name") }))
    }
}
