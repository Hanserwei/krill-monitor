package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.text
import com.hanserwei.krill_monitor.feature.keys.channels
import com.hanserwei.krill_monitor.feature.status.ModelGroup
import com.hanserwei.krill_monitor.feature.status.ModelType
import com.hanserwei.krill_monitor.feature.status.PricedModel
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonArray

internal enum class Client(val title: String) {
    Claude("Claude Code"), Codex("Codex"), Cursor("Cursor"), Cherry("Cherry Studio"),
    Code("OpenCode"), Claw("OpenClaw"), Hermes("Hermes"), Dsh("dsh"), Grok("Grok Build"),
    Trae("TRAE SOLO"), Buddy("WorkBuddy"), ZCode("ZCode"), Frog("Read Frog"),
    Kiss("Kiss Translator"), Immersive("沉浸式翻译")
}

internal enum class Channel(val title: String, vararg val providers: String) {
    OpenAI("OpenAI 官渠", "Openai 官渠"),
    Max("Max 官渠高可用", "Anthropic 官key"),
    Claude("Max 官渠"),
    Kiro("Kiro 渠道"),
    Grok("Grok 官渠", "Grok", "xAI 官渠", "xAI"),
    Domestic("精选模型官渠", "阿里云直连", "国产模型官渠"),
    Gemini("Gemini 官渠");

    val lines get() = RelayLine.entries.filterNot { this == Domestic && it == RelayLine.Domestic }
    fun recommended(fastest: RelayLine?) = fastest?.takeIf { it in lines } ?: RelayLine.Overseas
    val clients get() = Client.entries.filter {
        when {
            this == Claude -> it == Client.Claude
            it == Client.Grok -> this == Grok
            it in listOf(Client.Frog, Client.Kiss, Client.Immersive) -> this == Domestic || this == Gemini
            it == Client.Cursor -> this != Max && this != Kiro
            else -> true
        }
    }
}

private val modelName = Regex("[A-Za-z0-9][A-Za-z0-9./_:+-]{0,191}")
private val mediaModel = Regex("(?i)^(?:cn-)?(?:gpt-image|gpt-sound|grok-imagine|qwen-image|wan2.7-image|(?:hw/)?doubao-seedance|sora|veo|kling)|-image-preview")

internal typealias Catalog = Map<Channel, List<String>>

private fun catalog(rows: List<Pair<Channel, String>>): Catalog = rows
    .filter { (_, name) -> modelName.matches(name) && !name.startsWith("codex-auto-review") && !mediaModel.containsMatchIn(name) }
    .groupBy({ it.first }, { it.second })
    .mapValues { it.value.distinct() }.toSortedMap()

internal fun publicCatalog(prices: List<PricedModel>): Catalog = catalog(prices.mapNotNull {
    if (it.type != ModelType.Text) return@mapNotNull null
    val channel = when (it.group) {
        ModelGroup.OpenAI -> Channel.OpenAI
        ModelGroup.Max -> Channel.Max
        ModelGroup.Grok -> Channel.Grok
        ModelGroup.Selected -> Channel.Domestic
        else -> return@mapNotNull null
    }
    channel to it.name
})

internal class TutorialRepository(private val account: AccountClient, clock: TimeSource) {
    private val options = RequestCache<Catalog>(Duration.ZERO, clock)

    suspend fun models() = options.get {
        val channels = account.get("/api/my/channels", decode = ::channels)
        if (channels is KrillResult.Failure) return@get channels
        val byId = (channels as KrillResult.Success).value.associate { provider ->
            provider.id to Channel.entries.find { it.title == provider.name || provider.name in it.providers }
        }
        account.get("/api/my/model-routes") { data ->
            require(data is JsonArray)
            catalog(data.mapNotNull {
                val row = it.asObject()
                val channel = byId[row.id("provider_id")] ?: return@mapNotNull null
                channel to (row.text("model_name") ?: return@mapNotNull null)
            })
        }
    }
}

internal class Snippet(val target: String, val text: String)

internal fun snippet(channel: Channel, model: String, client: Client, line: RelayLine): Snippet {
    require(modelName.matches(model) && client in channel.clients && line in channel.lines)
    val root = line.origin + when (channel) {
        Channel.Domestic -> "/coding"
        Channel.OpenAI -> "/codex"
        else -> ""
    }
    val api = "$root/v1"
    val anthropic = channel != Channel.OpenAI && channel != Channel.Grok
    val url = if (anthropic) root else api
    val apiMode = when (channel) {
        Channel.OpenAI -> "openai-responses"
        Channel.Grok -> "openai-completions"
        else -> "anthropic-messages"
    }
    val key = "YOUR_KRILL_API_KEY"
    fun fields(location: String, endpoint: String, type: String) =
        Snippet(location, "PROVIDER=$type\nBASE_URL=$endpoint\nMODEL=$model\nAPI_KEY=$key")
    return when (client) {
        Client.Claude -> Snippet("~/.claude/settings.json", """
            {
              "env": {
                "ANTHROPIC_BASE_URL": "$root",
                "ANTHROPIC_AUTH_TOKEN": "$key",
                "ANTHROPIC_MODEL": "$model"
              }
            }""".trimIndent())
        Client.Codex -> Snippet("~/.codex/config.toml · OPENAI_API_KEY", """
            model = "$model"
            model_provider = "krill"

            [model_providers.krill]
            name = "Krill"
            base_url = "$api"
            wire_api = "responses"
            requires_openai_auth = true""".trimIndent())
        Client.Code -> {
            val provider = if (anthropic) "anthropic" else if (channel == Channel.OpenAI) "openai" else "openai-compatible"
            Snippet("~/.config/opencode/opencode.json", """
                {
                  "model": "krill/$model",
                  "providers": {
                    "krill": {
                      "name": "Krill",
                      "package": "@opencode/ai/providers/$provider",
                      "settings": {"baseURL": "$api", "apiKey": "$key"},
                      "models": {"$model": {"name": "$model"}}
                    }
                  }
                }""".trimIndent())
        }
        Client.Claw -> Snippet("~/.openclaw/openclaw.json", """
            {
              "models": {"providers": {
                "krill": {
                  "baseUrl": "$url",
                  "apiKey": "$key",
                  "api": "$apiMode",
                  "models": [{"id":"$model","name":"$model"}]
                }
              }}
            }""".trimIndent())
        Client.Hermes -> {
            val transport = when (channel) {
                Channel.OpenAI -> "\n    transport: codex_responses"
                Channel.Grok -> ""
                else -> "\n    transport: anthropic_messages"
            }
            Snippet("~/.hermes/config.yaml", """
                model:
                  provider: custom:krill
                  default: "$model"
                providers:
                  krill:
                    base_url: "$url"
                    api_key: "$key" """.trimIndent().trimEnd() + transport)
        }
        Client.Dsh -> Snippet("~/.dsh/profiles/web/cordis.patch.yml", """
            - id: llm-pi-ai
              config:
                providers:
                  krill:
                    displayName: Krill
                    apiKeyEnv: KRILL_API_KEY
                    api: openai-responses
                    baseURL: $api
                    models:
                      - id: "$model"
                        name: "$model" """.trimIndent().trimEnd())
        Client.Grok -> Snippet("~/.grok/config.toml", """
            [model."grok-build"]
            model = "$model"
            base_url = "$api"
            name = "krill"
            api_key = "$key"
            api_backend = "responses"

            [models]
            default = "grok-build" """.trimIndent().trimEnd())
        Client.Cursor -> fields("Cursor Settings → Models → Override OpenAI Base URL", api, "OpenAI")
        Client.Cherry -> fields("Cherry Studio → 模型服务", url, if (anthropic) "Anthropic" else "OpenAI")
        Client.Trae, Client.ZCode -> if (channel == Channel.Max || channel == Channel.Kiro) {
            fields("${client.title} → 自定义模型", root, "Anthropic")
        } else fields("${client.title} → 自定义模型", api, "OpenAI")
        Client.Buddy -> fields("WorkBuddy → 自定义模型", "$api/chat/completions", "OpenAI")
        Client.Frog -> fields("Read Frog → 添加服务商", api, "OpenAI")
        Client.Kiss, Client.Immersive -> fields("${client.title} → Claude", "$api/messages", "Anthropic")
    }
}
