package com.anto426.uniapp.backend

import io.ktor.client.HttpClient

class RemoteUniBackendService private constructor(
    private val delegate: UniBackendService,
) : UniBackendService by delegate {
    constructor() : this(RemoteUniBackendServiceEngine())

    constructor(client: HttpClient) : this(RemoteUniBackendServiceEngine(client))
}
