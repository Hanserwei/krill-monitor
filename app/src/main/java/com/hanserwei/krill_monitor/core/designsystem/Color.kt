package com.hanserwei.krill_monitor.core.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class KrillSemanticColors(val success: Color, val warning: Color, val fluctuation: Color)

internal val lightSemantic = KrillSemanticColors(Color(0xFF146A42), Color(0xFF935000), Color(0xFF6B4CAB))
internal val darkSemantic = KrillSemanticColors(Color(0xFF80DCA4), Color(0xFFFFB866), Color(0xFFCAB2FF))
val LocalKrillColors = staticCompositionLocalOf { lightSemantic }

internal val krillLight = lightColorScheme(
    primary = Color(0xFF006B60),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA1F3E2),
    onPrimaryContainer = Color(0xFF003B34),
    inversePrimary = Color(0xFF74D7C6),
    secondary = Color(0xFF3D626E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC0E9F6),
    onSecondaryContainer = Color(0xFF103542),
    tertiary = Color(0xFF95452D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBCF),
    onTertiaryContainer = Color(0xFF5C1F0C),
    background = Color(0xFFF5FAF9),
    onBackground = Color(0xFF13282E),
    surface = Color(0xFFF5FAF9),
    onSurface = Color(0xFF13282E),
    surfaceVariant = Color(0xFFDAE5E2),
    onSurfaceVariant = Color(0xFF405350),
    inverseSurface = Color(0xFF293C41),
    inverseOnSurface = Color(0xFFE9F3F4),
    outline = Color(0xFF687C79),
    outlineVariant = Color(0xFFBECDCA),
    surfaceBright = Color(0xFFF5FAF9),
    surfaceDim = Color(0xFFD4DFDD),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEEF5F4),
    surfaceContainer = Color(0xFFE7F0EF),
    surfaceContainerHigh = Color(0xFFE0EBE9),
    surfaceContainerHighest = Color(0xFFD9E5E3),
    primaryFixed = Color(0xFFA1F3E2),
    primaryFixedDim = Color(0xFF74D7C6),
    onPrimaryFixed = Color(0xFF00201C),
    onPrimaryFixedVariant = Color(0xFF005048),
    secondaryFixed = Color(0xFFC0E9F6),
    secondaryFixedDim = Color(0xFFA4CDDA),
    onSecondaryFixed = Color(0xFF001F27),
    onSecondaryFixedVariant = Color(0xFF254B56),
    tertiaryFixed = Color(0xFFFFDBCF),
    tertiaryFixedDim = Color(0xFFFFB59D),
    onTertiaryFixed = Color(0xFF3A0B00),
    onTertiaryFixedVariant = Color(0xFF78301B),
)

internal val krillDark = darkColorScheme(
    primary = Color(0xFF74D7C6),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFFA1F3E2),
    inversePrimary = Color(0xFF006B60),
    secondary = Color(0xFFA4CDDA),
    onSecondary = Color(0xFF08343F),
    secondaryContainer = Color(0xFF254B56),
    onSecondaryContainer = Color(0xFFC0E9F6),
    tertiary = Color(0xFFFFB59D),
    onTertiary = Color(0xFF591E0A),
    tertiaryContainer = Color(0xFF78301B),
    onTertiaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF091416),
    onBackground = Color(0xFFDBE8E8),
    surface = Color(0xFF091416),
    onSurface = Color(0xFFDBE8E8),
    surfaceVariant = Color(0xFF3D4947),
    onSurfaceVariant = Color(0xFFBECDCA),
    inverseSurface = Color(0xFFDBE8E8),
    inverseOnSurface = Color(0xFF253639),
    outline = Color(0xFF899997),
    outlineVariant = Color(0xFF3D4C4D),
    surfaceBright = Color(0xFF303F42),
    surfaceDim = Color(0xFF091416),
    surfaceContainerLowest = Color(0xFF060F11),
    surfaceContainerLow = Color(0xFF101D20),
    surfaceContainer = Color(0xFF152326),
    surfaceContainerHigh = Color(0xFF202F31),
    surfaceContainerHighest = Color(0xFF2A393C),
    primaryFixed = krillLight.primaryFixed,
    primaryFixedDim = krillLight.primaryFixedDim,
    onPrimaryFixed = krillLight.onPrimaryFixed,
    onPrimaryFixedVariant = krillLight.onPrimaryFixedVariant,
    secondaryFixed = krillLight.secondaryFixed,
    secondaryFixedDim = krillLight.secondaryFixedDim,
    onSecondaryFixed = krillLight.onSecondaryFixed,
    onSecondaryFixedVariant = krillLight.onSecondaryFixedVariant,
    tertiaryFixed = krillLight.tertiaryFixed,
    tertiaryFixedDim = krillLight.tertiaryFixedDim,
    onTertiaryFixed = krillLight.onTertiaryFixed,
    onTertiaryFixedVariant = krillLight.onTertiaryFixedVariant,
)
