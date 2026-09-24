package com.anto426.unisdk.backend

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BadgeMetadataTest {
    @Test
    fun wrappedBadgeResponseSelectsOfficialRecordAndPreservesLeadingZeros() {
        val wrapper = buildJsonObject { put("status", "ok") }
        val badge = buildJsonObject {
            put("qrCode", "001234|ROSSI|ANNA|Informatica")
            put("codiceBadge", "001234")
        }
        val selected = selectBadgeRecord(listOf(wrapper, badge))
        assertEquals(badge, selected)
        assertEquals("001234", officialBadgeBarcodeValue(selected))
    }

    @Test
    fun barcodeNeverUsesANameOrUnencodablePayload() {
        assertNull(officialBadgeBarcodeValue(buildJsonObject { put("displayName", "Student") }))
        assertNull(officialBadgeBarcodeValue(buildJsonObject { put("barcode", "à123") }))
    }
}
