package com.anto426.unisdk.platform

const val APP_CHANNEL_STABLE = "stable"
const val APP_TRACK_DEBUG = "debug"
const val APP_TRACK_RELEASE = "release"

expect fun currentEpochMillis(): Long
expect fun currentDeviceModelName(): String?
expect fun currentOsVersionLabel(): String?
expect fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String?

fun currentAppVersionName(): String = AppInfoProvider.current.versionName
fun currentAppBuildTrack(): String = AppInfoProvider.current.buildType

private var pushNotificationsTokenProvider: () -> String? = { null }

fun currentPushNotificationsToken(): String? = pushNotificationsTokenProvider()

/**
 * Installs the app-owned token provider without making the SDK persist notification tokens.
 * The returned callback unregisters only this exact provider instance.
 */
fun registerPushNotificationsTokenProvider(provider: () -> String?): () -> Unit {
    pushNotificationsTokenProvider = provider
    return {
        if (pushNotificationsTokenProvider === provider) {
            pushNotificationsTokenProvider = { null }
        }
    }
}
