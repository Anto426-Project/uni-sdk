package com.anto426.unisdk.backend

import com.anto426.unisdk.errors.sdkCall
import com.anto426.unisdk.internal.engine.UniBackendEngine
import io.ktor.client.HttpClient

class RemoteUniBackendService private constructor(
    private val engine: UniBackendEngine,
    private val ownsClient: Boolean,
) : UniBackendService by engine {
    constructor() : this(
        engine = UniBackendEngine(),
        ownsClient = true,
    )

    constructor(client: HttpClient) : this(
        engine = UniBackendEngine(client),
        ownsClient = false,
    )

    constructor(registrationAttestationProvider: RegistrationAttestationProvider) : this(
        engine = UniBackendEngine(registrationAttestationProvider = registrationAttestationProvider),
        ownsClient = true,
    )

    constructor(client: HttpClient, registrationAttestationProvider: RegistrationAttestationProvider) : this(
        engine = UniBackendEngine(client, registrationAttestationProvider),
        ownsClient = false,
    )

    /** Releases the internally created HTTP client and its in-memory session cookies. */
    suspend fun close() {
        sdkCall {
            engine.invalidateAllSessions()
            if (ownsClient) {
                engine.client.close()
            }
        }
    }
}
