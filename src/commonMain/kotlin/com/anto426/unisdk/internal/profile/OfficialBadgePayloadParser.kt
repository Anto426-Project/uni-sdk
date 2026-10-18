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
import kotlinx.coroutines.CancellationException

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

/** Older session tickets did not store the badge fields. Read the authenticated profile again. */
internal suspend fun UniBackendEngine.loadOfficialBadgeFromSession(user: BackendUser): String? {
    val profile = try {
        extractProfileObject(fetchAppSessionPayload(user))
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    } ?: return null
    return officialBadgePayloadForUser(profile, user)
}

internal fun officialBadgePayloadForUser(profile: JsonObject, user: BackendUser): String? {
    if (profile.firstString("matricola", "serialCode") != user.matricola) return null
    val degreeId = profile.firstString("cds_id", "courseOfStudiesId")
    if (degreeId != null && user.cdsId != null && degreeId != user.cdsId) return null
    if (profile.firstString("nome_cds", "courseOfStudies") != user.degreeName) return null
    return officialBadgePayload(profile)
}
