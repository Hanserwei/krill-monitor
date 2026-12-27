package com.hanserwei.krill_monitor.feature.analytics

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageStatsTest {
    private val end = Instant.parse("2027-01-01T03:12:34Z")
    private val data = Json.parseToJsonElement(
        """{
            "total_requests":"42","success_requests":41,"failed_requests":1,"total_cost_usd":"3.000036",
            "input_tokens":"210","output_tokens":95,"cache_read_input_tokens":100,
            "cache_creation_input_tokens":42,"reasoning_tokens":"78","total_tokens":447,"overall_tps":"14.72",
            "cache_rate_read_tokens":8,"cache_rate_eligible_tokens":10,
            "trend":[
                {"bucket_start":"2026-12-31T16:29:03Z","request_count":"4","total_cost_usd":"0.000012","total_tokens":50},
                {"bucket_start":"2026-12-31T15:59:59Z","request_count":3,"total_cost_usd":1,"total_tokens":500},
                {"bucket_start":"2026-12-31T16:00:00.000Z","request_count":5,"total_cost_usd":0.000024,"total_tokens":"60"},
                {"bucket_start":"2026-12-31T17:01:00","request_count":30,"total_cost_usd":"2","total_tokens":312}
            ]
        }""",
    )

    @Test
    fun midnightAndNextHourUseBeijingEvenForUtcBucketsWithoutSuffix() {
        val period = UsagePeriod.Hours24
        val window = UsageWindow(period, period.window(end))
        assertEquals(JsonPrimitive("2026-12-31T03:12:34Z"), window.range.activityBody()["start_time"])
        val stats = usageStats(data, window)
        assertEquals(BigDecimal("3.000036"), stats.cost)
        assertEquals(42L, stats.total)
        assertEquals(41L, stats.succeeded)
        assertEquals(1L, stats.failed)
        assertEquals(TokenCounts(447, 210, 95, 100, 42, 78), stats.tokens)
        assertEquals(BigDecimal("0.8"), stats.hitRate)
        assertEquals(BigDecimal("14.72"), stats.tps)
        val trend = requireNotNull(stats.trend)
        val midnight = trend.single { it.range.start == LocalDateTime.parse("2027-01-01T00:00") }
        assertEquals(9L, midnight.requests)
        assertEquals(110L, midnight.tokens)
        assertEquals(BigDecimal("0.000036"), midnight.cost)
        assertEquals(3L, trend[trend.indexOf(midnight) - 1].requests)
        assertEquals(30L, trend[trend.indexOf(midnight) + 1].requests)
        assertEquals(0L, trend.first().requests)
        assertEquals(window.range.start, trend.first().range.start)
        assertEquals(window.range.end, trend.last().range.end)
        assertEquals(JsonPrimitive("2027-01-01T00:00:00"), midnight.logs().body()["start_time"])
        assertEquals(JsonPrimitive("2027-01-01T00:59:59"), midnight.logs().body()["end_time"])
    }

    @Test
    fun rollingWeekAndMonthSumByBeijingCalendarDayAndClipEdgeBuckets() {
        for ((period, from) in listOf(
            UsagePeriod.Days7 to "2026-12-25T03:12:34Z",
            UsagePeriod.Days30 to "2026-12-02T03:12:34Z",
        )) {
            val window = UsageWindow(period, period.window(end))
            assertEquals(JsonPrimitive(from), window.range.activityBody()["start_time"])
            val trend = requireNotNull(usageStats(data, window).trend)
            val yesterday = trend[trend.lastIndex - 1]
            assertEquals(3L, yesterday.requests)
            assertEquals(500L, yesterday.tokens)
            assertEquals(BigDecimal.ONE, yesterday.cost)
            assertEquals(39L, trend.last().requests)
            assertEquals(422L, trend.last().tokens)
            assertEquals(BigDecimal("2.000036"), trend.last().cost)
            assertEquals(JsonPrimitive("2026-12-31T00:00:00"), yesterday.logs().body()["start_time"])
            assertEquals(JsonPrimitive("2026-12-31T23:59:59"), yesterday.logs().body()["end_time"])
            assertEquals(JsonPrimitive("2027-01-01T11:12:34"), trend.last().logs().body()["end_time"])
            assertEquals(window.range.start, trend.first().range.start)
            trend.zipWithNext().forEach { (a, b) -> assertEquals(a.range.end.plusSeconds(1), b.range.start) }
        }
    }

    @Test
    fun missingAndInvalidFieldsNeverBecomeKnownAmountsOrOverflow() {
        val period = UsagePeriod.Days7
        val window = UsageWindow(period, period.window(end))
        val stats = usageStats(Json.parseToJsonElement(
            """{"trend":[{"bucket_start":"invalid"},
                {"bucket_start":"2026-12-31T16:01:00Z","request_count":2,"total_cost_usd":"1","total_tokens":30},
                {"bucket_start":"2026-12-31T17:59:59Z","request_count":9223372036854775807,"total_tokens":12}]}""",
        ), window)
        val trend = requireNotNull(stats.trend)
        assertEquals(42L, trend.last().tokens)
        assertNull(trend.last().cost)
        assertNull(trend.last().requests)
        assertNull(trend.first().tokens)
        assertNull(usageStats(Json.parseToJsonElement("{}"), window).trend)
        assertNull(usageStats(data).trend)
    }

    @Test
    fun sparseTrendKeepsMissingMetricsUnknownWithoutSuppressingKnownOnes() {
        val period = UsagePeriod.Hours24
        val window = UsageWindow(period, period.window(end))
        val data = Json.parseToJsonElement(
            """{"trend":[{"bucket_start":"2027-01-01T02:30:00Z","request_count":3}]}""",
        )
        val buckets = requireNotNull(usageStats(data, window).trend)
        assertEquals(3L, buckets.single { it.range.start.hour == 10 }.requests)
        assertEquals(0L, buckets.first().requests)
        buckets.forEach { assertNull(it.cost); assertNull(it.tokens) }
        assertNull(usageStats(Json.parseToJsonElement("""{"trend":[]}"""), window).trend)
    }

    @Test
    fun rankingsAndQuotaDistinguishPlanDebitFromSpend() {
        val split = charges(Json.parseToJsonElement(
            """{"total_plan_cost_usd":"2.70","same_day_quota_charged_usd":2,"carryover_quota_charged_usd":"0.6",
                "total_credit_cost_usd":0.12}""",
        ))
        assertEquals(BigDecimal("2.82"), split.deduction)
        assertEquals(BigDecimal("2.6"), split.plan)
        val models = modelUsage(Json.parseToJsonElement(
            """{"items":[{"model":"B","request_count":"1","total_cost_usd":80},
            {"model":"A","request_count":3,"total_cost_usd":"1.02","total_tokens":"120"}]}""",
        ))
        assertEquals(ModelUsage("A", 3, 120, BigDecimal("1.02")), models.first())
        assertNull(models.last().tokens)
        val plan = planUsage(Json.parseToJsonElement(
            """{"items":[{"subscription_id":51,"plan_name":"A","used_usd":"2.5","limit_usd":10}]}""",
        )).single()
        assertEquals(PlanUsage(51, "A", BigDecimal("2.5"), BigDecimal.TEN), plan)
        assertEquals(BigDecimal("0.25"), ratio(plan.used, plan.limit))
        assertNull(ratio(BigDecimal.ZERO, BigDecimal.ZERO))
    }

    @Test
    fun draggingAndTappingSelectTheSameBucketAtEitherEdge() {
        assertEquals(0, bucketAt(-12f, 240, 24))
        assertEquals(12, bucketAt(120f, 240, 24))
        assertEquals(23, bucketAt(240f, 240, 24))
        assertEquals(23, bucketAt(264f, 240, 24))
    }
}
