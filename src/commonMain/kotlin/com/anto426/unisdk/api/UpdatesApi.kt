package com.anto426.unisdk.api

import com.anto426.unisdk.model.AppUpdateInfo

interface UpdatesApi {
    suspend fun loadAppUpdateInfo(
        currentVersion: String?,
        currentVersionCode: Int?,
        preferredUpdateChannel: String? = null,
    ): AppUpdateInfo?
}
