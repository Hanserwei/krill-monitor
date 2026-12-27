package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.overview.signedIn
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ServicesTest {
    @Test
    fun ordersUseServerTotalAndDetailMustMatchRequestedNumber() = runTest {
        val order = """{"order_no":"TEST-1","status":"paid","original_amount":"19.90","discount_amount":"4.50","pay_amount":15.4,"payment_method":"wxpay","payment_mode":"balance","invoiceable":true}"""
        TestServices { request ->
            assertEquals(HttpMethod.Get, request.method)
            val body = when (val path = request.url.encodedPath) {
                "/api/shop/orders" -> {
                    assertEquals("2", request.url.parameters["page"])
                    """{"items":[$order],"total":21,"total_pay_amount":"123.45"}"""
                }
                "/api/shop/orders/TEST-1", "/api/shop/orders/TEST-2" -> order
                "/api/shop/invoices" ->
                    """{"items":[{"id":7,"title":"title","total_invoice_amount":"11.50","order_nos":["TEST-1"],"state":"sent"}],"total":1}"""
                else -> error(path)
            }
            respond(envelope(body))
        }.use {
            val shop = it.signedIn().profile.shop
            val page = shop.orders(2).success()
            assertFalse(page.more)
            assertEquals(BigDecimal("123.45"), page.totalPaid)
            val item = shop.detail(page.items.single().no).success()
            assertEquals("balance", item.method)
            assertEquals(BigDecimal("4.50"), item.discount)
            assertTrue(item.invoiceable)
            assertEquals(KrillResult.Failure(KrillError.InvalidResponse), shop.detail("TEST-2"))
            assertEquals(website, shop.detail("../other"))
            assertEquals(listOf("TEST-1"), shop.invoices(1).success().items.single().orders)
        }
    }

    @Test
    fun hallAndMineUseDifferentScopesAndSettledQuotaBelongsToCurrentParticipant() = runTest {
        val group = """{"plan_name":"Plan","join_code":"J1","member_count":4,"target_member_count":6,"current_effective_quota_usd":"12.40","next_effective_quota_usd":20,"expires_at":"2026-12-28T00:00:00+08:00""""
        TestServices { request ->
            val body = when (val path = request.url.encodedPath) {
                "/api/shop/group-buys" -> {
                    assertEquals("all", request.url.parameters["scope"])
                    """{"items":[$group,"role":"member","status":"settled"}]}"""
                }
                "/api/shop/group-buys/hall" -> {
                    assertNull(request.url.parameters["scope"])
                    """{"items":[$group,"status":"open"}]}"""
                }
                "/api/shop/group-buys/J1" ->
                    """{"join_code":"J1","participants":[{"user_id":18,"actual_effective_quota_usd":48},{"user_id":37,"actual_effective_quota_usd":15}]}"""
                else -> error(path)
            }
            respond(envelope(body))
        }.use {
            val shop = it.signedIn().profile.shop
            val open = shop.groups(1, true).success().items.single()
            assertEquals(1L, open.remaining(Instant.parse("2026-12-27T15:59:59Z")))
            assertEquals(0L, open.remaining(Instant.parse("2026-12-28T01:00:00Z")))
            assertEquals(website, shop.unlocked(open))
            val mine = shop.groups(1, false).success().items.single()
            assertEquals("member", mine.role)
            assertEquals(BigDecimal("15"), shop.unlocked(mine).success())
            assertSame(WebPage.Hall, WebPage.join("../account"))
            assertSame(WebPage.Orders, WebPage.invoice("no&other"))
            assertTrue(WebPage.join("J1").url.endsWith("/app/group-buys/join/J1"))
            assertTrue(WebPage.invoice("A-1").url.endsWith("/app/invoice?order_nos=A-1"))
        }
    }

    @Test
    fun familyOwnerCanSubmitNumbersOrNullOnlyForListedMembers() = runTest {
        var owner = true
        TestServices { request ->
            val familyId = request.headers["X-Enterprise-Id"]
            val body = when (val path = request.url.encodedPath) {
                "/api/user/family" -> {
                    assertNull(familyId)
                    val role = if (owner) "owner" else "member"
                    """{"id":23,"my_role":"$role","max_people":5,"members":[{"user_id":48,"daily_limit_usd":2,"day_spend_usd":"1.25"}],"pending_invitations":[{"email":"pending@example.test"}]}"""
                }
                "/api/enterprise/members/48" -> {
                    assertEquals(HttpMethod.Put, request.method)
                    assertEquals("23", familyId)
                    assertEquals(
                        Json.parseToJsonElement("""{"daily_limit_usd":3.25,"weekly_limit_usd":null,"monthly_limit_usd":10}"""),
                        request.json(),
                    )
                    "{}"
                }
                else -> error(path)
            }
            respond(envelope(body))
        }.use {
            val repo = it.signedIn().profile.benefits
            val family = requireNotNull(repo.family().success())
            assertEquals(2, family.used)
            val member = family.members.single()
            assertEquals(BigDecimal("1.25"), member.spent[Period.Day])
            val amounts = mapOf(Period.Day to "3.25", Period.Week to "", Period.Month to "10")
            repo.update(family, member, amounts).success()
            assertEquals(invalid, repo.update(family, member, amounts - Period.Day))
            assertEquals(invalid, repo.update(family, member, amounts + (Period.Week to "-1")))
            owner = false
            val guest = requireNotNull(repo.family().success())
            assertEquals(invalid, repo.update(guest, guest.members.single(), amounts))
            assertEquals(invalid, repo.update(family, guest.members.single(), amounts))
            assertEquals(3, it.engine.requestHistory.size)
        }
    }

    @Test
    fun createFamilyAndBindInvitationAreTheOnlyWrites() = runTest {
        TestServices { request ->
            val path = request.url.encodedPath
            val body = when {
                path == "/api/user/family" && request.method == HttpMethod.Get -> "null"
                path == "/api/user/family" -> {
                    assertEquals(JsonPrimitive("Example"), request.json()["name"])
                    "{}"
                }
                path == "/api/invite/stats" -> """{"has_inviter":false,"invite_code":"a+b&c"}"""
                path == "/api/invite/bind" -> {
                    assertEquals(JsonPrimitive("OTHER"), request.json()["invite_code"])
                    "{}"
                }
                path == "/api/rebate/balance" -> """{"available_usd":1,"pending_usd":2,"frozen_usd":3,"withdrawn_usd":4}"""
                path == "/api/rebate/records" -> """{"items":[{"tx_type":"rebate_plan","amount_usd":4}],"total":11}"""
                path == "/api/withdrawals" -> {
                    assertEquals(HttpMethod.Get, request.method)
                    """{"items":[{"amount_usd":5,"fee_usd":1,"payout_usd":4}]}"""
                }
                else -> error(path)
            }
            respond(envelope(body))
        }.use { services ->
            val repo = services.signedIn().profile.benefits
            assertNull(repo.family().success())
            assertEquals(invalid, repo.create("   "))
            repo.create(" Example ").success()
            val invite = repo.invite().success()
            assertEquals("https://www.krill-code.com/register?invite=a%2Bb%26c", invite.link)
            assertEquals(invalid, repo.bind(invite, "a+b&c"))
            repo.bind(invite, " OTHER ").success()
            assertEquals((1..4).map { it.toBigDecimal() }, repo.balance().success())
            assertTrue(repo.rewards(1, false).success().more)
            assertEquals(BigDecimal("4"), repo.rewards(1, true).success().items.single().paid)
            assertEquals(2, services.engine.requestHistory.count { it.method == HttpMethod.Post })
        }
    }

    @Test
    fun wheelUsesRemainderAndNeverAssumesZeroThreshold() = runTest {
        TestServices { r ->
            assertEquals(HttpMethod.Get, r.method)
            respond(envelope(when (val path = r.url.encodedPath) {
                "/api/wheel/summary" -> """{"ticket_count":0,"tickets":[],"progress":[{"threshold_usd":100,"accumulated_usd":"231.51"},{"threshold_usd":0,"accumulated_usd":7}]}"""
                "/api/wheel/records" -> """{"items":[{"prize_key":"reset_quota","status":"pending_reset_choice"}]}"""
                else -> error(path)
            }))
        }.use {
            val repo = it.signedIn().profile.benefits
            val progress = repo.wheel().success().progress
            assertEquals(BigDecimal("31.51"), progress.first().cycle)
            assertNull(progress.last().cycle)
            assertTrue(repo.spins(1).success().items.single().pending)
        }
    }
}
