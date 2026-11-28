package com.anto426.unisdk.internal.profile

import com.anto426.unisdk.errors.UniSdkArgumentException
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.Res
import com.anto426.unisdk.internal.engine.StringResource
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.engine.getString
import com.anto426.unisdk.internal.logging.AppLog
import com.anto426.unisdk.internal.network.contentOrNull
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.normalizeDateTime
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.network.parseDateTimeForSort
import com.anto426.unisdk.internal.network.postV1Data
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.internal.session.resolvePhotoUrl
import com.anto426.unisdk.model.CareerType
import com.anto426.unisdk.model.ConnectedDevice
import com.anto426.unisdk.model.StudentDetails
import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentOsVersionLabel
import kotlinx.serialization.json.JsonPrimitive

/**
 * UniMol 4.0.0 removed the remote student badge endpoint (legacy 1112).
 * Student QR badge data is derived from the authenticated profile (`matricola|cognome|nome|corso`),
 * while professor QR badge data uses `http://docenti.unimol.it/index.php?u=<username>`.
 */
internal suspend fun UniBackendEngine.fetchStudentDetails(
    user: BackendUser,
): StudentDetails {
    val resolvedPhotoUrl = optionalRemoteValue { resolvePhotoUrl(user) } ?: user.photoUrl
    val professorBadgeQr = if (user.activeCareerType == CareerType.PROFESSOR) {
        val teacherUsername = user.username?.trim()?.takeIf { it.isNotBlank() }
            ?: user.cinecaUsername?.trim()?.takeIf { it.isNotBlank() }
        teacherUsername?.let { "http://docenti.unimol.it/index.php?u=$it" }
    } else {
        null
    }

    return StudentDetails(
        fullName = user.displayName,
        matricola = user.matricola,
        email = user.email,
        degreeName = user.degreeName,
        departmentName = user.departmentName,
        matId = user.matId,
        stuId = user.stuId,
        anaId = user.anaId,
        cdsId = user.cdsId,
        dipId = user.dipId,
        badgeCode = user.matricola,
        badgeQrValue = user.badgeQrValue ?: professorBadgeQr,
        badgeBarcodeValue = user.matricola?.takeIf { value -> value.isNotBlank() && value.all { it.code in 0..127 } },
        photoUrl = resolvedPhotoUrl,
    )
}

internal suspend fun UniBackendEngine.fetchConnectedDevices(
    user: BackendUser,
): List<ConnectedDevice> {
    val payload = postV1Data(
        url = ApiConfig.connectedDevicesEndpoint,
        user = user,
    )
    val localToken = (activeTokenOverride ?: user.token)?.trim()?.takeIf { it.isNotBlank() }
    val localModel = normalizeDeviceField(currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() })
    val localOsVersion = normalizeDeviceField(currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() })
    val localPlatform = if (localOsVersion?.startsWith("ios", ignoreCase = true) == true) "ios" else "android"

    val candidates = (extractObjects(payload) + extractObjectsDeep(payload))
        .distinctBy { item -> item.toString() }
        .filter { item -> isLikelyConnectedDeviceObject(item) }

    AppLog.i(
        "ConnectedDevices",
        "parsed account device candidates",
        mapOf(
            "count" to candidates.size,
            "sampleKeys" to candidates.firstOrNull()?.keys?.sorted()?.joinToString(",").orEmpty(),
        ),
    )

    val parsedDevices = candidates.map { item ->
        val model = normalizeDeviceField(item.firstString("model", "device", "nomeDevice", "modello"))
        val appVersion = normalizeDeviceField(
            item.firstString("appVersion", "app_version", "verApp", "versioneApp", "cordovaVersion", "version"),
        )
        val osVersion = normalizeDeviceField(
            item.firstString("osVersion", "os_version", "version", "os", "sistemaOperativo", "sistema_operativo"),
        )
        val platform = normalizeDeviceField(item.firstString("platform", "piattaforma", "devicePlatform"))
        val manufacturer = normalizeDeviceField(item.firstString("manufacturer", "vendor", "marca"))
        // In UniMol 4.0.0 `/sessione/dispositivi`, remote revocation passes `device_id` (field `id`)
        val rawSessionToken = item.firstString("token", "sessionToken", "session_token", "logoutToken")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val deviceIdentifier = item.firstString(
            "id", "device_id", "deviceId", "id_dispositivo", "idDispositivo",
            "token", "sessionToken", "session_token", "logoutToken",
        ) ?: item.entries.firstNotNullOfOrNull { (_, value) ->
            val str = (value as? JsonPrimitive)?.contentOrNull()?.trim()
            if (str != null && Regex("^[a-fA-F0-9]{64}$").matches(str)) str else null
        }
        val lastLoginRaw = item.firstString(
            "lastLogin", "ultimo_accesso", "last_login", "lastAccess", "last_access",
            "dataUltimoAccesso", "data_ultimo_accesso", "date", "data",
        )
        val normalizedId = deviceIdentifier?.trim()?.takeIf { it.isNotBlank() }
        val isCurrentByToken = !localToken.isNullOrBlank() && (
            (!normalizedId.isNullOrBlank() && normalizedId == localToken) ||
                (!rawSessionToken.isNullOrBlank() && rawSessionToken == localToken)
        )
        val isCurrentByFingerprint = normalizedId.isNullOrBlank() &&
            !localModel.isNullOrBlank() &&
            !model.isNullOrBlank() &&
            model.equals(localModel, ignoreCase = true) &&
            (platform?.equals(localPlatform, ignoreCase = true) ?: true) &&
            (localOsVersion.isNullOrBlank() || osVersion?.contains(localOsVersion, ignoreCase = true) == true)
        val explicitCurrentVerdict = item.explicitCurrentDeviceVerdict()
        val isCurrentDevice = when (explicitCurrentVerdict) {
            true -> true
            false -> false
            null -> isCurrentByToken || isCurrentByFingerprint
        }

        ConnectedDevice(
            lastLogin = normalizeDateTime(lastLoginRaw) ?: lastLoginRaw ?: "-",
            serialCode = item.firstString("serialCode", "matricola", "serial", "mat_id"),
            model = model,
            osVersion = osVersion,
            appVersion = appVersion,
            platform = platform,
            manufacturer = manufacturer,
            token = normalizedId,
            virtual = item.firstString("virtual", "isVirtual"),
            isCurrentDevice = isCurrentDevice,
        )
    }.distinctBy { device ->
        "${device.token}|${device.lastLogin}|${device.model}|${device.osVersion}"
    }

    val devicesWithCurrentSession = if (parsedDevices.any(ConnectedDevice::isCurrentDevice) || localToken == null) {
        parsedDevices
    } else {
        parsedDevices + ConnectedDevice(
            lastLogin = "-",
            model = localModel,
            osVersion = localOsVersion,
            appVersion = currentAppVersionName().trim().takeIf { it.isNotBlank() },
            platform = localPlatform,
            token = localToken,
            isCurrentDevice = true,
        )
    }

    return devicesWithCurrentSession.sortedWith(
        compareByDescending<ConnectedDevice> { it.isCurrentDevice }
            .thenByDescending { parseDateTimeForSort(it.lastLogin) },
    )
}

internal suspend fun UniBackendEngine.submitDeviceDisconnection(
    user: BackendUser,
    targetToken: String,
): String {
    val cleanedTargetToken = targetToken.trim().takeIf { it.isNotBlank() }
        ?: throw UniSdkArgumentException(localized(Res.string.backend_device_token_invalid))

    performDeviceDisconnect(user = user, targetToken = cleanedTargetToken)
    return localized(Res.string.backend_device_disconnect_success)
}

internal suspend fun UniBackendEngine.submitAllOtherDevicesDisconnection(
    user: BackendUser,
): String {
    val localToken = (activeTokenOverride ?: user.token)?.trim()?.takeIf { it.isNotBlank() }
    val devices = fetchConnectedDevices(user)
    val targetIds = devices
        .filterNot { it.isCurrentDevice }
        .mapNotNull { it.token?.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .filter { token -> token != localToken }

    if (targetIds.isEmpty()) {
        return localized(Res.string.backend_device_disconnect_all_none)
    }

    var disconnectedCount = 0
    targetIds.forEach { deviceId ->
        performDeviceDisconnect(user = user, targetToken = deviceId)
        disconnectedCount += 1
    }

    return if (disconnectedCount == 1) {
        localized(Res.string.backend_device_disconnect_all_single)
    } else {
        localized(Res.string.backend_device_disconnect_all_success, disconnectedCount)
    }
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}
