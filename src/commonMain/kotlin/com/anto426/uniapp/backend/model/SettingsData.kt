package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class SettingsData(
        val notificationsExam: Boolean = true,
        val notificationsNews: Boolean = true,
        val notificationsTaxes: Boolean = true,
        val biometric: Boolean = false,
        val pinOnLaunch: Boolean = false,
        val autoSync: Boolean = true,
        val includeExamOutsideAverageCalculation: Boolean = false,
        val preferredUpdateChannel: String? = null,
        val gradeForecastSelections: Map<String, Int> = emptyMap(),
        val preferredLanguageCode: String? = null,
)

