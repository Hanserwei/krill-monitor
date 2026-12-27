package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.HttpStatement
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.util.AttributeKey
import io.ktor.utils.io.readBuffer
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink

internal const val SITE = "https://www.krill-code.com"
internal const val ACCOUNT_LIMIT = 2 * 1024 * 1024
internal const val STATUS_LIMIT = 8 * 1024 * 1024

/** Separate pools. No redirects, CookieHandler, disk cache, authenticators or body logging. */
internal fun createKrillClient(anonymous: Boolean): HttpClient = HttpClient(OkHttp) {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 15_000
        socketTimeoutMillis = 15_000
    }
    engine { config { configureTransport(anonymous) } }
}

internal fun OkHttpClient.Builder.configureTransport(anonymous: Boolean) {
    cookieJar(CookieJar.NO_COOKIES)
    followRedirects(false)
    followSslRedirects(false)
    retryOnConnectionFailure(false)
    addInterceptor { chain ->
        val request = chain.request()
        val builder = request.newBuilder().removeHeader(HttpHeaders.Cookie)
        if (anonymous) {
            builder.removeHeader(HttpHeaders.Authorization)
        } else {
            val url = request.url
            if (!url.isHttps || url.host != "www.krill-code.com" || url.port != 443) {
                throw IOException("Unexpected account origin")
            }
            // Even with connection retries off, 503 + Retry-After: 0 can replay a POST.
            request.body?.let { builder.method(request.method, OneShotBody(it)) }
        }
        chain.proceed(builder.build())
    }
}

internal class OneShotBody(private val delegate: RequestBody) : RequestBody() {
    private val used = AtomicBoolean()
    override fun isOneShot() = true
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun writeTo(sink: BufferedSink) {
        if (!used.compareAndSet(false, true)) throw IOException("Request already sent")
        delegate.writeTo(sink)
    }
}

private class JsonBody(val buffer: ByteArray) : OutgoingContent.ByteArrayContent() {
    override val contentType = ContentType.Application.Json
    private val consumed = AtomicBoolean()
    override val contentLength = buffer.size.toLong()
    override fun bytes(): ByteArray {
        if (!consumed.compareAndSet(false, true)) throw IOException("Request already consumed")
        return buffer
    }
    override fun toString() = "JSON"
}

private val policyInstalled = AttributeKey<Unit>("KrillPolicyInstalled")
private val policyKey = AttributeKey<RequestPolicy>("KrillRequest")
private class RequestPolicy(val url: String, val token: String?, val enterpriseId: Long?) {
    val sent = AtomicBoolean()
}

/** Enforce the same rules for injected clients, even with default headers or redirects enabled. */
internal suspend fun HttpClient.prepareKrillRequest(
    url: String,
    token: String? = null,
    enterpriseId: Long? = null,
    configure: HttpRequestBuilder.() -> Unit = {},
): HttpStatement {
    ensureRequestPolicy()
    return prepareRequest(url) {
        attributes.put(policyKey, RequestPolicy(url, token, enterpriseId))
        expectSuccess = false
        configure()
    }
}

private fun HttpClient.ensureRequestPolicy() = synchronized(attributes) {
    attributes.computeIfAbsent(policyInstalled) {
        SendingRequest.install(this) { request, _ ->
            val policy = request.attributes.getOrNull(policyKey) ?: return@install
            if (request.url.buildString() != policy.url || !policy.sent.compareAndSet(false, true)) {
                throw IOException("Unexpected request target or replay")
            }
            request.headers.remove(HttpHeaders.Cookie)
            request.headers.remove(HttpHeaders.Authorization)
            request.headers.remove("X-Enterprise-Id")
            if (policy.token != null) {
                request.header(HttpHeaders.Authorization, "Bearer ${policy.token}")
                if (policy.enterpriseId != null && policy.url.startsWith("$SITE/api/enterprise/members/")) {
                    request.header("X-Enterprise-Id", policy.enterpriseId.toString())
                }
            } else {
                request.headers.remove("X-API-Key")
                request.headers.remove("X-Device-Id")
                request.headers.remove("X-Turnstile-Token")
            }
        }
    }
}

/** Run the decoder inside the streaming scope. Never call get()/bodyAsText() on unbounded data. */
internal suspend fun <T> HttpClient.requestJson(
    path: String,
    limit: Int = ACCOUNT_LIMIT,
    token: String? = null,
    method: HttpMethod = HttpMethod.Get,
    body: JsonObject? = null,
    deviceId: String? = null,
    enterpriseId: Long? = null,
    onUnauthorized: suspend () -> Unit = {},
    decode: (JsonElement) -> T,
): KrillResult<T> = withContext(Dispatchers.IO) {
    require(path.startsWith("/api/"))
    val content = if (method == HttpMethod.Post || method == HttpMethod.Put) {
        JsonBody(body?.toString().orEmpty().encodeToByteArray())
    } else null
    try {
        prepareKrillRequest(SITE + path, token, enterpriseId) {
            this.method = method
            header(HttpHeaders.Accept, "application/json")
            if (deviceId != null) header("X-Device-Id", deviceId)
            if (content != null) setBody(content)
        }.execute { response ->
            when {
                response.status == HttpStatusCode.Unauthorized -> {
                    onUnauthorized()
                    KrillResult.Failure(KrillError.Unauthorized)
                }
                response.status == HttpStatusCode.TooManyRequests ->
                    KrillResult.Failure(response.rateLimit(limit))
                !response.status.isSuccess() -> KrillResult.Failure(KrillError.Http(response.status.value))
                response.status == HttpStatusCode.NoContent && method in listOf(HttpMethod.Delete, HttpMethod.Put) ->
                    KrillResult.Success(decode(JsonNull))
                else -> {
                    val text = response.boundedText(limit)
                        ?: return@execute KrillResult.Failure(KrillError.ResponseTooLarge)
                    val root = Json.parseToJsonElement(text) as? JsonObject
                    require(root != null && root["success"] == JsonPrimitive(true))
                    require(root["code"] == null || root["code"] == JsonPrimitive(0))
                    KrillResult.Success(decode(root["data"] ?: JsonNull))
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        KrillResult.Failure(KrillError.Offline)
    } catch (_: IllegalArgumentException) {
        KrillResult.Failure(KrillError.InvalidResponse)
    } finally {
        content?.buffer?.fill(0)
    }
}

private suspend fun HttpResponse.boundedText(limit: Int): String? {
    if ((contentLength() ?: 0) > limit) return null
    // Also cover chunked, incorrectly announced and transparently decompressed responses.
    val buffer = bodyAsChannel().readBuffer(limit + 1L)
    return if (buffer.size > limit) null else buffer.readString()
}

private const val LOCKED = "account temporarily locked due to too many failed attempts"

private fun String.httpDate(): Instant? = try {
    ZonedDateTime.parse(this, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
} catch (_: DateTimeParseException) {
    null
}

private fun HttpResponse.retryDelay(): Duration? {
    val value = headers.getAll(HttpHeaders.RetryAfter)?.singleOrNull()?.trim() ?: return null
    if (value.all { it in '0'..'9' }) return value.toLongOrNull()?.seconds?.takeIf { it.isFinite() }
    val until = value.httpDate() ?: return null
    // Both dates originate at the server so local device clock drift cannot shorten a cooldown.
    val start = headers[HttpHeaders.Date]?.httpDate() ?: Instant.now()
    return (until.toEpochMilli() - start.toEpochMilli()).milliseconds.takeIf { it.isPositive() }
}

private suspend fun HttpResponse.rateLimit(limit: Int): KrillError.RateLimited {
    val retry = retryDelay()
    val root = try {
        boundedText(limit)?.let { Json.parseToJsonElement(it) as? JsonObject }
    } catch (_: SerializationException) {
        null
    }
    val parts = listOfNotNull(root, root?.get("data") as? JsonObject, root?.get("error") as? JsonObject)
    val type = parts.firstNotNullOfOrNull { it.text("type") }
    val locked = (type == null || type == "rate_limit_error") &&
        parts.any { it.text("message")?.trim()?.equals(LOCKED, ignoreCase = true) == true }
    return KrillError.RateLimited(retry, locked)
}

internal fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
