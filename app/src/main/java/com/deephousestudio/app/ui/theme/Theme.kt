package com.deephousestudio.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

private val DeepHouseDarkColors = darkColorScheme(
    primary = TealAccent,
    onPrimary = DeepBackground,
    secondary = AmberAccent,
    onSecondary = DeepBackground,
    background = DeepBackground,
    onBackground = TextPrimary,
    surface = DeepSurface,
    onSurface = TextPrimary,
    surfaceVariant = DeepSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    outline = DeepOutline
)

@Composable
fun DeepHouseStudioTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = DeepHouseDarkColors,
            typography = DeepHouseTypography,
            content = content
        )
    }
}
