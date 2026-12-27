package com.hanserwei.krill_monitor.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hanserwei.krill_monitor.core.network.RelayLine
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

// Separate from the backed-up appearance file. Never store emails or account credentials here.
internal val Context.siteStore by preferencesDataStore(name = "site")

internal class SitePreferences(private val store: DataStore<Preferences>) {
    private val lastRead = stringPreferencesKey("announcement_read_at")
    private val installation = stringPreferencesKey("gift_device_id")

    private val fastest = stringPreferencesKey("fastest_relay_key")

    // Batch 7 can read this directly. Only known built-in routes may become a BASE_URL.
    val fastestLine = store.data.map { values ->
        RelayLine.entries.find { it.routeKey == values[fastest] }
    }.catch {
        if (it is IOException) emit(null) else throw it
    }

    suspend fun saveFastestLine(line: RelayLine) {
        store.edit { it[fastest] = line.routeKey }
    }

    private fun Preferences.readAt() = this[lastRead]?.let { runCatching { Instant.parse(it) }.getOrNull() }

    val readAt = store.data.map { it.readAt() }.catch {
        if (it is IOException) emit(null) else throw it
    }

    suspend fun markRead(latest: Instant) {
        store.edit { values ->
            val previous = values.readAt()
            if (previous == null || latest > previous) values[lastRead] = latest.toString()
        }
    }

    suspend fun deviceId(): String? = try {
        store.edit {
            if (it[installation] == null) it[installation] = UUID.randomUUID().toString()
        }[installation]
    } catch (_: IOException) {
        null
    }
}
