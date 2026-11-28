package com.anto426.unisdk.api

import com.anto426.unisdk.model.ProfessorDashboard
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface ProfessorApi {
    suspend fun loadDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): ProfessorDashboard

    fun observeDashboard(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<ProfessorDashboard> = flow {
        emit(loadDashboard(session, credentials))
    }
}
