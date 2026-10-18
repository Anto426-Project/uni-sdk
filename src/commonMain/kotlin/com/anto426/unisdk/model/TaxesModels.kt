package com.anto426.unisdk.model

import kotlinx.serialization.Serializable

@Serializable
data class Taxes(
    val dueAmount: String,
    val installments: List<TaxInstallment>,
) {
    val unpaidInstallments: List<TaxInstallment>
        get() = installments.filterNot { it.paid }

    val hasUnpaidInstallments: Boolean
        get() = unpaidInstallments.isNotEmpty()
}

@Serializable
data class TaxInstallment(
    val title: String,
    val amount: String,
    val deadline: String,
    val paid: Boolean,
)
