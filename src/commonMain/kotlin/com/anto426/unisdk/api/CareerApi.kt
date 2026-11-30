package com.anto426.unisdk.api

import com.anto426.unisdk.model.Career
import com.anto426.unisdk.model.CourseSyllabus
import com.anto426.unisdk.model.ExamStatisticRecord
import com.anto426.unisdk.model.MoodleCourseLookup
import com.anto426.unisdk.model.StudyPlan
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface CareerApi {
    suspend fun loadCareer(
        session: UniSession,
        credentials: UniCredentials,
    ): Career

    fun observeCareer(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<Career> = flow {
        emit(loadCareer(session, credentials))
    }

    suspend fun loadStudyPlan(
        session: UniSession,
        credentials: UniCredentials,
    ): StudyPlan

    suspend fun loadCourseSyllabus(
        session: UniSession,
        credentials: UniCredentials,
        adsceId: String,
    ): CourseSyllabus

    suspend fun loadExamStatistics(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ExamStatisticRecord>

    suspend fun findMoodleCourses(
        session: UniSession,
        credentials: UniCredentials,
        courseCode: String,
        academicYear: Int? = null,
        unitCode: String? = null,
    ): MoodleCourseLookup
}
