package com.anto426.unisdk.platform

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDevice

actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun currentDeviceModelName(): String? = UIDevice.currentDevice.model

actual fun currentOsVersionLabel(): String? = "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}"

actual fun currentAppVersionName(): String = AppInfoProvider.current.versionName

actual fun currentDeviceAuthorizationUid(): String? = null

actual fun cachePushSessionToken(token: String?) {}

actual fun currentAppBuildTrack(): String = AppInfoProvider.current.buildType

actual fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String? =
    AppInfoProvider.current.appStoreUrl

actual fun resolveCompilationUpdateChannel(): String = AppInfoProvider.current.releaseChannel

actual fun resolvePreferredUpdateChannel(preferredChannel: String?, currentVersion: String?): String =
    preferredChannel ?: APP_CHANNEL_STABLE
