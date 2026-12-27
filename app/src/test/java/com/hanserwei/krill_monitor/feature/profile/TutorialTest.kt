package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.overview.signedIn
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TutorialTest {
    @Test
    fun allFifteenClientsGenerateOnlyCompatibleEndpointsAndEscapedModelNames() {
        val supported = Channel.entries.flatMap { it.clients }.toSet()
        assertEquals(15, supported.size)
        assertEquals(Client.entries.toSet(), supported)
        for (channel in Channel.entries) for (client in channel.clients) for (line in channel.lines) {
            val sample = snippet(channel, "test/model-fast", client, line)
            assertTrue(line.origin in sample.text)
            assertTrue("test/model-fast" in sample.text)
            if (client in setOf(Client.Claude, Client.Code, Client.Claw)) {
                assertTrue(Json.parseToJsonElement(sample.text) is kotlinx.serialization.json.JsonObject)
            }
        }
        val fastest = RelayLine.Domestic
        assertEquals(fastest, Channel.OpenAI.recommended(fastest))
        assertEquals(RelayLine.Overseas, Channel.Domestic.recommended(fastest))
        assertEquals(RelayLine.Cdn, Channel.Domestic.recommended(RelayLine.Cdn))
        assertTrue("${fastest.origin}/codex/v1" in snippet(Channel.OpenAI, "model", Client.Codex, fastest).text)
        assertTrue("${RelayLine.Cdn.origin}/coding/v1/messages" in snippet(Channel.Domestic, "model", Client.Kiss, RelayLine.Cdn).text)
        assertFalse("/v1" in snippet(Channel.Max, "model", Client.Claude, fastest).text)
        assertThrows(IllegalArgumentException::class.java) { snippet(Channel.Max, "model", Client.Cursor, fastest) }
        assertThrows(IllegalArgumentException::class.java) { snippet(Channel.OpenAI, "\"\nBAD", Client.Claude, fastest) }
    }

    @Test
    fun accountCatalogJoinsByProviderIdAndDoesNotReadAnyKey() = runTest {
        TestServices { r ->
            respond(envelope(when (val path = r.url.encodedPath) {
                "/api/my/channels" -> """[{"id":3,"name":"Openai 官渠"},{"id":8,"name":"阿里云直连"}]"""
                "/api/my/model-routes" -> """[
                    {"provider_id":8,"model_name":"test/a"},
                    {"provider_id":3,"model_name":"gpt-6.3-astra"},
                    {"provider_id":3,"model_name":"gpt-image-2"},
                    {"provider_id":3,"model_name":"codex-auto-review-v1"},
                    {"provider_id":8,"model_name":"test/a"},
                    {"provider_id":10,"model_name":"hidden"}
                ]"""
                else -> error(path)
            }))
        }.use {
            val catalog = it.signedIn().profile.tutorial.models().success()
            assertEquals(mapOf(Channel.OpenAI to listOf("gpt-6.3-astra"), Channel.Domestic to listOf("test/a")), catalog)
        }
    }
}
