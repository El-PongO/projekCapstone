package com.example.projectcapstone

import org.junit.Assert.*
import org.junit.Test

class InvoicePaginationTest {
    @Test
    fun pagesUseBoundedOffsetsAndAllowExactFullPages() {
        assertEquals(0, invoicePageOffset(0))
        assertEquals(25, invoicePageOffset(1))
        assertTrue(invoicePageHasNext(0, 25))
        assertFalse(invoicePageHasNext(0, 24))
        assertFalse(invoicePageHasNext(1, 0))
    }

    @Test
    fun serverOffsetLimitIsExplicit() {
        val lastPage = INVOICE_MAX_OFFSET / INVOICE_PAGE_SIZE
        assertEquals(INVOICE_MAX_OFFSET, invoicePageOffset(lastPage))
        assertTrue(invoicePageAtLimit(lastPage, 25))
        assertFalse(invoicePageHasNext(lastPage, 25))
        assertFalse(invoicePageAtLimit(lastPage, 24))
        assertThrows(IllegalArgumentException::class.java) { invoicePageOffset(lastPage + 1) }
        assertThrows(IllegalArgumentException::class.java) { invoicePageOffset(-1) }
    }
}
