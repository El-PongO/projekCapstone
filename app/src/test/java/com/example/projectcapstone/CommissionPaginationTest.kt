package com.example.projectcapstone

import org.junit.Assert.*
import org.junit.Test

class CommissionPaginationTest {
    @Test
    fun lookaheadHandlesEmptyPartialAndFullPages() {
        assertEquals(0, commissionPageOffset(0))
        assertEquals(25, commissionPageOffset(1))
        assertFalse(commissionHasNext(0, 0))
        assertFalse(commissionHasNext(0, 25))
        assertTrue(commissionHasNext(0, 26))
    }

    @Test
    fun lastSupportedOffsetDoesNotRepeatClampedPage() {
        assertEquals(100000, commissionPageOffset(COMMISSION_MAX_PAGE))
        assertFalse(commissionHasNext(COMMISSION_MAX_PAGE, 26))
        assertTrue(commissionLimitReached(COMMISSION_MAX_PAGE, 26))
        assertFalse(commissionLimitReached(COMMISSION_MAX_PAGE, 25))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPageBeyondServerLimit() {
        commissionPageOffset(COMMISSION_MAX_PAGE + 1)
    }
}
