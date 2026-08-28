package com.anto426.unisdk.backend

import io.ktor.client.HttpClient

internal expect fun createDefaultBackendHttpClient(): HttpClient
