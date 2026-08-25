package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class CareerData(
    val average: String,
    val degreeBase: String? = null,
    val cfu: String,
    val cfuTarget: Int? = null,
    val year: String,
    val enrollmentDate: String? = null,
    val status: String,
    val exams: List<CareerExamData>,
)

@Serializable
data class CareerExamData(
    val name: String,
    val grade: String,
    val date: String,
    val cfu: Int? = null,
    val adsceId: String? = null,
)

