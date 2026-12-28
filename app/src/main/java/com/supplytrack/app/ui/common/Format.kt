package com.supplytrack.app.ui.common

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency

private val currency: NumberFormat = NumberFormat.getCurrencyInstance()
private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val dateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)

fun formatCurrency(amount: Double): String = currency.format(amount)

/** Formats an amount in a given currency, whatever the device's own currency is. */
fun formatMoney(amount: Double, currencyCode: String): String = moneyFormat(currencyCode).format(amount)

/** Like [formatMoney], but keeps up to four decimals for prices below a cent. */
fun formatUnitPrice(amount: Double, currencyCode: String): String =
    moneyFormat(currencyCode).apply { maximumFractionDigits = maxOf(4, minimumFractionDigits) }.format(amount)

private fun moneyFormat(currencyCode: String): NumberFormat =
    NumberFormat.getCurrencyInstance().apply {
        val target = Currency.getInstance(currencyCode)
        currency = target
        val digits = target.defaultFractionDigits.coerceAtLeast(0)
        maximumFractionDigits = digits
        minimumFractionDigits = digits
    }

fun formatEpochDay(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dateFormat)

fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormat)

fun formatDateTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime().format(dateTimeFormat)
