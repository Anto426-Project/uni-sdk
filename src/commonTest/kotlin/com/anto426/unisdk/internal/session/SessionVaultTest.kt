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

import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotSame

class SessionVaultTest {
    @Test
    fun sessionRejectsAUserContainingLoginCredentials() = runTest {
        val vault = UniSessionVault()
        val engine = testEngine()

        assertFailsWith<IllegalStateException> {
            vault.register(
                fixtureUser(username = "stored-user", password = "stored-password"),
                engine,
            )
        }
        engine.client.close()
    }

    @Test
    fun credentialsAreAttachedOnlyToTheResolvedCallSnapshot() = runTest {
        val vault = UniSessionVault()
        val session = vault.register(fixtureUser(), testEngine())
        val credentials = UniCredentials("one-shot-user", "one-shot-password")

        val callUser = vault.resolve(session, credentials).user
        val storedUser = vault.profile(session)

        assertEquals("one-shot-user", callUser.username)
        assertEquals("one-shot-password", callUser.password)
        assertNull(storedUser.username)
        assertNull(storedUser.password)
        assertFalse(credentials.toString().contains("one-shot-password"))
        vault.invalidate(session).engine.client.close()
    }

    @Test
    fun sessionFromAnotherSdkInstanceIsRejected() = runTest {
        val first = UniSessionVault()
        val second = UniSessionVault()
        val session = first.register(fixtureUser(), testEngine())

        assertFailsWith<InvalidUniSessionException> {
            second.resolve(session, UniCredentials("user", "password"))
        }
        first.invalidate(session).engine.client.close()
    }

    @Test
    fun everyOpaqueSessionOwnsADifferentBackendEngine() = runTest {
        val vault = UniSessionVault()
        val first = vault.register(fixtureUser(), testEngine())
        val second = vault.register(fixtureUser(), testEngine())
        val credentials = UniCredentials("user", "password")

        val firstEngine = vault.resolve(first, credentials).engine
        val secondEngine = vault.resolve(second, credentials).engine

        assertNotSame(firstEngine, secondEngine)
        assertNotSame(firstEngine.client, secondEngine.client)
        vault.invalidate(first).engine.client.close()
        vault.invalidate(second).engine.client.close()
    }

    @Test
    fun multipleAccountsRemainIndependentWhenOneSessionIsClosed() = runTest {
        val vault = UniSessionVault()
        val first =
            vault.register(
                fixtureUser(id = "account-a", token = "token-a"),
                testEngine(),
            )
        val second =
            vault.register(
                fixtureUser(id = "account-b", token = "token-b"),
                testEngine(),
            )

        assertEquals(
            "account-a",
            vault.resolve(first, UniCredentials("user-a", "password-a")).user.id,
        )
        assertEquals(
            "account-b",
            vault.resolve(second, UniCredentials("user-b", "password-b")).user.id,
        )

        vault.invalidate(first).engine.client.close()

        assertFailsWith<InvalidUniSessionException> {
            vault.resolve(first, UniCredentials("user-a", "password-a"))
        }
        val remaining =
            vault.resolve(second, UniCredentials("user-b", "password-b")).user
        assertEquals("account-b", remaining.id)
        assertEquals("token-b", remaining.token)
        assertEquals("user-b", remaining.username)
        vault.invalidate(second).engine.client.close()
    }

    private fun testEngine(): UniBackendEngine =
        UniBackendEngine(HttpClient(MockEngine { respondOk() }))

    private fun fixtureUser(
        id: String = "fixture-id",
        token: String = "fixture-session-token",
        username: String? = null,
        password: String? = null,
    ): BackendUser =
        BackendUser(
            id = id,
            displayName = "Fixture User",
            isGuest = false,
            degreeName = "Fixture Degree",
            username = username,
            password = password,
            token = token,
        )
}
