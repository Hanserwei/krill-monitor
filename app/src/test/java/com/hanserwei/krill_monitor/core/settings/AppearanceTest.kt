package com.hanserwei.krill_monitor.core.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppearanceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun dataStoreDefaultsAndChangesAreSharedBetweenReaders() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            temp.root.resolve("appearance.preferences_pb")
        }
        val writer = AppearancePreferences(store)
        assertEquals(Appearance(ThemeMode.System, true), writer.appearance.first())
        writer.setDynamicColor(false)
        writer.setMode(ThemeMode.Dark)
        assertEquals(Appearance(ThemeMode.Dark, false), AppearancePreferences(store).appearance.first())
        writer.setMode(ThemeMode.Light)
        assertEquals(Appearance(ThemeMode.Light, false), writer.appearance.first())
    }

    @Test
    fun explicitModeOverridesSystemTheme() {
        for (dark in listOf(false, true)) {
            assertEquals(dark, Appearance().isDark(dark))
            assertEquals(true, Appearance(ThemeMode.Dark).isDark(dark))
            assertEquals(false, Appearance(ThemeMode.Light).isDark(dark))
        }
    }
}
