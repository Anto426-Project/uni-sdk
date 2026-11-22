package com.anto426.unisdk.internal.network

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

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
                callTimeout(35, TimeUnit.SECONDS)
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
