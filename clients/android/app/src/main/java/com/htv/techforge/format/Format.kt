package com.htv.techforge.format

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

private val Vietnam = Locale.forLanguageTag("vi-VN")

/** Tiền theo định dạng Việt Nam. Tiền tệ lạ thì in "số mã" thay vì lỗi. */
fun formatMoney(amount: Double, currencyCode: String): String = try {
    NumberFormat.getCurrencyInstance(Vietnam).apply { currency = Currency.getInstance(currencyCode) }.format(amount)
} catch (_: IllegalArgumentException) {
    "$amount $currencyCode"
}

private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(Vietnam)

fun formatDateTime(iso: String): String = try {
    dateTime.format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
} catch (_: Exception) {
    iso
}
