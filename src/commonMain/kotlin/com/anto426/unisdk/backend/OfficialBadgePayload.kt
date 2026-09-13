package com.anto426.unisdk.backend

import kotlinx.serialization.json.JsonObject

/** Official student badge layout: serialCode | surname | name | courseOfStudies.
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
