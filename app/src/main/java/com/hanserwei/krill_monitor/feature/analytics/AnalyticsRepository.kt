package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.feature.keys.KeysRepository
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class UsageReport(
    val stats: Section<UsageStats>,
    val charges: Section<Charges>,
    val models: Section<List<ModelUsage>>,
    val plans: Section<List<PlanUsage>>,
)

internal data class LogReport(val page: Section<LogPage>, val summary: Section<UsageStats>)
internal data class KeyOption(val id: Long, val name: String?)
internal data class FilterOptions(val models: Section<List<String>>, val keys: Section<List<KeyOption>>)

private fun <T> KrillResult<T>.section() = Section<T>().merge(this)

/** Session-bound. Zero TTL gates share endpoint cooldowns without retaining a log page or query. */
internal class AnalyticsRepository(
    private val account: AccountClient,
    private val identity: RequestCache<Unit>,
    clock: TimeSource,
    private val now: () -> Instant,
    private val keys: KeysRepository,
) {
    private val statistics = RequestCache<UsageStats>(Duration.ZERO, clock)
    private val deductions = RequestCache<Charges>(Duration.ZERO, clock)
    private val models = RequestCache<List<ModelUsage>>(Duration.ZERO, clock)
    private val plans = RequestCache<List<PlanUsage>>(Duration.ZERO, clock)
    private val entries = RequestCache<LogPage>(Duration.ZERO, clock)
    private val names = RequestCache<List<String>>(5.minutes, clock)

    fun clear() {
        listOf(statistics, deductions, models, plans, entries, names).forEach { it.clear() }
    }

    private suspend fun <T> verified(load: suspend () -> T): KrillResult<T> {
        if (!account.isCurrent) return KrillResult.Failure(KrillError.Unauthorized)
        val check = identity.get(refresh = true, key = KrillTime.day(now())) { account.checkIdentity() }
        if (check is KrillResult.Failure) return check
        val result = load()
        return if (account.isCurrent) KrillResult.Success(result) else KrillResult.Failure(KrillError.Unauthorized)
    }

    suspend fun stats(body: JsonObject, window: UsageWindow? = null) = statistics.get {
        account.postOnce("/api/request-logs/stats", body) { usageStats(it, window) }
    }

    suspend fun chargeSummary(body: JsonObject) = deductions.get {
        account.postOnce("/api/request-logs/quota-summary", body, decode = ::charges)
    }

    suspend fun usage(window: UsageWindow) = verified {
        val body = window.range.activityBody()
        coroutineScope {
            val stats = async { stats(body, window) }
            val split = async { chargeSummary(body) }
            val ranking = async {
                models.get { account.postOnce("/api/request-logs/model-stats", body, decode = ::modelUsage) }
            }
            val usage = async {
                plans.get { account.postOnce("/api/subscription/quota-usage", body, decode = ::planUsage) }
            }
            UsageReport(stats.await().section(), split.await().section(), ranking.await().section(), usage.await().section())
        }
    }.section()

    suspend fun logs(query: LogQuery, page: Int, summary: UsageStats? = null) = verified {
        coroutineScope {
            val list = async {
                entries.get {
                    account.postOnce("/api/request-logs", query.body(page)) {
                        val logs = logPage(it, page)
                        require(query.tokenId == null || logs.rows.none { row -> row.tokenId != null && row.tokenId != query.tokenId })
                        logs
                    }
                }
            }
            val totals = summary?.let { Section(it) } ?: stats(query.body()).section()
            LogReport(list.await().section(), totals)
        }
    }.section()

    private suspend fun readKeys() = when (val result = keys.list()) {
        is KrillResult.Success -> KrillResult.Success(result.value.map { KeyOption(it.id, it.name) })
        is KrillResult.Failure -> result
    }

    suspend fun keyOptions(): Section<List<KeyOption>> = when (val result = verified { readKeys() }) {
        is KrillResult.Failure -> Section(error = result.error)
        is KrillResult.Success -> result.value.section()
    }

    suspend fun options(includeKeys: Boolean = true) = verified {
        coroutineScope {
            val models = async {
                names.get {
                    account.get("/api/models") { data ->
                        require(data is JsonArray)
                        data.mapNotNull { (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content }
                            .filter(String::isNotBlank).distinct().sorted()
                    }
                }
            }
            val tokens = if (includeKeys) readKeys() else KrillResult.Success(emptyList())
            FilterOptions(models.await().section(), tokens.section())
        }
    }.section()
}
