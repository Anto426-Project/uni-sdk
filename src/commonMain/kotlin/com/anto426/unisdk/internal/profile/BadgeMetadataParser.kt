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

import kotlinx.serialization.json.JsonObject

/** Selects a badge record from wrapped API responses without inventing code payloads. */
internal fun selectBadgeRecord(candidates: List<JsonObject>): JsonObject? =
    candidates.firstOrNull { item ->
        item.firstString(
            "qrCode", "qrcode", "qr_code", "qrValue", "qr_value", "qr",
            "barcode", "barCode", "barcodeValue", "codiceBarre",
            "codiceBadge", "badgeCode", "serialCode", "numeroBadge",
        ) != null
    }

/** A Code 128 barcode may use only an official badge value that can be encoded unchanged. */
internal fun officialBadgeBarcodeValue(record: JsonObject?): String? =
    record?.firstString(
        "barcode", "barCode", "barcodeValue", "codiceBarre",
        "codiceBadge", "badgeCode", "serialCode", "numeroBadge",
    )?.takeIf { value -> value.isNotBlank() && value.all { it.code in 0..127 } }
