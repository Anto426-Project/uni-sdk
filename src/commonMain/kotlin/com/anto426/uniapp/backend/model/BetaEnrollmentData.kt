package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class BetaEnrollmentData(
    val firstName: String,
    val lastName: String,
    val submittedAtEpochMillis: Long,
)
