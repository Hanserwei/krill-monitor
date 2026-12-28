package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.ui.PageColumn

@Composable
internal fun GuestOverview(
    onLogin: () -> Unit,
    onAnalytics: () -> Unit,
    onKeys: () -> Unit,
    onStatus: () -> Unit,
    onPricing: () -> Unit,
) {
    PageColumn {
        WelcomeCard(onLogin)
        KrillSection(stringResource(R.string.account_features)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cards: @Composable (Modifier) -> Unit = { modifier ->
                    FeatureCard(
                        Icons.Rounded.Insights, stringResource(R.string.usage_title),
                        MaterialTheme.colorScheme.secondaryContainer, onAnalytics, modifier,
                    )
                    FeatureCard(
                        Icons.Rounded.Key, stringResource(R.string.keys_title),
                        MaterialTheme.colorScheme.tertiaryContainer, onKeys, modifier,
                    )
                }
                if (maxWidth < 300.dp * LocalDensity.current.fontScale) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { cards(Modifier.fillMaxWidth()) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { cards(Modifier.weight(1f)) }
            }
        }
        KrillSection(stringResource(R.string.public_services)) {
            KrillListItem(
                title = stringResource(R.string.status_title),
                icon = Icons.Rounded.MonitorHeart,
                onClick = onStatus,
                index = 0, count = 2,
            )
            KrillListItem(
                title = stringResource(R.string.pricing),
                icon = Icons.Rounded.Sell,
                onClick = onPricing,
                index = 1, count = 2,
            )
        }
    }
}

@Composable
private fun WelcomeCard(onLogin: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.extraLargeIncreased,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 192.dp).tide(MaterialTheme.colorScheme)
                .padding(start = 24.dp, top = 24.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.hello_guest), Modifier.fillMaxWidth(0.68f), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.guest_summary), Modifier.fillMaxWidth(0.68f), style = MaterialTheme.typography.bodyMedium)
            KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
        }
    }
}

private val swell = Path().apply {
    moveTo(82f, 200f)
    cubicTo(169f, 200f, 212f, 111f, 282f, 124f)
    cubicTo(315f, 131f, 339f, 101f, 360f, 96f)
    lineTo(360f, 200f)
    close()
}

private val current = Path().apply {
    moveTo(120f, 200f)
    cubicTo(229f, 184f, 242f, 136f, 308f, 144f)
    cubicTo(332f, 146f, 345f, 130f, 360f, 127f)
    lineTo(360f, 200f)
    close()
}

private val foreground = Path().apply {
    moveTo(172f, 200f)
    cubicTo(233f, 187f, 306f, 197f, 360f, 147f)
    lineTo(360f, 200f)
    close()
}

private val birds = Path().apply {
    fun bird(x: Float, y: Float) {
        moveTo(x - 8f, y - 3f)
        quadraticTo(x - 3f, y - 3f, x, y + 2f)
        quadraticTo(x + 2f, y - 3f, x + 7f, y - 5f)
    }
    bird(243f, 49f)
    bird(266f, 32f)
}

private fun Modifier.tide(colors: ColorScheme) = drawWithCache {
    val factor = minOf(size.width / 360f, size.height / 200f)
    val sun = Offset(298f, 84f)
    val ring = Stroke(width = 1.dp.toPx() / factor.coerceAtLeast(0.01f))
    val stroke = Stroke(1.7f, cap = StrokeCap.Round)
    onDrawBehind {
        translate(size.width - 360f * factor, size.height - 200f * factor) {
            scale(factor, factor, pivot = Offset.Zero) {
                drawCircle(colors.surface.copy(alpha = 0.32f), 39f, sun)
                drawCircle(Color(0xFFFF946E), 30f, sun)
                drawCircle(Color(0xFFFFD6B2), 20f, sun, style = ring)
                drawPath(swell, colors.primary.copy(alpha = 0.23f))
                drawPath(current, colors.primary.copy(alpha = 0.54f))
                drawPath(foreground, colors.primary)
                drawPath(birds, colors.onPrimaryContainer, style = stroke)
            }
        }
    }
}

@Composable
private fun FeatureCard(
    icon: ImageVector,
    title: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = color),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
    }
}
