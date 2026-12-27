package com.hanserwei.krill_monitor.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal val Context.appearanceStore by preferencesDataStore(name = "appearance")

class AppearancePreferences(private val store: DataStore<Preferences>) {
    private val themeMode = stringPreferencesKey("theme_mode")
    private val dynamicColor = booleanPreferencesKey("dynamic_color")

    val appearance: Flow<Appearance> = store.data.map { preferences ->
        Appearance(
            mode = ThemeMode.entries.find { it.name == preferences[themeMode] } ?: ThemeMode.System,
            dynamicColor = preferences[dynamicColor] ?: true,
        )
    }

    suspend fun setMode(mode: ThemeMode) {
        store.edit { it[themeMode] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        store.edit { it[dynamicColor] = enabled }
    }
}
