package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.flag
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.time.Instant
import java.util.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class Ticket(
    val id: Long, val subject: String, val status: String, val time: Instant?, val preview: String?,
) {
    val canReply get() = status in listOf("open", "processing", "answered")
}

internal class Message(
    val mine: Boolean, val time: Instant?, val body: String?, val image: ByteArray?, val recalled: Boolean, val id: Long? = null,
)

internal class ThreadDetail(val ticket: Ticket, val messages: List<Message>)
internal class Portal(val closed: Boolean, val notice: String?)

internal const val IMAGE_LIMIT = 2 * 1024 * 1024
private val imageTypes = mapOf(
    "image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp",
    "image/gif" to "gif", "image/heif" to "heif", "image/heic" to "heic", "image/avif" to "avif",
)

internal class Attachment private constructor(val bytes: ByteArray, private val mime: String) {
    val name get() = "ticket." + imageTypes.getValue(mime)
    fun dataUrl() = "data:$mime;base64," + Base64.getEncoder().encodeToString(bytes)

    companion object {
        fun from(bytes: ByteArray, mime: String?) =
            if (mime != null && mime in imageTypes && bytes.size in 1..IMAGE_LIMIT) Attachment(bytes, mime) else null

        fun decode(url: String?): ByteArray? {
            if (url == null || !url.startsWith("data:image/")) return null
            val prefix = url.substringBefore(',')
            if (!prefix.endsWith(";base64") || prefix.removePrefix("data:").removeSuffix(";base64") !in imageTypes) {
                return null
            }
            return try {
                Base64.getDecoder().decode(url.substringAfter(',')).takeIf { it.isNotEmpty() }
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

private fun JsonObject.ticket() = Ticket(
    requireNotNull(id()), requireNotNull(text("subject")), requireNotNull(text("status")),
    instant("last_message_at"), text("latest_message_preview"),
)

private fun thread(data: JsonElement, expected: Long? = null): ThreadDetail = with(data.asObject()) {
    val ticket = requireNotNull(get("ticket")).asObject().ticket()
    require(expected == null || expected == ticket.id)
    ThreadDetail(ticket, rows("messages").map {
        val recalled = it.text("recalled_at") != null
        Message(
            it.text("sender_type") == "user", it.instant("created_at"),
            if (recalled) null else it.text("body_text"),
            if (recalled) null else Attachment.decode(it.text("image_data")), recalled, it.id(),
        )
    })
}

private const val TICKETS = "/api/tickets"

internal class TicketRepository(
    private val account: AccountClient, clock: TimeSource, private val now: () -> Instant,
) {
    // Retain the selection across rotation, never in the serialized back stack.
    var selectedId: Long? = null
    private val portal = RequestCache<Portal>(60.seconds, clock)
    private val list = RequestCache<Page<Ticket>>(Duration.ZERO, clock)
    private val detail = RequestCache<ThreadDetail>(Duration.ZERO, clock)
    private val submit = RequestCache<ThreadDetail>(Duration.ZERO, clock)

    suspend fun portal() = portal.get {
        account.get("/api/ticket-portal/status") {
            val data = it.asObject()
            Portal(requireNotNull(data.flag("closed")), data.text("notice"))
        }
    }

    suspend fun list(page: Int) = list.get {
        account.get("$TICKETS?page=$page&page_size=100") { it.page(page, 100) { ticket() } }
    }

    suspend fun detail(id: Long) = detail.get { account.get("$TICKETS/$id") { thread(it, id) } }

    fun workingHours() = now().atOffset(KrillTime.offset).hour >= 8

    suspend fun create(subject: String, body: String, image: Attachment?): KrillResult<ThreadDetail> {
        if (subject.isBlank()) return invalid
        return send(null, subject.trim(), body, image)
    }

    suspend fun reply(ticket: Ticket, body: String, image: Attachment?): KrillResult<ThreadDetail> {
        if (!ticket.canReply) return invalid
        return send(ticket.id, null, body, image)
    }

    private suspend fun send(id: Long?, subject: String?, body: String, image: Attachment?): KrillResult<ThreadDetail> {
        if (body.isBlank() && image == null) return invalid
        if (!workingHours() || (portal() as? KrillResult.Success)?.value?.closed != false) return website
        return submit.get {
            val path = if (id == null) TICKETS else "$TICKETS/$id/messages"
            val dataUrl = withContext(Dispatchers.Default) { image?.dataUrl() }
            account.postOnce(path, buildJsonObject {
                if (subject != null) put("subject", subject)
                put("body_text", body.trim().ifEmpty { null })
                put("image_data", dataUrl)
                put("image_name", image?.name)
            }) { thread(it, id) }
        }
    }
}
