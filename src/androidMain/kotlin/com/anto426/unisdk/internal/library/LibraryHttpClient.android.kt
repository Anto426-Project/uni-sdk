package com.anto426.unisdk.internal.library

import com.anto426.unisdk.internal.network.createDefaultBackendHttpClient
import io.ktor.client.HttpClient

internal actual fun createLibraryHttpClient(): HttpClient = createDefaultBackendHttpClient(followRedirects = false)
