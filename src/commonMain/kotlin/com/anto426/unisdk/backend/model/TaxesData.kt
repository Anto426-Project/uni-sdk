package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
data class TaxesData(
    val dueAmount: String,
    val installments: List<TaxInstallmentData>,
) {
    val unpaidInstallments: List<TaxInstallmentData>
        get() = installments.filterNot { it.paid }

    val hasUnpaidInstallments: Boolean
        get() = unpaidInstallments.isNotEmpty()
}

@Serializable
data class TaxInstallmentData(
    val title: String,
    val amount: String,
    val deadline: String,
    val paid: Boolean,
)

