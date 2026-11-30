package com.anto426.unisdk.internal.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies

internal actual fun createDefaultBackendHttpClient(followRedirects: Boolean): HttpClient =
    HttpClient(Darwin) {
        expectSuccess = false
        this.followRedirects = followRedirects
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 25_000
        }
        install(HttpCookies) { storage = AcceptAllCookiesStorage() }
    }
