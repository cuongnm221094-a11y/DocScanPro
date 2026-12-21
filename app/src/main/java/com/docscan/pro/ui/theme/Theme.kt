package com.docscan.pro.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AdobeBlue = Color(0xFF1473E6)
val AdobeBlueDark = Color(0xFF0D57B8)
val ScanCyan = Color(0xFF38BDF8)
val SuccessGreen = Color(0xFF16A34A)
val DangerRed = Color(0xFFDC2626)

val FolderPalette = listOf(
    0xFF1473E6L, // Cobalt Blue
    0xFF0EA5E9L, // Sky
    0xFF10B981L, // Emerald
    0xFFF59E0BL, // Amber
    0xFFEF4444L, // Coral Red
    0xFF8B5CF6L, // Violet
    0xFFEC4899L, // Pink
    0xFF64748BL  // Slate
)

private val LightColorScheme = lightColorScheme(
    primary = AdobeBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF002D6B),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEEF2F7),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = DangerRed,
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF4C9AFF),
    onPrimary = Color(0xFF002454),
    primaryContainer = Color(0xFF0B3B7D),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = ScanCyan,
    onSecondary = Color(0xFF00324A),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    background = Color(0xFF0F1218),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF181D26),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF232A36),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

@Composable
fun DocScanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
