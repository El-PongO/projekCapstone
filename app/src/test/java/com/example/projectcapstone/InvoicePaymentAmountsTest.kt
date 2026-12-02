package com.example.projectcapstone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class InvoicePaymentAmountsTest {
    @Test
    fun remainingUsesAllPaymentsAndCents() {
        assertEquals(BigDecimal("65.45"), invoiceRemaining(100.0, 34.55))
        assertEquals(0, invoiceRemaining(100.0, 110.0).compareTo(BigDecimal.ZERO))
    }

    @Test
    fun acceptsPartialAndFullRemainingAmounts() {
        val remaining = BigDecimal("65.45")
        assertNotNull(validInvoicePayment("0.01", remaining))
        assertNotNull(validInvoicePayment("65.45", remaining))
    }

    @Test
    fun rejectsInvalidOrExcessiveAmounts() {
        val remaining = BigDecimal("65.45")
        listOf("", "0", "-1", "abc", "NaN", "1e2", "1.001", "65.46", " 1", ".5").forEach {
            assertNull("Expected invalid amount: $it", validInvoicePayment(it, remaining))
        }
        assertNull(validInvoicePayment("100000000000.01", BigDecimal("200000000000")))
        assertNull(validInvoicePayment("1", BigDecimal.ZERO))
    }
}
