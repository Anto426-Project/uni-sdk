package com.anto426.unisdk.backend.model

data class LoginCareerOption(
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
    val type: BackendCareerType = BackendCareerType.STUDENT,
)

internal sealed interface LoginOutcome {
    data class Authenticated(
        val user: BackendUser,
    ) : LoginOutcome

    data class CareerSelectionRequired(
        val careers: List<LoginCareerOption>,
    ) : LoginOutcome
}
