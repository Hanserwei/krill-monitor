package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.dayQuery
import com.hanserwei.krill_monitor.feature.analytics.AnalyticsRepository
import com.hanserwei.krill_monitor.feature.analytics.Charges
import com.hanserwei.krill_monitor.feature.analytics.UsageStats
import com.hanserwei.krill_monitor.feature.keys.KeysRepository
import com.hanserwei.krill_monitor.feature.profile.ProfileRepository
import io.ktor.client.HttpClient
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class OverviewState(
    val day: LocalDate,
    val refreshing: Boolean = false,
    val email: String? = null,
    val name: String? = null,
    val identityError: KrillError? = null,
    val stats: Section<UsageStats> = Section(),
    val split: Section<Charges> = Section(),
    val wallet: Section<Wallet> = Section(),
    val plans: Section<List<Subscription>> = Section(),
    val routes: Section<Map<String, String>> = Section(),
    val cards: Section<List<ResetCard>> = Section(),
    val gifts: Section<Gifts> = Section(),
)

/** Owned by one verified login. No credentials, amounts or log entries go into saved UI state. */
internal class OverviewRepository(
    client: AccountClient,
    anonymous: HttpClient,
    deviceId: suspend () -> String?,
    private val clock: TimeSource = TimeSource.Monotonic,
    private val now: () -> Instant = Instant::now,
) {
    private val account = client.forCurrentSession()
    private val assets = AssetRepository(account, anonymous, deviceId, clock)
    private fun <T> cache() = RequestCache<T>(5.minutes, clock)
    private val identity = cache<Unit>()
    private val stats = cache<UsageStats>()
    private val split = cache<Charges>()
    private val wallet = cache<Wallet>()
    private val plans = cache<List<Subscription>>()
    private val routes = cache<Map<String, String>>()
    private val cards = cache<List<ResetCard>>()
    private val gifts = cache<Gifts>()
    val profile = ProfileRepository(account, anonymous, clock, now)
    val keys = KeysRepository(account, clock)
    val analytics = AnalyticsRepository(account, identity, clock, now, keys)
    private val lock = Mutex()
    private val writes = Mutex()
    private val mutable = MutableStateFlow(OverviewState(KrillTime.day(now())))
    val state = mutable.asStateFlow()

    fun clear() {
        listOf(identity, stats, split, wallet, plans, routes, cards, gifts).forEach { it.clear() }
        analytics.clear()
        keys.clear()
        mutable.value = OverviewState(KrillTime.day(now()))
    }

    suspend fun refresh(force: Boolean = false) = lock.withLock { load(force) }

    suspend fun refreshHeader(force: Boolean) = lock.withLock { load(force, headerOnly = true) }

    private suspend fun load(force: Boolean, headerOnly: Boolean = false) {
        if (!account.isCurrent) return clear()
        val day = KrillTime.day(now())
        // Drop yesterday's values before making any calls, including a possibly rate-limited /me.
        mutable.update {
            if (it.day == day) it.copy(refreshing = true) else OverviewState(day, refreshing = true)
        }
        try {
            val check = if (headerOnly) {
                profile.info().also { result ->
                    if (result is KrillResult.Success) mutable.update { it.copy(email = result.value.email, name = result.value.name) }
                }
            } else identity.get(force, day) { account.checkIdentity() }
            if (check is KrillResult.Failure) {
                mutable.update { it.copy(identityError = check.error) }
                return
            }
            mutable.update { it.copy(identityError = null) }
            val query = dayQuery(day)
            coroutineScope {
                launch {
                    val result = wallet.get(force, day) { account.get("/api/credits", decode = ::wallet) }
                    mutable.update { it.copy(wallet = it.wallet.merge(result)) }
                }
                launch {
                    val result = plans.get(force, day) { account.get("/api/subscription", decode = ::subscriptions) }
                    mutable.update { it.copy(plans = it.plans.merge(result)) }
                }
                if (headerOnly) return@coroutineScope
                launch {
                    val result = stats.get(force, day) { analytics.stats(query) }
                    mutable.update { it.copy(stats = it.stats.merge(result)) }
                }
                launch {
                    val result = split.get(force, day) {
                        analytics.chargeSummary(query)
                    }
                    mutable.update { it.copy(split = it.split.merge(result)) }
                }
                launch {
                    val result = routes.get(force, day) { account.get("/api/endpoint-settings/me", decode = ::routeNames) }
                    mutable.update { it.copy(routes = it.routes.merge(result)) }
                }
                launch {
                    val result = cards.get(force, day) { assets.cards() }
                    mutable.update { it.copy(cards = it.cards.merge(result)) }
                }
                launch {
                    val result = gifts.get(force, day) { assets.vouchers() }
                    mutable.update { it.copy(gifts = it.gifts.merge(result)) }
                }
            }
        } finally {
            if (account.isCurrent) mutable.update { it.copy(refreshing = false) } else clear()
        }
    }

    suspend fun preview(card: ResetCard, subscription: Long): KrillResult<ResetPreview> {
        if (!card.canUse(now())) return KrillResult.Failure(KrillError.InvalidInput)
        return assets.preview(card, subscription)
    }

    suspend fun canAssign() = assets.canAssign()

    suspend fun redeem(code: String) = write(plans, wallet, cards, gifts) { assets.redeem(code) }

    suspend fun apply(preview: ResetPreview) = write(cards, plans) {
        val current = state.value.cards.data?.find { it.id == preview.cardId }
        if (current == null || !current.canUse(now()) || current.targets.none { it.id == preview.subscriptionId }) {
            KrillResult.Failure(KrillError.InvalidInput)
        } else {
            val result = assets.apply(preview)
            if (result is KrillResult.Success) {
                // Commit the confirmed use before reloading. A failed GET must not reactivate it.
                mutable.update { state ->
                    val updated = state.cards.data?.map { card ->
                        if (card.id == current.id) card.copy(status = CardStatus.Used, granted = result.value)
                        else card
                    }
                    state.copy(cards = Section(updated))
                }
            }
            result
        }
    }

    suspend fun assign(item: Voucher, email: String) = write(gifts) {
        val current = state.value.gifts.data
        if (current?.enabled != true || item !in current.items) KrillResult.Failure(KrillError.InvalidInput)
        else updateVoucher(assets.assign(item, email))
    }

    suspend fun revoke(item: Voucher) = write(gifts) {
        if (item !in state.value.gifts.data?.items.orEmpty()) KrillResult.Failure(KrillError.InvalidInput)
        else updateVoucher(assets.revoke(item))
    }

    private fun updateVoucher(result: KrillResult<Voucher>): KrillResult<Voucher> {
        if (result is KrillResult.Success) {
            mutable.update { state ->
                val current = state.gifts.data ?: return@update state
                val items = current.items.map {
                    if (it.id == result.value.id) result.value.copy(source = result.value.source ?: it.source)
                    else it
                }
                state.copy(gifts = Section(current.copy(items = items)))
            }
        }
        return result
    }

    private suspend fun <T> write(
        vararg changed: RequestCache<*>,
        submit: suspend () -> KrillResult<T>,
    ): KrillResult<T> {
        if (!account.isCurrent) return KrillResult.Failure(KrillError.Unauthorized)
        if (!writes.tryLock()) return KrillResult.Failure(KrillError.InvalidInput)
        try {
            return lock.withLock {
                if (!account.isCurrent) return@withLock KrillResult.Failure(KrillError.Unauthorized)
                changed.forEach { it.invalidate() }
                val result = submit()
                if (result is KrillResult.Success) load(force = false)
                result
            }
        } finally {
            writes.unlock()
        }
    }
}
