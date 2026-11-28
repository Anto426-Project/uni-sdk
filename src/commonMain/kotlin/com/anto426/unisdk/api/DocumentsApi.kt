package com.anto426.unisdk.api

import com.anto426.unisdk.model.UniversityDocumentPage
import com.anto426.unisdk.model.UniversityDocumentSort
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession

/**
 * Native UniMol 4.0.0 university documents search API (`/api/v1/documenti/elenco`).
 */
interface DocumentsApi {
    suspend fun search(
        session: UniSession,
        credentials: UniCredentials,
        query: String = "",
        offset: Int = 0,
        limit: Int = 30,
        sort: UniversityDocumentSort = UniversityDocumentSort.RELEVANCE,
    ): UniversityDocumentPage
}
