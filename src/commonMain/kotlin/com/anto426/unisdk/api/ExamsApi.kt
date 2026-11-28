package com.anto426.unisdk.api

import com.anto426.unisdk.model.ExamRound
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface ExamsApi {
    suspend fun loadExamRounds(
        session: UniSession,
        credentials: UniCredentials,
    ): List<ExamRound>

    fun observeExamRounds(
        session: UniSession,
        credentials: UniCredentials,
    ): Flow<List<ExamRound>> = flow {
        emit(loadExamRounds(session, credentials))
    }

    suspend fun bookExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String

    suspend fun cancelExamRound(
        session: UniSession,
        credentials: UniCredentials,
        round: ExamRound,
    ): String
}
