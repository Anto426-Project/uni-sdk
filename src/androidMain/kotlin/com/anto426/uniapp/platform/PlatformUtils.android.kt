package com.anto426.uniapp.platform

import android.os.Build
import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.SettingsData

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun currentDeviceModelName(): String? = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

actual fun currentOsVersionLabel(): String? = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

actual fun currentAppVersionName(): String = "2.0.0"

actual fun currentDeviceAuthorizationUid(): String? = null

actual fun currentPushNotificationsToken(): String? = null

actual fun cachePushSessionToken(token: String?) {}

actual fun syncPushNotificationSubscriptions(user: BackendUser, settings: SettingsData) {}

actual fun currentAppBuildTrack(): String = APP_TRACK_RELEASE

actual fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String? =
    downloadUrlsByAbi["universal"] ?: defaultUrl ?: downloadUrlsByAbi.values.firstOrNull()

actual fun resolveCompilationUpdateChannel(): String = APP_CHANNEL_STABLE

actual fun resolvePreferredUpdateChannel(preferredChannel: String?, currentVersion: String?): String =
    preferredChannel ?: APP_CHANNEL_STABLE
