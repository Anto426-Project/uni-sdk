package com.anto426.unisdk.platform


const val APP_CHANNEL_BETA = "beta"
const val APP_CHANNEL_STABLE = "stable"
const val APP_TRACK_DEBUG = "debug"
const val APP_TRACK_RELEASE = "release"
const val RUNTIME_LOG_FILE_MAX_BYTES = 512 * 1024L

data class RuntimeLogFilePayload(
    val fileName: String,
    val mimeType: String = "text/plain",
    val contentBytes: ByteArray,
)

fun ByteArray.takeLastRuntimeLogBytes(maxBytes: Long = RUNTIME_LOG_FILE_MAX_BYTES): ByteArray {
    if (size <= maxBytes) return this
    return copyOfRange((size - maxBytes).toInt(), size)
}

expect fun currentEpochMillis(): Long
expect fun currentDeviceModelName(): String?
expect fun currentOsVersionLabel(): String?
expect fun currentAppVersionName(): String
expect fun currentDeviceAuthorizationUid(): String?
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
expect fun cachePushSessionToken(token: String?)
expect fun currentAppBuildTrack(): String
expect fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String?
expect fun resolveCompilationUpdateChannel(): String
expect fun resolvePreferredUpdateChannel(preferredChannel: String?, currentVersion: String?): String
