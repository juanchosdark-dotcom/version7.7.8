package com.example.core.media.probe

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.TurboShaderPrecisionConfig
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.playback.VideoThumbnailCache
import kotlin.math.max

/**
 * Hardware performance classification produced by [DeviceCapabilityProfiler].
 */
enum class HardwarePerformanceTier(
  val label: String,
  val defaultCacheBudgetMb: Int,
  val targetMaxFps: Int,
  val maxRecommendedShortSidePx: Int,
  val useHighpShaders: Boolean,
  val maxSimultaneousFx: Int,
) {
  ULTRA_FLAGSHIP(
    label = "Ultra Flagship",
    defaultCacheBudgetMb = 768,
    targetMaxFps = 60,
    maxRecommendedShortSidePx = 2160,
    useHighpShaders = true,
    maxSimultaneousFx = 10,
  ),
  BALANCED(
    label = "Balanceado",
    defaultCacheBudgetMb = 192,
    targetMaxFps = 60,
    maxRecommendedShortSidePx = 1080,
    useHighpShaders = false,
    maxSimultaneousFx = 6,
  ),
  SAFE_BASIC(
    label = "Básico Seguro",
    defaultCacheBudgetMb = 48,
    targetMaxFps = 30,
    maxRecommendedShortSidePx = 720,
    useHighpShaders = false,
    maxSimultaneousFx = 3,
  ),
}

enum class HardwareTierOverride(val label: String) {
  AUTO("Automático"),
  ULTRA_FLAGSHIP("Forzar Ultra Flagship"),
  BALANCED("Forzar Balanceado"),
  SAFE_BASIC("Forzar Básico Seguro"),
}

data class GlCapabilityInfo(
  val glRenderer: String = "Unknown GPU",
  val glVersion: String = "OpenGL ES 3.0",
  val maxTextureSize: Int = 4096,
  val supportsEs3: Boolean = false,
  val supportsHighpFragment: Boolean = false,
  val sampledViaEgl: Boolean = false,
)

data class CodecCapabilityInfo(
  val supportsHwHevcEncode: Boolean = false,
  val supportsHwHevcDecode: Boolean = false,
  val supportsHwH264Encode: Boolean = false,
  val supportsHwH264Decode: Boolean = false,
  val supports4k60Decode: Boolean = false,
  val supports1080p60Encode: Boolean = false,
  val supports4k60Encode: Boolean = false,
  val maxConcurrentDecoderInstances: Int = 2,
  val hardwareCodecNames: List<String> = emptyList(),
)

data class RamCapabilityInfo(
  val totalRamMb: Long = 4096L,
  val availableRamMb: Long = 2048L,
  val isLowRamDevice: Boolean = false,
)

data class RawHardwareInspection(
  val glInfo: GlCapabilityInfo,
  val codecInfo: CodecCapabilityInfo,
  val ramInfo: RamCapabilityInfo,
  val probeDurationMs: Long,
)

data class HardwareProfileReport(
  val detectedTier: HardwarePerformanceTier = HardwarePerformanceTier.BALANCED,
  val effectiveTier: HardwarePerformanceTier = HardwarePerformanceTier.BALANCED,
  val overrideMode: HardwareTierOverride = HardwareTierOverride.AUTO,
  val probeDurationMs: Long = 0L,
  val totalRamMb: Long = 4096L,
  val availableRamMb: Long = 2048L,
  val isLowRamDevice: Boolean = false,
  val glInfo: GlCapabilityInfo = GlCapabilityInfo(),
  val codecInfo: CodecCapabilityInfo = CodecCapabilityInfo(),
  val unlockedCacheBudgetBytes: Long = 192L * 1024L * 1024L,
  val useHighpShaders: Boolean = false,
  val maxRecommendedFps: Int = 60,
  val maxRecommendedShortSidePx: Int = 1080,
  val maxSimultaneousFx: Int = 6,
) {
  val unlockedCacheBudgetMb: Int
    get() = (unlockedCacheBudgetBytes / (1024L * 1024L)).toInt().coerceAtLeast(16)

  val isManualOverrideActive: Boolean
    get() = overrideMode != HardwareTierOverride.AUTO

  val summaryLabel: String
    get() {
      val overrideSuffix = if (isManualOverrideActive) " (Manual)" else " (Auto)"
      val precisionTag = if (useHighpShaders) "highp GL" else "mediump GL"
      val hevcTag = if (codecInfo.supportsHwHevcEncode) "HEVC HW" else "H.264"
      return "${effectiveTier.label}$overrideSuffix · ${totalRamMb / 1024.0} GB RAM · " +
        "${maxRecommendedFps}fps · $precisionTag · $hevcTag · Caché ${unlockedCacheBudgetMb} MB"
    }

  fun toDeviceProfile(
    allowFrameSampling: Boolean = true,
  ): DeviceProfile {
    val memTier =
      when (effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> DeviceMemoryTier.PERFORMANCE
        HardwarePerformanceTier.BALANCED -> DeviceMemoryTier.BALANCED
        HardwarePerformanceTier.SAFE_BASIC -> DeviceMemoryTier.CONSERVATIVE
      }
    val maxFrames =
      when (effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> 10
        HardwarePerformanceTier.BALANCED -> 5
        HardwarePerformanceTier.SAFE_BASIC -> 3
      }
    val maxAnalysisWidth =
      when (effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> 1080
        HardwarePerformanceTier.BALANCED -> 480
        HardwarePerformanceTier.SAFE_BASIC -> 240
      }
    val maxFixes =
      when (effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> 6
        HardwarePerformanceTier.BALANCED -> 4
        HardwarePerformanceTier.SAFE_BASIC -> 3
      }
    return DeviceProfile(
      tier = memTier,
      totalRamMb = totalRamMb,
      availableRamMb = availableRamMb,
      isLowRamDevice = isLowRamDevice,
      maxSampledFrames = if (allowFrameSampling) maxFrames else 0,
      maxAnalysisWidthPx = maxAnalysisWidth,
      maxSuggestedFixes = maxFixes,
      allowFrameSampling = allowFrameSampling,
      summaryLabel =
        "${effectiveTier.label} · ${availableRamMb} MB libres · Caché ${unlockedCacheBudgetMb} MB · ${glInfo.glRenderer}",
    )
  }
}

/**
 * Abstraction over low-level GLES / MediaCodec / MemoryInfo hardware queries so
 * [DeviceCapabilityProfiler] runs deterministically on real devices (<50 ms) and in unit tests.
 */
interface HardwareProbeDataSource {
  fun inspect(budgetTimeoutMs: Long = 45L): RawHardwareInspection
}

class AndroidHardwareProbeDataSource(
  context: Context,
) : HardwareProbeDataSource {
  private val appContext = context.applicationContext

  override fun inspect(budgetTimeoutMs: Long): RawHardwareInspection {
    val startNs = System.nanoTime()
    val ramInfo = queryRamInfo()
    val codecInfo = queryCodecCapabilities()
    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
    val remainingForGlMs = (budgetTimeoutMs - elapsedMs).coerceAtLeast(8L)
    val glInfo = queryGlCapabilitiesFast(remainingForGlMs)
    val totalDurationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    return RawHardwareInspection(
      glInfo = glInfo,
      codecInfo = codecInfo,
      ramInfo = ramInfo,
      probeDurationMs = totalDurationMs,
    )
  }

  private fun queryRamInfo(): RamCapabilityInfo =
    runCatching {
      val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      val memInfo = ActivityManager.MemoryInfo()
      am?.getMemoryInfo(memInfo)
      val totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(512L)
      val availMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(128L)
      val lowRam = am?.isLowRamDevice == true
      RamCapabilityInfo(
        totalRamMb = totalMb,
        availableRamMb = availMb,
        isLowRamDevice = lowRam,
      )
    }.getOrElse {
      RamCapabilityInfo(totalRamMb = 4096L, availableRamMb = 2048L, isLowRamDevice = false)
    }

  private fun queryCodecCapabilities(): CodecCapabilityInfo =
    runCatching {
      val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
      var hwHevcEncode = false
      var hwHevcDecode = false
      var hwH264Encode = false
      var hwH264Decode = false
      var supports4k60Decode = false
      var supports1080p60Encode = false
      var supports4k60Encode = false
      var maxConcurrentDecoders = 1
      val hwNames = linkedSetOf<String>()

      for (info in codecInfos) {
        if (!isHardwareAcceleratedCodec(info)) continue
        for (type in info.supportedTypes) {
          val mime = type.lowercase()
          val isHevc = mime == "video/hevc"
          val isAvc = mime == "video/avc"
          if (!isHevc && !isAvc) continue

          val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull()
          val videoCaps = caps?.videoCapabilities
          if (info.isEncoder) {
            hwNames += info.name
            if (isHevc) hwHevcEncode = true
            if (isAvc) hwH264Encode = true
            if (videoCaps != null) {
              val fhd60 =
                runCatching {
                  videoCaps.areSizeAndRateSupported(1080, 1920, 60.0) ||
                    videoCaps.areSizeAndRateSupported(1920, 1080, 60.0)
                }.getOrDefault(false)
              if (fhd60) supports1080p60Encode = true

              val uhd60 =
                runCatching {
                  videoCaps.areSizeAndRateSupported(2160, 3840, 60.0) ||
                    videoCaps.areSizeAndRateSupported(3840, 2160, 60.0)
                }.getOrDefault(false)
              if (uhd60) supports4k60Encode = true
            }
          } else {
            hwNames += info.name
            if (isHevc) hwHevcDecode = true
            if (isAvc) hwH264Decode = true
            if (videoCaps != null) {
              val uhd60Dec =
                runCatching {
                  videoCaps.areSizeAndRateSupported(3840, 2160, 60.0) ||
                    videoCaps.areSizeAndRateSupported(2160, 3840, 60.0)
                }.getOrDefault(false)
              if (uhd60Dec) supports4k60Decode = true
              val instances = runCatching { caps.maxSupportedInstances }.getOrDefault(2)
              if (instances > maxConcurrentDecoders) {
                maxConcurrentDecoders = instances
              }
            }
          }
        }
      }

      CodecCapabilityInfo(
        supportsHwHevcEncode = hwHevcEncode,
        supportsHwHevcDecode = hwHevcDecode,
        supportsHwH264Encode = hwH264Encode,
        supportsHwH264Decode = hwH264Decode,
        supports4k60Decode = supports4k60Decode,
        supports1080p60Encode = supports1080p60Encode,
        supports4k60Encode = supports4k60Encode,
        maxConcurrentDecoderInstances = maxConcurrentDecoders.coerceIn(1, 32),
        hardwareCodecNames = hwNames.take(12),
      )
    }.getOrElse {
      CodecCapabilityInfo(
        supportsHwH264Encode = true,
        supportsHwH264Decode = true,
      )
    }

  private fun queryGlCapabilitiesFast(timeoutMs: Long): GlCapabilityInfo {
    val deadlineNs = System.nanoTime() + timeoutMs * 1_000_000L

    // Fast path: if a GL context is already bound on the calling thread, query directly.
    val currentContext = runCatching { EGL14.eglGetCurrentContext() }.getOrNull()
    if (currentContext != null && currentContext != EGL14.EGL_NO_CONTEXT) {
      readBoundGlCapabilities(sampledViaEgl = true)?.let { return it }
    }

    // Bounded temporary 1x1 pbuffer EGL14 probe.
    var display: EGLDisplay? = null
    var context: EGLContext? = null
    var surface: EGLSurface? = null
    var prevDisplay: EGLDisplay? = null
    var prevDrawSurface: EGLSurface? = null
    var prevReadSurface: EGLSurface? = null
    var prevContext: EGLContext? = null

    return try {
      prevDisplay = runCatching { EGL14.eglGetCurrentDisplay() }.getOrNull()
      prevDrawSurface = runCatching { EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) }.getOrNull()
      prevReadSurface = runCatching { EGL14.eglGetCurrentSurface(EGL14.EGL_READ) }.getOrNull()
      prevContext = runCatching { EGL14.eglGetCurrentContext() }.getOrNull()

      val noDisplay: EGLDisplay? = runCatching { EGL14.EGL_NO_DISPLAY }.getOrNull()
      val noContext: EGLContext? = runCatching { EGL14.EGL_NO_CONTEXT }.getOrNull()
      val noSurface: EGLSurface? = runCatching { EGL14.EGL_NO_SURFACE }.getOrNull()

      display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
      if (display == null || display == noDisplay || System.nanoTime() > deadlineNs) {
        return inferGlFallbackFromDeviceConfig()
      }
      val version = IntArray(2)
      if (!EGL14.eglInitialize(display, version, 0, version, 1) || System.nanoTime() > deadlineNs) {
        return inferGlFallbackFromDeviceConfig()
      }
      val attribs =
        intArrayOf(
          EGL14.EGL_RED_SIZE, 8,
          EGL14.EGL_GREEN_SIZE, 8,
          EGL14.EGL_BLUE_SIZE, 8,
          EGL14.EGL_ALPHA_SIZE, 8,
          EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
          EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
          EGL14.EGL_NONE,
        )
      val configs = arrayOfNulls<EGLConfig>(1)
      val numConfigs = IntArray(1)
      if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
        return inferGlFallbackFromDeviceConfig()
      }
      val config = configs[0] ?: return inferGlFallbackFromDeviceConfig()

      // Try GLES 3.0 first, fallback to GLES 2.0
      context =
        EGL14.eglCreateContext(
          display,
          config,
          EGL14.EGL_NO_CONTEXT,
          intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
          0,
        )
      if (context == null || context == noContext) {
        context =
          EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0,
          )
      }
      if (context == null || context == noContext || System.nanoTime() > deadlineNs) {
        return inferGlFallbackFromDeviceConfig()
      }

      surface =
        EGL14.eglCreatePbufferSurface(
          display,
          config,
          intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
          0,
        )
      if (surface == null ||
        surface == noSurface ||
        !EGL14.eglMakeCurrent(display, surface, surface, context)
      ) {
        return inferGlFallbackFromDeviceConfig()
      }

      readBoundGlCapabilities(sampledViaEgl = true) ?: inferGlFallbackFromDeviceConfig()
    } catch (_: Throwable) {
      inferGlFallbackFromDeviceConfig()
    } finally {
      runCatching {
        val noDisplay: EGLDisplay? = runCatching { EGL14.EGL_NO_DISPLAY }.getOrNull()
        val noContext: EGLContext? = runCatching { EGL14.EGL_NO_CONTEXT }.getOrNull()
        val noSurface: EGLSurface? = runCatching { EGL14.EGL_NO_SURFACE }.getOrNull()
        if (prevDisplay != null && prevDisplay != noDisplay && prevContext != null && prevContext != noContext) {
          EGL14.eglMakeCurrent(prevDisplay, prevDrawSurface ?: noSurface, prevReadSurface ?: noSurface, prevContext)
        } else if (display != null && display != noDisplay) {
          EGL14.eglMakeCurrent(display, noSurface, noSurface, noContext)
        }
        if (display != null && display != noDisplay && surface != null && surface != noSurface) {
          EGL14.eglDestroySurface(display, surface)
        }
        if (display != null && display != noDisplay && context != null && context != noContext) {
          EGL14.eglDestroyContext(display, context)
        }
        if (display != null && display != noDisplay) {
          EGL14.eglTerminate(display)
        }
      }
    }
  }

  private fun readBoundGlCapabilities(sampledViaEgl: Boolean): GlCapabilityInfo? =
    runCatching {
      val renderer = GLES20.glGetString(GLES20.GL_RENDERER)?.takeIf { it.isNotBlank() } ?: return null
      val version = GLES20.glGetString(GLES20.GL_VERSION).orEmpty()
      val maxTexArr = IntArray(1)
      GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
      val maxTextureSize = maxTexArr[0].takeIf { it > 0 } ?: 4096

      val range = IntArray(2)
      val precision = IntArray(1)
      GLES20.glGetShaderPrecisionFormat(
        GLES20.GL_FRAGMENT_SHADER,
        GLES20.GL_HIGH_FLOAT,
        range,
        0,
        precision,
        0,
      )
      val supportsEs3 = version.contains("OpenGL ES 3.", ignoreCase = true)
      val supportsHighp = precision[0] > 0 || supportsEs3

      GlCapabilityInfo(
        glRenderer = renderer,
        glVersion = version.ifBlank { "OpenGL ES 3.0" },
        maxTextureSize = maxTextureSize,
        supportsEs3 = supportsEs3,
        supportsHighpFragment = supportsHighp,
        sampledViaEgl = sampledViaEgl,
      )
    }.getOrNull()

  private fun inferGlFallbackFromDeviceConfig(): GlCapabilityInfo {
    val am = runCatching { appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
    val glEsVersion = runCatching { am?.deviceConfigurationInfo?.reqGlEsVersion }.getOrNull() ?: 0x00030000
    val major = (glEsVersion shr 16) and 0xFFFF
    val minor = glEsVersion and 0xFFFF
    val supportsEs3 = major >= 3
    val hw: String? = runCatching { Build.HARDWARE }.getOrNull()
    val gpuHint =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val soc: String? = runCatching { Build.SOC_MODEL }.getOrNull()
        soc?.takeIf { it.isNotBlank() && it != "unknown" }
          ?: hw?.takeIf { it.isNotBlank() && it != "unknown" }
          ?: "Android GPU"
      } else {
        hw?.takeIf { it.isNotBlank() && it != "unknown" } ?: "Android GPU"
      }
    return GlCapabilityInfo(
      glRenderer = "GPU ($gpuHint)",
      glVersion = "OpenGL ES $major.$minor",
      maxTextureSize = if (supportsEs3) 8192 else 4096,
      supportsEs3 = supportsEs3,
      supportsHighpFragment = supportsEs3,
      sampledViaEgl = false,
    )
  }

  private fun isHardwareAcceleratedCodec(info: MediaCodecInfo): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      if (info.isHardwareAccelerated) return true
      if (info.isSoftwareOnly) return false
    }
    val lower = info.name.lowercase()
    return !lower.startsWith("omx.google.") &&
      !lower.startsWith("c2.android.") &&
      !lower.contains(".sw.") &&
      !lower.contains("ffmpeg")
  }
}

/**
 * Profiles GPU/OpenGL ES, MediaCodec HW capabilities, and RAM at startup in <50 ms,
 * classifies the device into [HardwarePerformanceTier], unlocks studio capabilities
 * (60 fps 4K/1080p, `highp` fragment shaders, 512 MB–1 GB caches), and supports manual override.
 */
class DeviceCapabilityProfiler(
  private val dataSource: HardwareProbeDataSource,
) {
  constructor(context: Context) : this(AndroidHardwareProbeDataSource(context))

  @Volatile
  private var cachedInspection: RawHardwareInspection? = null

  @Volatile
  var lastReport: HardwareProfileReport = HardwareProfileReport()
    private set

  fun profile(
    overrideMode: HardwareTierOverride = HardwareTierOverride.AUTO,
    forceReprobe: Boolean = false,
  ): HardwareProfileReport {
    val inspection =
      if (forceReprobe || cachedInspection == null) {
        dataSource.inspect(budgetTimeoutMs = 45L).also { cachedInspection = it }
      } else {
        cachedInspection!!
      }

    val detectedTier = classifyTier(inspection)
    val effectiveTier =
      when (overrideMode) {
        HardwareTierOverride.AUTO -> detectedTier
        HardwareTierOverride.ULTRA_FLAGSHIP -> HardwarePerformanceTier.ULTRA_FLAGSHIP
        HardwareTierOverride.BALANCED -> HardwarePerformanceTier.BALANCED
        HardwareTierOverride.SAFE_BASIC -> HardwarePerformanceTier.SAFE_BASIC
      }

    val cacheBudgetBytes = computeUnlockedCacheBudgetBytes(effectiveTier, inspection.ramInfo.totalRamMb)
    val useHighp =
      when (effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP ->
          inspection.glInfo.supportsHighpFragment || overrideMode == HardwareTierOverride.ULTRA_FLAGSHIP
        HardwarePerformanceTier.BALANCED,
        HardwarePerformanceTier.SAFE_BASIC,
        -> false
      }

    val report =
      HardwareProfileReport(
        detectedTier = detectedTier,
        effectiveTier = effectiveTier,
        overrideMode = overrideMode,
        probeDurationMs = inspection.probeDurationMs,
        totalRamMb = inspection.ramInfo.totalRamMb,
        availableRamMb = inspection.ramInfo.availableRamMb,
        isLowRamDevice = inspection.ramInfo.isLowRamDevice,
        glInfo = inspection.glInfo,
        codecInfo = inspection.codecInfo,
        unlockedCacheBudgetBytes = cacheBudgetBytes,
        useHighpShaders = useHighp,
        maxRecommendedFps = effectiveTier.targetMaxFps,
        maxRecommendedShortSidePx = effectiveTier.maxRecommendedShortSidePx,
        maxSimultaneousFx = effectiveTier.maxSimultaneousFx,
      )
    lastReport = report
    return report
  }

  /**
   * Pushes the resolved hardware profile into active runtime systems:
   * GLSL shader precision (`highp` vs `mediump`), LUT GPU texture LRU cache,
   * video thumbnail LRU cache, audio waveform cache, and telemetry budgets.
   */
  fun applyToRuntimeCaches(
    report: HardwareProfileReport,
    thumbnailCache: VideoThumbnailCache? = null,
    waveformCache: AudioWaveformCache? = null,
  ) {
    TurboShaderPrecisionConfig.useHighpPrecision = report.useHighpShaders
    val deviceProfile = report.toDeviceProfile()

    val totalBudgetBytes = report.unlockedCacheBudgetBytes
    val lutBudgetBytes =
      when (report.effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> (totalBudgetBytes * 20L / 100L).coerceIn(64L * MB, 256L * MB)
        HardwarePerformanceTier.BALANCED -> 32L * MB
        HardwarePerformanceTier.SAFE_BASIC -> 12L * MB
      }
    val thumbAndBitmapBudgetBytes = (totalBudgetBytes - lutBudgetBytes).coerceAtLeast(16L * MB)

    LutPresetTextureCache.configureBudgetBytes(lutBudgetBytes)
    com.example.core.media.engine.CompositionCompiler.TimelineGraphicOverlayBitmapOverlay.configureBitmapCacheBudgetBytes(
      thumbAndBitmapBudgetBytes,
    )
    com.example.ui.editor.OverlayPreviewBitmapCache.configureBudgetBytes(
      minOf(24L * MB, thumbAndBitmapBudgetBytes / 3L),
    )
    thumbnailCache?.updateBudgetKb(
      targetKb = (thumbAndBitmapBudgetBytes / 1024L).toInt().coerceAtLeast(4 * 1024),
      profile = deviceProfile,
    )
    waveformCache?.trimToProfile(deviceProfile)
    EngineTelemetryTracker.updateBitmapCacheStats(
      usedBytes = EngineTelemetryTracker.snapshot().bitmapCacheBytes,
      budgetBytes = thumbAndBitmapBudgetBytes,
    )
  }

  companion object {
    private const val MB = 1024L * 1024L

    fun classifyTier(inspection: RawHardwareInspection): HardwarePerformanceTier {
      val ram = inspection.ramInfo
      val gl = inspection.glInfo
      val codec = inspection.codecInfo

      val hasAnyHwVideoDecode =
        codec.supportsHwH264Decode || codec.supportsHwHevcDecode || codec.supports4k60Decode
      if (ram.isLowRamDevice || ram.totalRamMb < 3_200L || !hasAnyHwVideoDecode) {
        return HardwarePerformanceTier.SAFE_BASIC
      }

      val isFlagshipRam = ram.totalRamMb >= 7_000L && ram.availableRamMb >= 1_200L
      val isFlagshipGpu = gl.supportsEs3 && gl.supportsHighpFragment && gl.maxTextureSize >= 4096
      val isFlagshipCodec =
        (codec.supportsHwHevcEncode || codec.supports4k60Decode) &&
          (codec.supports1080p60Encode || codec.supports4k60Encode || codec.maxConcurrentDecoderInstances >= 4)

      return if (isFlagshipRam && isFlagshipGpu && isFlagshipCodec) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP
      } else {
        HardwarePerformanceTier.BALANCED
      }
    }

    fun computeUnlockedCacheBudgetBytes(
      tier: HardwarePerformanceTier,
      totalRamMb: Long,
    ): Long =
      when (tier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> {
          // Scales seamlessly between 512 MB (8 GB devices) and 1 GB (12+ GB flagship devices)
          val mb =
            when {
              totalRamMb >= 11_000L -> 1024L
              totalRamMb >= 9_000L -> 768L
              else -> 512L
            }
          mb * MB
        }
        HardwarePerformanceTier.BALANCED -> max(128L, tier.defaultCacheBudgetMb.toLong()) * MB
        HardwarePerformanceTier.SAFE_BASIC -> tier.defaultCacheBudgetMb.toLong() * MB
      }
  }
}
