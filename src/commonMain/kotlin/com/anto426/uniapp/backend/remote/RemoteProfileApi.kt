package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.ConnectedDeviceData
import com.anto426.uniapp.backend.model.SettingsData
import com.anto426.uniapp.backend.model.StudentDetailsData
import com.anto426.uniapp.platform.currentDeviceModelName
import com.anto426.uniapp.platform.currentOsVersionLabel
import com.anto426.uniapp.platform.syncPushNotificationSubscriptions
import uniapp.composeapp.generated.resources.Res
import uniapp.composeapp.generated.resources.StringResource
import uniapp.composeapp.generated.resources.getString
import uniapp.composeapp.generated.resources.backend_device_disconnect_all_none
import uniapp.composeapp.generated.resources.backend_device_disconnect_all_single
import uniapp.composeapp.generated.resources.backend_device_disconnect_all_success
import uniapp.composeapp.generated.resources.backend_device_disconnect_success
import uniapp.composeapp.generated.resources.backend_device_token_invalid

internal suspend fun RemoteUniBackendServiceEngine.loadStudentDetailsByCategory(
        user: BackendUser,
): StudentDetailsData {
        val badgeObject =
                runCatching {
                                val stuId = user.stuId ?: return@runCatching null
                                val badgeJson =
                                        getCinecaJson(
                                                endpointTemplate = ApiConfig.badgeEndpoint,
                                                user = user,
                                                queryParams = mapOf("stuId" to stuId),
                                        )
                                extractObjects(badgeJson).firstOrNull()
                        }
                        .getOrNull()

        val resolvedPhotoUrl = runCatching { resolvePhotoUrl(user) }.getOrNull() ?: user.photoUrl

        return StudentDetailsData(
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
                        ),
                photoUrl = resolvedPhotoUrl,
        )
}

internal suspend fun RemoteUniBackendServiceEngine.loadConnectedDevicesByCategory(
        user: BackendUser,
): List<ConnectedDeviceData> {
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

        return candidates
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
                                        "token",
                                        "sessionToken",
                                        "session_token",
                                        "logoutToken",
                                )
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

                        ConnectedDeviceData(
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
                                isCurrentDevice = isCurrentByToken || isCurrentByFingerprint,
                        )
                }
                .distinctBy { device ->
                        "${device.token}|${device.lastLogin}|${device.model}|${device.osVersion}"
                }
                .sortedByDescending { parseDateTimeForSort(it.lastLogin) }
}

internal suspend fun RemoteUniBackendServiceEngine.disconnectDeviceByCategory(
        user: BackendUser,
        targetToken: String,
): String {
        val cleanedTargetToken =
                targetToken.trim().takeIf { it.isNotBlank() }
                        ?: throw IllegalArgumentException(
                                localized(Res.string.backend_device_token_invalid)
                        )

        performDeviceDisconnect(user = user, targetToken = cleanedTargetToken)
        return localized(Res.string.backend_device_disconnect_success)
}

internal suspend fun RemoteUniBackendServiceEngine.disconnectAllOtherDevicesByCategory(
        user: BackendUser,
): String {
        val localToken = user.token?.trim()?.takeIf { it.isNotBlank() }
        val devices = loadConnectedDevicesByCategory(user)
        val targetTokens =
                devices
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

internal fun RemoteUniBackendServiceEngine.loadSettingsByCategory(user: BackendUser): SettingsData {
        return settingsByUserId.getOrPut(user.id) {
                SettingsData(
                        notificationsExam = true,
                        notificationsNews = true,
                        notificationsTaxes = true,
                        biometric = false,
                        pinOnLaunch = false,
                        autoSync = true,
                        includeExamOutsideAverageCalculation = false,
                        preferredUpdateChannel = null,
                        gradeForecastSelections = emptyMap(),
                        preferredLanguageCode = null,
                )
        }
}

internal fun RemoteUniBackendServiceEngine.saveSettingsByCategory(
        user: BackendUser,
        settings: SettingsData,
) {
        settingsByUserId[user.id] = settings
        runCatching { syncPushNotificationSubscriptions(user = user, settings = settings) }
}
