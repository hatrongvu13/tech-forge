package com.htv.techforge.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/** Màu lấy từ design-tokens.json (sinh vào Tokens.kt), nên giống bản web. */
private val Light = lightColorScheme(
    primary = LightColors.primary,
    onPrimary = LightColors.onPrimary,
    background = LightColors.background,
    onBackground = LightColors.text,
    surface = LightColors.surface,
    onSurface = LightColors.text,
    onSurfaceVariant = LightColors.textMuted,
    outline = LightColors.border,
    error = LightColors.danger,
    onError = LightColors.onDanger,
)

private val Dark = darkColorScheme(
    primary = DarkColors.primary,
    onPrimary = DarkColors.onPrimary,
    background = DarkColors.background,
    onBackground = DarkColors.text,
    surface = DarkColors.surface,
    onSurface = DarkColors.text,
    onSurfaceVariant = DarkColors.textMuted,
    outline = DarkColors.border,
    error = DarkColors.danger,
    onError = DarkColors.onDanger,
)

@Composable
fun TechForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
