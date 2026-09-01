package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class StudyPlanData(val courses: List<StudyPlanCourseData>)

@Serializable
data class StudyPlanCourseData(
    val title: String,
    val cfu: Int? = null,
    val year: Int? = null,
    val completed: Boolean = false,
    val adsceId: String? = null,
    val category: String? = null,
    val completionDate: String? = null,
)

@Serializable
data class SurveyCourseData(
    val courseId: String,
    val title: String,
    val tagList: String,
    val adCod: String? = null,
    val professor: String? = null,
    val completed: Boolean = false,
    val enabled: Boolean = true,
)
