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

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.platform.currentEpochMillis
import com.anto426.unisdk.session.InvalidUniSessionTicketException
import com.anto426.unisdk.session.UniSessionTicket
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val CURRENT_TICKET_VERSION = 1

@Serializable
private data class UniSessionTicketPayload(
    val version: Int,
    val issuedAtEpochMillis: Long,
    val user: BackendUser,
)

internal object UniSessionTicketCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(user: BackendUser): UniSessionTicket {
        require(user.username.isNullOrEmpty()) { UniSdkErrorCode.SESSION_TICKET_CONTAINS_USERNAME.value }
        require(user.password.isNullOrEmpty()) { UniSdkErrorCode.SESSION_TICKET_CONTAINS_PASSWORD.value }
        val payload =
            json.encodeToString(
                UniSessionTicketPayload(
                    version = CURRENT_TICKET_VERSION,
                    issuedAtEpochMillis = currentEpochMillis(),
                    user = user,
                )
            ).encodeToByteArray()
        return try {
            UniSessionTicket.create(payload)
        } finally {
            payload.fill(0)
        }
    }

    fun decode(ticket: UniSessionTicket): BackendUser {
        val bytes = ticket.export()
        return try {
            val payload = json.decodeFromString<UniSessionTicketPayload>(
                bytes.decodeToString(throwOnInvalidSequence = true)
            )
            if (payload.version != CURRENT_TICKET_VERSION ||
                !payload.user.username.isNullOrEmpty() ||
                !payload.user.password.isNullOrEmpty() ||
                payload.user.token.isNullOrBlank()
            ) {
                throw InvalidUniSessionTicketException()
            }
            payload.user
        } catch (error: InvalidUniSessionTicketException) {
            throw error
        } catch (error: Throwable) {
            throw InvalidUniSessionTicketException(error)
        } finally {
            bytes.fill(0)
        }
    }
}
