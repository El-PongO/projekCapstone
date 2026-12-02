package com.example.projectcapstone

internal const val INVOICE_PAGE_SIZE = 25
internal const val INVOICE_MAX_OFFSET = 100000

internal fun invoicePageOffset(page: Int): Int {
    require(page in 0..INVOICE_MAX_OFFSET / INVOICE_PAGE_SIZE)
    return page * INVOICE_PAGE_SIZE
}

internal fun invoicePageHasNext(page: Int, count: Int): Boolean =
    count == INVOICE_PAGE_SIZE && invoicePageOffset(page) < INVOICE_MAX_OFFSET

internal fun invoicePageAtLimit(page: Int, count: Int): Boolean =
    count == INVOICE_PAGE_SIZE && invoicePageOffset(page) == INVOICE_MAX_OFFSET
