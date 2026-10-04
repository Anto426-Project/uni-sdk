package com.anto426.unisdk.platform
actual fun currentEpochMillis(): Long = System.currentTimeMillis()
actual fun currentDeviceModelName(): String? = "${System.getProperty("os.name")} (${System.getProperty("os.arch")})"
actual fun currentOsVersionLabel(): String? = "${System.getProperty("os.name")} ${System.getProperty("os.version")}"
actual fun currentAppVersionName(): String = AppInfoProvider.current.versionName
actual fun currentDeviceAuthorizationUid(): String? = null
actual fun cachePushSessionToken(token: String?) = Unit
actual fun currentAppBuildTrack(): String = AppInfoProvider.current.buildType
// APK URLs are never offered to a desktop installation.
actual fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String? = null
actual fun resolveCompilationUpdateChannel(): String = AppInfoProvider.current.releaseChannel
actual fun resolvePreferredUpdateChannel(preferredChannel: String?, currentVersion: String?): String = APP_CHANNEL_STABLE
