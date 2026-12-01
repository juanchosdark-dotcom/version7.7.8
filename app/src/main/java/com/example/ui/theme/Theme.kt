package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.media.probe.HardwarePerformanceTier

@Immutable
data class TrackSemanticColors(
  val videoTrack: Color,
  val audioTrack: Color,
  val subtitleTrack: Color,
  val adjustmentTrack: Color,
  val playhead: Color,
  val trimAmber: Color,
  val renderAmber: Color,
  val markerAmber: Color,
  val markerCyan: Color,
  val markerCoral: Color,
  val markerEmerald: Color,
  val markerViolet: Color,
)

@Immutable
data class GlassSurfaceConfig(
  val hardwareTier: HardwarePerformanceTier,
  val panelAlpha: Float,
  val elevatedAlpha: Float,
  val enableBlurAndGlow: Boolean,
  val enableSpecularSheen: Boolean,
  val borderWidth: Dp,
  val specularTopLeft: Color,
  val specularMid: Color,
  val specularBottomRight: Color,
  val ambientGlowAlpha: Float,
) {
  companion object {
    fun forTier(tier: HardwarePerformanceTier): GlassSurfaceConfig =
      when (tier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP ->
          GlassSurfaceConfig(
            hardwareTier = tier,
            panelAlpha = 0.38f,
            elevatedAlpha = 0.46f,
            enableBlurAndGlow = true,
            enableSpecularSheen = true,
            borderWidth = 1.dp,
            specularTopLeft = SpecularBorderTopLeft,
            specularMid = SpecularBorderMid,
            specularBottomRight = SpecularBorderBottomRight,
            ambientGlowAlpha = 0.14f,
          )
        HardwarePerformanceTier.BALANCED ->
          GlassSurfaceConfig(
            hardwareTier = tier,
            panelAlpha = 0.44f,
            elevatedAlpha = 0.50f,
            enableBlurAndGlow = false,
            enableSpecularSheen = true,
            borderWidth = 1.dp,
            specularTopLeft = SpecularBorderTopLeft,
            specularMid = SpecularBorderMid,
            specularBottomRight = SpecularBorderBottomRight,
            ambientGlowAlpha = 0.08f,
          )
        HardwarePerformanceTier.SAFE_BASIC ->
          GlassSurfaceConfig(
            hardwareTier = tier,
            panelAlpha = 0.50f,
            elevatedAlpha = 0.55f,
            enableBlurAndGlow = false,
            enableSpecularSheen = false,
            borderWidth = 1.dp,
            specularTopLeft = StudioGlassBorderSubtle,
            specularMid = StudioGlassBorderSubtle,
            specularBottomRight = StudioGlassBorderSubtle,
            ambientGlowAlpha = 0.0f,
          )
      }
  }
}

val LocalTrackColors =
  staticCompositionLocalOf {
    TrackSemanticColors(
      videoTrack = StudioElectricCyan,
      audioTrack = StudioEmeraldSignal,
      subtitleTrack = StudioWarmAmber,
      adjustmentTrack = StudioIrisViolet,
      playhead = StudioElectricCyan,
      trimAmber = StudioWarmAmber,
      renderAmber = StudioWarmAmber,
      markerAmber = StudioWarmAmber,
      markerCyan = StudioElectricCyan,
      markerCoral = StudioCrimsonAlert,
      markerEmerald = StudioEmeraldSignal,
      markerViolet = StudioIrisViolet,
    )
  }

val LocalGlassSurfaceConfig =
  staticCompositionLocalOf {
    GlassSurfaceConfig.forTier(HardwarePerformanceTier.BALANCED)
  }

private val StudioShapes =
  Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
  )

private val StudioDarkColorScheme =
  darkColorScheme(
    primary = StudioElectricCyan,
    onPrimary = StudioOnElectricCyan,
    primaryContainer = StudioElectricCyanMuted,
    onPrimaryContainer = StudioElectricCyanSoft,
    secondary = StudioElectricCyanSoft,
    onSecondary = StudioOnElectricCyan,
    secondaryContainer = StudioElectricCyanMuted,
    onSecondaryContainer = StudioElectricCyanSoft,
    tertiary = StudioWarmAmber,
    onTertiary = StudioOnWarmAmber,
    tertiaryContainer = StudioWarmAmberMuted,
    onTertiaryContainer = StudioWarmAmberSoft,
    background = ObsidianMatte,
    onBackground = StudioTextPrimary,
    surface = LiquidGlassSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = LiquidGlassElevated,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianMatte,
    surfaceContainer = LiquidGlassSurface,
    surfaceContainerHigh = LiquidGlassElevated,
    surfaceContainerHighest = LiquidGlassHighlight,
    outline = SpecularBorderTopLeft,
    outlineVariant = SpecularBorderMid,
    error = StudioCrimsonAlert,
    onError = Color.White,
  )

private val StudioLightColorScheme =
  lightColorScheme(
    primary = Color(0xFF007B8C),
    onPrimary = Color.White,
    secondary = Color(0xFF0099AD),
    onSecondary = Color.White,
    tertiary = StudioWarmAmber,
    onTertiary = StudioOnWarmAmber,
    background = StudioLightBackground,
    onBackground = StudioLightTextPrimary,
    surface = StudioLightSurface,
    onSurface = StudioLightTextPrimary,
    surfaceVariant = StudioLightSurfaceVariant,
    onSurfaceVariant = StudioLightTextSecondary,
    error = StudioCrimsonAlert,
    onError = Color.White,
  )

@Composable
fun FrameLineGlassTheme(
  hardwareTier: HardwarePerformanceTier = HardwarePerformanceTier.BALANCED,
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme
  val glassConfig = GlassSurfaceConfig.forTier(hardwareTier)
  val trackColors =
    TrackSemanticColors(
      videoTrack = StudioElectricCyan,
      audioTrack = StudioEmeraldSignal,
      subtitleTrack = StudioWarmAmber,
      adjustmentTrack = StudioIrisViolet,
      playhead = StudioElectricCyan,
      trimAmber = StudioWarmAmber,
      renderAmber = StudioWarmAmber,
      markerAmber = StudioWarmAmber,
      markerCyan = StudioElectricCyan,
      markerCoral = StudioCrimsonAlert,
      markerEmerald = StudioEmeraldSignal,
      markerViolet = StudioIrisViolet,
    )

  CompositionLocalProvider(
    LocalTrackColors provides trackColors,
    LocalGlassSurfaceConfig provides glassConfig,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = Typography,
      shapes = StudioShapes,
      content = content,
    )
  }
}

@Composable
fun FrameLineTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  FrameLineGlassTheme(
    hardwareTier = HardwarePerformanceTier.BALANCED,
    darkTheme = darkTheme,
    content = content,
  )
}
