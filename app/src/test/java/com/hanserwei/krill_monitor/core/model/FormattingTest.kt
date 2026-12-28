package com.hanserwei.krill_monitor.core.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

class FormattingTest {
    @Test
    fun midnightIsExactlySixteenUtcAcrossYearBoundary() {
        val midnight = Instant.parse("2026-12-31T16:00:00Z")
        val day = LocalDate.of(2027, 1, 1)
        assertEquals(day.minusDays(1), KrillTime.day(midnight.minusNanos(1)))
        assertEquals(day, KrillTime.day(midnight))
        assertEquals(midnight, KrillTime.startOfDay(day))
        assertEquals("2027-01-01 00:00:00 UTC+8", KrillTime.format(midnight))
    }

    @Test
    fun usdUsesDecimalHalfUpRoundingAndFixedPrecision() {
        assertEquals("$1.02", formatUsd(BigDecimal("1.015")))
        assertEquals("$1,234.57", formatUsd(BigDecimal("1234.567")))
        assertEquals("$0.0013", formatUsd(BigDecimal("0.00125"), AmountPrecision.Usage))
        assertEquals("$0.000001", formatUsd(BigDecimal("0.0000005"), AmountPrecision.Request))
        assertEquals("$9,007,199,254,740,993.01", formatUsd(BigDecimal("9007199254740993.005")))
    }

    @Test
    fun formattersKeepPrecisionIndependentAcrossThreads() {
        java.util.stream.IntStream.range(0, 250).parallel().forEach {
            assertEquals("$1.000000", formatUsd(BigDecimal.ONE, AmountPrecision.Request))
            assertEquals("10,000", count(10000))
            assertEquals("$1.00", formatUsd(BigDecimal.ONE))
        }
    }

    @Test
    fun tinyPositiveUsageIsDistinguishableFromZeroAndMissingData() {
        assertEquals("<$0.000001", formatUsd(BigDecimal("1e-8"), AmountPrecision.Request))
        assertEquals("$0.000000", formatUsd(BigDecimal.ZERO, AmountPrecision.Request))
        assertEquals("—", formatUsd(null))
        assertEquals("—", formatUsd(BigDecimal("-1")))
    }
}
