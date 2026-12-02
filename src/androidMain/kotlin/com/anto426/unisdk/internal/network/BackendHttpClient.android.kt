package com.anto426.unisdk.internal.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import okhttp3.Dispatcher
import java.util.concurrent.TimeUnit

/**
 * Creates an isolated Android client backed by the platform trust store.
 *
 * OkHttp keeps its standard certificate-chain and hostname verification. Do not install a
 * permissive trust manager here: old-device certificate support must be added through a
 * separately verified supplemental trust provider.
 */
internal actual fun createDefaultBackendHttpClient(followRedirects: Boolean): HttpClient =
    HttpClient(OkHttp) {
        expectSuccess = false
        this.followRedirects = followRedirects
        engine {
            config {
                dispatcher(
                    Dispatcher().apply {
                        maxRequests = 32
                        maxRequestsPerHost = 12
                    },
                )
                connectTimeout(15, TimeUnit.SECONDS)
                readTimeout(25, TimeUnit.SECONDS)
                writeTimeout(25, TimeUnit.SECONDS)
                // Do not set a client-wide callTimeout here: Ktor's per-request HttpTimeout
                // (e.g. 90s for Sebina CAS login) does not override OkHttp's callTimeout.
                retryOnConnectionFailure(true)
            }
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 25_000
        }
        install(HttpCookies) {
            storage = AcceptAllCookiesStorage()
        }
    }
