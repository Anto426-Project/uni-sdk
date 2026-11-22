package com.anto426.unisdk.internal.session

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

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
        val authOutcome =
            authenticateProfile(
                username = normalizedUsername,
                password = password,
                selectedCareer = selectedCareer,
            )
    ) {
        is RemoteAuthenticationOutcome.CareerSelectionRequired ->
            LoginOutcome.CareerSelectionRequired(authOutcome.careers)

        is RemoteAuthenticationOutcome.Profile -> {
            val resolvedUser =
                buildAuthenticatedUser(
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
    val cinecaUsername =
        profile
            .firstString(
                "username",
                "user",
                "login",
                "userid",
                "nome_utente",
                "nomeUtente",
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val displayName = buildDisplayName(profile, fallback = normalizedUsername)
    val degreeName =
        profile.firstString("nome_cds", "courseOfStudies")
            ?: "Corso non disponibile"
    val accountId = buildAccountId(
        normalizedUsername = normalizedUsername,
        cinecaUsername = cinecaUsername,
        anaId = anaId,
        matId = matId,
        matricola = matricola,
        teacherId = teacherId,
    )
    val provisionalCareer =
        BackendCareerSession(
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
            token = profile.firstString("token"),
            email = profile.firstString("email"),
        )

    val provisionalUser =
        BackendUser(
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
            email = provisionalCareer.email,
            activeCareerKey = provisionalCareer.key,
            careers = listOf(provisionalCareer),
        )
    val photoUrl = optionalLoginMetadata { withTimeoutOrNull(5_000L) { resolvePhotoUrl(provisionalUser, profile) } }
    val resolvedCareer = provisionalCareer.copy(photoUrl = photoUrl)
    val resolvedUser = provisionalUser.copy(photoUrl = photoUrl, careers = listOf(resolvedCareer))

    optionalLoginMetadata { withTimeoutOrNull(4_000L) { updateDeviceInfoIfNeeded(resolvedUser) } }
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
    return cinecaUsername
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.lowercase()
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
    val degreeName =
        profile.firstString(
            "nome_cds",
            "courseOfStudies",
            "careerName",
            "career",
        )?.trim().orEmpty()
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
    if (!teacherId.isNullOrBlank()) {
        return CareerType.PROFESSOR
    }

    val roleMarker =
        profile.firstString(
            "user_role",
            "userRole",
            "ruolo",
            "role",
            "tipo_utente",
            "tipoUtente",
            "careerType",
            "career_type",
        )
            ?.trim()
            ?.lowercase()
            ?: ""

    return when {
        roleMarker.contains("prof") || roleMarker.contains("doc") || roleMarker.contains("teacher") ->
            CareerType.PROFESSOR

        roleMarker.contains("student") || roleMarker.contains("stud") ->
            CareerType.STUDENT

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
    if (!hasLegacySessionCredentials(user)) {
        return false
    }

    val payloads = buildSessionPayloadCandidates(user)
    for (payload in payloads) {
        val response = postJson(ApiConfig.sessionEndpoint, payload)
        val failure = response.backendFailure(UniSdkErrorCode.REMOTE_REQUEST_FAILED)
        if (failure?.errorCode in setOf(UniSdkErrorCode.SESSION_INVALID, UniSdkErrorCode.PASSWORD_INVALID)) {
            return false
        }
        // Older deployments may not expose getSession; use the accounts check only then.
        if (response.statusCode == 404) break
        if (response.statusCode == 400) continue
        if (failure != null) {
            if (response.statusCode in 200..299 && failure.errorCode == UniSdkErrorCode.REMOTE_REQUEST_FAILED) {
                continue
            }
            throw failure
        }

        val sessionPayload = response.payload ?: continue
        if (extractProfileObject(sessionPayload) != null) {
            return true
        }
        if (isExplicitSessionInvalidPayload(sessionPayload) ||
            isLegacySyncSessionInvalidPayload(sessionPayload)
        ) {
            return false
        }
    }

    val legacySyncVerdict = validateSessionWithLegacySyncAccounts(user)
    if (legacySyncVerdict != null) {
        return legacySyncVerdict
    }

    // Ambiguous replies and outages do not establish that credentials expired.
    throw UniSdkException(UniSdkErrorCode.SESSION_NOT_AVAILABLE)
}
