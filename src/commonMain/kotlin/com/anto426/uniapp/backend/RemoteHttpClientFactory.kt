package com.anto426.uniapp.backend

import io.ktor.client.HttpClient

internal expect fun createDefaultBackendHttpClient(): HttpClient

internal object SharedBackendHttpClient {
    val instance: HttpClient by lazy { createDefaultBackendHttpClient() }
}
