package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.SITE
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.flag
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.net.URLEncoder
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class Period(val spent: String, val limit: String) {
    Day("day_spend_usd", "daily_limit_usd"),
    Week("week_spend_usd", "weekly_limit_usd"),
    Month("month_spend_usd", "monthly_limit_usd"),
}

internal class FamilyMember(row: JsonObject) {
    val id = requireNotNull(row.id("user_id"))
    val email = row.text("email")
    val owner = row.text("role") == "owner"
    val spent = Period.entries.associateWith { row.decimal(it.spent) }
    val limits = Period.entries.associateWith {
        row.decimal(it.limit).also { value -> require(value != null || row[it.limit] in listOf(null, JsonNull)) }
    }
}

internal class Family(row: JsonObject) {
    val id = requireNotNull(row.id())
    val name = row.text("name")
    val owner = row.text("my_role") == "owner"
    val maximum = (row.id("max_people") ?: 5).coerceAtMost(5)
    val members = row.rows("members").map(::FamilyMember)
    val pending = row.rows("pending_invitations").map { it.text("email") }
    val used get() = members.size + pending.size
}

internal class Invite(row: JsonObject) {
    val code = row.text("invite_code")
    val bound = row.flag("has_inviter")
    val count = row.number("invited_count")
    val earned = row.decimal("total_rebate_usd")
    val link = code?.let { "$SITE/register?invite=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
}

internal class Reward(
    val amount: BigDecimal?, val status: String?, val time: Instant?,
    val type: String? = null, val source: String? = null, val fee: BigDecimal? = null, val paid: BigDecimal? = null,
)

internal class WheelProgress(row: JsonObject) {
    val bucket = row.text("bucket")
    val threshold = row.decimal("threshold_usd")?.takeIf { it.signum() > 0 }
    val accumulated = row.decimal("accumulated_usd")?.takeIf { it.signum() >= 0 }
    val awarded = row.number("awarded_tickets")
    val cycle = threshold?.let { accumulated?.remainder(it) }
}

internal class Wheel(row: JsonObject) {
    val enabled = row.flag("enabled")
    val count = row.number("ticket_count")
    val base = row.decimal("base_quota_per_spin")
    val progress = row.rows("progress").map(::WheelProgress)
    val tickets = row.rows("tickets").map { it.text("source") to it.instant("expires_at") }
}

internal class Spin(
    val time: Instant?, val key: String?, val base: BigDecimal?, val prize: BigDecimal?, val pending: Boolean,
)

private const val FAMILY = "/api/user/family"
internal class BenefitsRepository(private val account: AccountClient, clock: TimeSource) {
    private val family = RequestCache<Family?>(Duration.ZERO, clock)
    private val create = RequestCache<Unit>(Duration.ZERO, clock)
    private val limits = RequestCache<Unit>(Duration.ZERO, clock)
    private val invite = RequestCache<Invite>(Duration.ZERO, clock)
    private val binding = RequestCache<Unit>(Duration.ZERO, clock)
    private val balance = RequestCache<List<BigDecimal?>>(Duration.ZERO, clock)
    private val records = RequestCache<Page<Reward>>(Duration.ZERO, clock)
    private val withdrawals = RequestCache<Page<Reward>>(Duration.ZERO, clock)
    private val wheel = RequestCache<Wheel>(Duration.ZERO, clock)
    private val spins = RequestCache<Page<Spin>>(Duration.ZERO, clock)

    suspend fun family() = family.get {
        account.get(FAMILY) { if (it == JsonNull) null else Family(it.asObject()) }
    }

    suspend fun create(name: String): KrillResult<Unit> {
        if (name.isBlank()) return invalid
        return create.get {
            account.postOnce(FAMILY, buildJsonObject { put("name", name.trim()) }) { }
        }
    }

    suspend fun update(family: Family, member: FamilyMember, amounts: Map<Period, String>): KrillResult<Unit> {
        if (!family.owner || member !in family.members || amounts.size != Period.entries.size) return invalid
        if (amounts.values.any { it.isNotBlank() && it.money() == null }) return invalid
        val body = buildJsonObject {
            amounts.forEach { (period, value) -> put(period.limit, value.money() as Number?) }
        }
        return limits.get { account.updateFamilyLimits(family.id, member.id, body) }
    }

    suspend fun invite() = invite.get { account.get("/api/invite/stats") { Invite(it.asObject()) } }

    suspend fun bind(invite: Invite, code: String): KrillResult<Unit> {
        if (invite.bound != false || code.isBlank() || code.trim() == invite.code) return invalid
        return binding.get {
            account.postOnce("/api/invite/bind", buildJsonObject { put("invite_code", code.trim()) }) { }
        }
    }

    suspend fun balance() = balance.get {
        account.get("/api/rebate/balance") { data ->
            listOf("available_usd", "pending_usd", "frozen_usd", "withdrawn_usd").map { data.asObject().decimal(it) }
        }
    }

    suspend fun rewards(page: Int, withdrawal: Boolean) = (if (withdrawal) withdrawals else records).get {
        val path = if (withdrawal) "/api/withdrawals" else "/api/rebate/records"
        account.get("$path?page=$page&page_size=10") {
            it.page(page, 10) {
                Reward(
                    decimal("amount_usd"), text("status"), instant(if (withdrawal) "created_at" else "mature_at"),
                    text("tx_type"), text("source_user_email"), decimal("fee_usd"), decimal("payout_usd"),
                )
            }
        }
    }

    suspend fun wheel() = wheel.get { account.get("/api/wheel/summary") { Wheel(it.asObject()) } }

    suspend fun spins(page: Int) = spins.get {
        account.get("/api/wheel/records?page=$page&page_size=10") {
            it.page(page, 10) {
                Spin(
                    instant("created_at"), text("prize_key"), decimal("base_quota_usd"), decimal("prize_quota_usd"),
                    text("status") == "pending_reset_choice",
                )
            }
        }
    }
}
