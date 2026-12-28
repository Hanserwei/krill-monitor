package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.navigation.NavigationState
import com.hanserwei.krill_monitor.navigation.Route
import com.hanserwei.krill_monitor.navigation.Tab
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestLogsTest {
    private val now = Instant.parse("2026-12-31T15:58:59.785Z")

    @Test
    fun fourteenWireMethodsSkipEightAndUnknownCodesRemainAvailable() {
        val expected = mapOf(
            1L to Protocol.Anthropic, 2L to Protocol.Completion, 3L to Protocol.Responses,
            4L to Protocol.RemoteCompression, 5L to Protocol.ImageGeneration, 6L to Protocol.ImageEdit,
            7L to Protocol.Video, 9L to Protocol.Search, 10L to Protocol.Speech,
            11L to Protocol.Transcription, 12L to Protocol.Realtime, 13L to Protocol.Context,
            14L to Protocol.BackgroundCompression, 15L to Protocol.Sound,
        )
        assertEquals(expected.size, Protocol.entries.size)
        expected.forEach { (code, protocol) ->
            assertEquals(protocol, Protocol.fromCode(code))
            assertEquals(JsonPrimitive(code), LogQuery.today(now).copy(protocol = protocol).body()["method"])
        }
        assertNull(Protocol.fromCode(8))
        assertNull(Protocol.fromCode(101))
        assertEquals(101L, parseRow("""{"method":"101"}""").method)
    }

    @Test
    fun presetsAndCustomRangesStayPinnedAcrossMidnightExceptExplicitRefresh() {
        val later = now.plusSeconds(120)
        for ((preset, day) in listOf(
            LogPreset.Today to "2026-12-31", LogPreset.Week to "2026-12-25", LogPreset.Month to "2026-12-02",
        )) {
            val query = LogQuery(preset.range(now), preset)
            val first = query.body(1)
            assertEquals(JsonPrimitive(day + "T00:00:00"), first["start_time"])
            assertEquals(JsonPrimitive("2026-12-31T23:58:59"), first["end_time"])
            assertEquals(preset, query.presetOn(LocalDate.parse("2026-12-31")))
            assertNull(query.presetOn(LocalDate.parse("2027-01-01")))
            val refreshed = query.refreshed(later)
            assertEquals(JsonPrimitive("2027-01-01T00:00:59"), refreshed.body()["end_time"])
            val second = query.body(2)
            assertEquals(first["start_time"], second["start_time"])
            assertEquals(first["end_time"], second["end_time"])
            assertEquals(JsonPrimitive(2), second["page"])
            assertEquals(JsonPrimitive(20), second["page_size"])
        }
        val custom = LogQuery(TimeRange(LocalDateTime.parse("2026-12-22T10:14:38"), beijingTime(now)))
        assertEquals(custom, custom.refreshed(later))
        assertThrows(IllegalArgumentException::class.java) { TimeRange(custom.range.end, custom.range.start) }
        assertThrows(IllegalArgumentException::class.java) { custom.body(0) }
    }

    @Test
    fun overviewAndKeyHandoffsDoNotEnterSavedBackStackAndModelsRetainTheRange() {
        val navigator = NavigationState()
        val stack = navigator.stacks.getValue(Tab.Analytics)
        val day = LocalDate.parse("2026-12-31")
        navigator.openLogs(LogQuery.overview(day, now))
        assertEquals(Route.Logs, stack.last())
        assertEquals(LogQuery.today(now), navigator.handoffs.initialLogs)
        navigator.back()
        assertNull(navigator.handoffs.initialLogs)
        assertEquals(JsonPrimitive("2026-12-31T23:59:59"), LogQuery.overview(day, now.plusSeconds(120)).body()["end_time"])
        navigator.select(Tab.Keys)
        navigator.openLogs(LogQuery.today(now, tokenId = 98342))
        assertEquals(JsonPrimitive(98342L), navigator.handoffs.initialLogs?.body()?.get("token_id"))
        assertFalse(Json.encodeToString(stack.toList()).contains("98342"))
        navigator.select(Tab.Profile)
        assertNull(navigator.handoffs.initialLogs)
        val period = UsagePeriod.Days30
        val window = UsageWindow(period, period.window(now))
        val model = window.modelLogs("model/full-name-123456789")
        assertEquals(JsonPrimitive("model/full-name-123456789"), model.body()["model"])
        assertEquals(window.range, model.range)
        assertNull(model.tokenId)
    }

    @Test
    fun requestMoneyIsBoundedToSixDecimalsAndNeverRoundsSmallPositiveValuesToZero() {
        assertEquals("<$0.000001", formatRequestCost(BigDecimal("1e-22")))
        assertEquals("<$0.000001", formatRequestCost(BigDecimal("0.00000099999")))
        assertEquals("$0.000001", formatRequestCost(BigDecimal("0.000001")))
        assertEquals("$1.234568", formatRequestCost(BigDecimal("1.2345675")))
        assertEquals("$1,200.50", formatRequestCost(BigDecimal("1200.5")))
        assertEquals("$0.00", formatRequestCost(BigDecimal.ZERO))
        assertEquals("—", formatRequestCost(null))
        assertEquals("—", formatRequestCost(BigDecimal("-0.01")))
    }

    private fun parseRow(json: String) = logPage(
        Json.parseToJsonElement("""{"page":1,"page_size":20,"total":1,"items":[$json]}"""), 1,
    ).rows.single()

    @Test
    fun rowIncludesFeesTokensWebSocketEffortAndThroughputButNoBodyOrSecret() {
        val row = parseRow(
            """{"request_time":"2026-12-31 23:59:59","id":17,"model":"X","reasoning_effort":6,
                "channel_name":"线路 A","host":"example.test","method":3,"transport":2,"status":"200",
                "charge_source_summary":"套餐 + 余额","plan_cost_usd":"0.1","credit_cost_usd":"0.015","cost_usd":"0.115",
                "input_tokens":100,"output_tokens":10,"cache_read_input_tokens":8,"cache_creation_input_tokens":9,
                "reasoning_tokens":2,"total_tokens":127,"first_token_time_ms":100,"total_time_ms":300,
                "request_body":"private","token":"secret","error_message":"internal"}""",
        )
        assertEquals(Instant.parse("2026-12-31T15:59:59Z"), row.time)
        assertEquals("线路 A", row.channel)
        assertEquals("example.test", row.host)
        assertEquals(6L, row.effort)
        assertTrue(row.isWs)
        assertEquals("套餐 + 余额", row.source)
        assertEquals(row.cost, requireNotNull(row.planCost) + requireNotNull(row.creditCost))
        assertEquals(TokenCounts(127, 100, 10, 8, 9, 2), row.tokens)
        assertEquals("50", formatRate(row.tps?.value))
        assertFalse(requireNotNull(row.tps).approximate)
        assertFalse(listOf("private", "secret", "internal").any { row.toString().contains(it) })
        val approx = parseRow("""{"status":201,"output_tokens":11,"total_time_ms":500}""")
        assertEquals("22", formatRate(approx.tps?.value))
        assertTrue(requireNotNull(approx.tps).approximate)
        assertNull(parseRow("""{"status":400,"output_tokens":11,"total_time_ms":500}""").tps)
        assertNull(parseRow("""{"status":200,"output_tokens":11,"total_time_ms":0}""").tps)
        assertEquals(BigDecimal("11.8"), parseRow("""{"tps":"11.8"}""").tps?.value)
    }

    @Test
    fun onlyValidEmptyPageIsEmptyAndOversizedOrWrongPagesAreRejected() {
        assertTrue(logPage(Json.parseToJsonElement("""{"page":1,"total":0,"items":[]}"""), 1).rows.isEmpty())
        listOf(
            """{"page":2,"total":0,"items":[]}""", """{"page":1,"items":[]}""",
            """{"page":1,"total":9,"items":[]}""",
            """{"page":1,"total":21,"items":[${List(21) { "{}" }.joinToString()}]}""",
        ).forEach { body ->
            assertThrows(IllegalArgumentException::class.java) { logPage(Json.parseToJsonElement(body), 1) }
        }
    }
}
