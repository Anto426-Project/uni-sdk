package com.anto426.unisdk.backend

import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.session.InvalidUniSessionException
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class UniSessionVault {
    private val lock = Mutex()
    private val userByCapability = mutableMapOf<UniSession, BackendUser>()

    suspend fun register(user: BackendUser): UniSession {
        check(user.password.isNullOrEmpty()) { "A Uni session cannot retain a password" }
        check(user.username.isNullOrEmpty()) { "A Uni session cannot retain login credentials" }
        val capability = UniSession()
        lock.withLock { userByCapability[capability] = user }
        return capability
    }

    suspend fun resolve(
        session: UniSession,
        credentials: UniCredentials,
    ): BackendUser {
        val storedUser =
            lock.withLock {
                userByCapability[session] ?: throw InvalidUniSessionException()
            }
        return storedUser.copy(
            username = credentials.username,
            password = credentials.password,
        )
    }

    suspend fun profile(session: UniSession): BackendUser =
        lock.withLock {
            userByCapability[session] ?: throw InvalidUniSessionException()
        }

    suspend fun invalidate(session: UniSession) {
        lock.withLock {
            userByCapability.remove(session) ?: throw InvalidUniSessionException()
        }
    }

    suspend fun invalidateAll() {
        lock.withLock { userByCapability.clear() }
    }
}
