package com.anto426.unisdk.api

import com.anto426.unisdk.model.TaxDetail
import com.anto426.unisdk.model.Taxes
import com.anto426.unisdk.session.UniCredentials
import com.anto426.unisdk.session.UniSession

interface TaxesApi {
    suspend fun loadTaxes(
        session: UniSession,
        credentials: UniCredentials,
    ): Taxes

    suspend fun loadTaxDetail(
        session: UniSession,
        credentials: UniCredentials,
        invoiceId: String,
    ): TaxDetail

    suspend fun loadTaxReceiptUrl(
        session: UniSession,
        credentials: UniCredentials,
        invoiceId: String,
        language: String = "it",
    ): String
}
