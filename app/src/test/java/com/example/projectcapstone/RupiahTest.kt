package com.example.projectcapstone

import org.junit.Assert.assertEquals
import org.junit.Test

class RupiahTest {
    @Test
    fun usesIndonesianGrouping() {
        assertEquals("Rp 1.234.567", formatRupiah(1234567.0))
    }

    @Test
    fun displaysPaymentDecimalsWhenRequested() {
        assertEquals("Rp 1.234,50", formatRupiah(1234.5, 2))
    }
}
