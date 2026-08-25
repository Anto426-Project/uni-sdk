package com.anto426.uniapp.backend.model

data class PersistedData<T>(
    val value: T,
    val savedAtEpochMillis: Long,
)

enum class DataOrigin {
    LOCAL,
    REMOTE,
}

data class RepositoryData<T>(
    val value: T,
    val origin: DataOrigin,
    val savedAtEpochMillis: Long,
)
