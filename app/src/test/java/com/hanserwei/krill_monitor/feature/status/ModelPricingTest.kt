package com.hanserwei.krill_monitor.feature.status

import com.hanserwei.krill_monitor.core.model.multiplierLabel
import com.hanserwei.krill_monitor.core.network.RelayLine
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPricingTest {
    private fun parse(data: String) = modelPricing(Json.parseToJsonElement(data))

    @Test
    fun tokenPricesIncludeExplicitZeroSplitWritesContextAndValidOvernightRules() {
        val model = parse(
            """[{
                "model_name":"claude-demo","model_type":"text","provider":"Claude","billing_mode":"token",
                "context_window":1000000,"max_output_tokens":"128000","modalities":"text,image",
                "input_token_price":"10.00","output_token_price":50,"cache_creation_token_price":"0",
                "cache_creation_5m_token_price":"12.50","cache_creation_1h_token_price":20,
                "cache_read_input_token_price":0.25,"route_multipliers":{"直连":"0.90","cdn":0.95},
                "high_context_rule":{"enabled":true,"input_tokens_threshold":100000,"input_token_price":32},
                "time_window_rules":[
                    {"enabled":true,"label":"谷时优惠","start_minute":1080,"end_minute":540,
                     "input_token_price":"1.0","output_token_price":"4","cache_read_input_token_price":"0.02"},
                    {"enabled":true,"start_minute":720,"end_minute":840},
                    {"enabled":false,"start_minute":120,"end_minute":240},
                    {"enabled":true,"start_minute":1440,"end_minute":60}
                ]
            }]""",
        ).single()
        assertEquals(1_000_000L, model.context)
        assertEquals(128_000L, model.maxOutput)
        val prices = requireNotNull(model.tokens)
        assertEquals("$10", prices.input.priceLabel())
        assertEquals("$50", prices.output.priceLabel())
        assertEquals("$0", prices.write.priceLabel())
        assertEquals("$12.5", prices.write5m.priceLabel())
        assertEquals("$20", prices.write1h.priceLabel())
        assertEquals("$0.25", prices.read.priceLabel())
        assertEquals(100_000L, model.longContext?.threshold)
        assertEquals("$32", model.longContext?.prices?.input.priceLabel())
        assertEquals(2, model.windows.size)
        val night = model.windows.first()
        assertEquals("谷时优惠", night.label)
        assertEquals(1080, night.start)
        assertEquals(540, night.end)
        assertEquals("$0.02", night.prices.read.priceLabel())
        assertEquals("$4", night.prices.output.priceLabel())
        val filter = ModelFilter()
        assertEquals("×0.90", model.rate.factor(filter).multiplierLabel())
        assertEquals("×1.00", model.rate.factor(filter.copy(line = RelayLine.Domestic)).multiplierLabel())
        assertEquals("×0.95", model.rate.factor(filter.copy(line = RelayLine.Cdn)).multiplierLabel())
        assertEquals("$45", model.rate.price(filter.copy(group = ModelGroup.Max)).priceLabel())
        assertEquals("$93.735", model.rate.price(filter.copy(trial = Trial.Higher)).priceLabel())
        assertEquals(listOf("×0.50", "×1.00", "×2.083"), Trial.entries.map { it.factor.multiplierLabel() })
    }

    @Test
    fun modeOverridesImageCategoryAndMissingOrUnknownPricesAreNotFree() {
        val rows = parse(
            """[
                {"model_name":"gpt-image","model_type":"image","billing_mode":"request","request_price_usd":"0.040000"},
                {"model_name":"gpt-image-4k","model_type":"image","billing_mode":"request","request_price_usd":0.06},
                {"model_name":"gpt-sound","model_type":"image","modalities":"audio","billing_mode":"duration",
                 "request_price_usd":0.02,"context_window":0,"max_output_tokens":0},
                {"model_name":"flare","model_type":"image","billing_mode":"token","cache_creation_token_price":"8",
                 "cache_creation_1h_token_price":null,"input_token_price":"-1","output_token_price":30},
                {"model_name":"empty","billing_mode":"request"},
                {"model_name":"new","billing_mode":"other","request_price_usd":"0.0"},
                {"model_name":"disabled","enabled":false}
            ]""",
        )
        assertEquals(6, rows.size)
        assertEquals(Billing.Request, rows[0].rate.mode)
        assertEquals("$0.04", rows[0].rate.price(ModelFilter()).priceLabel())
        assertEquals("$0.06", rows[1].rate.unitPrice.priceLabel())
        assertEquals(Billing.Duration, rows[2].rate.mode)
        assertEquals("$0.02", rows[2].rate.unitPrice.priceLabel())
        assertNull(rows[2].context)
        assertNull(rows[2].maxOutput)
        assertNull(rows[2].tokens)
        assertEquals("$8", rows[3].tokens?.write.priceLabel())
        assertNull(rows[3].tokens?.input)
        assertEquals("—", rows[4].rate.unitPrice.priceLabel())
        assertEquals(Billing.Unknown, rows[5].rate.mode)
        assertNull(rows[5].rate.unitPrice)
    }

    @Test
    fun videoTiersAreFoldedByFullBaseAndSortedSeparatelyForReferenceInputs() {
        val rows = parse(
            """[
                {"model_name":"hw/m-1080p-video","model_type":"video","billing_mode":"token","output_token_price":31},
                {"model_name":"hw/m-4k","model_type":"video","billing_mode":"token","output_token_price":26},
                {"model_name":"hw/m-720p","model_type":"video","billing_mode":"token","output_token_price":"46"},
                {"model_name":"hw/m-480p","model_type":"video","billing_mode":"token","output_token_price":46},
                {"model_name":"hw/m-1080p","model_type":"video","billing_mode":"token","output_token_price":51,
                 "request_price_usd":0,"route_multipliers":{"均衡":"0.20"}},
                {"model_name":"hw/m","model_type":"video","provider":"Doubao","billing_mode":"token"},
                {"model_name":"hw/m-480p-video","model_type":"video","billing_mode":"duration","request_price_usd":0.03},
                {"model_name":"hw/m-4k-video","model_type":"video","billing_mode":"request","request_price_usd":1.2},
                {"model_name":"m-720p","model_type":"video","billing_mode":"token","output_token_price":78}
            ]""",
        )
        assertEquals(listOf("hw/m", "m-720p"), rows.map { it.name })
        val tiers = rows.first().video
        val normal = tiers.filterNot { it.reference }
        val reference = tiers.filter { it.reference }
        assertEquals(listOf("480p", "720p", "1080p", "4k"), normal.map { it.resolution })
        assertEquals(listOf("480p", "1080p", "4k"), reference.map { it.resolution })
        val filter = ModelFilter(line = RelayLine.Domestic, trial = Trial.Half)
        assertEquals("$5.1", normal[2].rate.price(filter).priceLabel())
        assertEquals("$15.5", reference[1].rate.price(filter).priceLabel())
        assertEquals("$0.03", reference[0].rate.unitPrice.priceLabel())
        assertEquals("$1.2", reference[2].rate.unitPrice.priceLabel())
    }

    @Test
    fun combinedFiltersCountProvidersBeforeSelectingOneAndDoNotInferRouteAvailability() {
        val rows = parse(
            """[
                {"model_name":"glm-alpha","provider":"GLM","model_type":"text"},
                {"model_name":"kimi-alpha","provider":"Kimi","model_type":"text"},
                {"model_name":"deepseek-beta","provider":"DeepSeek","model_type":"text"},
                {"model_name":"glm-alpha-fast","provider":"GLM","model_type":"text"},
                {"model_name":"gpt-alpha-ultrafast","provider":"OpenAI","model_type":"text"},
                {"model_name":"grok-alpha","provider":"Grok","model_type":"image"},
                {"model_name":"doubao-fast-260128","provider":"Doubao","model_type":"video"},
                {"model_name":"claude-alpha","provider":"Claude","model_type":"text"}
            ]""",
        )
        val filter = ModelFilter(
            query = " ALPHA ", type = ModelType.Text, line = RelayLine.Cdn,
            provider = "Kimi", group = ModelGroup.Selected, trial = Trial.Higher,
        )
        assertEquals(filter, Json.decodeFromString<ModelFilter>(Json.encodeToString(filter)))
        val results = rows.filterModels(filter)
        assertEquals("kimi-alpha", results.models.single().name)
        assertEquals(mapOf("Kimi" to 1, "GLM" to 1), results.providers)
        assertTrue(rows.filterModels(filter.copy(group = ModelGroup.Grok)).models.isEmpty())
        assertEquals("glm-alpha-fast", rows.filterModels(ModelFilter(speed = Speed.Fast)).models.single().name)
        assertEquals("gpt-alpha-ultrafast", rows.filterModels(ModelFilter(speed = Speed.Ultrafast)).models.single().name)
        assertEquals("doubao-fast-260128", rows.filterModels(ModelFilter(type = ModelType.Video)).models.single().name)
        assertEquals("grok-alpha", rows.filterModels(ModelFilter(type = ModelType.Image)).models.single().name)
    }
}
