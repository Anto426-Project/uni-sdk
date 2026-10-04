package com.anto426.unisdk.backend

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies

/**
 * Creates an isolated desktop client backed by the platform trust store.
 *
 * OkHttp keeps its standard certificate-chain and hostname verification. Do not install a
 * permissive trust manager here: old-device certificate support must be added through a
 * separately verified supplemental trust provider.
 */
internal actual fun createDefaultBackendHttpClient(): HttpClient =
    HttpClient(OkHttp) {
        expectSuccess = false
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 25_000
        }
        install(HttpCookies) {
            storage = AcceptAllCookiesStorage()
        }
    }
