package com.example.core.media.model

import com.example.core.model.AudioCodec
import com.example.core.model.ExportConfig
import com.example.core.model.ExportQualityTier
import com.example.core.model.ExportResolutionOption
import com.example.core.model.VideoCodec
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Preview playback quality profiles intentionally decoupled from final export settings.
 * Lowering preview quality keeps scrubbing fluid on mid-range hardware without altering export.
 */
enum class PreviewQualityProfile(
  val label: String,
  val targetHeight: Int,
  val maxFps: Int,
  val proxyBitrateBps: Int,
) {
  DRAFT_360P(label = "360p Rápida", targetHeight = 360, maxFps = 24, proxyBitrateBps = 1_500_000),
  BALANCED_540P(label = "540p Fluida", targetHeight = 540, maxFps = 30, proxyBitrateBps = 3_000_000),
  HIGH_720P(label = "720p Nítida", targetHeight = 720, maxFps = 60, proxyBitrateBps = 6_500_000),
  FHD_1080P_60(label = "1080p Turbo 60fps", targetHeight = 1080, maxFps = 60, proxyBitrateBps = 12_000_000),
}

/**
 * User-configurable preview rendering preferences.
 */
data class RenderSettings(
  val previewQuality: PreviewQualityProfile = PreviewQualityProfile.BALANCED_540P,
  val useProxiesForPreview: Boolean = true,
  val proxyTargetHeight: Int = 540,
)

/**
 * Distinguishes whether a Timeline is being compiled for real-time preview or final local export.
 * Export ALWAYS uses original full-resolution assets, even if proxies are enabled for preview.
 */
sealed interface MediaRenderTarget {
  data class Preview(
    val profile: PreviewQualityProfile,
    val useProxies: Boolean,
  ) : MediaRenderTarget

  data class Export(
    val config: ExportConfig,
  ) : MediaRenderTarget
}

/**
 * Curated local export presets independent from [PreviewQualityProfile].
 */
enum class ExportPreset(
  val displayName: String,
  val config: ExportConfig,
) {
  SOCIAL_OPTIMIZED_60FPS(
    displayName = "Social Optimizado (1080p 60fps · 15 Mbps)",
    config =
      ExportConfig(
        presetName = "social_optimized_1080p_60fps",
        width = 1080,
        height = 1920,
        fps = 60,
        videoCodec = VideoCodec.H264,
        videoBitrateKbps = 15_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 256,
        qualityTier = ExportQualityTier.HIGH,
      ),
  ),
  YOUTUBE_MASTER_1080P_HEVC(
    displayName = "YouTube Master 1080p 60fps HEVC",
    config =
      ExportConfig(
        presetName = "youtube_master_1080p_60fps_hevc",
        width = 1080,
        height = 1920,
        fps = 60,
        videoCodec = VideoCodec.HEVC,
        videoBitrateKbps = 36_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 320,
        qualityTier = ExportQualityTier.ULTRA,
      ),
  ),
  YOUTUBE_MASTER_4K_HEVC(
    displayName = "YouTube Master 4K 60fps HEVC",
    config =
      ExportConfig(
        presetName = "youtube_master_4k_60fps_hevc",
        width = 2160,
        height = 3840,
        fps = 60,
        videoCodec = VideoCodec.HEVC,
        videoBitrateKbps = 48_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 320,
        qualityTier = ExportQualityTier.ULTRA,
      ),
  ),
  SOCIAL_720P_H264(
    displayName = "720p H.264 (Ligero)",
    config =
      ExportConfig(
        presetName = "720p_30fps_h264",
        width = 720,
        height = 1280,
        fps = 30,
        videoCodec = VideoCodec.H264,
        videoBitrateKbps = 6_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 160,
        qualityTier = ExportQualityTier.STANDARD,
      ),
  ),
  HD_1080P_H264(
    displayName = "1080p H.264 (Estándar)",
    config =
      ExportConfig(
        presetName = "1080p_30fps_h264",
        width = 1080,
        height = 1920,
        fps = 30,
        videoCodec = VideoCodec.H264,
        videoBitrateKbps = 12_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 192,
        qualityTier = ExportQualityTier.HIGH,
      ),
  ),
  HD_1080P_HEVC(
    displayName = "1080p HEVC 60fps (Fluido)",
    config =
      ExportConfig(
        presetName = "1080p_60fps_hevc",
        width = 1080,
        height = 1920,
        fps = 60,
        videoCodec = VideoCodec.HEVC,
        videoBitrateKbps = 16_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 256,
        qualityTier = ExportQualityTier.HIGH,
      ),
  ),
  UHD_4K_H264(
    displayName = "4K H.264 (Ultra)",
    config =
      ExportConfig(
        presetName = "4k_30fps_h264",
        width = 2160,
        height = 3840,
        fps = 30,
        videoCodec = VideoCodec.H264,
        videoBitrateKbps = 36_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 256,
        qualityTier = ExportQualityTier.HIGH,
      ),
  ),
  UHD_4K_HEVC(
    displayName = "4K HEVC 60fps (Máxima)",
    config =
      ExportConfig(
        presetName = "4k_60fps_hevc",
        width = 2160,
        height = 3840,
        fps = 60,
        videoCodec = VideoCodec.HEVC,
        videoBitrateKbps = 45_000,
        audioCodec = AudioCodec.AAC,
        audioBitrateKbps = 320,
        qualityTier = ExportQualityTier.ULTRA,
      ),
  ),
}

/**
 * Computes dynamic H.264 / HEVC video bitrates and dimensions for 24/30/60 FPS and
 * 720p/1080p/4K exports, factoring layer/FX visual complexity and quality tier.
 */
object ExportBitrateCalculator {
  val SUPPORTED_FPS: List<Int> = listOf(24, 30, 60)

  fun normalizeFps(fps: Int): Int =
    when {
      fps <= 26 -> 24
      fps <= 45 -> 30
      else -> 60
    }

  fun resolutionOptionFor(width: Int, height: Int): ExportResolutionOption {
    val shortSide = min(width, height)
    return when {
      shortSide >= 1800 -> ExportResolutionOption.UHD_4K
      shortSide >= 900 -> ExportResolutionOption.FHD_1080P
      else -> ExportResolutionOption.HD_720P
    }
  }

  fun dimensionsFor(
    resolution: ExportResolutionOption,
    isVertical: Boolean,
  ): Pair<Int, Int> =
    when (resolution) {
      ExportResolutionOption.HD_720P -> if (isVertical) 720 to 1280 else 1280 to 720
      ExportResolutionOption.FHD_1080P -> if (isVertical) 1080 to 1920 else 1920 to 1080
      ExportResolutionOption.UHD_4K -> if (isVertical) 2160 to 3840 else 3840 to 2160
    }

  fun calculateDynamicBitrateKbps(
    width: Int,
    height: Int,
    fps: Int,
    videoCodec: VideoCodec,
    qualityTier: ExportQualityTier,
    activeFxComplexityCount: Int = 0,
  ): Int {
    val safeW = width.coerceAtLeast(360)
    val safeH = height.coerceAtLeast(360)
    val safeFps = normalizeFps(fps)
    // Baseline: 1080x1920 @ 30fps H.264 HIGH = 12,000 kbps
    val pixelRatio = (safeW.toDouble() * safeH.toDouble()) / (1080.0 * 1920.0)
    val fpsMultiplier = (safeFps.toDouble() / 30.0).pow(0.72)
    val codecEfficiency =
      when (videoCodec) {
        VideoCodec.H264 -> 1.0
        VideoCodec.HEVC -> 0.74
      }
    val complexityBoost = 1.0 + activeFxComplexityCount.coerceIn(0, 10) * 0.045
    val rawKbps =
      12_000.0 *
        pixelRatio.coerceIn(0.35, 4.2) *
        fpsMultiplier *
        codecEfficiency *
        qualityTier.bitrateMultiplier *
        complexityBoost
    return (rawKbps / 100.0).roundToInt().times(100).coerceIn(2_500, 140_000)
  }

  fun resolveBitrateForPreset(
    preset: ExportPreset,
    activeFxComplexityCount: Int = 0,
  ): Int {
    val cfg = preset.config
    val dynamic =
      calculateDynamicBitrateKbps(
        width = cfg.width,
        height = cfg.height,
        fps = cfg.fps,
        videoCodec = cfg.videoCodec,
        qualityTier = cfg.qualityTier,
        activeFxComplexityCount = activeFxComplexityCount,
      )
    return when (preset) {
      ExportPreset.SOCIAL_OPTIMIZED_60FPS -> dynamic.coerceIn(14_000, 16_000)
      ExportPreset.YOUTUBE_MASTER_1080P_HEVC,
      ExportPreset.YOUTUBE_MASTER_4K_HEVC,
      -> dynamic.coerceIn(35_000, 60_000)
      else -> dynamic
    }
  }

  fun buildCustomExportConfig(
    resolution: ExportResolutionOption,
    isVertical: Boolean,
    fps: Int,
    videoCodec: VideoCodec,
    qualityTier: ExportQualityTier,
    preferHardwareEncoder: Boolean = true,
    lowLatencyMode: Boolean = true,
    activeFxComplexityCount: Int = 0,
  ): ExportConfig {
    val (w, h) = dimensionsFor(resolution, isVertical)
    val normalizedFps = normalizeFps(fps)
    val videoBitrateKbps =
      calculateDynamicBitrateKbps(
        width = w,
        height = h,
        fps = normalizedFps,
        videoCodec = videoCodec,
        qualityTier = qualityTier,
        activeFxComplexityCount = activeFxComplexityCount,
      )
    val audioBitrateKbps =
      when (qualityTier) {
        ExportQualityTier.STANDARD -> 160
        ExportQualityTier.HIGH -> 192
        ExportQualityTier.ULTRA -> 320
      }
    return ExportConfig(
      presetName = "${resolution.label.lowercase()}_${normalizedFps}fps_${videoCodec.name.lowercase()}_${qualityTier.name.lowercase()}",
      width = w,
      height = h,
      fps = normalizedFps,
      videoCodec = videoCodec,
      videoBitrateKbps = videoBitrateKbps,
      audioCodec = AudioCodec.AAC,
      audioBitrateKbps = audioBitrateKbps,
      qualityTier = qualityTier,
      preferHardwareEncoder = preferHardwareEncoder,
      lowLatencyMode = lowLatencyMode,
    )
  }
}
