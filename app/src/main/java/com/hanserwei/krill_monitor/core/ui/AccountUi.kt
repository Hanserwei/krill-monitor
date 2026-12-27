package com.hanserwei.krill_monitor.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillTime
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.delay

@Composable
internal fun OnBeijingDay(load: suspend (LocalDate) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentLoad by rememberUpdatedState(load)
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val day = KrillTime.day(Instant.now())
                currentLoad(day)
                val midnight = KrillTime.startOfDay(day.plusDays(1))
                delay((midnight.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1L))
            }
        }
    }
}

@Composable
internal fun ReadIssue(label: String, error: KrillError?, cached: Boolean = false) {
    if (error == null || error == KrillError.Unauthorized) return
    val detail = when (error) {
        is KrillError.RateLimited -> R.string.read_limited
        KrillError.Offline -> R.string.read_offline
        KrillError.ResponseTooLarge -> R.string.read_large
        else -> R.string.read_unavailable
    }
    Text(
        label + stringResource(detail) + if (cached) stringResource(R.string.read_cached) else "",
        color = LocalKrillColors.current.warning,
        style = MaterialTheme.typography.bodySmall,
    )
}
