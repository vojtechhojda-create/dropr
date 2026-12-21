package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Brand dark fallback (used when dynamic color is unavailable or disabled)
val BrandBackground = Color(0xFF111827)
val BrandCard = Color(0xFF1F2937)
val BrandCardHigh = Color(0xFF273244)
val BrandText = Color(0xFFF9FAFB)
val BrandSecondaryText = Color(0xFF9CA3AF)
val BrandAccent = Color(0xFF22C55E)
val BrandOnAccent = Color(0xFF052E16)
val BrandOutline = Color(0xFF374151)

// Fixed status colors — NEVER harmonized with wallpaper
val StatusConnected = Color(0xFF4ADE80)
val StatusWaiting = Color(0xFFFBBF24)
val StatusError = Color(0xFFF87171) // Measured WCAG contrast on #1F2937 card: 5.31:1 (>= 4.5:1)
val StatusErrorBgDark = Color(0xFF3B1518)
val StatusMuted = Color(0xFF6B7280)

// Fixed Dropr component & animation colors — calm, restrained tones consistent regardless of wallpaper dynamic theme
val DroprEmerald = Color(0xFF34A87A)
val DroprEmeraldBright = Color(0xFF52B788)
val DroprCyan = Color(0xFF5B9EAA)
val DroprSky = Color(0xFF6B98B8)
val DroprIndigo = Color(0xFF6F7EA8)
val DroprViolet = Color(0xFF7D85AD)
val DroprPink = Color(0xFF8B7D9E)
val DroprAmber = Color(0xFFC49448)
val DroprAmberBright = Color(0xFFD6AE68)
val DroprCoral = Color(0xFFB86B74)
val DroprSleepNight = Color(0xFF1E2434)
val DroprSleepGlow = Color(0xFF323B54)

// Light fallback palette (clean, high-contrast flat tonal surfaces)
val LightBackground = Color(0xFFF3F4F6)
val LightCard = Color(0xFFFFFFFF)
val LightCardHigh = Color(0xFFE5E7EB)
val LightText = Color(0xFF111827)
val LightSecondaryText = Color(0xFF4B5563)
val LightAccent = Color(0xFF16A34A)
val LightOnAccent = Color(0xFFFFFFFF)
val LightOutline = Color(0xFFD1D5DB)
val LightError = Color(0xFFB91C1C) // Measured WCAG contrast on #FFFFFF card: 6.47:1 (>= 4.5:1)

