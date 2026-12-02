package com.example.projectcapstone

internal const val COMMISSION_PAGE_SIZE = 25
internal const val COMMISSION_MAX_OFFSET = 100000
internal const val COMMISSION_MAX_PAGE = COMMISSION_MAX_OFFSET / COMMISSION_PAGE_SIZE

internal fun commissionPageOffset(page: Int): Int {
    require(page in 0..COMMISSION_MAX_PAGE)
    return page * COMMISSION_PAGE_SIZE
}

internal fun commissionHasNext(page: Int, fetchedCount: Int): Boolean =
    page < COMMISSION_MAX_PAGE && fetchedCount > COMMISSION_PAGE_SIZE

internal fun commissionLimitReached(page: Int, fetchedCount: Int): Boolean =
    page == COMMISSION_MAX_PAGE && fetchedCount > COMMISSION_PAGE_SIZE
