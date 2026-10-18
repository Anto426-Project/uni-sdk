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
