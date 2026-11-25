package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val OfficeOsLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = CobaltDarkContainer,
    secondary = EmeraldLive,
    onSecondary = Color.White,
    secondaryContainer = EmeraldSoft,
    onSecondaryContainer = EmeraldDarkContainer,
    tertiary = AmberShift,
    onTertiary = Color.White,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = AmberDarkContainer,
    error = CrimsonAlert,
    onError = Color.White,
    errorContainer = CrimsonSoft,
    onErrorContainer = CrimsonDarkContainer,
    background = AlabasterCanvas,
    onBackground = InkPrimary,
    surface = CeramicWhite,
    onSurface = InkPrimary,
    surfaceVariant = SlateMist,
    onSurfaceVariant = InkSecondary,
    outline = SlateHairline,
    outlineVariant = Color(0xFFE2E8F0)
)

private val OfficeOsDarkColorScheme = darkColorScheme(
    primary = CobaltBright,
    onPrimary = ObsidianDeep,
    primaryContainer = CobaltDarkContainer,
    onPrimaryContainer = CobaltContainer,
    secondary = Color(0xFF34D399),
    onSecondary = ObsidianDeep,
    secondaryContainer = EmeraldDarkContainer,
    onSecondaryContainer = EmeraldSoft,
    tertiary = Color(0xFFFBBF24),
    onTertiary = ObsidianDeep,
    tertiaryContainer = AmberDarkContainer,
    onTertiaryContainer = AmberSoft,
    error = Color(0xFFF87171),
    onError = ObsidianDeep,
    errorContainer = CrimsonDarkContainer,
    onErrorContainer = CrimsonSoft,
    background = ObsidianDeep,
    onBackground = IceText,
    surface = ObsidianSurface,
    onSurface = IceText,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = IceMuted,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1F2937)
)

val OfficeOsShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun OfficeOsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) OfficeOsDarkColorScheme else OfficeOsLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = OfficeOsShapes,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    OfficeOsTheme(darkTheme = darkTheme, content = content)
}
