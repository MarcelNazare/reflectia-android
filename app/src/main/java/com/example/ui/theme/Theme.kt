package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ReflectiaDarkColorScheme = darkColorScheme(
    primary = ParchmentAccent,
    onPrimary = ObsidianBg,
    primaryContainer = ObsidianSurfaceBright,
    onPrimaryContainer = IvoryInk,
    secondary = SageAccent,
    onSecondary = ObsidianBg,
    secondaryContainer = ObsidianSurfaceElevated,
    onSecondaryContainer = IvoryInk,
    tertiary = WarmTerracotta,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = IvoryInk,
    surface = ObsidianSurface,
    onSurface = IvoryInk,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = StoneMuted,
    outline = HairlineDark,
    outlineVariant = HairlineDark,
    error = SoftError,
    onError = ObsidianBg
)

private val ReflectiaLightColorScheme = lightColorScheme(
    primary = EspressoAccent,
    onPrimary = AlabasterSurface,
    primaryContainer = AlabasterSurfaceElevated,
    onPrimaryContainer = CharcoalInk,
    secondary = MossAccent,
    onSecondary = AlabasterSurface,
    secondaryContainer = AlabasterSurfaceElevated,
    onSecondaryContainer = CharcoalInk,
    tertiary = WarmTerracotta,
    onTertiary = CharcoalInk,
    background = AlabasterBg,
    onBackground = CharcoalInk,
    surface = AlabasterSurface,
    onSurface = CharcoalInk,
    surfaceVariant = AlabasterSurfaceElevated,
    onSurfaceVariant = SlateMuted,
    outline = HairlineLight,
    outlineVariant = HairlineLight,
    error = RustError,
    onError = AlabasterSurface
)

val ReflectiaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ReflectiaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ReflectiaDarkColorScheme else ReflectiaLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ReflectiaTypography,
        shapes = ReflectiaShapes,
        content = content
    )
}
