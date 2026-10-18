package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class Career(
    val average: String,
    val degreeBase: String? = null,
    val cfu: String,
    val cfuTarget: Int? = null,
    val year: String,
    val enrollmentDate: String? = null,
    val status: String,
    val exams: List<CareerExam>,
)

@Serializable
data class CareerExam(
    val name: String,
    val grade: String,
    val date: String,
    val cfu: Int? = null,
    val adsceId: String? = null,
)
