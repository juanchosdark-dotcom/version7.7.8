package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Obsidian Liquid Glass Core Palette (calibrated for color-accurate grading)
val ObsidianVoid = Color(0xFF06080B)
val ObsidianMatte = Color(0xFF090B0F)
val LiquidGlassSurface = Color(0xFF12161F)
val LiquidGlassElevated = Color(0xFF191F2C)
val LiquidGlassHighlight = Color(0xFF222B3C)

// Legacy aliases kept source-compatible across components
val StudioSlateVoid = ObsidianVoid
val StudioBaseBackground = ObsidianMatte
val StudioPanelSurface = LiquidGlassSurface
val StudioElevatedCard = LiquidGlassElevated
val StudioElevatedHighlight = LiquidGlassHighlight

// Specular 1dp Metallic Glass Borders (#42FFFFFF top-left -> #14FFFFFF bottom-right)
val SpecularBorderTopLeft = Color(0x42FFFFFF)
val SpecularBorderMid = Color(0x24FFFFFF)
val SpecularBorderBottomRight = Color(0x14FFFFFF)
val SpecularSurfaceWash = Color(0x18FFFFFF)

val StudioGlassBorderSubtle = Color(0x24FFFFFF)
val StudioGlassBorderStrong = SpecularBorderTopLeft

// Dual Pro Accent System: Electric Cyan (#00E5FF) & Render Amber (#FFB300)
val StudioElectricCyan = Color(0xFF00E5FF)
val StudioOnElectricCyan = Color(0xFF031419)
val StudioElectricCyanMuted = Color(0xFF004552)
val StudioElectricCyanSoft = Color(0xFF80F3FF)

val StudioWarmAmber = Color(0xFFFFB300)
val StudioOnWarmAmber = Color(0xFF1E1200)
val StudioWarmAmberMuted = Color(0xFF473000)
val StudioWarmAmberSoft = Color(0xFFFFD873)

// Supporting Semantic Signals
val StudioEmeraldSignal = Color(0xFF10D990)
val StudioIrisViolet = Color(0xFFA78BFA)
val StudioCrimsonAlert = Color(0xFFFF4D6D)

// High-Legibility Indoor/Outdoor Slate Typography
val StudioTextPrimary = Color(0xFFF3F7FD)
val StudioTextSecondary = Color(0xFFB3C0D4)

// Light fallback palette (kept for preview/system fallback compatibility)
val StudioLightBackground = Color(0xFFF4F7FB)
val StudioLightSurface = Color(0xFFFFFFFF)
val StudioLightSurfaceVariant = Color(0xFFE6ECF5)
val StudioLightTextPrimary = Color(0xFF090B0F)
val StudioLightTextSecondary = Color(0xFF475569)
