package com.anto426.unisdk.internal.session

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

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
    )
}
