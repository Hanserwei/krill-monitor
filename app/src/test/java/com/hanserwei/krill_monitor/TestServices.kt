package com.hanserwei.krill_monitor

import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.security.EncryptedSessionFile
import com.hanserwei.krill_monitor.core.security.SessionStore
import com.hanserwei.krill_monitor.feature.auth.AuthRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import kotlin.time.TestTimeSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal const val ADDRESS = "sample@example.test"
internal const val JWT = "test.verified.session"
internal const val ME = """{"id":37,"email":"sample@example.test"}"""
internal const val LOGIN = """{"token":"test.verified.session","user":{"id":999}}"""
internal const val ALLOWED = """{"turnstile_enforced":false}"""
internal const val LOCKED_MESSAGE = "account temporarily locked due to too many failed attempts"

internal fun envelope(data: String) = """{"success":true,"code":0,"data":$data}"""

internal suspend fun HttpRequestData.json(): JsonObject =
    Json.parseToJsonElement(body.toByteArray().decodeToString()) as JsonObject

internal class TestServices(
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
) : AutoCloseable {
    val dir: File = Files.createTempDirectory("krill-test").toFile()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    val persistence = EncryptedSessionFile({ dir }, key = { key })
    val sessions = SessionStore(persistence)
    val clock = TestTimeSource()
    val engine = MockEngine(handler)
    val http = HttpClient(engine) { followRedirects = false }
    val account = AccountClient(http, sessions)
    val auth = AuthRepository(http, sessions, account, clock)

    override fun close() {
        http.close()
        engine.close()
        dir.deleteRecursively()
    }
}
