package com.anto426.unisdk.backend

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class PushNotificationTokenSyncAttempt(
    val endpoint: String,
    val endpointLabel: String,
    val payloadLabel: String,
    val payload: JsonObject,
)

internal fun buildPushNotificationTokenSyncAttempts(
    sessionToken: String,
    notificationsToken: String,
): List<PushNotificationTokenSyncAttempt> {
    val cleanedSessionToken = sessionToken.trim()
    val cleanedNotificationsToken = notificationsToken.trim()
    return listOf(
        PushNotificationTokenSyncAttempt(
            endpoint = ApiConfig.notificationTokenProxyEndpoint,
            endpointLabel = "sync.faufas notificationToken",
            payloadLabel = "notificationToken",
            payload =
                buildJsonObject {
                    put("token", cleanedSessionToken)
                    put("notificationToken", cleanedNotificationsToken)
                },
        ),
        PushNotificationTokenSyncAttempt(
            endpoint = ApiConfig.notificationTokenProxyEndpoint,
            endpointLabel = "sync.faufas notificationToken",
            payloadLabel = "tokenNotifiche",
            payload =
                buildJsonObject {
                    put("token", cleanedSessionToken)
                    put("tokenNotifiche", cleanedNotificationsToken)
                },
        ),
        PushNotificationTokenSyncAttempt(
            endpoint = ApiConfig.updateNotificationsTokenEndpoint,
            endpointLabel = "app.unimol aggiornaTokenNotifiche",
            payloadLabel = "tokenNotifiche",
            payload =
                buildJsonObject {
                    put("token", cleanedSessionToken)
                    put("tokenNotifiche", cleanedNotificationsToken)
                },
        ),
        PushNotificationTokenSyncAttempt(
            endpoint = ApiConfig.updateNotificationsTokenEndpoint,
            endpointLabel = "app.unimol aggiornaTokenNotifiche",
            payloadLabel = "notificationToken",
            payload =
                buildJsonObject {
                    put("token", cleanedSessionToken)
                    put("notificationToken", cleanedNotificationsToken)
                },
        ),
    )
}
