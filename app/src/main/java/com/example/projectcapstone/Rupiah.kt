package com.example.projectcapstone

import java.text.NumberFormat
import java.util.Locale

internal fun formatRupiah(value: Number, fractionDigits: Int = 0): String {
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID")).apply {
        minimumFractionDigits = fractionDigits
        maximumFractionDigits = fractionDigits
    }
    return "Rp ${number.format(value)}"
}
