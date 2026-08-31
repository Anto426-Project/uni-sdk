package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.remote.update.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.model.AppUpdateInfo
import com.anto426.unisdk.backend.model.BUG_REPORT_DESCRIPTION_MAX_CHARS
import com.anto426.unisdk.backend.model.BUG_REPORT_TITLE_MAX_CHARS
import com.anto426.unisdk.platform.RuntimeLogFilePayload
import com.anto426.unisdk.platform.takeLastRuntimeLogBytes
import com.anto426.unisdk.platform.currentAppBuildTrack
import com.anto426.unisdk.platform.resolvePreferredApkDownloadUrl
import com.anto426.unisdk.platform.resolveCompilationUpdateChannel
import com.anto426.unisdk.platform.resolvePreferredUpdateChannel
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal suspend fun RemoteUniBackendServiceEngine.loadAppUpdateInfoByCategory(
    currentVersion: String?,
    currentVersionCode: Int?,
    preferredUpdateChannel: String?,
): AppUpdateInfo? {
    val payload =
        getPublicJson(ApiConfig.appUpdateManifestEndpoint) as? JsonObject
            ?: return null

    val requestedChannel =
        resolvePreferredUpdateChannel(
            preferredChannel = preferredUpdateChannel,
            currentVersion = currentVersion,
        )
    val policyChannel = resolveCompilationUpdateChannel()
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
    val effectivePolicyLatestVersionCode = policyLatestVersionCode ?: latestVersionCode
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
    val policyUpdateFlag =
        isInstalledBuildBelowLatest(
            installedVersion = currentVersion,
            installedVersionCode = currentVersionCode,
            latestVersion = policyLatestVersion ?: latestVersion,
            latestVersionCode = effectivePolicyLatestVersionCode,
        )
    val forceFromManifest =
        policyPayload.firstBoolean(
            "mandatory",
            "forceUpdate",
            "force_update",
            "required",
        ) == true
    val forcedByMinVersion =
        isInstalledVersionCodeBelowMinimum(
            installedVersionCode = currentVersionCode,
            minSupportedVersionCode = minSupportedVersionCode,
        ) || isInstalledVersionBelowMinimum(
            installedVersion = currentVersion,
            minSupportedVersion = minSupportedVersion,
        )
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
            forcedByMinVersion || (forceFromManifest && policyUpdateFlag),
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

internal suspend fun RemoteUniBackendServiceEngine.submitBugReportByCategory(
    appId: String,
    appVersion: String?,
    userId: String?,
    fullName: String?,
    title: String,
    description: String,
    runtimeLogs: String? = null,
    runtimeLogFile: RuntimeLogFilePayload? = null,
): String {
    val payload =
        buildFeedbackGatewayPayload(
            appId = appId,
            appVersion = appVersion,
            userId = userId,
            fullName = fullName,
            title = title,
            description = description,
            runtimeLogs = runtimeLogs,
            runtimeLogFile = runtimeLogFile,
        )

    // This is the public, unprivileged gateway boundary. Only the trusted gateway may
    // add x-uniapp-api-secret and x-uniapp-discord-user-id before forwarding the request
    // to UniApp Server's private POST /api/v1/feedback endpoint.
    val response = postJson(ApiConfig.feedbackGatewayEndpoint, payload)
    val root = response.payload as? JsonObject
    val receipt = root?.objectOrNull("data")
    val accepted =
        response.statusCode in 200..299 &&
            root?.firstString("status") == "ok" &&
            !receipt?.firstString("reference").isNullOrBlank()
    if (!accepted) {
        throw IllegalStateException(
            root?.firstString("message", "messaggio", "error", "errore")
                ?: localized(Res.string.backend_bug_report_submit_failed)
        )
    }

    return root.firstString("message", "messaggio", "detail")
        ?: localized(Res.string.backend_bug_report_submit_success)
}

@OptIn(ExperimentalEncodingApi::class)
internal fun buildFeedbackGatewayPayload(
    appId: String,
    appVersion: String?,
    userId: String?,
    fullName: String?,
    title: String,
    description: String,
    runtimeLogs: String? = null,
    runtimeLogFile: RuntimeLogFilePayload? = null,
): JsonObject = buildJsonObject {
    val normalizedTitle = title.trim()
    val normalizedDescription = description.trim()
    require(normalizedTitle.isNotBlank()) { "Feedback title is required." }
    require(normalizedTitle.length <= BUG_REPORT_TITLE_MAX_CHARS) {
        "Feedback title exceeds $BUG_REPORT_TITLE_MAX_CHARS characters."
    }
    require(normalizedDescription.isNotBlank()) { "Feedback description is required." }
    require(normalizedDescription.length <= BUG_REPORT_DESCRIPTION_MAX_CHARS) {
        "Feedback description exceeds $BUG_REPORT_DESCRIPTION_MAX_CHARS characters."
    }

    put("appId", appId)
    appVersion?.trim()?.takeIf { it.isNotBlank() }?.let { put("appVersion", it) }
    userId?.trim()?.takeIf { it.isNotBlank() }?.let { put("userId", it) }
    fullName?.trim()?.takeIf { it.isNotBlank() }?.let { put("fullName", it) }
    put("title", normalizedTitle)
    put("description", normalizedDescription)
    put("source", "uniapp")

    val fallbackRuntimeLog =
        runtimeLogs
            ?.takeIf { it.isNotBlank() }
            ?.let { logs ->
                val boundedBytes = logs.encodeToByteArray().takeLastRuntimeLogBytes()
                RuntimeLogFilePayload(
                    fileName = "runtime-log.txt",
                    mimeType = "text/plain",
                    contentBytes = boundedBytes,
                )
            }
    (runtimeLogFile ?: fallbackRuntimeLog)?.let { log ->
        put("runtimeLogBase64", Base64.encode(log.contentBytes))
        put("runtimeLogFileName", log.fileName)
        put("runtimeLogMimeType", log.mimeType)
    }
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

private fun RemoteUniBackendServiceEngine.isInstalledBuildBelowLatest(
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

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
