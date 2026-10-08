package com.anto426.unisdk.backend

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.backend.remote.profile.*
import com.anto426.unisdk.backend.remote.auth.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.auth.buildSessionPayloadCandidates
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.BackendCareerSession
import com.anto426.unisdk.backend.model.BackendCareerType
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.LoginOutcome
import com.anto426.unisdk.backend.model.buildCareerSessionKey
import kotlinx.serialization.json.JsonObject

internal suspend fun RemoteUniBackendServiceEngine.loginByCategory(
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

private suspend fun RemoteUniBackendServiceEngine.buildAuthenticatedUser(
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
    val photoUrl = runCatching { resolvePhotoUrl(provisionalUser, profile) }.getOrNull()
    val resolvedCareer = provisionalCareer.copy(photoUrl = photoUrl)
    val resolvedUser = provisionalUser.copy(photoUrl = photoUrl, careers = listOf(resolvedCareer))

    runCatching { updateDeviceInfoIfNeeded(resolvedUser) }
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

internal fun RemoteUniBackendServiceEngine.toLoginCareerOption(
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
): BackendCareerType {
    if (!teacherId.isNullOrBlank()) {
        return BackendCareerType.PROFESSOR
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
            BackendCareerType.PROFESSOR

        roleMarker.contains("student") || roleMarker.contains("stud") ->
            BackendCareerType.STUDENT

        else -> BackendCareerType.STUDENT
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

internal suspend fun RemoteUniBackendServiceEngine.isSessionValidByCategory(user: BackendUser): Boolean {
    if (!hasLegacySessionCredentials(user)) {
        return false
    }

    val payloads = buildSessionPayloadCandidates(user)
    var reachedSessionEndpoint = false
    payloads.forEach { payload ->
        val response =
            runCatching { postJson(ApiConfig.sessionEndpoint, payload) }
                .getOrNull()
                ?: return@forEach
        reachedSessionEndpoint = true
        if (response.statusCode == 401 || response.statusCode == 403) {
            return false
        }
        if (response.statusCode !in 200..299) {
            return@forEach
        }

        val sessionPayload = response.payload ?: return@forEach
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

    // Non forziamo il logout se il server non e raggiungibile, ma invalidiamo se
    // abbiamo risposte utili senza conferma positiva.
    return !reachedSessionEndpoint
}
