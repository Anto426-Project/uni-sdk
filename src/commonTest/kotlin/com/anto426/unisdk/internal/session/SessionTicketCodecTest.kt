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

import com.anto426.unisdk.session.InvalidUniSessionTicketException
import com.anto426.unisdk.session.UniSessionTicket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class SessionTicketCodecTest {
    @Test
    fun roundTripRestoresOnlyServerSessionState() {
        val storedUser = fixtureUser()

        val ticket = UniSessionTicketCodec.encode(storedUser)
        val restored = UniSessionTicketCodec.decode(ticket)

        assertEquals(storedUser, restored)
        assertFalse(ticket.export().decodeToString().contains("fixture-password"))
    }

    @Test
    fun credentialsCannotBeEncodedIntoATicket() {
        assertFailsWith<IllegalArgumentException> {
            UniSessionTicketCodec.encode(
                fixtureUser().copy(
                    username = "fixture-user",
                    password = "fixture-password",
                )
            )
        }
    }

    @Test
    fun malformedTicketsAreRejectedExplicitly() {
        val ticket = UniSessionTicket.restore("not-a-ticket".encodeToByteArray())

        assertFailsWith<InvalidUniSessionTicketException> {
            UniSessionTicketCodec.decode(ticket)
        }
    }

    @Test
    fun exportedTicketBytesAreCallerOwnedCopies() {
        val ticket = UniSessionTicketCodec.encode(fixtureUser())
        val first = ticket.export()
        first.fill(0)

        assertFalse(ticket.export().all { it == 0.toByte() })
    }

    private fun fixtureUser(): BackendUser =
        BackendUser(
            id = "account-id",
            displayName = "Fixture User",
            isGuest = false,
            degreeName = "Fixture Degree",
            token = "server-session-token",
        )
}
