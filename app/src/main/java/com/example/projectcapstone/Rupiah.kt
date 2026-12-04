package com.example.projectcapstone

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// Always "Rp 1.234.567,89": fixed Indonesian separators regardless of device locale.
internal fun formatRupiah(value: Number, fractionDigits: Int = 2): String {
    val symbols = DecimalFormatSymbols(Locale.ROOT).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }
    val pattern = if (fractionDigits > 0) "#,##0." + "0".repeat(fractionDigits) else "#,##0"
    return "Rp " + DecimalFormat(pattern, symbols).format(value.toDouble())
}