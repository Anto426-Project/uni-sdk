package com.anto426.unisdk.internal.session

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.buildDisplayName
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.optionalLoginMetadata
import com.anto426.unisdk.internal.profile.officialBadgePayload
import com.anto426.unisdk.internal.profile.updateDeviceInfoIfNeeded
import com.anto426.unisdk.model.CareerType
import com.anto426.unisdk.model.LoginCareerOption
import com.anto426.unisdk.model.buildCareerSessionKey
import com.anto426.unisdk.internal.platform.currentEpochMillis
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal suspend fun UniBackendEngine.performLogin(
    username: String,
    password: String,
    selectedCareer: LoginCareerOption? = null,
): LoginOutcome {
    val normalizedUsername = username.trim()
    if (normalizedUsername.isBlank() || password.isBlank()) {
        throw UniSdkArgumentException(UniSdkErrorCode.AUTH_INVALID_CREDENTIALS.value)
    }

    return when (
        val authOutcome = authenticateProfile(
            username = normalizedUsername,
            password = password,
            selectedCareer = selectedCareer,
        )
    ) {
        is RemoteAuthenticationOutcome.CareerSelectionRequired ->
            LoginOutcome.CareerSelectionRequired(authOutcome.careers)

        is RemoteAuthenticationOutcome.Profile -> {
            val resolvedUser = buildAuthenticatedUser(
                profile = authOutcome.profile,
                normalizedUsername = normalizedUsername,
                password = password,
            )
            LoginOutcome.Authenticated(resolvedUser)
        }
    }
}

private suspend fun UniBackendEngine.buildAuthenticatedUser(
    profile: JsonObject,
    normalizedUsername: String,
    password: String,
): BackendUser {
    val matricola = profile.firstString("matricola")
    val matId = profile.firstString("mat_id", "matId")
    val stuId = profile.firstString("stu_id", "stuId")
    val anaId = profile.firstString("ana_id", "registryId")
    val cdsId = profile.firstString("cds_id", "courseOfStudiesId")
    val dipId = profile.firstString("dip_id", "departmentId")
    val teacherId = profile.firstString("id_docente", "teacherId", "teacher_id", "docenteId")
    val careerType = resolveCareerType(profile, teacherId)
    val cinecaUsername = profile
        .firstString("username", "user", "login", "userid", "nome_utente", "nomeUtente")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
    val displayName = buildDisplayName(profile, fallback = normalizedUsername)
    val degreeName = profile.firstString("nome_cds", "courseOfStudies") ?: "Corso non disponibile"
    val accountId = buildAccountId(
        normalizedUsername = normalizedUsername,
        cinecaUsername = cinecaUsername,
        anaId = anaId,
        matId = matId,
        matricola = matricola,
        teacherId = teacherId,
    )
    val token = profile.firstString("token")
    val verifiedAt = currentEpochMillis()
    val ttlSeconds = (profile["ttl"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
        ?: DEFAULT_SESSION_TTL_SECONDS

    val provisionalCareer = BackendCareerSession(
        key = buildCareerSessionKey(
            matricola = matricola,
            matId = matId,
            stuId = stuId,
            cdsId = cdsId,
            dipId = dipId,
            teacherId = teacherId,
            careerType = careerType,
            degreeName = degreeName,
            departmentName = profile.firstString("nome_dip", "department"),
        ),
        displayName = displayName,
        badgeQrValue = officialBadgePayload(profile),
        degreeName = degreeName,
        matricola = matricola,
        matId = matId,
        stuId = stuId,
        anaId = anaId,
        cdsId = cdsId,
        dipId = dipId,
        departmentName = profile.firstString("nome_dip", "department"),
        teacherId = teacherId,
        type = careerType,
        token = token,
        tokenVerifiedAtEpochMillis = verifiedAt,
        tokenTtlSeconds = ttlSeconds,
        email = profile.firstString("email"),
    )

    val provisionalUser = BackendUser(
        id = accountId,
        displayName = displayName,
        badgeQrValue = officialBadgePayload(profile),
        isGuest = false,
        degreeName = degreeName,
        username = normalizedUsername,
        cinecaUsername = cinecaUsername,
        password = password,
        matricola = matricola,
        matId = matId,
        stuId = stuId,
        anaId = anaId,
        cdsId = cdsId,
        dipId = dipId,
        departmentName = provisionalCareer.departmentName,
        token = provisionalCareer.token,
        tokenVerifiedAtEpochMillis = verifiedAt,
        tokenTtlSeconds = ttlSeconds,
        email = provisionalCareer.email,
        activeCareerKey = provisionalCareer.key,
        careers = listOf(provisionalCareer),
    )

    val photoUrl = optionalLoginMetadata { withTimeoutOrNull(5_000L) { resolvePhotoUrl(provisionalUser, profile) } }
    val resolvedCareer = provisionalCareer.copy(photoUrl = photoUrl)
    val resolvedUser = provisionalUser.copy(photoUrl = photoUrl, careers = listOf(resolvedCareer))

    optionalLoginMetadata { withTimeoutOrNull(4_000L) { updateDeviceInfoIfNeeded(resolvedUser) } }
    val latestToken = activeTokenOverride?.takeIf { it.isNotBlank() } ?: resolvedUser.token
    val latestVerifiedAt = tokenVerifiedAtOverride ?: resolvedUser.tokenVerifiedAtEpochMillis
    val latestTtl = tokenTtlOverride ?: resolvedUser.tokenTtlSeconds
    if (latestToken != resolvedUser.token) {
        val syncedCareer = resolvedCareer.copy(
            token = latestToken,
            tokenVerifiedAtEpochMillis = latestVerifiedAt,
            tokenTtlSeconds = latestTtl,
        )
        return resolvedUser.copy(
            token = latestToken,
            tokenVerifiedAtEpochMillis = latestVerifiedAt,
            tokenTtlSeconds = latestTtl,
            careers = listOf(syncedCareer),
        )
    }
    return resolvedUser
}

private fun buildAccountId(
    normalizedUsername: String,
    cinecaUsername: String?,
    anaId: String?,
    matId: String?,
    matricola: String?,
    teacherId: String?,
): String {
    return cinecaUsername?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
        ?: normalizedUsername.trim().takeIf { it.isNotBlank() }?.lowercase()
        ?: anaId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
        ?: matId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
        ?: matricola?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
        ?: teacherId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
        ?: "student"
}

internal fun UniBackendEngine.toLoginCareerOption(
    profile: JsonObject,
    fallbackUsername: String,
): LoginCareerOption {
    val teacherId = profile.firstString("id_docente", "teacherId", "teacher_id", "docenteId")
    val careerType = resolveCareerType(profile, teacherId)
    val degreeName = profile
        .firstString("nome_cds", "courseOfStudies", "careerName", "career")
        ?.trim()
        .orEmpty()
    val displayNameFallback = degreeName.ifBlank { fallbackUsername }
    return LoginCareerOption(
        displayName = buildDisplayName(profile, fallback = displayNameFallback),
        degreeName = degreeName.ifBlank { displayNameFallback.substringBefore("@") },
        matricola = profile.firstString("matricola"),
        matId = profile.firstString("mat_id", "matId"),
        stuId = profile.firstString("stu_id", "stuId"),
        anaId = profile.firstString("ana_id", "registryId"),
        cdsId = profile.firstString("cds_id", "courseOfStudiesId"),
        dipId = profile.firstString("dip_id", "departmentId"),
        departmentName = profile.firstString("nome_dip", "department"),
        teacherId = teacherId,
        type = careerType,
    )
}

private fun resolveCareerType(
    profile: JsonObject,
    teacherId: String?,
): CareerType {
    if (!teacherId.isNullOrBlank()) return CareerType.PROFESSOR
    val roleMarker = profile
        .firstString("user_role", "userRole", "ruolo", "role", "tipo_utente", "tipoUtente", "careerType", "career_type")
        ?.trim()
        ?.lowercase()
        ?: ""
    return when {
        roleMarker.contains("prof") || roleMarker.contains("doc") || roleMarker.contains("teacher") ->
            CareerType.PROFESSOR
        else -> CareerType.STUDENT
    }
}

internal sealed interface RemoteAuthenticationOutcome {
    data class Profile(
        val profile: JsonObject,
    ) : RemoteAuthenticationOutcome

    data class CareerSelectionRequired(
        val careers: List<LoginCareerOption>,
    ) : RemoteAuthenticationOutcome
}

internal suspend fun UniBackendEngine.validateSession(user: BackendUser): Boolean {
    if (!hasSessionCredentials(user)) {
        return false
    }
    return validateSessionViaV1Devices(user)
}
