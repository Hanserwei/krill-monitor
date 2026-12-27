package com.hanserwei.krill_monitor

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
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
import com.hanserwei.krill_monitor.navigation.KrillApp

class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel> {
        viewModelFactory {
            initializer { AccountViewModel(application.noBackupFilesDir, SitePreferences(application.siteStore)) }
        }
    }
    private val vault by lazy { createVault(account.sessions) }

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
            val restoring by account.restoring.collectAsStateWithLifecycle()
            val signedIn by account.signedIn.collectAsStateWithLifecycle()
            val appearance = settings
            val systemDark = isSystemInDarkTheme()
            val dark = appearance?.isDark(systemDark) ?: systemDark
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            KrillTheme(dark, appearance?.dynamicColor ?: true) {
                if (appearance == null || restoring) {
                    LoadingState()
                } else {
                    val snackbar = remember { SnackbarHostState() }
                    LaunchedEffect(model) {
                        model.errors.collect { snackbar.showSnackbar(getString(R.string.appearance_error)) }
                    }
                    LaunchedEffect(account) {
                        account.notices.collect { snackbar.showSnackbar(getString(it)) }
                    }
                    KrillApp(
                        session = signedIn?.user ?: SessionState.Guest,
                        onSignOut = account::signOut,
                        auth = account.auth,
                        publicClient = account.publicClient,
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
