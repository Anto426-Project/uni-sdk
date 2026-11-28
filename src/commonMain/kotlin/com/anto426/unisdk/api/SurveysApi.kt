package com.anto426.unisdk.api

import com.anto426.unisdk.model.SurveyCourse
import com.anto426.unisdk.model.SurveyForm
import com.anto426.unisdk.model.SurveySaveRequest
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession

interface SurveysApi {
    suspend fun loadCourses(
        session: UniSession,
        credentials: UniCredentials,
    ): List<SurveyCourse>

    suspend fun loadFirstPage(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        tagList: String,
    ): SurveyForm

    suspend fun loadQuestions(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): SurveyForm

    suspend fun loadCompilationStatus(
        session: UniSession,
        credentials: UniCredentials,
        adCod: String,
    ): Boolean

    suspend fun submit(
        session: UniSession,
        credentials: UniCredentials,
        courseId: String,
        request: SurveySaveRequest,
    ): String
}
