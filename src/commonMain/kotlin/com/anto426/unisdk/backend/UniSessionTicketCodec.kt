package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.withCanonicalCareerKeys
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
        require(user.username.isNullOrEmpty()) { "A session ticket cannot contain a username" }
        require(user.password.isNullOrEmpty()) { "A session ticket cannot contain a password" }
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
            payload.user.withCanonicalCareerKeys()
        } catch (error: InvalidUniSessionTicketException) {
            throw error
        } catch (error: Throwable) {
            throw InvalidUniSessionTicketException(error)
        } finally {
            bytes.fill(0)
        }
    }
}
