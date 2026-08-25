package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class TransportBooking(
    val id: String,
    val number: String,
    val routeCode: String,
    val date: String,
    val direction: String,
    val isReturn: Boolean,
    val ticketUrl: String,
)
