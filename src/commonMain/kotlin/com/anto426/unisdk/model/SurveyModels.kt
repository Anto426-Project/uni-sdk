package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class SurveyCourse(
    val courseId: String,
    val title: String,
    val tagList: String,
    val adCod: String? = null,
    val professor: String? = null,
    val completed: Boolean = false,
    val enabled: Boolean = true,
)

data class SurveyForm(
    val userCompId: String?,
    val questCompId: String?,
    val pages: List<SurveyPage>,
)

data class SurveyPage(
    val pageId: String,
    val questions: List<SurveyQuestion>,
)

data class SurveyQuestion(
    val questionId: String,
    val questionText: String,
    val answers: List<SurveyAnswerOption>,
    val pageId: String = "",
    val multipleChoice: Boolean = false,
    val freeTextEnabled: Boolean = false,
    val required: Boolean = true,
    val requiredFromPayload: Boolean = false,
)

data class SurveyAnswerOption(
    val answerId: String,
    val answerText: String,
    val freeText: Boolean = false,
)

data class SurveySaveRequest(
    val studentId: String,
    val userCompId: String,
    val questCompId: String,
    val surveyPageDtos: List<SurveyPageSubmission>,
)

data class SurveyPageSubmission(
    val pageId: String,
    val ansBodyDto: List<SurveyAnswerSubmission>,
)

data class SurveyAnswerSubmission(
    val questionId: String,
    val answerId: String,
    val answerBody: String = "",
)
