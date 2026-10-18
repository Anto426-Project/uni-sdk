package com.anto426.unisdk.internal.transport

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.update.*

import com.anto426.unisdk.errors.*

import com.anto426.unisdk.transport.InvalidTransportSessionException
import com.anto426.unisdk.transport.TransportSession
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps reverse-engineered PHP session material inside one SDK instance. */
internal class TransportSessionVault {
    private val lock = Mutex()
    private val connectionByCapability = mutableMapOf<TransportSession, TransportConnection>()

    suspend fun register(connection: TransportConnection): TransportSession {
        require(connection.sessionHandle.isNotBlank()) {
            UniSdkErrorCode.TRANSPORT_SESSION_EMPTY.value
        }
        val capability = TransportSession()
        lock.withLock {
            connectionByCapability[capability] = connection
        }
        return capability
    }

    suspend fun resolve(capability: TransportSession): TransportConnection =
        lock.withLock {
            connectionByCapability[capability]
                ?: throw InvalidTransportSessionException()
        }

    suspend fun invalidate(capability: TransportSession): TransportConnection =
        lock.withLock {
            connectionByCapability.remove(capability)
                ?: throw InvalidTransportSessionException()
        }

    suspend fun invalidateOwnedBy(owner: UniSession): List<TransportConnection> =
        lock.withLock {
            val owned =
                connectionByCapability
                    .filterValues { connection -> connection.owner === owner }
                    .toList()
            owned.forEach { (capability, _) -> connectionByCapability.remove(capability) }
            owned.map { (_, connection) -> connection }
        }

    suspend fun invalidateAll(): List<TransportConnection> =
        lock.withLock {
            val connections = connectionByCapability.values.toList()
            connectionByCapability.clear()
            connections
        }

    internal suspend fun activeSessionCount(): Int =
        lock.withLock { connectionByCapability.size }
}

internal class TransportConnection(
    val owner: UniSession,
    val engine: UniBackendEngine,
    val sessionHandle: String,
) {
    fun close() {
        engine.transportDeleteUrlByBookingId.clear()
        engine.transportCookieByHomeUrl.clear()
        engine.transportContextBySessionCookie.clear()
        engine.client.close()
    }
}
