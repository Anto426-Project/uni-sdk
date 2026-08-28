package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class UniSessionVaultTest {
    @Test
    fun sessionRejectsAUserContainingLoginCredentials() = runTest {
        val vault = UniSessionVault()

        assertFailsWith<IllegalStateException> {
            vault.register(fixtureUser(username = "stored-user", password = "stored-password"))
        }
    }

    @Test
    fun credentialsAreAttachedOnlyToTheResolvedCallSnapshot() = runTest {
        val vault = UniSessionVault()
        val session = vault.register(fixtureUser())
        val credentials = UniCredentials("one-shot-user", "one-shot-password")

        val callUser = vault.resolve(session, credentials)
        val storedUser = vault.profile(session)

        assertEquals("one-shot-user", callUser.username)
        assertEquals("one-shot-password", callUser.password)
        assertNull(storedUser.username)
        assertNull(storedUser.password)
        assertFalse(credentials.toString().contains("one-shot-password"))
    }

    @Test
    fun sessionFromAnotherSdkInstanceIsRejected() = runTest {
        val first = UniSessionVault()
        val second = UniSessionVault()
        val session = first.register(fixtureUser())

        assertFailsWith<InvalidUniSessionException> {
            second.resolve(session, UniCredentials("user", "password"))
        }
    }

    private fun fixtureUser(
        username: String? = null,
        password: String? = null,
    ): BackendUser =
        BackendUser(
            id = "fixture-id",
            displayName = "Fixture User",
            isGuest = false,
            degreeName = "Fixture Degree",
            username = username,
            password = password,
            token = "fixture-session-token",
        )
}
