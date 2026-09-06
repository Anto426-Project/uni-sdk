package com.anto426.unisdk.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Actual installed app metadata; module versions describe the code bundled at build time. */
data class AppInfo(
    val versionName: String = "unknown",
    val versionCode: Int? = null,
    val isDebuggable: Boolean = false,
    val applicationId: String = "",
    val name: String = "UniApp",
    val platform: String = "unknown",
    val osVersion: String = "",
    val deviceModel: String = "",
    val sourceRevision: String = "unknown",
    val appStoreUrl: String? = null,
    val modules: List<AppModuleInfo> = emptyList(),
) {
    val buildType: String get() = if (isDebuggable) APP_TRACK_DEBUG else APP_TRACK_RELEASE
    val releaseChannel: String get() = if (versionName.contains("beta", ignoreCase = true)) APP_CHANNEL_BETA else APP_CHANNEL_STABLE
    fun module(name: String): AppModuleInfo? = modules.firstOrNull { it.name == name }
}

data class AppModuleInfo(
    val name: String,
    val version: String,
    val revision: String,
    val hasLocalChanges: Boolean,
)

/** Initialized by the app shell before constructing services; also observable by other features. */
object AppInfoProvider {
    private val mutableInfo = MutableStateFlow(AppInfo())
    val info: StateFlow<AppInfo> = mutableInfo.asStateFlow()
    val current: AppInfo get() = mutableInfo.value
    fun initialize(info: AppInfo) { mutableInfo.value = info }
}
