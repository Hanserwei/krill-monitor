package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.overview.signedIn
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TICKET = """{"id":11,"status":"answered","subject":"Help","latest_message_preview":"reply","last_message_at":"2026-12-27T08:05:01Z"}"""
private const val THREAD = """{"ticket":$TICKET,"messages":[
    {"id":8,"sender_type":"user","body_text":"Hello","image_data":"data:image/png;base64,AQID"},
    {"id":9,"sender_type":"staff","body_text":"reply"},
    {"id":10,"sender_type":"staff","body_text":"forget","image_data":"data:image/png;base64,AQID","recalled_at":"2026-12-27T08:10:01Z"}
]}"""

class TicketTest {
    @Test
    fun listReadCreateAndReplyUseInlineJsonAndNoRecalledData() = runTest {
        val posted = ConcurrentLinkedQueue<JsonObject>()
        TestServices { r ->
            val path = r.url.encodedPath
            val data = when {
                path == "/api/ticket-portal/status" -> """{"closed":false}"""
                path == "/api/tickets" && r.method == HttpMethod.Get -> {
                    assertEquals("1", r.url.parameters["page"])
                    assertEquals("100", r.url.parameters["page_size"])
                    """{"total":101,"items":[$TICKET]}"""
                }
                path == "/api/tickets/11" -> THREAD
                else -> {
                    assertEquals(HttpMethod.Post, r.method)
                    assertEquals(if (posted.isEmpty()) "/api/tickets" else "/api/tickets/11/messages", path)
                    posted.add(r.json())
                    THREAD
                }
            }
            respond(envelope(data))
        }.use { services ->
            val repo = services.signedIn().profile.tickets
            val list = repo.list(1).success()
            assertTrue(list.more)
            val row = list.items.single()
            assertEquals("reply", row.preview)
            assertTrue(row.canReply)
            val messages = repo.detail(row.id).success().messages
            assertTrue(messages[0].mine)
            assertArrayEquals(byteArrayOf(1, 2, 3), messages[0].image)
            assertFalse(messages[1].mine)
            assertTrue(messages.last().recalled)
            assertNull(messages.last().image)
            assertNull(messages.last().body)
            val image = Attachment.from(byteArrayOf(1, 2, 3), "image/png")
            repo.create(" Help ", "", image).success()
            repo.reply(row, " Reply ", null).success()
            val create = posted.remove()
            assertEquals(JsonPrimitive("Help"), create["subject"])
            assertEquals(JsonNull, create["body_text"])
            assertEquals(JsonPrimitive("data:image/png;base64,AQID"), create["image_data"])
            assertEquals(JsonPrimitive("ticket.png"), create["image_name"])
            val reply = posted.remove()
            assertFalse("subject" in reply)
            assertEquals(JsonPrimitive("Reply"), reply["body_text"])
            assertEquals(JsonNull, reply["image_data"])
            assertEquals(JsonNull, reply["image_name"])
        }
    }

    @Test
    fun cannotReplyToClosedThreadsOrPostOutsideOpeningHours() = runTest {
        var now = Instant.parse("2026-12-26T23:59:59Z")
        TestServices { r ->
            assertEquals("/api/ticket-portal/status", r.url.encodedPath)
            respond(envelope("""{"closed":true}"""))
        }.use {
            val repo = it.signedIn { now }.profile.tickets
            assertEquals(invalid, repo.reply(Ticket(1, "a", "closed", null, null), "hi", null))
            assertEquals(invalid, repo.create("a", "  ", null))
            assertEquals(website, repo.create("a", "hi", null))
            assertTrue(it.engine.requestHistory.isEmpty())
            now = now.plusSeconds(1)
            assertTrue(repo.workingHours())
            assertEquals(website, repo.create("a", "hi", null))
            assertEquals(1, it.engine.requestHistory.size)
        }
    }

    @Test
    fun attachmentsMustBeBoundedInlineRasterImages() {
        assertNull(Attachment.from(ByteArray(IMAGE_LIMIT + 1), "image/jpeg"))
        assertNull(Attachment.from(byteArrayOf(1), "text/html"))
        assertNull(Attachment.decode("https://example.test/image.png"))
        assertNull(Attachment.decode("data:image/jpeg;base64,?"))
        assertNull(Attachment.decode("data:image/svg+xml;base64,AQID"))
    }
}
