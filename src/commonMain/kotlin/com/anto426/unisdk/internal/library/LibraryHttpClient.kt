package com.anto426.unisdk.internal.library

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies

internal expect fun createLibraryHttpClient(): HttpClient

internal fun HttpClientConfig<*>.configureLibraryHttpClient() {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        requestTimeoutMillis = 25_000
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 25_000
    }
    install(HttpCookies) { storage = AcceptAllCookiesStorage() }
}
