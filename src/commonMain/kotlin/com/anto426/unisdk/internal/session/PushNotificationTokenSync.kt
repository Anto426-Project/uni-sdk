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

/** UniMol 4.0.0 pushes the FCM token exclusively to `/api/v1/sessione/aggiornaTokenNotifiche` with Bearer auth. */
internal fun buildPushNotificationTokenSyncAttempts(
    notificationsToken: String,
): List<PushNotificationTokenSyncAttempt> {
    val cleanedNotificationsToken = notificationsToken.trim()
    return listOf(
        PushNotificationTokenSyncAttempt(
            endpoint = ApiConfig.updateNotificationsTokenEndpoint,
            endpointLabel = "app.unimol v1 aggiornaTokenNotifiche",
            payloadLabel = "tokenNotifiche",
            payload = buildJsonObject {
                put("tokenNotifiche", cleanedNotificationsToken)
            },
        ),
    )
}
