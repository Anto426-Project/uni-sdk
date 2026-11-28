package com.anto426.unisdk.internal.session

import com.anto426.unisdk.model.CareerType
import com.anto426.unisdk.model.LoginCareerOption
import com.anto426.unisdk.model.buildCareerSessionKey
import kotlinx.serialization.Serializable

internal sealed interface LoginOutcome {
    data class Authenticated(
        val user: BackendUser,
    ) : LoginOutcome

    data class CareerSelectionRequired(
        val careers: List<LoginCareerOption>,
    ) : LoginOutcome
}

@Serializable
internal data class BackendCareerSession(
    val key: String,
    val displayName: String,
    val degreeName: String,
    val matricola: String? = null,
    val matId: String? = null,
    val stuId: String? = null,
    val anaId: String? = null,
    val cdsId: String? = null,
    val dipId: String? = null,
    val departmentName: String? = null,
    val teacherId: String? = null,
    val type: CareerType = CareerType.STUDENT,
    val token: String? = null,
    val tokenVerifiedAtEpochMillis: Long? = null,
    val tokenTtlSeconds: Long? = null,
    val email: String? = null,
    val photoUrl: String? = null,
    val badgeQrValue: String? = null,
) {
    val hasStoredSession: Boolean
        get() = !token.isNullOrBlank()

    val isProfessor: Boolean
        get() = type == CareerType.PROFESSOR
}

@Serializable
internal data class BackendUser(
    val id: String,
    val displayName: String,
    val isGuest: Boolean,
    val degreeName: String,
    val username: String? = null,
    val cinecaUsername: String? = null,
    val password: String? = null,
    val matricola: String? = null,
    val matId: String? = null,
    val stuId: String? = null,
    val anaId: String? = null,
    val cdsId: String? = null,
    val dipId: String? = null,
    val departmentName: String? = null,
    val token: String? = null,
    val tokenVerifiedAtEpochMillis: Long? = null,
    val tokenTtlSeconds: Long? = null,
    val email: String? = null,
    val photoUrl: String? = null,
    val badgeQrValue: String? = null,
    val activeCareerKey: String? = null,
    val careers: List<BackendCareerSession> = emptyList(),
) {
    val resolvedActiveCareerKey: String
        get() =
            activeCareerKey
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: buildCareerSessionKey(
                    matricola = matricola,
                    matId = matId,
                    stuId = stuId,
                    cdsId = cdsId,
                    dipId = dipId,
                    teacherId = careers.firstOrNull()?.teacherId,
                    careerType = careers.firstOrNull()?.type ?: CareerType.STUDENT,
                    degreeName = degreeName,
                    departmentName = departmentName,
                )

    val activeCareerType: CareerType
        get() = careers.firstOrNull { career -> career.key == resolvedActiveCareerKey }?.type
            ?: CareerType.STUDENT

    val activeDataScopeId: String
        get() = "$id|$resolvedActiveCareerKey"

    fun currentCareerSession(): BackendCareerSession {
        val activeCareer = careers.firstOrNull { career -> career.key == resolvedActiveCareerKey }
        return BackendCareerSession(
            key = resolvedActiveCareerKey,
            displayName = displayName,
            degreeName = degreeName,
            matricola = matricola,
            matId = matId,
            stuId = stuId,
            anaId = anaId,
            cdsId = cdsId,
            dipId = dipId,
            departmentName = departmentName,
            teacherId = activeCareer?.teacherId,
            type = activeCareer?.type ?: CareerType.STUDENT,
            token = token,
            tokenVerifiedAtEpochMillis = tokenVerifiedAtEpochMillis,
            tokenTtlSeconds = tokenTtlSeconds,
            email = email,
            photoUrl = photoUrl,
            badgeQrValue = badgeQrValue,
        )
    }

    fun withCareerCatalog(nextCareers: List<BackendCareerSession>): BackendUser {
        val mergedCareers = mergeCareerSessions(nextCareers, listOf(currentCareerSession()))
        return copy(
            activeCareerKey = resolvedActiveCareerKey,
            careers = mergedCareers,
        )
    }

    fun withActiveCareer(career: BackendCareerSession): BackendUser {
        val mergedCareers = mergeCareerSessions(careers, listOf(currentCareerSession()), listOf(career))
        return copy(
            displayName = career.displayName,
            degreeName = career.degreeName,
            matricola = career.matricola,
            matId = career.matId,
            stuId = career.stuId,
            anaId = career.anaId,
            cdsId = career.cdsId,
            dipId = career.dipId,
            departmentName = career.departmentName,
            token = career.token,
            tokenVerifiedAtEpochMillis = career.tokenVerifiedAtEpochMillis,
            tokenTtlSeconds = career.tokenTtlSeconds,
            email = career.email ?: email,
            photoUrl = career.photoUrl ?: photoUrl,
            badgeQrValue = career.badgeQrValue,
            activeCareerKey = career.key,
            careers = mergedCareers,
        )
    }

    fun findCareerSession(key: String): BackendCareerSession? =
        careers.firstOrNull { career -> career.key == key }

    fun careerDataScopeIds(): List<String> =
        careers
            .map { career -> "$id|${career.key}" }
            .plus(id)
            .plus(activeDataScopeId)
            .distinct()
}

internal fun BackendCareerSession.toLoginCareerOption(): LoginCareerOption =
    LoginCareerOption(
        displayName = displayName,
        degreeName = degreeName,
        matricola = matricola,
        matId = matId,
        stuId = stuId,
        anaId = anaId,
        cdsId = cdsId,
        dipId = dipId,
        departmentName = departmentName,
        teacherId = teacherId,
        type = type,
    )

internal fun LoginCareerOption.toBackendCareerSession(
    token: String? = null,
    email: String? = null,
    photoUrl: String? = null,
): BackendCareerSession =
    BackendCareerSession(
        key = buildCareerSessionKey(
            matricola = matricola,
            matId = matId,
            stuId = stuId,
            cdsId = cdsId,
            dipId = dipId,
            teacherId = teacherId,
            careerType = type,
            degreeName = degreeName,
            departmentName = departmentName,
        ),
        displayName = displayName,
        degreeName = degreeName,
        matricola = matricola,
        matId = matId,
        stuId = stuId,
        anaId = anaId,
        cdsId = cdsId,
        dipId = dipId,
        departmentName = departmentName,
        teacherId = teacherId,
        type = type,
        token = token,
        email = email,
        photoUrl = photoUrl,
    )

internal fun mergeCareerSessions(vararg lists: List<BackendCareerSession>): List<BackendCareerSession> {
    val mergedByKey = linkedMapOf<String, BackendCareerSession>()
    lists
        .flatMap { careers -> careers }
        .forEach { candidate ->
            val existing = mergedByKey[candidate.key]
            mergedByKey[candidate.key] =
                if (existing == null) {
                    candidate
                } else {
                    existing.mergeWith(candidate)
                }
        }
    return mergedByKey.values.toList()
}

internal fun BackendCareerSession.withResolvedDataFrom(other: BackendCareerSession): BackendCareerSession =
    mergeWith(other)

private fun BackendCareerSession.mergeWith(other: BackendCareerSession): BackendCareerSession =
    copy(
        displayName = other.displayName.takeUnless { it.isBlank() } ?: displayName,
        degreeName = other.degreeName.takeUnless { it.isBlank() } ?: degreeName,
        matricola = other.matricola.takeUnless { it.isNullOrBlank() } ?: matricola,
        matId = other.matId.takeUnless { it.isNullOrBlank() } ?: matId,
        stuId = other.stuId.takeUnless { it.isNullOrBlank() } ?: stuId,
        anaId = other.anaId.takeUnless { it.isNullOrBlank() } ?: anaId,
        cdsId = other.cdsId.takeUnless { it.isNullOrBlank() } ?: cdsId,
        dipId = other.dipId.takeUnless { it.isNullOrBlank() } ?: dipId,
        departmentName = other.departmentName.takeUnless { it.isNullOrBlank() } ?: departmentName,
        teacherId = other.teacherId.takeUnless { it.isNullOrBlank() } ?: teacherId,
        type =
            when {
                !other.teacherId.isNullOrBlank() -> other.type
                !teacherId.isNullOrBlank() -> type
                other.type == CareerType.PROFESSOR -> CareerType.PROFESSOR
                type == CareerType.PROFESSOR -> CareerType.PROFESSOR
                else -> other.type
            },
        token = other.token.takeUnless { it.isNullOrBlank() } ?: token,
        tokenVerifiedAtEpochMillis = other.tokenVerifiedAtEpochMillis ?: tokenVerifiedAtEpochMillis,
        tokenTtlSeconds = other.tokenTtlSeconds ?: tokenTtlSeconds,
        email = other.email.takeUnless { it.isNullOrBlank() } ?: email,
        photoUrl = other.photoUrl.takeUnless { it.isNullOrBlank() } ?: photoUrl,
        badgeQrValue = other.badgeQrValue ?: badgeQrValue,
    )
