package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class CourseSyllabus(
    val adsceId: String,
    val aaOffId: String? = null,
    val adDes: String,
    val professors: List<String> = emptyList(),
    val professorsLabel: String? = null,
    val contenuti: String? = null,
    val obiettivi: String? = null,
    val testiRiferimento: String? = null,
    val metodiDidattici: String? = null,
    val modalitaVerifica: String? = null,
    val prerequisiti: String? = null,
    val settore: String? = null,
    val tipoAttivita: String? = null,
    val lingua: String? = null,
    val cfu: Int? = null,
    val courseUrl: String? = null,
    val adId: String? = null,
    val adCod: String? = null,
)
