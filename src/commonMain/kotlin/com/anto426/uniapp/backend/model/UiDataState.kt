package com.anto426.uniapp.backend.model

enum class UiDataStatus {
    IDLE,
    LOADING,
    READY,
    ERROR,
}

data class UiDataState<T>(
    val status: UiDataStatus = UiDataStatus.IDLE,
    val value: T? = null,
    val previous: T? = null,
    val errorMessage: String? = null,
    val origin: DataOrigin? = null,
    val savedAtEpochMillis: Long? = null,
)
