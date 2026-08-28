package com.anto426.unisdk.backend.model

data class SurveyFirstPageData(
    val userCompId: String?,
    val questCompId: String?,
    val pages: List<SurveyPageData>,
)

data class SurveyPageData(
    val pageId: String,
    val questions: List<SurveyQuestionData>,
)

data class SurveyQuestionData(
    val questionId: String,
    val questionText: String,
    val answers: List<SurveyAnswerOptionData>,
    val pageId: String = "",
    val multipleChoice: Boolean = false,
    val freeTextEnabled: Boolean = false,
    val required: Boolean = true,
    val requiredFromPayload: Boolean = false,
)

data class SurveyAnswerOptionData(
    val answerId: String,
    val answerText: String,
    val freeText: Boolean = false,
)

data class SurveySaveRequest(
    val studentId: String,
    val userCompId: String,
    val questCompId: String,
    val surveyPageDtos: List<SurveySavePageDto>,
)

data class SurveySavePageDto(
    val pageId: String,
    val ansBodyDto: List<SurveyAnswerBodyDto>,
)

data class SurveyAnswerBodyDto(
    val questionId: String,
    val answerId: String,
    val answerBody: String = "",
)
