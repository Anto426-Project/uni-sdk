package com.anto426.unisdk.internal.library

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun createLibraryHttpClient(): HttpClient = HttpClient(Darwin) { configureLibraryHttpClient() }
