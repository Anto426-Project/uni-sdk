package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class StudyPlan(val courses: List<StudyPlanCourse>)

@Serializable
data class StudyPlanCourse(
    val title: String,
    val cfu: Int? = null,
    val year: Int? = null,
    val completed: Boolean = false,
    val adsceId: String? = null,
    val category: String? = null,
    val completionDate: String? = null,
    val adId: String? = null,
    val code: String? = null,
)
