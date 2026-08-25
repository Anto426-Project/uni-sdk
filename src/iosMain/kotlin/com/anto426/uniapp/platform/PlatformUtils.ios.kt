package com.anto426.uniapp.platform

import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.SettingsData
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDevice

actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun currentDeviceModelName(): String? = UIDevice.currentDevice.model

actual fun currentOsVersionLabel(): String? = "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}"

actual fun currentAppVersionName(): String = "2.0.0"

actual fun currentDeviceAuthorizationUid(): String? = null

actual fun currentPushNotificationsToken(): String? = null

actual fun cachePushSessionToken(token: String?) {}

actual fun syncPushNotificationSubscriptions(user: BackendUser, settings: SettingsData) {}

actual fun currentAppBuildTrack(): String = APP_TRACK_RELEASE

actual fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String? =
    defaultUrl ?: downloadUrlsByAbi.values.firstOrNull()

actual fun resolveCompilationUpdateChannel(): String = APP_CHANNEL_STABLE

actual fun resolvePreferredUpdateChannel(preferredChannel: String?, currentVersion: String?): String =
    preferredChannel ?: APP_CHANNEL_STABLE
