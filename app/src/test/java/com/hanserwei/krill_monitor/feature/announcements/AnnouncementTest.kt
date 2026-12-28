package com.hanserwei.krill_monitor.feature.announcements

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import com.hanserwei.krill_monitor.envelope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnnouncementTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun oversizedHtmlIsSkippedWithoutTruncatingAnOfferOrLosingOtherItems() {
        val large = "x".repeat(65_537)
        val items = announcements(Json.parseToJsonElement(
            """{"items":[{"content":"$large"},{"content":"<b>short</b>"}]}""",
        ))
        assertNull(items.first().html)
        assertTrue(items.first().hasMedia)
        assertEquals("<b>short</b>", items.last().html)
    }

    @Test
    fun couponsPreserveCaseAcrossRichTextAndIgnoreUnrelatedProductNames() {
        val content = """<p>优惠码：<strong>AbC-12</strong>，优惠码：abc-12</p>
            <p>折扣码<br><code>Gift_26</code>，月卡用 plan-new 77 折</p>
            <p>使用Claude，充值赠金码：SAVE → New-Half</p><p>Krill 折扣码继续保留</p>"""
        assertEquals(listOf("AbC-12", "Gift_26", "plan-new", "SAVE", "New-Half", "Krill"), couponCodes(content))
        assertEquals(listOf("A_B", "123456"), couponCodes("Promo code: A_B，优惠码：123456"))
        assertTrue(couponCodes("代码 <code>hello</code>，访问 https://example.org").isEmpty())
        assertTrue(couponCodes("优惠码活动结束，使用 GPT-6，说明 https://example.org").isEmpty())
    }

    @Test
    fun sortsByInstantAndStripsInlineImagesAndUnsafeLinksWhileKeepingTypography() {
        val data = Json.parseToJsonElement(
            """{"items":[
                {"title":"missing"},
                {"title":"a","updated_at":"2026-12-27T09:00:00+08:00"},
                {"title":"b","updated_at":"2026-12-27T01:00:00.000123Z",
                 "content":"<p style='color:black'>优惠码：<strong>NEWS-1</strong><img src='data:image/png;base64,abc'><a href='javascript:bad'>link</a></p>"}
            ]}""",
        )
        val list = announcements(data)
        assertEquals(listOf("b", "a", "missing"), list.map { it.title })
        val item = list.first()
        assertTrue(item.hasMedia)
        assertTrue(item.html!!.contains("<strong>NEWS-1</strong>"))
        assertFalse(item.html.contains("javascript"))
        assertFalse(item.html.contains("base64"))
        assertEquals(listOf("NEWS-1"), item.codes)
        assertNull(announcements(data, lean = true).first().html)
    }

    @Test
    fun onlyReadTheLatestOpenedUpdateAndNeverMoveTheWatermarkBackwards() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { temp.root.resolve("site.preferences_pb") }
        val preferences = SitePreferences(store)
        var published = "2026-12-27T01:00:00.000001Z"
        TestServices { request ->
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[HttpHeaders.Cookie])
            assertEquals("/api/public/announcements", request.url.encodedPath)
            val lean = request.url.parameters["lean"] == "1"
            val content = if (lean) "" else "<b>更新</b>"
            respond(envelope("""{"items":[{"updated_at":"$published","content":"$content"}]}"""))
        }.use { service ->
            val repo = AnnouncementRepository(service.http, preferences, service.clock)
            assertFalse(repo.unread.first())
            repo.check()
            assertTrue(repo.unread.first())
            assertNull(preferences.readAt.first())
            val items = (repo.list() as KrillResult.Success).value
            assertEquals("<b>更新</b>", items.single().html)
            repo.markRead(items)
            assertFalse(repo.unread.first())
            repo.check()
            assertEquals(2, service.engine.requestHistory.size)
            assertEquals(Instant.parse(published), SitePreferences(store).readAt.first())
            published = "2026-12-27T01:00:00.000002Z"
            repo.check(force = true)
            repo.markRead(items)
            assertTrue(repo.unread.first())
            repo.markRead((repo.list() as KrillResult.Success).value)
            repo.markRead(items)
            repo.markRead(emptyList())
            assertFalse(repo.unread.first())
            assertEquals(Instant.parse(published), preferences.readAt.first())
            assertEquals(preferences.deviceId(), SitePreferences(store).deviceId())
        }
    }

    @Test
    fun summaryAndFullShareServerLimitAndFailedPageDoesNotMarkRead() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { temp.root.resolve("site.preferences_pb") }
        val preferences = SitePreferences(store)
        TestServices { request ->
            if (request.url.parameters["lean"] == "1") {
                respond(envelope("""{"items":[{"updated_at":"2026-12-27T00:00:00Z"}]}"""))
            } else respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "10"))
        }.use { service ->
            val repo = AnnouncementRepository(service.http, preferences, service.clock)
            repo.check()
            assertTrue(repo.list() is KrillResult.Failure)
            service.clock += 4.seconds
            assertEquals(KrillResult.Failure(KrillError.RateLimited(6.seconds)), repo.check(force = true))
            assertEquals(2, service.engine.requestHistory.size)
            assertNull(preferences.readAt.first())
            assertTrue(repo.unread.first())
        }
    }
}
