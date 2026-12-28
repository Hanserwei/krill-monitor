package com.hanserwei.krill_monitor

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.hanserwei.krill_monitor.core.designsystem.KrillTheme
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.feature.analytics.AnalyticsScreen
import com.hanserwei.krill_monitor.feature.overview.GuestOverview
import com.hanserwei.krill_monitor.feature.profile.ProfileScreen

@Preview(name = "Phone", device = Devices.PHONE)
@Preview(name = "Foldable", device = Devices.FOLDABLE)
@Preview(name = "Tablet", device = Devices.TABLET)
@Preview(name = "Desktop", device = Devices.DESKTOP)
@Preview(name = "Narrow", widthDp = 320, heightDp = 640, fontScale = 1.5f)
annotation class FormFactorPreviews

@PreviewTest
@FormFactorPreviews
@Composable
fun OverviewPreview() {
    KrillTheme(dynamicColor = false) {
        Surface { GuestOverview({}, {}, {}, {}, {}) }
    }
}

@PreviewTest
@FormFactorPreviews
@Composable
fun ProfilePreview() {
    KrillTheme(dynamicColor = false) {
        Surface { ProfileScreen(SessionState.Guest, null, {}, {}, {}, {}, {}, {}) }
    }
}

@PreviewTest
@FormFactorPreviews
@Composable
fun AnalyticsPreview() {
    KrillTheme(dynamicColor = false) {
        Surface { AnalyticsScreen(null, {}, {}) }
    }
}
