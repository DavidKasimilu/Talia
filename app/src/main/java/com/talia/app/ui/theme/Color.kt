package com.talia.app.ui.theme

import androidx.compose.ui.graphics.Color

// ─────────────────────────────────────────────────────────────────────────────
// BRAND PALETTE (unchanged names so existing code keeps compiling)
// Primary Branding: Electric Cyan & Slate Modern Telecom
// ─────────────────────────────────────────────────────────────────────────────
val CyanPrimary = Color(0xFF0284C7)
val CyanOnPrimary = Color(0xFFFFFFFF)
val CyanPrimaryContainer = Color(0xFFE0F2FE)
val CyanOnPrimaryContainer = Color(0xFF0369A1)

val SlateSecondary = Color(0xFF475569)
val SlateOnSecondary = Color(0xFFFFFFFF)
val SlateSecondaryContainer = Color(0xFFF1F5F9)
val SlateOnSecondaryContainer = Color(0xFF1E293B)

val IndigoTertiary = Color(0xFF4F46E5)
val IndigoOnTertiary = Color(0xFFFFFFFF)
val IndigoTertiaryContainer = Color(0xFFEEF2FF)
val IndigoOnTertiaryContainer = Color(0xFF312E81)

val SuccessGreen = Color(0xFF10B981)
val MissedRed = Color(0xFFEF4444)
val WarningAmber = Color(0xFFF59E0B)

// Dark Theme brand colours
val CyanPrimaryDark = Color(0xFFA8C7FA)
val CyanOnPrimaryDark = Color(0xFF062E6F)
val CyanPrimaryContainerDark = Color(0xFF0842A0)
val CyanOnPrimaryContainerDark = Color(0xFFD3E3FD)

val SlateSecondaryDark = Color(0xFF94A3B8)
val SlateOnSecondaryDark = Color(0xFF0F172A)
val SlateSecondaryContainerDark = Color(0xFF334155)
val SlateOnSecondaryContainerDark = Color(0xFFF1F5F9)

val IndigoTertiaryDark = Color(0xFF818CF8)
val IndigoOnTertiaryDark = Color(0xFF1E1B4B)
val IndigoTertiaryContainerDark = Color(0xFF3730A3)
val IndigoOnTertiaryContainerDark = Color(0xFFE0E7FF)

val DarkBackground = Color(0xFF1F1F1F)
val DarkSurface = Color(0xFF1F1F1F)
val DarkSurfaceVariant = Color(0xFF2A2A2A)
val DarkOutline = Color(0xFF444444)

// ─────────────────────────────────────────────────────────────────────────────
// PHASE 1 · SURFACE LADDER
// Depth comes from stepping up one surface level, not from borders or shadows.
// The dark ladder is anchored on the colours the screens already hard-code
// (#1F1F1F page, #2A2A2A card) so migrating a screen causes no visual jump.
// ─────────────────────────────────────────────────────────────────────────────
val DarkSurfaceContainerLowest = Color(0xFF181818)
val DarkSurfaceContainerLow = Color(0xFF242424)
val DarkSurfaceContainer = Color(0xFF2A2A2A)      // cards, list rows
val DarkSurfaceContainerHigh = Color(0xFF333333)  // menus, selected rows
val DarkSurfaceContainerHighest = Color(0xFF3C3C3C) // search bar, chips
val DarkOnSurface = Color(0xFFE2E2E2)
val DarkOnSurfaceVariant = Color(0xFFB0B0B4)      // secondary text (≥ 7:1 on #2A2A2A)
val DarkOutlineVariant = Color(0xFF3A3A3A)

val LightBackground = Color(0xFFF8FAFC)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFF3F6FA)
val LightSurfaceContainer = Color(0xFFEDF1F6)
val LightSurfaceContainerHigh = Color(0xFFE6EBF1)
val LightSurfaceContainerHighest = Color(0xFFDFE5EC)
val LightOnSurface = Color(0xFF0F172A)
val LightOnSurfaceVariant = Color(0xFF475569)
val LightOutlineVariant = Color(0xFFE2E8F0)

// ─────────────────────────────────────────────────────────────────────────────
// PHASE 1 · SEMANTIC (extended) COLOURS – see TaliaColors in Theme.kt
// ─────────────────────────────────────────────────────────────────────────────
val WhatsAppGreen = Color(0xFF25D366)
val OnWhatsAppGreen = Color(0xFF062E16)

val MissedRedLight = Color(0xFFD32F2F)   // contrast-safe on light surfaces
val MissedRedDark = Color(0xFFFF6B6B)    // contrast-safe on dark surfaces

val SuccessGreenLight = Color(0xFF15803D)
val SuccessGreenDark = Color(0xFF4ADE80)

val WarningAmberLight = Color(0xFFB45309)
val WarningAmberDark = Color(0xFFFBBF24)
