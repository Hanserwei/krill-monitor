package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.math.BigDecimal
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetsTest {
    private val cards = """{"items":[
        {"id":41,"status":0,"expired":false,"usable_subscriptions":[{"subscription_id":12}]},
        {"id":42,"status":0,"expired":false,"usable_subscriptions":[]},
        {"id":43,"status":1,"expired":true,"granted_usd":"17.8"},
        {"id":44,"status":2,"expired":true},
        {"id":45,"status":0,"expired":true},
        {"id":46,"status":0,"expired":false,"expires_at":"2026-12-27T09:00:00+08:00","usable_subscriptions":[{"subscription_id":12}]},
        {"id":47,"status":99}
    ]}"""

    @Test
    fun onlyUnexpiredCardsWithMatchingTargetsCanBeUsed() {
        val now = Instant.parse("2026-12-27T01:00:00Z")
        val list = resetCards(Json.parseToJsonElement(cards))
        assertEquals(listOf(41L), list.filter { it.canUse(now) }.map { it.id })
        assertEquals(2, list.count { it.available(now) })
        assertEquals(CardStatus.Used, list[2].status)
        assertEquals(BigDecimal("17.8"), list[2].granted)
        assertEquals(CardStatus.Revoked, list[3].status)
        assertEquals(CardStatus.Expired, list[4].status)
        assertEquals(CardStatus.Unknown, list.last().status)
    }

    @Test
    fun previewMustMatchTheSelectedSubscriptionAndHaveAPositiveGrant() = runTest {
        var applied = false
        var previews = 0
        TestServices { request ->
            val path = request.url.encodedPath
            val data = when (path) {
                "/api/reset-cards" -> {
                    if (applied) return@TestServices respond("", HttpStatusCode.ServiceUnavailable)
                    cards
                }
                "/api/reset-cards/41/preview" -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals("12", request.url.parameters["subscription_id"])
                    if (++previews == 1) """{"grant_usd":0}"""
                    else """{"used_before":"25","grant_usd":"10","remaining_after":"15"}"""
                }
                "/api/reset-cards/41/apply" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals("""{"subscription_id":12}""", request.json().toString())
                    assertFalse(applied)
                    applied = true
                    """{"grant_usd":"10"}"""
                }
                else -> reply(path)
            }
            respond(envelope(data))
        }.use { service ->
            val repository = service.signedIn()
            repository.refresh()
            val card = repository.state.value.cards.data!!.first()
            assertTrue(repository.preview(card, 13) is KrillResult.Failure)
            val zero = (repository.preview(card, 12) as KrillResult.Success).value
            assertFalse(zero.canConfirm)
            assertTrue(repository.apply(zero) is KrillResult.Failure)
            assertFalse(applied)
            val estimate = (repository.preview(card, 12) as KrillResult.Success).value
            assertTrue(estimate.canConfirm)
            assertEquals(KrillResult.Success(BigDecimal.TEN), repository.apply(estimate))
            assertTrue(applied)
            val after = repository.state.value.cards
            assertEquals(KrillError.Http(503), after.error)
            assertEquals(CardStatus.Used, after.data!!.first().status)
            assertEquals(BigDecimal.TEN, after.data.first().granted)
            assertTrue(repository.apply(estimate) is KrillResult.Failure)
        }
    }

    @Test
    fun duplicateWritesAreRejectedAnd429SurvivesReopeningAForm() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        TestServices { request ->
            assertEquals("/api/redeem", request.url.encodedPath)
            started.complete(Unit)
            finish.await()
            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "30"))
        }.use { service ->
            val repository = service.signedIn()
            val request = async { repository.redeem("one") }
            started.await()
            assertTrue(repository.redeem("two") is KrillResult.Failure)
            finish.complete(Unit)
            assertEquals(KrillResult.Failure(KrillError.RateLimited(30.seconds)), request.await())
            service.clock += 8.seconds
            assertEquals(KrillResult.Failure(KrillError.RateLimited(22.seconds)), repository.redeem("three"))
            assertEquals(1, service.engine.requestHistory.size)
        }
    }

    private val vouchers = """{"enabled":true,"items":[
        {"id":1,"source_subscription_id":12,"status":"unassigned"},
        {"id":2,"source_subscription_id":12,"status":"pending","recipient_email":"sample@example.test"},
        {"id":3,"source_subscription_id":12,"status":"claimed","claimed_at":"2026-12-13T04:05:06Z"},
        {"id":4,"source_subscription_id":13,"status":"unassigned"},
        {"id":5,"source_subscription_id":12,"status":"expired"}
    ]}"""

    @Test
    fun turnstileNeverSubmitsEmailAndWithdrawalUsesOnlyAnEmptyBody() = runTest {
        var settings = """{"turnstile_enforced":true}"""
        var revoked = false
        TestServices { request ->
            val path = request.url.encodedPath
            if (path.startsWith("/api/gift-trial")) assertEquals("install-id", request.headers["X-Device-Id"])
            val data = when (path) {
                "/api/public/auth-settings" -> {
                    assertNull(request.headers[HttpHeaders.Authorization])
                    settings
                }
                "/api/gift-trial/vouchers" -> {
                    if (revoked) return@TestServices respond("", HttpStatusCode.TooManyRequests)
                    vouchers
                }
                "/api/gift-trial/vouchers/2/unassign" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals("{}", request.json().toString())
                    revoked = true
                    """{"id":2,"status":"unassigned","source_subscription_id":12}"""
                }
                else -> reply(path)
            }
            respond(envelope(data))
        }.use { service ->
            val repository = service.signedIn()
            repository.refresh()
            val items = repository.state.value.gifts.data!!.forSubscription(12)
            assertEquals(3, items.size)
            val (available, pending, claimed) = items
            assertEquals("s***@example.test", pending.recipient)
            assertEquals(Instant.parse("2026-12-13T04:05:06Z"), claimed.claimedAt)
            assertFalse(items.toString().contains("sample@"))
            assertTrue(repository.revoke(claimed) is KrillResult.Failure)
            assertTrue(repository.assign(available, "name+alias@example.org") is KrillResult.Failure)
            assertEquals(KrillResult.Failure(KrillError.WebsiteRequired), repository.assign(available, "name@example.org"))
            settings = """{"turnstile_enforced":false,"turnstile_site_key":"configured"}"""
            assertEquals(KrillResult.Failure(KrillError.WebsiteRequired), repository.assign(pending, "name@example.org"))
            settings = "{}"
            assertEquals(KrillResult.Failure(KrillError.WebsiteRequired), repository.assign(pending, "name@example.org"))
            assertTrue(repository.revoke(pending) is KrillResult.Success)
            assertTrue(revoked)
            val after = repository.state.value.gifts
            assertEquals(KrillError.RateLimited(null), after.error)
            assertEquals(2, after.data!!.forSubscription(12).count { it.available })
            assertTrue(repository.revoke(pending) is KrillResult.Failure)
        }
    }

    @Test
    fun unassignedAndPendingUseTheSameAssignmentContractWithoutAChallenge() = runTest {
        TestServices { request ->
            val path = request.url.encodedPath
            val data = when (path) {
                "/api/public/auth-settings" -> """{"turnstile_enforced":false}"""
                "/api/gift-trial/vouchers" -> vouchers
                "/api/gift-trial/vouchers/1/assign", "/api/gift-trial/vouchers/2/assign" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals("install-id", request.headers["X-Device-Id"])
                    assertEquals("""{"email":"friend@example.org"}""", request.json().toString())
                    val id = path.substringBeforeLast("/").substringAfterLast("/")
                    """{"id":$id,"status":"pending","email_sent":false,"source_subscription_id":12}"""
                }
                else -> reply(path)
            }
            respond(envelope(data))
        }.use { service ->
            val repository = service.signedIn()
            repository.refresh()
            repository.state.value.gifts.data!!.items.take(2).forEach {
                val result = repository.assign(it, " friend@example.org ") as KrillResult.Success
                assertEquals(false, result.value.emailSent)
                assertEquals(it.id, result.value.id)
            }
        }
    }
}
