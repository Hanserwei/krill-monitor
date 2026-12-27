package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.ui.PageColumn

@Composable
fun OverviewScreen(
    session: SessionState,
    onLogin: () -> Unit,
    onAnalytics: () -> Unit,
    onKeys: () -> Unit,
    onStatus: () -> Unit,
    onPricing: () -> Unit,
) {
    PageColumn {
        WelcomeCard(session, onLogin)
        KrillSection(stringResource(R.string.account_features)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FeatureCard(
                    Icons.Rounded.Insights, stringResource(R.string.usage_title),
                    MaterialTheme.colorScheme.secondaryContainer, onAnalytics, Modifier.weight(1f),
                )
                FeatureCard(
                    Icons.Rounded.Key, stringResource(R.string.keys_title),
                    MaterialTheme.colorScheme.tertiaryContainer, onKeys, Modifier.weight(1f),
                )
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
                trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                index = 1, count = 2,
            )
        }
    }
}

@Composable
private fun WelcomeCard(session: SessionState, onLogin: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.extraLargeIncreased,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 192.dp)) {
            TideIllustration(Modifier.matchParentSize())
            Column(
                Modifier.padding(start = 24.dp, top = 24.dp, bottom = 22.dp).fillMaxWidth(0.66f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (session) {
                    SessionState.Guest -> {
                        Text(stringResource(R.string.hello_guest), style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.guest_summary), style = MaterialTheme.typography.bodyMedium)
                        KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
                    }
                    is SessionState.SignedIn -> {
                        Text(
                            stringResource(R.string.hello_user, session.displayName),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(stringResource(R.string.member_summary), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun TideIllustration(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        // Anchor the sun to the right bank so it stays round even when text reflows.
        val sun = Offset(size.width * 0.827f, size.height * 0.42f)
        val radius = minOf(size.width * 0.083f, size.height * 0.16f)
        drawCircle(colors.surface.copy(alpha = 0.32f), radius * 1.32f, sun)
        drawCircle(Color(0xFFFF946E), radius, sun)
        drawCircle(Color(0xFFFFD6B2), radius * 0.68f, sun, style = Stroke(width = 1.dp.toPx()))
        scale(size.width / 360f, size.height / 200f, pivot = Offset.Zero) {
            val swell = Path().apply {
                moveTo(82f, 200f)
                cubicTo(169f, 200f, 212f, 111f, 282f, 124f)
                cubicTo(315f, 131f, 339f, 101f, 360f, 96f)
                lineTo(360f, 200f)
                close()
            }
            drawPath(swell, colors.primary.copy(alpha = 0.23f))
            val current = Path().apply {
                moveTo(120f, 200f)
                cubicTo(229f, 184f, 242f, 136f, 308f, 144f)
                cubicTo(332f, 146f, 345f, 130f, 360f, 127f)
                lineTo(360f, 200f)
                close()
            }
            drawPath(current, colors.primary.copy(alpha = 0.54f))
            val foreground = Path().apply {
                moveTo(172f, 200f)
                cubicTo(233f, 187f, 306f, 197f, 360f, 147f)
                lineTo(360f, 200f)
                close()
            }
            drawPath(foreground, colors.primary)
            for ((x, y) in listOf(243f to 49f, 266f to 32f)) {
                val bird = Path().apply {
                    moveTo(x - 8f, y - 3f)
                    quadraticTo(x - 3f, y - 3f, x, y + 2f)
                    quadraticTo(x + 2f, y - 3f, x + 7f, y - 5f)
                }
                drawPath(bird, colors.onPrimaryContainer, style = Stroke(1.7f, cap = StrokeCap.Round))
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
