package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class AttendanceRecord(
    val id: String?,
    val teachingActivityId: String?,
    val courseName: String,
    val status: String?,
    val occurredAt: String?,
    val startTime: String?,
    val endTime: String?,
    val teacherName: String?,
    val room: String?,
    val note: String?,
    val durationHours: Double?,
    val courseTotalHours: Double?,
    val locationVerified: Boolean?,
    val locationCode: String?,
)

@Serializable
data class UniversityNews(
    val id: String?,
    val title: String,
    val summary: String?,
    val content: String?,
    val publishedAt: String?,
    val category: String?,
    val sourceUrl: String?,
    val imageUrl: String? = null,
)

@Serializable
data class UniversityContact(
    val id: String?,
    val firstName: String?,
    val lastName: String?,
    val displayName: String,
    val email: String?,
    val phones: List<String>,
    val organization: String?,
    val address: String?,
    val building: String?,
    val city: String?,
    val role: String? = null,
    val officeHours: String? = null,
)
