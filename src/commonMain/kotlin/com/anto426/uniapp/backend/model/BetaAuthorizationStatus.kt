package com.anto426.uniapp.backend.model

data class BetaAuthorizationStatus(
    val isAuthorized: Boolean? = null,
    val isRejected: Boolean = false,
    val hasSubmittedForm: Boolean = false,
    val firstName: String? = null,
    val lastName: String? = null,
    val message: String? = null,
)
