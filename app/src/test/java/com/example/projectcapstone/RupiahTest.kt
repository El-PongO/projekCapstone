package com.example.projectcapstone

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.math.BigDecimal

class RupiahTest {
    @Test
    fun usesIndonesianGrouping() {
        assertEquals("Rp 1.234.567,00", formatRupiah(1234567.0))
    }

    @Test
    fun displaysPaymentDecimalsWhenRequested() {
        assertEquals("Rp 1.234,50", formatRupiah(1234.5))
    }

    @Test
    fun usesFixedSeparatorsForLargeValuesRegardlessOfLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("Rp 999.999.999.999,99", formatRupiah(999999999999.99))
            assertEquals("Rp 999.999.999.999.999,99", formatRupiah(BigDecimal("999999999999999.99")))
        } finally {
            Locale.setDefault(original)
        }
    }
}
