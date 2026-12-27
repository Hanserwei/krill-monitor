package com.hanserwei.krill_monitor.feature.status

import com.hanserwei.krill_monitor.core.network.LineResult
import com.hanserwei.krill_monitor.core.network.PublicClient
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.fastest
import com.hanserwei.krill_monitor.core.network.publicSnapshot
import com.hanserwei.krill_monitor.core.network.requestJson
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import io.ktor.client.HttpClient
import java.io.IOException
import kotlin.time.Duration.Companion.minutes

internal class StatusRepository(
    private val anonymous: HttpClient,
    private val site: SitePreferences,
) {
    val client = PublicClient(anonymous)
    val fastestLine = site.fastestLine
    private val catalog = RequestCache<List<PricedModel>>(5.minutes)

    fun clear() {
        client.clear()
        catalog.clear()
    }

    fun previousPrices() = catalog.lastSuccess()

    suspend fun prices(refresh: Boolean = false) = catalog.publicSnapshot(refresh) {
        anonymous.requestJson("/api/public/model-pricing", decode = ::modelPricing)
    }

    suspend fun testLines(onResult: (RelayLine, LineResult) -> Unit): LineRecommendation {
        val best = client.measureAll(onResult).fastest() ?: return LineRecommendation(null)
        return try {
            site.saveFastestLine(best)
            LineRecommendation(best)
        } catch (_: IOException) {
            LineRecommendation(best, saveFailed = true)
        }
    }
}

internal data class LineRecommendation(val line: RelayLine?, val saveFailed: Boolean = false)
