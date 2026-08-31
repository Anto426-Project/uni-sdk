package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class AppUpdateInfo(
    val currentVersion: String?,
    val currentVersionCode: Int? = null,
    val channel: String,
    val track: String,
    val latestVersion: String,
    val latestVersionCode: Int? = null,
    val minSupportedVersion: String? = null,
    val minSupportedVersionCode: Int? = null,
    val isUpdateAvailable: Boolean,
    val isMandatory: Boolean,
    val downloadUrl: String? = null,
    val notes: String? = null,
    val publishedAt: String? = null,
)
