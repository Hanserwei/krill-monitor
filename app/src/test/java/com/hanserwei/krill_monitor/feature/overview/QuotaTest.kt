package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.feature.analytics.charges
import com.hanserwei.krill_monitor.feature.analytics.usageStats
import java.math.BigDecimal
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaTest {
    private fun plans(items: String, extra: String = "") =
        subscriptions(Json.parseToJsonElement("""{"subscriptions":[$items]$extra}"""))

    @Test
    fun weekUsesWindowAndMonthUsesReportedRemainingAtFourteenDays() {
        val plan = plans(
            """{"subscription_id":17,"plan":{"name":"A","billing_type":"usd_weekly","duration_days":14},
               "subscription_start_at":"2026-11-07T00:00:00","subscription_end_at":"2026-11-21T00:00:00+08:00",
               "quota":{"daily_limit_usd":20,"used_usd":"3.05","remaining_usd":1,
                   "window_start_at":"2026-11-06T16:00:00Z","window_reset_at":"2026-11-14T00:00:00+08:00"},
               "total_limit_usd":100,"total_used_usd":95,"total_remaining_usd":"30"}""",
        ).single()
        val (week, month) = plan.quotas
        assertEquals(17L, plan.id)
        assertEquals(QuotaPeriod.Week, week.period)
        assertEquals(BigDecimal("16.95"), week.amount)
        assertEquals(0.8475f, week.progress)
        val window = requireNotNull(week.window)
        assertEquals(plan.start, window.start)
        assertEquals("2026-11-13 23:59:59 UTC+8", KrillTime.format(requireNotNull(window.endInclusive)))
        assertEquals(BigDecimal("30"), month.amount)
        assertEquals(0.3f, month.progress)
    }

    @Test
    fun finalWindowComparesInstantsAndShortPlansHaveNoMonth() {
        val plan = plans(
            """{"plan":{"billing_type":"usd_weekly","duration_days":13},
               "subscription_end_at":"2026-11-30T02:34:05.040307Z",
               "quota":{"window_reset_at":"2026-11-30T10:34:05.040307+08:00","daily_limit_usd":"10","used_usd":11}}""",
        ).single()
        val week = plan.quotas.single()
        assertEquals(plan.end, week.window?.endInclusive)
        assertEquals(BigDecimal.ZERO, week.amount)
        assertEquals(0f, week.progress)
    }

    @Test
    fun missingOperandsAndUnknownBillingNeverInventBalancesOrDates() {
        val (week, unknown, noLimit) = plans(
            """{"plan":{"billing_type":"usd_weekly","duration_days":30},"quota":{"daily_limit_usd":10},
                "total_limit_usd":100,"total_used_usd":25,"subscription_end_at":"2026-11-20T15:00:00Z"},
               {"plan":{"billing_type":"future"},"quota":{"daily_limit_usd":10,"used_usd":3}},
               {"plan":{"billing_type":"usd_weekly"},"quota":{"used_usd":4}}""",
        )
        week.quotas.forEach { assertNull(it.amount); assertNull(it.progress) }
        assertNull(week.quotas.first().window?.endInclusive)
        assertTrue(unknown.quotas.isEmpty())
        assertNull(noLimit.quotas.single().amount)
    }

    @Test
    fun unitsAndDirectionsMatchEachBillingType() {
        val (daily, monthly, credits, count) = plans(
            """{"plan":{"billing_type":"usd_daily"},"total_limit_usd":"100","total_used_usd":10},
               {"plan":{"billing_type":"usd_monthly"},"quota":{"daily_limit_usd":20,"used_usd":"4"}},
               {"plan":{"billing_type":"credits","total_credits":"200"},"quota":{"remaining_credits":40}},
               {"plan":{"billing_type":"request_count","rate_limit_weekly":40}}""",
            ""","request_count_quota":{"used_5h":2,"limit_5h":20,"used_weekly":10,"limit_monthly":0}""",
        )
        assertEquals(0.9f, daily.quotas.single().progress)
        assertEquals(0.8f, monthly.quotas.single().progress)
        assertEquals(QuotaUnit.Credits, credits.quotas.single().unit)
        assertEquals(0.2f, credits.quotas.single().progress)
        assertEquals(listOf(0.1f, 0.25f, null), count.quotas.map { it.progress })
        assertTrue(count.quotas.all { it.unit == QuotaUnit.Requests })
    }

    @Test
    fun walletSeparatesChannelGiftsAndPreservesDebt() {
        fun parse(json: String) = wallet(Json.parseToJsonElement(json))
        val data = parse("""{"balance_usd":"10.25","welfare_balance_usd":2,"channel_credits":[{"balance_usd":3}]}""")
        assertEquals(Wallet(BigDecimal("8.25"), BigDecimal(5)), data)
        assertEquals(BigDecimal.ZERO, parse("""{"balance_usd":1,"welfare_balance_usd":3}""").cash)
        assertEquals(BigDecimal("-0.01"), parse("""{"balance_usd":-0.01,"welfare_balance_usd":3}""").cash)
        assertNull(parse("""{"balance_usd":4}""").cash)
        assertNull(parse("""{"balance_usd":4,"welfare_balance_usd":1,"channel_credits":[{}]}""").gift)
    }

    @Test
    fun statsPreferEligibleTokensAndFallbackRequiresAllThreeInputs() {
        fun parse(json: String) = usageStats(Json.parseToJsonElement(json))
        val preferred = parse("""{"cache_rate_read_tokens":3,"cache_rate_eligible_tokens":4,"input_tokens":999}""")
        assertEquals(BigDecimal("0.75"), preferred.hitRate)
        assertNull(preferred.total)
        assertNull(preferred.failed)
        assertNull(preferred.cost)
        assertEquals(BigDecimal("0.5"), parse("""{"input_tokens":3,"cache_creation_input_tokens":1,
            "cache_read_input_tokens":4}""").hitRate)
        assertNull(parse("""{"input_tokens":3,"cache_read_input_tokens":4}""").hitRate)
        assertNull(parse("""{"cache_rate_read_tokens":0,"cache_rate_eligible_tokens":0}""").hitRate)
        assertNull(charges(Json.parseToJsonElement("""{"same_day_quota_charged_usd":3}""")).plan)
    }
}
