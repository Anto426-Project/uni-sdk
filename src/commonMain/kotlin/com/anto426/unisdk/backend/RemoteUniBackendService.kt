package com.anto426.unisdk.backend

import io.ktor.client.HttpClient
import com.anto426.unisdk.errors.sdkCall

class RemoteUniBackendService private constructor(
    private val engine: RemoteUniBackendServiceEngine,
    private val ownsClient: Boolean,
) : UniBackendService by engine {
    constructor() : this(
        engine = RemoteUniBackendServiceEngine(),
        ownsClient = true,
    )

    constructor(client: HttpClient) : this(
        engine = RemoteUniBackendServiceEngine(client),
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
