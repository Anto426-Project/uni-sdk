package com.anto426.unisdk.internal.library

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

internal actual fun createLibraryHttpClient(): HttpClient = HttpClient(OkHttp) { configureLibraryHttpClient() }
