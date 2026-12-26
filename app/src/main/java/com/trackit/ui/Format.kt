package com.trackit.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val INDIA_LOCALE = Locale.forLanguageTag("en-IN")

fun formatRupees(amount: Double): String {
    val body = String.format(INDIA_LOCALE, "%,.2f", abs(amount))
    return if (amount < 0) "−₹$body" else "₹$body"
}

fun formatDate(timestamp: Long): String =
    SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(timestamp))

fun formatDay(timestamp: Long): String =
    SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(Date(timestamp))
