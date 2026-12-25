package org.arogyasathi.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Lightweight color bridge so AshaSathi's [AgentOrb] and [AgentSheet] inherit
 * Arogyasathi's palette and dark/light theme seamlessly.
 */
internal object Ui {
    val Teal: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF14B8A6) else PrimaryTeal
    val PaleTeal: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF133E3A) else Color(0xFFE6F4F1)
    val Coral: Color
        @Composable get() = EmergencyRed
    val Sun: Color
        @Composable get() = Color(0xFFE8A838)
    val Surface: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF1E293B) else Color.White
    val Paper: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF0F172A) else CanvasBackground
    val Line: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF334155) else Color(0xFFE2E8F0)
    val Ink: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFFF1F5F9) else TextPrimary
    val Muted: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF94A3B8) else TextSecondary
}
