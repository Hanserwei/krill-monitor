package com.hanserwei.krill_monitor.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object KrillTime {
    val offset: ZoneOffset = ZoneOffset.ofHours(8)
    private val timestamp = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss 'UTC+8'", Locale.ROOT)
        .withZone(offset)

    fun day(instant: Instant): LocalDate = instant.atOffset(offset).toLocalDate()

    fun startOfDay(day: LocalDate): Instant = day.atStartOfDay().toInstant(offset)

    fun format(instant: Instant): String = timestamp.format(instant)
}

enum class AmountPrecision(val digits: Int) {
    Balance(2), Usage(4), Request(6)
}

private val currency = ThreadLocal.withInitial { NumberFormat.getCurrencyInstance(Locale.US) }
private val integers = ThreadLocal.withInitial { NumberFormat.getIntegerInstance(Locale.US) }

fun formatUsd(value: BigDecimal?, precision: AmountPrecision = AmountPrecision.Balance): String {
    if (value == null || value.signum() < 0) return "—"
    val amount = value.setScale(precision.digits, RoundingMode.HALF_UP)
    if (precision != AmountPrecision.Balance && value.signum() > 0 && amount.signum() == 0) {
        return "<$${amount.ulp().toPlainString()}"
    }
    return currency.get()!!.apply {
        maximumFractionDigits = precision.digits
        minimumFractionDigits = precision.digits
    }.format(amount)
}

internal fun BigDecimal.multiplierLabel(): String {
    val value = stripTrailingZeros()
    return "×" + value.setScale(maxOf(2, value.scale())).toPlainString()
}

internal fun percent(value: BigDecimal?) = value?.coerceIn(BigDecimal.ZERO, BigDecimal.ONE)
    ?.movePointRight(2)?.setScale(1, RoundingMode.HALF_UP)?.stripTrailingZeros()?.toPlainString()?.plus("%") ?: "—"

internal fun count(value: Long?) = value?.let { integers.get()!!.format(it) } ?: "—"
