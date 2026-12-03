package com.example.projectcapstone

import java.math.BigDecimal
import java.math.RoundingMode

internal fun invoiceRemaining(total: Double, paid: Double): BigDecimal =
    BigDecimal.valueOf(total).subtract(BigDecimal.valueOf(paid))
        .setScale(2, RoundingMode.HALF_UP).max(BigDecimal.ZERO)

internal fun validInvoicePayment(input: String, remaining: BigDecimal): BigDecimal? {
    if (!input.matches(Regex("""\d+(\.\d{1,2})?"""))) return null
    val amount = input.toBigDecimalOrNull() ?: return null
    if (amount <= BigDecimal.ZERO || amount > remaining || amount > BigDecimal("100000000000")) return null
    return amount
}

internal fun invoiceNextDueDate(invoice: InvoiceDto, plan: InstallmentPlanDto?): String? =
    if (plan == null) invoice.dueDate
    else plan.installments.firstOrNull { it.status != "paid" }?.dueDate
