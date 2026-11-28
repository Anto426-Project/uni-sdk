package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.session.BackendUser
import kotlinx.serialization.json.JsonObject

/**
 * Official UniMol 4.0.0 student badge QR layout: `serialCode|surname|name|courseOfStudies`.
 * Never split a display name or substitute presentation-only account information.
 */
internal fun officialBadgePayload(profile: JsonObject): String? {
    val fields = listOf(
        profile.firstString("matricola", "serialCode"),
        profile.firstString("cognome", "surname"),
        profile.firstString("nome", "name"),
        profile.firstString("nome_cds", "courseOfStudies"),
    )
    if (fields.any { it.isNullOrBlank() || '|' in it }) return null
    return fields.joinToString("|")
}

internal fun officialBadgePayloadForUser(profile: JsonObject, user: BackendUser): String? {
    if (profile.firstString("matricola", "serialCode") != user.matricola) return null
    val degreeId = profile.firstString("cds_id", "courseOfStudiesId")
    if (degreeId != null && user.cdsId != null && degreeId != user.cdsId) return null
    if (profile.firstString("nome_cds", "courseOfStudies") != user.degreeName) return null
    return officialBadgePayload(profile)
}
