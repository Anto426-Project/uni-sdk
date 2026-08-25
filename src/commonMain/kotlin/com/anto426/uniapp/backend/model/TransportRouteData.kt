package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class TransportRouteData(
    val code: String,
    val label: String,
)
