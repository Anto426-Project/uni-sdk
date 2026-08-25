package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.AppUpdateInfo
import com.anto426.uniapp.backend.model.BetaAuthorizationStatus
import com.anto426.uniapp.backend.model.BUG_REPORT_DESCRIPTION_MAX_CHARS
import com.anto426.uniapp.backend.model.BUG_REPORT_TITLE_MAX_CHARS
import com.anto426.uniapp.platform.RuntimeLogFilePayload
import com.anto426.uniapp.platform.takeLastRuntimeLogBytes
import com.anto426.uniapp.platform.currentAppBuildTrack
import com.anto426.uniapp.platform.resolvePreferredApkDownloadUrl
import com.anto426.uniapp.platform.resolveCompilationUpdateChannel
import com.anto426.uniapp.platform.resolvePreferredUpdateChannel
import io.ktor.http.URLBuilder
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uniapp.composeapp.generated.resources.Res
import uniapp.composeapp.generated.resources.StringResource
import uniapp.composeapp.generated.resources.getString
import uniapp.composeapp.generated.resources.backend_beta_authorization_denied
import uniapp.composeapp.generated.resources.backend_beta_enrollment_failed
import uniapp.composeapp.generated.resources.backend_beta_enrollment_pending
import uniapp.composeapp.generated.resources.backend_bug_report_submit_failed
import uniapp.composeapp.generated.resources.backend_bug_report_submit_success

internal suspend fun RemoteUniBackendServiceEngine.loadAppUpdateInfoByCategory(
    currentVersion: String?,
    currentVersionCode: Int?,
    deviceUid: String,
    userId: String?,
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
        currentVersionCode?.let { installedCode ->
            latestVersionCode?.let { remoteCode -> installedCode < remoteCode }
        }
            ?: false
    val policyUpdateFlag =
        currentVersionCode?.let { installedCode ->
            effectivePolicyLatestVersionCode?.let { remoteCode ->
                installedCode < remoteCode
            }
        }
            ?: false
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
    val appEnabledByGitFlag =
        policyPayload.firstBoolean(
            "appEnabled",
            "app_enabled",
            "enabled",
            "isEnabled",
        )
            ?: false

    val remoteGuardEnabled =
        policyPayload.firstBoolean(
            "remoteGuardEnabled",
            "remote_guard_enabled",
            "authorizationRequired",
            "authorization_required",
            "killSwitchEnabled",
            "kill_switch_enabled",
        ) == true
    val authorizationEndpoint =
        policyPayload
            .firstString(
                "authorizationEndpoint",
                "authorization_endpoint",
                "authorizationUrl",
                "authorization_url",
                "deviceAuthorizationEndpoint",
                "device_authorization_endpoint",
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: ApiConfig.deviceAuthorizationEndpoint

    val blockOnAuthorizationError =
        policyPayload.firstBoolean(
            "blockOnAuthorizationError",
            "block_on_authorization_error",
            "authorizationFailClosed",
            "authorization_fail_closed",
        )
            ?: true

    val authorizationResponse =
        if (remoteGuardEnabled) {
            runCatching {
                requestAuthorizationDecision(
                    endpoint = authorizationEndpoint,
                    deviceUid = deviceUid,
                    userId = userId,
                    appVersion = currentVersion,
                    channel = policyChannel,
                    track = track,
                )
            }
                .getOrNull()
        } else {
            null
        }

    val isDeviceAuthorized = authorizationResponse?.isAuthorized
    val shouldBlockForAuthorization =
        when {
            !remoteGuardEnabled -> false
            isDeviceAuthorized == false -> true
            isDeviceAuthorized == true -> false
            else -> blockOnAuthorizationError
        }
    val shouldBlockAccess = !appEnabledByGitFlag || shouldBlockForAuthorization
    val authorizationMessage =
        authorizationResponse?.message
            ?: if (shouldBlockForAuthorization) {
                localized(Res.string.backend_beta_authorization_denied)
            } else {
                null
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
        remoteGuardEnabled = remoteGuardEnabled,
        authorizationEndpoint = authorizationEndpoint,
        isDeviceAuthorized = isDeviceAuthorized,
        authorizationMessage = authorizationMessage,
        shouldBlockAccess = shouldBlockAccess,
        appEnabledByGitFlag = appEnabledByGitFlag,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.submitBetaEnrollmentByCategory(
    appId: String,
    firstName: String,
    lastName: String,
): String {
    val payload = buildJsonObject {
        put("action", "register")
        put("appId", appId)
        put("app_id", appId)
        put("uid", appId)
        put("firstName", firstName)
        put("first_name", firstName)
        put("lastName", lastName)
        put("last_name", lastName)
        put("beta", true)
        put("source", "uniapp")
    }

    val response = postJson(ApiConfig.deviceAuthorizationEndpoint, payload)
    val root = response.payload as? JsonObject
    val accepted =
        root?.firstBoolean("accepted", "ok", "success", "received")
            ?: (response.statusCode in 200..299)
    if (!accepted) {
        throw IllegalStateException(
            root?.firstString("message", "messaggio", "error", "errore")
                ?: localized(Res.string.backend_beta_enrollment_failed)
        )
    }

    return root?.firstString("message", "messaggio", "detail")
        ?: localized(Res.string.backend_beta_enrollment_pending)
}

internal suspend fun RemoteUniBackendServiceEngine.loadBetaAuthorizationStatusByCategory(
    appId: String,
): BetaAuthorizationStatus? {
    val url =
        URLBuilder(ApiConfig.deviceAuthorizationEndpoint)
            .apply {
                parameters.append("action", "status")
                parameters.append("appId", appId)
                parameters.append("app_id", appId)
                parameters.append("uid", appId)
            }
            .buildString()

    val payload = getGenericJson(url) as? JsonObject ?: return null
    val firstNameRaw =
        payload.firstString(
            "firstName",
            "first_name",
            "name",
            "nome",
            "given_name",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val lastNameRaw =
        payload.firstString(
            "lastName",
            "last_name",
            "surname",
            "cognome",
            "family_name",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val fullName =
        payload.firstString(
            "fullName",
            "full_name",
            "displayName",
            "display_name",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val resolvedNameParts = resolveFullNameParts(firstNameRaw, lastNameRaw, fullName)
    val firstName = resolvedNameParts.first
    val lastName = resolvedNameParts.second
    val statusToken =
        payload.firstString("status", "state", "result", "esito", "decision")
            ?.trim()
            ?.lowercase()
    val explicitDecision =
        payload.firstBoolean(
            "authorized",
            "isAuthorized",
            "is_authorized",
            "allow",
            "allowed",
            "enabled",
        )
    val rejectedByFlag =
        payload.firstBoolean(
            "rejected",
            "isRejected",
            "is_rejected",
            "denied",
            "isDenied",
            "is_denied",
        ) == true
    val rejectedByStatus =
        statusToken in
                setOf(
                    "rejected",
                    "reject",
                    "denied",
                    "refused",
                    "ban",
                    "banned",
                )
    val isRejected = rejectedByFlag || rejectedByStatus
    val isAuthorized =
        explicitDecision
            ?: when (statusToken) {
                "ok",
                "authorized",
                "allowed",
                "allow",
                "approved",
                "accepted" -> true

                "rejected",
                "reject",
                "denied",
                "refused",
                "blocked",
                "ban",
                "banned" -> false

                else -> null
            }
    val hasSubmittedFromPayload =
        payload.firstBoolean(
            "hasRequest",
            "has_request",
            "requested",
            "isRegistered",
            "is_registered",
            "hasEnrollment",
            "has_enrollment",
        )
    val hasSubmittedByStatus =
        statusToken in
                setOf(
                    "pending",
                    "in_review",
                    "review",
                    "queued",
                    "submitted",
                    "approved",
                    "accepted",
                    "authorized",
                    "allowed",
                    "rejected",
                    "denied",
                )
    val hasSubmittedForm =
        hasSubmittedFromPayload
                ?: hasSubmittedByStatus ||
                firstName != null ||
                lastName != null ||
                isRejected ||
                isAuthorized == true
    val message =
        payload.firstString(
            "message",
            "messaggio",
            "reason",
            "detail",
            "description",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    return BetaAuthorizationStatus(
        isAuthorized = isAuthorized,
        isRejected = isRejected,
        hasSubmittedForm = hasSubmittedForm,
        firstName = firstName,
        lastName = lastName,
        message = message,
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

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
