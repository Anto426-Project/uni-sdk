package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
enum class CareerType {
    STUDENT,
    PROFESSOR,
}

data class LoginCareerOption(
    val displayName: String,
    val degreeName: String,
    val matricola: String? = null,
    val matId: String? = null,
    val stuId: String? = null,
    val anaId: String? = null,
    val cdsId: String? = null,
    val dipId: String? = null,
    val departmentName: String? = null,
    val teacherId: String? = null,
    val type: CareerType = CareerType.STUDENT,
) {
    val profileId: String
        get() =
            buildCareerSessionKey(
                matricola = matricola,
                matId = matId,
                stuId = stuId,
                cdsId = cdsId,
                dipId = dipId,
                teacherId = teacherId,
                careerType = type,
                degreeName = degreeName,
                departmentName = departmentName,
            )
}

internal fun buildCareerSessionKey(
    matricola: String? = null,
    matId: String? = null,
    stuId: String? = null,
    cdsId: String? = null,
    dipId: String? = null,
    teacherId: String? = null,
    careerType: CareerType = CareerType.STUDENT,
    degreeName: String? = null,
    departmentName: String? = null,
): String {
    if (careerType == CareerType.PROFESSOR || !teacherId.isNullOrBlank()) {
        val stableParts = listOf(
            "professor",
            teacherId.normalizedCareerPart(),
            dipId.normalizedCareerPart(),
        ).filterNotNull()
        if (!teacherId.isNullOrBlank() && !dipId.isNullOrBlank()) {
            return stableParts.joinToString("|")
        }
        // An incomplete portal identity cannot safely merge two department profiles.
        return (stableParts + listOf(
            degreeName.normalizedCareerPart(),
            departmentName.normalizedCareerPart(),
        ).filterNotNull()).joinToString("|")
    }

    val stableParts =
        listOf(
            matricola.normalizedCareerPart(),
            matId.normalizedCareerPart(),
            stuId.normalizedCareerPart(),
            cdsId.normalizedCareerPart(),
            dipId.normalizedCareerPart(),
        ).filterNotNull()
    if (stableParts.isNotEmpty()) {
        return stableParts.joinToString("|")
    }

    return listOf(
        degreeName.normalizedCareerPart(),
        departmentName.normalizedCareerPart(),
    ).filterNotNull().ifEmpty { listOf("default") }.joinToString("|")
}

private fun String?.normalizedCareerPart(): String? =
    this?.trim()?.takeIf { it.isNotBlank() }?.lowercase()
