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

import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class UniSessionVault {
    private val lock = Mutex()
    private val recordByCapability = mutableMapOf<UniSession, UniSessionRecord>()

    suspend fun register(
        user: BackendUser,
        engine: UniBackendEngine,
    ): UniSession {
        check(user.password.isNullOrEmpty()) { UniSdkErrorCode.SESSION_CONTAINS_PASSWORD.value }
        check(user.username.isNullOrEmpty()) { UniSdkErrorCode.SESSION_CONTAINS_CREDENTIALS.value }
        val capability = UniSession()
        lock.withLock {
            recordByCapability[capability] = UniSessionRecord(user = user, engine = engine)
        }
        return capability
    }

    suspend fun resolve(
        session: UniSession,
        credentials: UniCredentials,
    ): ResolvedUniSession {
        val record =
            lock.withLock {
                recordByCapability[session] ?: throw InvalidUniSessionException()
            }
        return ResolvedUniSession(
            engine = record.engine,
            user =
                record.user.copy(
                    username = credentials.username,
                    password = credentials.password,
                ),
        )
    }

    suspend fun profile(session: UniSession): BackendUser =
        lock.withLock {
            recordByCapability[session]?.user ?: throw InvalidUniSessionException()
        }

    suspend fun invalidate(session: UniSession): UniSessionRecord =
        lock.withLock {
            recordByCapability.remove(session) ?: throw InvalidUniSessionException()
        }

    suspend fun invalidateAll(): List<UniSessionRecord> =
        lock.withLock {
            val records = recordByCapability.values.toList()
            recordByCapability.clear()
            records
        }
}

internal data class UniSessionRecord(
    val user: BackendUser,
    val engine: UniBackendEngine,
)

internal data class ResolvedUniSession(
    val user: BackendUser,
    val engine: UniBackendEngine,
)
