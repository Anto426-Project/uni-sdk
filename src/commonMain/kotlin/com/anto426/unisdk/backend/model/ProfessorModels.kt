package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class ProfessorContentItem(
    val title: String,
    val subtitle: String? = null,
    val detail: String? = null,
    val id: String? = null,
    val code: String? = null,
    val date: String? = null,
    val fields: List<ProfessorDetailField> = emptyList(),
    val commission: List<ProfessorCommissionMember> = emptyList(),
    val bookings: List<ProfessorExamBooking> = emptyList(),
)

@Serializable
data class ProfessorDetailField(
    val label: String,
    val value: String,
)

@Serializable
data class ProfessorCommissionMember(
    val displayName: String,
    val role: String? = null,
)

@Serializable
data class ProfessorExamBooking(
    val matricola: String? = null,
    val studentName: String,
    val grade: String? = null,
)

@Serializable
data class ProfessorDashboardData(
    val teachings: List<ProfessorContentItem> = emptyList(),
    val examRounds: List<ProfessorContentItem> = emptyList(),
    val theses: List<ProfessorContentItem> = emptyList(),
    val reports: List<ProfessorContentItem> = emptyList(),
    val coursesOfStudy: List<ProfessorContentItem> = emptyList(),
    val unavailableSections: Set<ProfessorSection> = emptySet(),
)

@Serializable
enum class ProfessorSection {
    TEACHINGS,
    EXAM_ROUNDS,
    THESES,
    REPORTS,
    COURSES_OF_STUDY,
}
