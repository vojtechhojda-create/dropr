package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DroprDarkColorScheme = darkColorScheme(
    primary = BrandAccent,
    onPrimary = BrandOnAccent,
    primaryContainer = BrandCardHigh,
    onPrimaryContainer = BrandText,
    secondary = StatusConnected,
    onSecondary = BrandOnAccent,
    background = BrandBackground,
    onBackground = BrandText,
    surface = BrandBackground,
    onSurface = BrandText,
    surfaceVariant = BrandCard,
    onSurfaceVariant = BrandSecondaryText,
    surfaceContainerLowest = BrandBackground,
    surfaceContainerLow = BrandCard,
    surfaceContainer = BrandCard,
    surfaceContainerHigh = BrandCardHigh,
    surfaceContainerHighest = BrandCardHigh,
    outline = BrandOutline,
    outlineVariant = BrandOutline,
    error = StatusError,
    onError = BrandBackground,
    errorContainer = StatusErrorBgDark,
    onErrorContainer = StatusError,
)

private val DroprLightColorScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = LightOnAccent,
    primaryContainer = LightCardHigh,
    onPrimaryContainer = LightText,
    secondary = LightAccent,
    onSecondary = LightOnAccent,
    background = LightBackground,
    onBackground = LightText,
    surface = LightBackground,
    onSurface = LightText,
    surfaceVariant = LightCard,
    onSurfaceVariant = LightSecondaryText,
    surfaceContainerLowest = LightCard,
    surfaceContainerLow = LightCard,
    surfaceContainer = LightCard,
    surfaceContainerHigh = LightCardHigh,
    surfaceContainerHighest = LightCardHigh,
    outline = LightOutline,
    outlineVariant = LightOutline,
    error = LightError,
    onError = LightOnAccent,
)

val DroprShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun DroprTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val baseScheme = if (darkTheme) DroprDarkColorScheme else DroprLightColorScheme
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            val dynamic = if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            // Keep dynamic colors strictly on backgrounds/surfaces and primary buttons;
            // keep component, status, and semantic accents fixed to the Dropr brand palette.
            baseScheme.copy(
                primary = dynamic.primary,
                onPrimary = dynamic.onPrimary,
                background = dynamic.background,
                onBackground = dynamic.onBackground,
                surface = dynamic.surface,
                onSurface = dynamic.onSurface,
                surfaceVariant = dynamic.surfaceVariant,
                onSurfaceVariant = dynamic.onSurfaceVariant,
                surfaceContainerLowest = dynamic.surfaceContainerLowest,
                surfaceContainerLow = dynamic.surfaceContainerLow,
                surfaceContainer = dynamic.surfaceContainer,
                surfaceContainerHigh = dynamic.surfaceContainerHigh,
                surfaceContainerHighest = dynamic.surfaceContainerHighest,
                outline = dynamic.outline,
                outlineVariant = dynamic.outlineVariant,
            )
        }
        else -> baseScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DroprTypography,
        shapes = DroprShapes,
        content = content,
    )
}
