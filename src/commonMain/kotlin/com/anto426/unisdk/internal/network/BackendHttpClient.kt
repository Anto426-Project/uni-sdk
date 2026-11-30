package com.anto426.unisdk.internal.network

import io.ktor.client.HttpClient

/** Common platform TLS, timeout and cookie policy; protocols can validate redirects themselves. */
internal expect fun createDefaultBackendHttpClient(followRedirects: Boolean = true): HttpClient
