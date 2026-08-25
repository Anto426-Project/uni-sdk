package com.anto426.uniapp.backend.model

sealed interface AppSession {
    data object Restoring : AppSession

    data object LoggedOut : AppSession

    data class LoggedIn(
        val user: BackendUser,
    ) : AppSession
}
