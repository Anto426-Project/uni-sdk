package com.anto426.uniapp.backend.model

data class BetaAccessState(
    val isBetaBuild: Boolean,
    val appId: String,
    val hasResolvedAuthorization: Boolean = !isBetaBuild,
    val hasSubmittedForm: Boolean = false,
    val isAuthorized: Boolean = false,
    val isRejected: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val rejectionMessage: String? = null,
)

data class AppAvailabilityState(
    val isChecking: Boolean = false,
    val hasResolved: Boolean = false,
    val isEnabled: Boolean = true,
    val message: String? = null,
    val requiresUpdate: Boolean = false,
    val latestVersion: String? = null,
    val latestVersionCode: Int? = null,
    val minSupportedVersion: String? = null,
    val minSupportedVersionCode: Int? = null,
    val downloadUrl: String? = null,
    val updateMessage: String? = null,
)
