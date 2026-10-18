package com.anto426.unisdk.internal.engine

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

internal object SyncServiceId {
    const val NEWS = 6
    const val CONTACTS = 7
    const val SURVEYS = 8
    const val NEWS_DEPARTMENT = 14
    const val NEWS_COURSE = 15
    const val NEWS_UNIVERSITY = 16
    const val NEWS_ARCHIVE_DEPARTMENT = 26
    const val NEWS_ARCHIVE_COURSE = 27
    const val NEWS_ARCHIVE_UNIVERSITY = 28
    const val TIMETABLE = 17
    const val TEACHING_MATERIAL = 18
    const val ACCOUNTS = 19
    const val ARCHIVE_TEACHER_EXAM_ROUNDS = 30
    const val LATEST_NEWS = 32
    const val REMINDER = 33
    const val FOTOTESSERA = 100
    const val TEACHER_EXAM_ROUNDS = 102
    const val TEACHER_TEACHINGS = 103
    const val TEACHER_THESIS = 105
    const val TEACHER_REPORT_SEARCH = 106
    const val TEACHER_COURSES_OF_STUDY = 107
    const val PROPEDEUTICITA = 113
    const val EXAM_STATISTICS = 130
    const val EXAM_ROUNDS_AVAILABLE = 1001
    const val EXAM_ROUNDS_BOOKED = 1003
    const val BOOKED_EXAM_DETAILS = 1004
    const val TAXES = 1100
    const val AVERAGES = 1101
    const val ACADEMIC_RECORD = 1102
    const val COURSE_SYLLABUS = 1103
    const val COURSE_TEACHING_STAFF = 1104
    const val STUDY_PLAN_METADATA = 1108
    const val COMPLETE_STUDY_PLAN = 1109
    const val COURSE_CREDIT_REQUIREMENTS = 1111
    const val STUDENT_BADGE = 1112
    const val SURVEY_STATUS = 1113
}
