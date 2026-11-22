package com.anto426.unisdk.internal.profile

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
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentOsVersionLabel

internal suspend fun UniBackendEngine.fetchStudentDetails(
        user: BackendUser,
): StudentDetails {
        val badgeObject =
                optionalRemoteValue {
                                val stuId = user.stuId ?: return@optionalRemoteValue null
                                val badgeJson =
                                        getAcademicJson(
                                                endpointTemplate = ApiConfig.studentBadgeEndpoint,
                                                user = user,
                                                queryParams = mapOf("stuId" to stuId),
                                        )
                                selectBadgeRecord(extractObjectsDeep(badgeJson))
                        }

        val resolvedPhotoUrl = optionalRemoteValue { resolvePhotoUrl(user) } ?: user.photoUrl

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
                badgeCode =
                        badgeObject?.firstString(
                                "codiceBadge",
                                "badgeCode",
                                "serialCode",
                                "matricola",
                                "numeroBadge",
                        )
                                ?: user.matricola,
                badgeQrValue =
                        badgeObject?.firstString(
                                "qrCode",
                                "qrcode",
                                "qr_code",
                                "qrValue",
                                "qr_value",
                                "qr",
                                "barcode",
                        ) ?: user.badgeQrValue ?: loadOfficialBadgeFromSession(user),
                badgeBarcodeValue = officialBadgeBarcodeValue(badgeObject),
                photoUrl = resolvedPhotoUrl,
        )
}

internal suspend fun UniBackendEngine.fetchConnectedDevices(
        user: BackendUser,
): List<ConnectedDevice> {
        val payload =
                getSyncJson(
                        user = user,
                        serviceId = SyncServiceId.ACCOUNTS,
                )
        val localToken = user.token?.trim()?.takeIf { it.isNotBlank() }
        val localModel =
                normalizeDeviceField(currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() })
        val localOsVersion =
                normalizeDeviceField(currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() })
        val localPlatform =
                if (localOsVersion?.startsWith("ios", ignoreCase = true) == true) "ios"
                else "android"

        val candidates =
                (extractObjects(payload) + extractObjectsDeep(payload))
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

        val parsedDevices = candidates
                .map { item ->
                        val model =
                                normalizeDeviceField(
                                        item.firstString(
                                                "model",
                                                "device",
                                                "nomeDevice",
                                                "modello",
                                        )
                                )
                        val appVersion =
                                normalizeDeviceField(
                                        item.firstString(
                                                "app_version",
                                                "appVersion",
                                                "verApp",
                                                "versioneApp",
                                                "cordovaVersion",
                                                "version",
                                        )
                                )
                        val osVersion =
                                normalizeDeviceField(
                                        item.firstString(
                                                "os_version",
                                                "osVersion",
                                                "version",
                                                "os",
                                                "sistemaOperativo",
                                                "sistema_operativo",
                                        )
                                )
                        val platform =
                                normalizeDeviceField(
                                        item.firstString(
                                                "platform",
                                                "piattaforma",
                                                "devicePlatform",
                                        )
                                )
                        val manufacturer =
                                normalizeDeviceField(
                                        item.firstString(
                                                "manufacturer",
                                                "vendor",
                                                "marca",
                                        )
                                )
                        val token =
                                item.firstString(
                                        "device_id",
                                        "deviceId",
                                        "id_dispositivo",
                                        "idDispositivo",
                                        "token",
                                        "sessionToken",
                                        "session_token",
                                        "logoutToken",
                                ) ?: item.entries.firstNotNullOfOrNull { (_, value) ->
                                        val str = (value as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull()?.trim()
                                        if (str != null && Regex("^[a-fA-F0-9]{64}$").matches(str)) str else null
                                }
                        val lastLoginRaw =
                                item.firstString(
                                        "ultimo_accesso",
                                        "lastLogin",
                                        "last_login",
                                        "lastAccess",
                                        "last_access",
                                        "dataUltimoAccesso",
                                        "data_ultimo_accesso",
                                        "lastAccess",
                                        "date",
                                        "data",
                                )
                        val normalizedToken = token?.trim()?.takeIf { it.isNotBlank() }
                        val isCurrentByToken =
                                !normalizedToken.isNullOrBlank() &&
                                        !localToken.isNullOrBlank() &&
                                        normalizedToken == localToken
                        val isCurrentByFingerprint =
                                normalizedToken.isNullOrBlank() &&
                                        !localModel.isNullOrBlank() &&
                                        !model.isNullOrBlank() &&
                                        model.equals(localModel, ignoreCase = true) &&
                                        (platform?.equals(localPlatform, ignoreCase = true)
                                                ?: true) &&
                                        (localOsVersion.isNullOrBlank() ||
                                                osVersion?.contains(
                                                        localOsVersion,
                                                        ignoreCase = true,
                                                ) == true)
                        val explicitCurrentVerdict = item.explicitCurrentDeviceVerdict()
                        val isCurrentDevice = when (explicitCurrentVerdict) {
                                true -> true
                                false -> false
                                null -> isCurrentByToken || isCurrentByFingerprint
                        }

                        ConnectedDevice(
                                lastLogin = normalizeDateTime(lastLoginRaw) ?: lastLoginRaw ?: "-",
                                serialCode =
                                        item.firstString(
                                                "matricola",
                                                "serialCode",
                                                "serial",
                                                "mat_id",
                                        ),
                                model = model,
                                osVersion = osVersion,
                                appVersion = appVersion,
                                platform = platform,
                                manufacturer = manufacturer,
                                token = normalizedToken,
                                virtual = item.firstString("virtual", "isVirtual"),
                                isCurrentDevice = isCurrentDevice,
                        )
                }
                .distinctBy { device ->
                        "${device.token}|${device.lastLogin}|${device.model}|${device.osVersion}"
                }

        val devicesWithCurrentSession =
                if (parsedDevices.any(ConnectedDevice::isCurrentDevice) || localToken == null) {
                        parsedDevices
                } else {
                        parsedDevices +
                                ConnectedDevice(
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
                        .thenByDescending { parseDateTimeForSort(it.lastLogin) }
        )
}

internal suspend fun UniBackendEngine.submitDeviceDisconnection(
        user: BackendUser,
        targetToken: String,
): String {
        val cleanedTargetToken =
                targetToken.trim().takeIf { it.isNotBlank() }
                        ?: throw UniSdkArgumentException(
                                localized(Res.string.backend_device_token_invalid)
                        )

        performDeviceDisconnect(user = user, targetToken = cleanedTargetToken)
        return localized(Res.string.backend_device_disconnect_success)
}

internal suspend fun UniBackendEngine.submitAllOtherDevicesDisconnection(
        user: BackendUser,
): String {
        val localToken = user.token?.trim()?.takeIf { it.isNotBlank() }
        val devices = fetchConnectedDevices(user)
        val targetTokens =
                devices
                        .filterNot { it.isCurrentDevice }
                        .mapNotNull { it.token?.trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .filter { token -> token != localToken }

        if (targetTokens.isEmpty()) {
                return localized(Res.string.backend_device_disconnect_all_none)
        }

        var disconnectedCount = 0
        targetTokens.forEach { token ->
                performDeviceDisconnect(user = user, targetToken = token)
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
