package com.hanserwei.krill_monitor

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.core.designsystem.KrillTheme
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.settings.AppearancePreferences
import com.hanserwei.krill_monitor.core.settings.appearanceStore
import com.hanserwei.krill_monitor.core.ui.LoadingState
import com.hanserwei.krill_monitor.navigation.KrillApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val model = viewModel { AppearanceViewModel(AppearancePreferences(applicationContext.appearanceStore)) }
            val settings by model.appearance.collectAsStateWithLifecycle()
            val appearance = settings
            val systemDark = isSystemInDarkTheme()
            val dark = appearance?.isDark(systemDark) ?: systemDark
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            KrillTheme(dark, appearance?.dynamicColor ?: true) {
                if (appearance == null) {
                    LoadingState()
                } else {
                    val snackbar = remember { SnackbarHostState() }
                    LaunchedEffect(model) {
                        model.errors.collect { snackbar.showSnackbar(getString(R.string.appearance_error)) }
                    }
                    var preview by rememberSaveable { mutableStateOf(false) }
                    KrillApp(
                        session = if (BuildConfig.DEBUG && preview) {
                            SessionState.SignedIn(stringResource(R.string.preview_account))
                        } else SessionState.Guest,
                        onSignOut = { preview = false },
                        onPreview = if (BuildConfig.DEBUG) ({ preview = true }) else null,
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
