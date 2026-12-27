package com.hanserwei.krill_monitor.feature.keys

import java.math.BigDecimal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun exampleKey(fields: String = "") =
    Json.parseToJsonElement("""{"id":9,"name":"CI","token_prefix":"TEST…"$fields}""").jsonObject.apiKey()

class KeySettingsTest {
    private val catalog = listOf(
        "国产模型官渠", "阿里云直连", "Max 官渠", "Kiro 渠道", "Max 官渠高可用", "Anthropic 官key",
        "国产模型", "Max 官渠 ", "Anthropic 官Key",
    ).mapIndexed { i, name -> KeyChannel(i + 1L, name, i in listOf(0, 2), null) }

    @Test
    fun allOrderedPairsOnlyBlockExactGroupNamesAndNeverAutoSwitch() {
        val settings = KeySettings(exampleKey(), catalog, emptySet())
        assertEquals(setOf(1L, 3L), settings.original)
        for (index in catalog.indices) {
            val first = catalog[index]
            val draft = KeyDraft(settings, setOf(300L, first.id))
            for (j in catalog.indices) {
                val second = catalog[j]
                val modified = draft.toggle(second)
                val conflict = (index in 0..1 && j in 0..1 || index in 2..5 && j in 2..5) && index != j
                when {
                    conflict -> {
                        assertSame(draft, modified)
                        assertEquals(first.name, settings.conflict(draft.selected, second))
                    }
                    index == j -> assertEquals(setOf(300L), modified.selected)
                    else -> assertEquals(setOf(300L, first.id, second.id), modified.selected)
                }
            }
        }
    }

    @Test
    fun readKeepsConflictsAndAbsentIdsAndWritingPreservesThemEvenWithAnEmptyCatalog() {
        val chosen = setOf(1L, 2L, 4L, 6L, 99L)
        val draft = KeyDraft(KeySettings(exampleKey(), catalog, chosen))
        assertEquals(chosen, draft.selected)
        assertTrue(draft.updates(false).isEmpty())
        assertSame(draft, draft.toggle(catalog[2]))
        assertEquals(chosen - 1L, draft.toggle(catalog[0]).selected)
        assertEquals(
            Json.parseToJsonElement("""{"provider_ids":[2,4,6,99]}"""),
            draft.toggle(catalog[0]).updates(false)["/api/tokens/9/channels"],
        )
        val unknown = KeyDraft(KeySettings(exampleKey(), emptyList(), chosen))
        assertEquals(chosen, unknown.settings.unknown)
        assertEquals(
            Json.parseToJsonElement("""{"provider_ids":[1,2,4,6,99]}"""),
            unknown.copy(selected = emptySet()).updates(true).values.single(),
        )
        val empty = KeyDraft(KeySettings(exampleKey(), catalog, emptySet())).copy(selected = emptySet())
        assertEquals(Json.parseToJsonElement("""{"provider_ids":[]}"""), empty.updates(false).values.single())
    }

    @Test
    fun ipAndCidrBoundariesDeduplicationAndLengthAreValidatedWithoutDns() {
        for (valid in listOf(
            "", "  ", "192.0.2.34", "0.0.0.0/0, 255.255.255.255/32", "::/0", "2001:db8::1/128",
            "1:2:3:4:5:6:7:8", " ::1 , 2001:DB8:3:4::/64, ::ffff:192.0.2.1 ", "::",
        )) assertNull(valid, validateIps(valid))
        for (invalid in listOf(
            "example.test", "1.2.3", "1.2.3.4:80", "1.2.3.256", "1.2.3.-1", "010.0.0.1", "1.2.3.4/33",
            "1.2.3.4/-1", "::1/129", "fe80::1%eth0", "::1/", "::1//32", "2001::a::b", "1:2:3:4:5:6:7:8:9",
            ":1:2:3:4:5:6:7:8", "1:2:3", ":::1", "12345::", "::GG", "::1,,::2", "0.0.0.0,", "10.0.0.0/8 , ",
            "::ffff:192.0.2.1:1", "::192.0.2.1:192.0.2.1", "192.0.2.1::", "::1,example.org", "::1/12/2",
        )) assertEquals(invalid, IpError.Invalid, validateIps(invalid))
        assertEquals("192.0.2.1, ::1", normalizeIps(" 192.0.2.1,::1,   192.0.2.1 "))
        assertEquals(IpError.Required, validateIps(" ", required = true))
        val entries = (1..20).joinToString { "192.0.2.$it" }
        assertEquals(IpError.TooLong, validateIps(entries))
        assertNull(validateIps(List(100) { "192.0.2.1" }.joinToString()))
    }

    @Test
    fun greyProtectionRequiresAddressesUnlessExplicitlyDisabledAndPreservesStoredAddresses() {
        val key = exampleKey(""","ip_whitelist_grey":true,"ip_whitelist":"::1" """)
        val draft = KeyDraft(KeySettings(key, catalog, emptySet()))
        assertEquals(IpError.Required, draft.copy(whitelist = " ").ipError)
        val allowAny = draft.copy(whitelist = "", disabled = true)
        assertTrue(allowAny.valid)
        assertEquals(
            Json.parseToJsonElement("""{"name":"CI","allow_balance_fallback":true,"ip_whitelist_disabled":true}"""),
            allowAny.updates(false).values.single(),
        )
        assertNull(draft.copy(whitelist = "     ", settings = KeySettings(exampleKey(), catalog, emptySet())).ipError)
    }

    @Test
    fun spendLimitsUseExactDecimalsAndOnlyChangedPersonalLimitsAreSent() {
        for (valid in listOf("", " ", "0.000001", "1000000", "1000000.0000", " .15 ", "1.000000001")) {
            assertTrue(valid, validLimit(valid))
        }
        for (bad in listOf("0", "0.000", "-1", "1000000.00000000001", "NaN", "Infinity", "0xF", "1e5", "2,000", "1.2.3")) {
            assertFalse(bad, validLimit(bad))
        }
        val draft = KeyDraft(KeySettings(exampleKey(""","daily_limit_usd":"10.00","monthly_limit_usd":200"""), catalog, emptySet()))
        assertTrue(draft.copy(daily = "10.0").updates(false).isEmpty())
        assertFalse(draft.copy(monthly = "-1").valid)
        assertEquals(
            Json.parseToJsonElement("""{"daily_limit_usd":null,"monthly_limit_usd":"100.50"}"""),
            draft.copy(daily = " ", monthly = " 100.50 ").updates(false)["/api/tokens/9/spend-limits"],
        )
        assertFalse(exampleKey(""","revoked_at":"2026-01-01" """).canLimit)
        val enterprise = KeySettings(exampleKey(""","enterprise_id":42"""), catalog, emptySet())
        assertTrue(KeyDraft(enterprise, daily = "10").updates(false).isEmpty())
        assertEquals("×0.50", catalog[0].copy(multiplier = BigDecimal("0.50000")).rate)
        assertEquals("×2.083", catalog[0].copy(multiplier = BigDecimal("2.083")).rate)
    }
}
