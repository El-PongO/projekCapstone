package com.example.projectcapstone

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// Always "Rp 1.234.567,89": fixed Indonesian separators regardless of device locale.
internal fun formatRupiah(value: Number): String {
    val symbols = DecimalFormatSymbols(Locale.ROOT).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }
    return "Rp " + DecimalFormat("#,##0.00", symbols).format(value)
}