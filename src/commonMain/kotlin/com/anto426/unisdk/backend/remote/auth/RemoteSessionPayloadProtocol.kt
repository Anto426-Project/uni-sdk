package com.anto426.unisdk.backend.remote.auth

import com.anto426.unisdk.backend.ApiConfig
import com.anto426.unisdk.backend.RemoteUniBackendServiceEngine
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.remote.common.postJson
import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.currentDeviceAuthorizationUid
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentOsVersionLabel
import com.anto426.unisdk.platform.currentPushNotificationsToken
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal suspend fun RemoteUniBackendServiceEngine.fetchAppSessionPayload(user: BackendUser): JsonElement? {
    val payloads = buildSessionPayloadCandidates(user)
    var fallbackPayload: JsonElement? = null
    payloads.forEach { payload ->
        val response = runCatching { postJson(ApiConfig.sessionEndpoint, payload) }.getOrNull()
            ?: return@forEach
        if (response.statusCode !in 200..299) return@forEach
        val sessionPayload = response.payload ?: return@forEach
        if (isExplicitSessionInvalidPayload(sessionPayload)) return@forEach
        if (extractProfileObject(sessionPayload) != null) return sessionPayload
        if (fallbackPayload == null) fallbackPayload = sessionPayload
    }
    return fallbackPayload
}

internal suspend fun RemoteUniBackendServiceEngine.buildSessionPayloadCandidates(user: BackendUser): List<JsonObject> {
    val token = user.token?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
    val password = user.password?.trim()?.takeIf { it.isNotBlank() }
    val username =
        listOfNotNull(
            user.username?.trim(),
            user.email?.substringBefore("@")?.trim(),
            user.matricola?.trim(),
            user.id.trim(),
        ).firstOrNull { it.isNotBlank() }
    val matricola =
        listOfNotNull(user.matricola?.trim(), user.matId?.trim(), user.id.trim())
            .firstOrNull { it.isNotBlank() }
    val deviceUid = currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() } ?: "uuid"
    val appVersion = currentAppVersionName().trim().takeIf { it.isNotBlank() }
    val model = currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
    val osVersion = currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() }
    val platform = if (osVersion?.startsWith("ios", ignoreCase = true) == true) "ios" else "android"
    val notificationsToken = currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"
    val payloads = mutableListOf<JsonObject>()
    val seenPayloads = linkedSetOf<String>()

    fun addPayload(builder: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        val payload = buildJsonObject(builder)
        if (seenPayloads.add(payload.toString())) payloads += payload
    }

    addPayload { put("token", token) }
    addPayload {
        put("token", token)
        put("uuid", deviceUid)
    }
    addPayload {
        put("token", token)
        put("uuid", deviceUid)
        password?.let {
            put("pass", it)
            put("password", it)
        }
    }
    addPayload {
        put("token", token)
        put("uuid", deviceUid)
        put("platform", platform)
        put("tokenNotifiche", notificationsToken)
        password?.let {
            put("pass", it)
            put("password", it)
        }
        username?.let {
            put("user", it)
            put("username", it)
        }
        matricola?.let {
            put("matricola", it)
            put("mat_id", it)
        }
        user.stuId?.takeIf { it.isNotBlank() }?.let { put("stu_id", it) }
        user.anaId?.takeIf { it.isNotBlank() }?.let { put("ana_id", it) }
        user.cdsId?.takeIf { it.isNotBlank() }?.let { put("cds_id", it) }
        user.dipId?.takeIf { it.isNotBlank() }?.let { put("dip_id", it) }
        appVersion?.let {
            put("appVersion", it)
            put("cordovaVersion", it)
            put("versioneApp", it)
        }
        osVersion?.let { put("osVersion", it) }
        model?.let { put("model", it) }
    }
    return payloads
}
