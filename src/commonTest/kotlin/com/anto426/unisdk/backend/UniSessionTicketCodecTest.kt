package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.BackendCareerSession
import com.anto426.unisdk.backend.model.BackendCareerType
import com.anto426.unisdk.session.InvalidUniSessionTicketException
import com.anto426.unisdk.session.UniSessionTicket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class UniSessionTicketCodecTest {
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

    @Test
    fun oldProfessorTicketMigratesToStableIdentity() {
        val legacyKey = "professor|42|7|docenza|scienze"
        val user = fixtureUser().copy(
            activeCareerKey = legacyKey,
            careers = listOf(
                BackendCareerSession(
                    key = legacyKey, displayName = "Anna Rossi", degreeName = "Docenza",
                    teacherId = "42", dipId = "7", departmentName = "Scienze",
                    type = BackendCareerType.PROFESSOR,
                ),
            ),
        )

        val restored = UniSessionTicketCodec.decode(UniSessionTicketCodec.encode(user))

        assertEquals("professor|42|7", restored.activeCareerKey)
        assertEquals("professor|42|7", restored.careers.single().key)
        assertEquals(BackendCareerType.PROFESSOR, restored.activeCareerType)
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
