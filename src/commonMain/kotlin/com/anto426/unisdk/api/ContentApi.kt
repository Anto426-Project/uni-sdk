package com.anto426.unisdk.api

import com.anto426.unisdk.model.AttendanceRecord
import com.anto426.unisdk.model.UniversityContact
import com.anto426.unisdk.model.UniversityNews
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface ContentApi {
    suspend fun loadNews(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityNews>

    fun observeNews(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<List<UniversityNews>> = flow {
        emit(loadNews(session, credentials))
    }

    suspend fun loadContacts(
        session: UniSession,
        credentials: UniCredentials,
    ): List<UniversityContact>

    suspend fun loadAttendanceHistory(
        session: UniSession,
        credentials: UniCredentials,
    ): List<AttendanceRecord>

    suspend fun registerAttendance(
        session: UniSession,
        credentials: UniCredentials,
        qrCode: String,
        deviceLatitude: Double? = null,
        deviceLongitude: Double? = null,
        deviceAccuracyMeters: Double? = null,
    ): String
}
