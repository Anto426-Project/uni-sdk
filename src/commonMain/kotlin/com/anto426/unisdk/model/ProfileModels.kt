package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class StudentDetails(
    val fullName: String,
    val matricola: String? = null,
    val email: String? = null,
    val degreeName: String? = null,
    val departmentName: String? = null,
    val matId: String? = null,
    val stuId: String? = null,
    val anaId: String? = null,
    val cdsId: String? = null,
    val dipId: String? = null,
    val badgeCode: String? = null,
    val badgeQrValue: String? = null,
    val badgeBarcodeValue: String? = null,
    val photoUrl: String? = null,
)

@Serializable
data class ConnectedDevice(
    val lastLogin: String,
    val serialCode: String? = null,
    val model: String? = null,
    val osVersion: String? = null,
    val appVersion: String? = null,
    val platform: String? = null,
    val manufacturer: String? = null,
    val token: String? = null,
    val virtual: String? = null,
    val isCurrentDevice: Boolean = false,
)
