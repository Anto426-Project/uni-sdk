package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
enum class UniversityDocumentSort(val wireValue: String) {
    RELEVANCE("relevance"),
    TITLE("title"),
    DATE("date"),
}

@Serializable
data class UniversityDocumentCategory(
    val name: String,
    val group: String,
)

@Serializable
data class UniversityDocument(
    val id: String,
    val title: String,
    val description: String? = null,
    val excerpt: String? = null,
    val page: Int? = null,
    val format: String? = null,
    val date: String? = null,
    val url: String? = null,
    val sourcePage: String? = null,
    val category: UniversityDocumentCategory? = null,
    val courses: List<String> = emptyList(),
    val departments: List<String> = emptyList(),
)

@Serializable
data class UniversityDocumentPage(
    val items: List<UniversityDocument>,
    val total: Int,
    val offset: Int,
    val limit: Int,
) {
    val hasMore: Boolean get() = offset + items.size < total
}
