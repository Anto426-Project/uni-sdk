package com.anto426.unisdk.platform

import android.os.Build

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun currentDeviceModelName(): String? = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

actual fun currentOsVersionLabel(): String? = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

actual fun currentAppVersionName(): String = AppInfoProvider.current.versionName

actual fun currentDeviceAuthorizationUid(): String? = null

actual fun cachePushSessionToken(token: String?) {}

actual fun currentAppBuildTrack(): String = AppInfoProvider.current.buildType

actual fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String? =
    Build.SUPPORTED_ABIS.orEmpty().firstNotNullOfOrNull { downloadUrlsByAbi[it] }
        ?: downloadUrlsByAbi["universal"] ?: defaultUrl

actual fun resolveCompilationUpdateChannel(): String = AppInfoProvider.current.releaseChannel

actual fun resolvePreferredUpdateChannel(preferredChannel: String?, currentVersion: String?): String =
    preferredChannel ?: APP_CHANNEL_STABLE
