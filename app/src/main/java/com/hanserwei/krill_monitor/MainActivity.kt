package com.hanserwei.krill_monitor

import android.graphics.Color
import android.os.Bundle
import android.view.KeyboardShortcutGroup
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hanserwei.krill_monitor.core.designsystem.KrillTheme
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.security.createVault
import com.hanserwei.krill_monitor.core.settings.AppearancePreferences
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import com.hanserwei.krill_monitor.core.settings.appearanceStore
import com.hanserwei.krill_monitor.core.settings.siteStore
import com.hanserwei.krill_monitor.core.ui.LoadingState
import com.hanserwei.krill_monitor.feature.keys.KeysUiState
import com.hanserwei.krill_monitor.navigation.KrillApp
import com.hanserwei.krill_monitor.navigation.Route
import com.hanserwei.krill_monitor.navigation.keyboardShortcuts
import com.hanserwei.krill_monitor.navigation.rememberNavigationState
import com.hanserwei.krill_monitor.navigation.rememberPane
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel> {
        val app = application
        viewModelFactory {
            initializer { AccountViewModel({ app.noBackupFilesDir }, SitePreferences(app.siteStore)) }
        }
    }
    private val vault by lazy { createVault(account.sessions) }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data.add(keyboardShortcuts())
    }

    override fun onStart() {
        super.onStart()
        vault.start()
    }

    override fun onStop() {
        vault.stop()
        super.onStop()
    }

    override fun onDestroy() {
        vault.close()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val model = viewModel { AppearanceViewModel(AppearancePreferences(applicationContext.appearanceStore)) }
            val settings by model.appearance.collectAsStateWithLifecycle()
            val accountState by account.state.collectAsStateWithLifecycle()
            val (restoring, signedIn) = accountState
            val keys = viewModel { KeysUiState() }
            val navigation = rememberNavigationState(accountState, keys)
            val appearance = settings
            val systemDark = isSystemInDarkTheme()
            val dark = appearance?.isDark(systemDark) ?: systemDark
            val pane = rememberPane()
            val hasBottomBar = appearance != null && !restoring && navigation.current is Route.Home &&
                !pane.rail
            SideEffect(dark, hasBottomBar) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                window.isNavigationBarContrastEnforced = !hasBottomBar
            }
            KrillTheme(dark, appearance?.dynamicColor ?: true) {
                if (appearance == null || restoring) {
                    LoadingState()
                } else {
                    val snackbar = remember { SnackbarHostState() }
                    LaunchedEffect(model, account, snackbar) {
                        launch { model.errors.collect { snackbar.showSnackbar(getString(R.string.appearance_error)) } }
                        launch { account.notices.collect { snackbar.showSnackbar(getString(it)) } }
                    }
                    KrillApp(
                        navigator = navigation,
                        pane = pane,
                        keys = keys,
                        session = signedIn?.user ?: SessionState.Guest,
                        onSignOut = account::signOut,
                        auth = account.auth,
                        status = account.status,
                        announcements = account.announcements,
                        overview = signedIn?.overview,
                        vault = vault,
                        appearance = appearance,
                        onModeChange = model::setMode,
                        onDynamicColorChange = model::setDynamicColor,
                        snackbar = snackbar,
                    )
                }
            }
        }
    }
}
