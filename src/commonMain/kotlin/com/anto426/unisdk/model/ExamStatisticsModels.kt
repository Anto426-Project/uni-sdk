package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

/**
 * Single aggregated statistics bucket returned by UniMol 4.0.0
 * `POST /api/v1/carriera/statisticheEsami`.
 *
 * Each row describes how many students ([count]) passed the course identified by
 * [courseCode] in [academicYear] with [rating] (`18..30`, `31` for `30L`, or `999`
 * for judgement / idoneità) and a completion delay of [delay] years relative to
 * attendance (`0` = on time, `1` = +1 year, `2` = +2 years, `>= 3` = later).
 */
@Serializable
data class ExamStatisticRecord(
    val courseCode: String,
    val academicYear: Int,
    val rating: Int,
    val count: Int,
    val delay: Int = 0,
) {
    val isJudgement: Boolean
        get() = rating == 999

    val isNumericGrade: Boolean
        get() = rating in 18..31

    val isLode: Boolean
        get() = rating == 31

    val numericValueForAverage: Int?
        get() = when (rating) {
            in 18..30 -> rating
            31 -> 30
            else -> null
        }
}
