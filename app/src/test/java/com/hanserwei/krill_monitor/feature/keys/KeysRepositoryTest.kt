package com.hanserwei.krill_monitor.feature.keys

import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.analytics.Protocol
import com.hanserwei.krill_monitor.feature.analytics.StatusFilter
import com.hanserwei.krill_monitor.feature.overview.signedIn
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysRepositoryTest {
    @Test
    fun windowsComeFromUsagePostAndTotalsIgnoreOtherIdsAndSearch() = runTest {
        val windows = mutableListOf<String>()
        TestServices { call ->
            assertTrue(call.url.parameters.isEmpty())
            when (call.url.encodedPath) {
                "/api/tokens" -> {
                    assertEquals(HttpMethod.Get, call.method)
                    respond(envelope("""[{"id":4,"name":"CI","token_prefix":"test-","token":"never-cache"},
                        {"id":9,"revoked_at":"2026-12-23T12:00:00Z"},{"id":22}]"""))
                }
                "/api/request-logs/token-usage" -> {
                    assertEquals(HttpMethod.Post, call.method)
                    val body = call.json()
                    assertEquals(setOf("window"), body.keys)
                    windows += (body["window"] as JsonPrimitive).content
                    respond(envelope("""{"items":[
                        {"token_id":4,"cost_usd":"0.10","request_count":4,"total_tokens":"2000"},
                        {"token_id":9,"cost_usd":0.2,"request_count":7,"total_tokens":50},
                        {"token_id":33,"cost_usd":2,"request_count":99,"total_tokens":500}]}"""))
                }
                else -> error("unexpected request")
            }
        }.use { service ->
            val keys = service.signedIn().keys
            val list = (keys.list() as KrillResult.Success).value
            assertFalse(list.toString().contains("never-cache"))
            assertTrue(list.first().matches(" ci "))
            assertTrue(list.first().matches("TEST-"))
            assertTrue(list[1].revoked)
            for (window in KeyWindow.entries) {
                val usage = (keys.usage(window) as KrillResult.Success).value
                assertEquals(KeyUsage(BigDecimal("0.30"), 11, 2050), usage.totals(list))
            }
            assertEquals(listOf("all", "30d", "7d", "today"), windows)
            assertEquals(5, service.engine.requestHistory.size)
        }
    }

    @Test
    fun settingsUseIndependentPutsAndInvalidateTheSharedLogFilter() = runTest {
        val writes = mutableListOf<Pair<String, JsonObject>>()
        val lists = AtomicInteger()
        TestServices { call ->
            val path = call.url.encodedPath
            if (call.method == HttpMethod.Put) {
                writes += path to call.json()
                return@TestServices respond("", HttpStatusCode.NoContent)
            }
            respond(envelope(when (path) {
                "/api/auth/me" -> ME
                "/api/tokens" -> """[{"id":9,"name":"CI${lists.incrementAndGet()}"}]"""
                "/api/my/channels" -> """[{"id":4,"name":"C","default_routed":true,"billing_multiplier":"0.5"}]"""
                "/api/tokens/9/channels" -> """{"channel_ids":[36]}"""
                else -> error(path)
            }))
        }.use { service ->
            val account = service.signedIn()
            val repo = account.keys
            assertEquals("CI1", account.analytics.keyOptions().data!!.single().name)
            val existing = (repo.settings(exampleKey(), new = false) as KrillResult.Success).value
            assertEquals(setOf(36L), existing.original)
            val fresh = (repo.settings(exampleKey(), new = true) as KrillResult.Success).value
            assertEquals(setOf(4L), fresh.original)
            val draft = KeyDraft(existing).toggle(existing.catalog.single()).copy(
                fallback = false, whitelist = "192.0.2.5, ::1,::1", daily = "15.50",
            )
            assertEquals(KrillResult.Success(Unit), repo.save(draft, false))
            assertEquals(listOf(
                "/api/tokens/9/channels" to Json.parseToJsonElement("""{"provider_ids":[36,4]}"""),
                "/api/tokens/9" to Json.parseToJsonElement(
                    """{"name":"CI","allow_balance_fallback":false,"ip_whitelist_disabled":false,"ip_whitelist":"192.0.2.5, ::1"}""",
                ),
                "/api/tokens/9/spend-limits" to Json.parseToJsonElement("""{"daily_limit_usd":"15.50","monthly_limit_usd":null}"""),
            ), writes)
            assertEquals(KrillResult.Success(Unit), repo.rename(exampleKey(), "  "))
            assertEquals(Json.parseToJsonElement("""{"name":null}"""), writes.last().second)
            assertEquals("CI2", account.analytics.keyOptions().data!!.single().name)
            assertEquals(KrillResult.Failure(KrillError.InvalidInput), repo.save(draft.copy(whitelist = "bad"), false))
            assertEquals(4, writes.size)
        }
    }

    @Test
    fun malformedSelectionCannotBeReplacedWithDefaultsAndCrossKeyRowsAreRejected() = runTest {
        TestServices { call ->
            respond(envelope(when (call.url.encodedPath) {
                "/api/auth/me" -> ME
                "/api/my/channels" -> """[{"id":4,"name":"C","default_routed":true}]"""
                "/api/tokens/9/channels" -> """{"channel_ids":[4,"missing"]}"""
                "/api/request-logs" -> """{"page":1,"total":1,"items":[{"token_id":42}]}"""
                "/api/request-logs/stats" -> """{"total_requests":1}"""
                else -> error("unexpected write")
            }))
        }.use { service ->
            val account = service.signedIn()
            val draft = account.keys.settings(exampleKey(), new = false)
            assertEquals(KrillResult.Failure(KrillError.InvalidResponse), draft)
            val logs = account.analytics.logs(LogQuery.keyDetail(9, Instant.EPOCH), 1)
            assertEquals(KrillError.InvalidResponse, logs.data?.page?.error)
        }
    }

    @Test
    fun logSummaryAndPageShareTokenAndFiltersWhileSubscriptionIsAccountWide() = runTest {
        val queries = ConcurrentLinkedQueue<JsonObject>()
        TestServices { call ->
            val path = call.url.encodedPath
            respond(envelope(when (path) {
                "/api/auth/me" -> ME
                "/api/request-logs" -> {
                    val body = call.json()
                    assertEquals(JsonPrimitive(20), body["page_size"])
                    queries.add(JsonObject(body - "page" - "page_size"))
                    """{"total":0,"page":1,"items":[]}"""
                }
                "/api/request-logs/stats" -> {
                    queries.add(call.json())
                    """{"rpm":"1.234","tpm":123.5,"total_requests":7,"failed_requests":2,"success_requests":5,"total_tokens":90}"""
                }
                "/api/subscription/daily-quota/active" -> {
                    assertEquals(HttpMethod.Get, call.method)
                    assertTrue(call.url.parameters.isEmpty())
                    """{"subscriptions":[{"subscription_id":19,"plan_name":"Pro","items":[
                        {"date":"2026-12-30","used_usd":"1.52"},
                        {"date":"2026-12-31","used_usd":"2.50","forwarded_used_usd":"0.25"}]}]}"""
                }
                "/api/models" -> """["demo"]"""
                else -> error(path)
            }))
        }.use { service ->
            val scope = service.signedIn()
            val query = LogQuery.keyDetail(9, Instant.parse("2026-12-31T17:20:03Z")).copy(
                model = "demo", protocol = Protocol.Responses, status = StatusFilter.Success,
            )
            val stats = scope.analytics.logs(query, 1).data!!.summary.data!!
            val expected = Json.parseToJsonElement("""{"token_id":9,"start_time":"2026-12-31T01:20:00",
                "end_time":"2027-01-01T23:59:59","model":"demo","method":3,"status":1}""")
            assertEquals(listOf(expected, expected), queries.toList())
            assertEquals(BigDecimal("1.234"), stats.rpm)
            assertEquals(BigDecimal("123.5"), stats.tpm)
            assertEquals(5L, stats.succeeded)
            assertEquals(2L, stats.failed)
            assertEquals(90L, stats.tokens.total)
            val history = (scope.keys.dailyConsumption() as KrillResult.Success).value
            assertEquals(BigDecimal("2.75"), history[0].used)
            assertEquals(BigDecimal("1.52"), history[1].used)
            assertEquals(listOf("demo"), scope.analytics.options(includeKeys = false).data!!.models.data)
        }
    }
}
