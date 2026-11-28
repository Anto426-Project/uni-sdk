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
    val invoiceId: String? = null,
    val academicYear: Int? = null,
    val debitDate: String? = null,
    val paymentDate: String? = null,
)

@Serializable
data class TaxDetail(
    val invoiceId: String,
    val description: String? = null,
    val amount: String? = null,
    val academicYear: Int? = null,
    val debitDate: String? = null,
    val expirationDate: String? = null,
    val paid: Boolean = false,
    val notes: String? = null,
    val additionalInfo: String? = null,
    val receiptAvailable: Boolean = false,
    val payment: TaxPaymentInfo? = null,
    val pagoPa: PagoPaInfo? = null,
    val items: List<TaxDetailItem> = emptyList(),
)

@Serializable
data class TaxPaymentInfo(
    val amount: String? = null,
    val date: String? = null,
    val creditDate: String? = null,
    val method: String? = null,
    val receiptId: String? = null,
)

@Serializable
data class PagoPaInfo(
    val reason: String? = null,
    val amount: String? = null,
    val noticeCode: String? = null,
    val creditorTaxCode: String? = null,
    val iuv: String? = null,
    val qrCode: String? = null,
    val loadedDate: String? = null,
    val paymentNotificationDate: String? = null,
    val checkoutUrl: String = PAGOPA_CHECKOUT_URL,
) {
    companion object {
        const val PAGOPA_CHECKOUT_URL = "https://checkout.pagopa.it/"
    }
}

@Serializable
data class TaxDetailItem(
    val tax: String? = null,
    val item: String? = null,
    val installment: String? = null,
    val dueDate: String? = null,
    val notes: String? = null,
    val amount: String? = null,
)
