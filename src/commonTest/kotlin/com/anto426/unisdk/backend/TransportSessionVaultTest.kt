package com.anto426.unisdk.backend

import com.anto426.unisdk.transport.InvalidTransportSessionException
import com.anto426.unisdk.session.UniSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class TransportSessionVaultTest {
    @Test
    fun capabilityDoesNotExposeThePhpSession() = runTest {
        val vault = TransportSessionVault()
        val secret = "PHPSESSID=server-secret"

        val session = vault.register(testConnection(secret))

        assertFalse(session.toString().contains(secret))
        assertFalse(session.toString().contains("server-secret"))
        assertEquals(secret, vault.resolve(session).sessionHandle)
        vault.invalidate(session).close()
    }

    @Test
    fun capabilityIsRejectedByAnotherSdkInstance() = runTest {
        val firstInstance = TransportSessionVault()
        val secondInstance = TransportSessionVault()
        val session = firstInstance.register(testConnection("PHPSESSID=first-instance"))

        assertFailsWith<InvalidTransportSessionException> {
            secondInstance.resolve(session)
        }
        firstInstance.invalidate(session).close()
    }

    @Test
    fun closedCapabilityCannotBeUsedAgain() = runTest {
        val vault = TransportSessionVault()
        val session = vault.register(testConnection("PHPSESSID=temporary"))

        vault.invalidate(session).close()

        assertFailsWith<InvalidTransportSessionException> {
            vault.resolve(session)
        }
        assertEquals(0, vault.activeSessionCount())
    }

    @Test
    fun closingSdkInvalidatesEveryCapability() = runTest {
        val vault = TransportSessionVault()
        val first = vault.register(testConnection("PHPSESSID=one"))
        val second = vault.register(testConnection("PHPSESSID=two"))

        vault.invalidateAll().forEach(TransportConnection::close)

        assertFailsWith<InvalidTransportSessionException> { vault.resolve(first) }
        assertFailsWith<InvalidTransportSessionException> { vault.resolve(second) }
        assertEquals(0, vault.activeSessionCount())
    }

    @Test
    fun closingParentSessionInvalidatesOnlyItsTransportCycle() = runTest {
        val vault = TransportSessionVault()
        val firstOwner = UniSession()
        val secondOwner = UniSession()
        val firstChild =
            vault.register(testConnection("PHPSESSID=first-child", firstOwner))
        val secondChild =
            vault.register(testConnection("PHPSESSID=second-child", firstOwner))
        val unrelatedChild =
            vault.register(testConnection("PHPSESSID=unrelated", secondOwner))

        vault.invalidateOwnedBy(firstOwner).forEach(TransportConnection::close)

        assertFailsWith<InvalidTransportSessionException> { vault.resolve(firstChild) }
        assertFailsWith<InvalidTransportSessionException> { vault.resolve(secondChild) }
        assertEquals("PHPSESSID=unrelated", vault.resolve(unrelatedChild).sessionHandle)
        assertEquals(1, vault.activeSessionCount())
        vault.invalidate(unrelatedChild).close()
    }

    private fun testConnection(
        sessionHandle: String,
        owner: UniSession = UniSession(),
    ): TransportConnection =
        TransportConnection(
            owner = owner,
            engine =
                RemoteUniBackendServiceEngine(
                    HttpClient(MockEngine { respondOk() })
                ),
            sessionHandle = sessionHandle,
        )
}
