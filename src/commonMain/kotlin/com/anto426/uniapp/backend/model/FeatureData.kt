package com.anto426.uniapp.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class FeatureData(
    val source: String,
    val activeItems: Int,
    val syncMinutes: Int,
    val items: List<FeatureItemData> = emptyList(),
)

@Serializable
data class FeatureItemData(
    val title: String,
    val subtitle: String? = null,
    val detail: String? = null,
    val adsceId: String? = null,
)
