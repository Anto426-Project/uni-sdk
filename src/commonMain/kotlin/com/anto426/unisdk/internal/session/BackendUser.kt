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
)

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
}
