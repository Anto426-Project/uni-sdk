package com.anto426.unisdk.internal.update

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*

import com.anto426.unisdk.platform.AppInfoProvider
import com.anto426.unisdk.platform.currentAppBuildTrack
import com.anto426.unisdk.platform.resolvePreferredApkDownloadUrl
import com.anto426.unisdk.platform.resolvePreferredUpdateChannel
import kotlinx.serialization.json.JsonObject

internal suspend fun UniBackendEngine.fetchAppUpdateInfo(
    currentVersion: String?,
    currentVersionCode: Int?,
    preferredUpdateChannel: String?,
): AppUpdateInfo? {
    val root = getPublicJson(ApiConfig.appUpdateManifestEndpoint) as? JsonObject ?: return null
    val platform = AppInfoProvider.current.platform
    val platformPayload = root.objectOrNull("platforms")?.objectOrNull(platform)
    // Legacy manifests describe Android APK builds only. Never compare those codes with iOS.
    val payload = platformPayload ?: if (platform == "ios") return null else root

    val requestedChannel =
        resolvePreferredUpdateChannel(
            preferredChannel = preferredUpdateChannel,
            currentVersion = currentVersion,
        )
    val policyChannel = requestedChannel
    val track = normalizeUpdateTrack(currentAppBuildTrack())
    val policyPayload =
        resolveScopedUpdatePayload(payload, channel = policyChannel, track = track)
    val updatePayload =
        if (requestedChannel == policyChannel) {
            policyPayload
        } else {
            resolveScopedUpdatePayload(
                payload,
                channel = requestedChannel,
                track = track,
            )
        }

    val policyLatestVersion =
        policyPayload
            .firstString(
                "latestVersion",
                "latest_version",
                "version",
                "latest",
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val policyLatestVersionCode =
        policyPayload.firstInt(
            "latestVersionCode",
            "latest_version_code",
            "versionCode",
            "version_code",
            "buildNumber",
            "build_number",
        )
    val latestVersion =
        updatePayload
            .firstString(
                "latestVersion",
                "latest_version",
                "version",
                "latest",
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: policyLatestVersion
            ?: return null
    val latestVersionCode =
        updatePayload.firstInt(
            "latestVersionCode",
            "latest_version_code",
            "versionCode",
            "version_code",
            "buildNumber",
            "build_number",
        )
            ?: policyLatestVersionCode
    val minSupportedVersion =
        policyPayload
            .firstString(
                "minSupportedVersion",
                "min_supported_version",
                "minRelease",
                "min_release",
                "minimumVersion",
                "minimum_version",
                "minVersion",
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val minSupportedVersionCode =
        policyPayload.firstInt(
            "minSupportedVersionCode",
            "min_supported_version_code",
            "minReleaseCode",
            "min_release_code",
            "minimumVersionCode",
            "minimum_version_code",
            "minVersionCode",
            "min_version_code",
        )

    val updateFlag =
        isInstalledBuildBelowLatest(
            installedVersion = currentVersion,
            installedVersionCode = currentVersionCode,
            latestVersion = latestVersion,
            latestVersionCode = latestVersionCode,
        )
    val forceFromManifest =
        policyPayload.firstBoolean(
            "mandatory",
            "forceUpdate",
            "force_update",
            "required",
        ) == true
    val forcedByMinVersion =
        if (currentVersionCode != null && currentVersionCode > 0 && minSupportedVersionCode != null && minSupportedVersionCode > 0) {
            isInstalledVersionCodeBelowMinimum(currentVersionCode, minSupportedVersionCode)
        } else {
            isInstalledVersionBelowMinimum(currentVersion, minSupportedVersion)
        }
    val fallbackDownloadUrl =
        updatePayload.firstString(
            "downloadUrl",
            "download_url",
            "url",
            "apkUrl",
            "apk_url",
            "releaseUrl",
            "release_url",
        )
    val downloadUrlsByAbi =
        updatePayload.firstStringMap(
            "downloadUrlsByAbi",
            "download_urls_by_abi",
            "downloadsByAbi",
            "downloads_by_abi",
            "apkUrlsByAbi",
            "apk_urls_by_abi",
        )
    val resolvedDownloadUrl =
        resolvePreferredApkDownloadUrl(
            defaultUrl = fallbackDownloadUrl,
            downloadUrlsByAbi = downloadUrlsByAbi,
        )

    return AppUpdateInfo(
        currentVersion = currentVersion,
        currentVersionCode = currentVersionCode,
        channel = requestedChannel,
        track = track,
        latestVersion = latestVersion,
        latestVersionCode = latestVersionCode,
        minSupportedVersion = minSupportedVersion,
        minSupportedVersionCode = minSupportedVersionCode,
        isUpdateAvailable = updateFlag,
        isMandatory =
            updateFlag && (forcedByMinVersion || forceFromManifest),
        downloadUrl = resolvedDownloadUrl,
        notes =
            updatePayload.firstString(
                "notes",
                "changelog",
                "message",
                "description",
            ),
        publishedAt =
            updatePayload.firstString(
                "publishedAt",
                "published_at",
                "date",
            ),
    )
}

private fun isInstalledVersionCodeBelowMinimum(
    installedVersionCode: Int?,
    minSupportedVersionCode: Int?,
): Boolean {
    val installed = installedVersionCode ?: return false
    val minimum = minSupportedVersionCode ?: return false
    if (installed <= 0 || minimum <= 0) {
        return false
    }
    return installed < minimum
}

private fun UniBackendEngine.isInstalledBuildBelowLatest(
    installedVersion: String?,
    installedVersionCode: Int?,
    latestVersion: String?,
    latestVersionCode: Int?,
): Boolean {
    if (
        installedVersionCode != null && installedVersionCode > 0 &&
        latestVersionCode != null && latestVersionCode > 0
    ) {
        return installedVersionCode < latestVersionCode
    }
    val installed = installedVersion?.trim()?.takeIf { it.any(Char::isDigit) } ?: return false
    val latest = latestVersion?.trim()?.takeIf { it.any(Char::isDigit) } ?: return false
    return compareSemanticVersion(installed, latest) < 0
}
