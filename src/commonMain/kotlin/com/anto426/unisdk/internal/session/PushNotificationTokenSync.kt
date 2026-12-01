package com.anto426.unisdk.internal.session

import com.anto426.unisdk.internal.engine.ApiConfig
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class PushNotificationTokenSyncAttempt(
    val endpoint: String,
    val endpointLabel: String,
    val payloadLabel: String,
    val payload: JsonObject,
)

/** Pushes the notification token to `/api/v1/sessione/aggiornaTokenNotifiche` with Bearer auth. */
internal fun buildPushNotificationTokenSyncAttempts(
    notificationsToken: String,
    endpoint: String = ApiConfig.updateNotificationsTokenEndpoint,
): List<PushNotificationTokenSyncAttempt> {
    val cleanedNotificationsToken = notificationsToken.trim()
    return listOf(
        PushNotificationTokenSyncAttempt(
            endpoint = endpoint,
            endpointLabel = "v1 aggiornaTokenNotifiche",
            payloadLabel = "tokenNotifiche",
            payload = buildJsonObject {
                put("tokenNotifiche", cleanedNotificationsToken)
            },
        ),
    )
}
