package com.anto426.unisdk.backend.model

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
)

@Serializable
data class MoodleOverview(
    val source: String,
    val courses: List<MoodleCourse>,
    val events: List<MoodleEvent>,
    val resources: List<MoodleResource>,
)

@Serializable
data class MoodleCourse(
    val id: String?,
    val fullName: String,
    val shortName: String?,
    val category: String?,
    val progressPercentage: Int?,
    val endEpochSeconds: Long?,
    val url: String?,
)

@Serializable
data class MoodleEvent(
    val id: String?,
    val title: String,
    val description: String?,
    val startEpochSeconds: Long?,
    val courseName: String?,
    val url: String?,
)

@Serializable
data class MoodleResource(
    val id: String?,
    val name: String,
    val courseName: String?,
    val courseShortName: String?,
    val sectionName: String?,
    val type: String?,
    val description: String?,
    val url: String?,
)
