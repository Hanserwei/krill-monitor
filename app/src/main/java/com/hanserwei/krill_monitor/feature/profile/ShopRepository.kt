package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.flag
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.safeReference
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class Page<T>(val items: List<T>, val more: Boolean, val totalPaid: BigDecimal? = null)

internal fun <T> JsonElement.page(index: Int, size: Int, decode: JsonObject.() -> T): Page<T> = with(asObject()) {
    val items = rows().map(decode)
    val more = number("total")?.let { index.toLong() * size < it } ?: (items.size == size)
    Page(items, items.isNotEmpty() && more, decimal("total_pay_amount"))
}

internal class Order(
    val no: String, val name: String?, val status: String?, val original: BigDecimal?, val discount: BigDecimal?,
    val paid: BigDecimal?, val method: String?, val created: Instant?, val paidAt: Instant?, val fulfilled: Instant?,
    val invoiceable: Boolean,
)

internal class Invoice(
    val id: Long?, val title: String?, val number: String?, val state: String?, val amount: BigDecimal?,
    val created: Instant?, val sent: Instant?, val orders: List<String>,
)

internal class Group(
    val code: String, val name: String?, val status: String?, val role: String?, val joined: Long?, val target: Long?,
    val current: BigDecimal?, val next: BigDecimal?, val expires: Instant?,
) {
    val settled get() = status == "settled" || status == "expired"
    fun remaining(now: Instant) = expires?.let { (it.epochSecond - now.epochSecond).coerceAtLeast(0) }
}

private fun JsonObject.order() = Order(
    requireNotNull(text("order_no")), text("item_name"), text("status"),
    decimal("original_amount"), decimal("discount_amount"), decimal("pay_amount"),
    if (text("payment_mode") == "balance") "balance" else text("payment_method"),
    instant("created_at"), instant("paid_at"), instant("fulfilled_at"), flag("invoiceable") == true,
)

private fun JsonObject.group() = Group(
    requireNotNull(text("join_code")), text("plan_name"), text("status"), text("role"), number("member_count"),
    id("target_member_count"), decimal("current_effective_quota_usd"), decimal("next_effective_quota_usd"),
    instant("expires_at"),
)

private const val SHOP = "/api/shop"
internal class ShopRepository(private val account: AccountClient, clock: TimeSource) {
    private val orders = RequestCache<Page<Order>>(Duration.ZERO, clock)
    private val order = RequestCache<Order>(Duration.ZERO, clock)
    private val mine = RequestCache<Page<Group>>(Duration.ZERO, clock)
    private val hall = RequestCache<Page<Group>>(Duration.ZERO, clock)
    private val invoices = RequestCache<Page<Invoice>>(Duration.ZERO, clock)
    private val settlement = RequestCache<BigDecimal?>(5.minutes, clock, capacity = 20)

    suspend fun orders(page: Int) = orders.get {
        account.get("$SHOP/orders?page=$page&page_size=20") { it.page(page, 20) { order() } }
    }

    suspend fun detail(no: String): KrillResult<Order> {
        if (!safeReference(no)) return website
        return order.get {
            account.get("$SHOP/orders/$no") { it.asObject().order().also { row -> require(row.no == no) } }
        }
    }

    suspend fun invoices(page: Int) = invoices.get {
        account.get("$SHOP/invoices?page=$page&page_size=20") { data ->
            data.page(page, 20) {
                Invoice(
                    id(), text("title"), text("invoice_no"), text("state"), decimal("total_invoice_amount"),
                    instant("created_at"), instant("sent_at"),
                    (get("order_nos") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
                )
            }
        }
    }

    suspend fun groups(page: Int, publicHall: Boolean) = (if (publicHall) hall else mine).get {
        val path = if (publicHall) "/hall?" else "?scope=all&"
        account.get("$SHOP/group-buys${path}page=$page&page_size=20") { it.page(page, 20) { group() } }
    }

    suspend fun unlocked(group: Group): KrillResult<BigDecimal?> {
        if (!group.settled || !safeReference(group.code)) return website
        val userId = requireNotNull(account.boundSession.user).userId
        return settlement.get(key = group.code) {
            account.get("$SHOP/group-buys/${group.code}") { data ->
                val result = data.asObject()
                require(result.text("join_code") == group.code)
                result.rows("participants").singleOrNull { it.id("user_id") == userId }
                    ?.decimal("actual_effective_quota_usd")
            }
        }
    }
}
