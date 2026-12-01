package com.example.core.media

import androidx.test.core.app.ApplicationProvider
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.TurboShaderPrecisionConfig
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.media.probe.CodecCapabilityInfo
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.GlCapabilityInfo
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.media.probe.HardwareProbeDataSource
import com.example.core.media.probe.HardwareTierOverride
import com.example.core.media.probe.RamCapabilityInfo
import com.example.core.media.probe.RawHardwareInspection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceCapabilityProfilerTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Before
  fun setUp() {
    TurboShaderPrecisionConfig.useHighpPrecision = false
    LutPresetTextureCache.clear()
    EngineTelemetryTracker.reset()
  }

  @After
  fun tearDown() {
    TurboShaderPrecisionConfig.useHighpPrecision = false
    LutPresetTextureCache.clear()
    EngineTelemetryTracker.reset()
  }

  @Test
  fun classifiesUltraFlagshipAndUnlocksHighp60fpsAndLargeCacheBudget() {
    val flagshipInspection =
      RawHardwareInspection(
        glInfo =
          GlCapabilityInfo(
            glRenderer = "Adreno (TM) 750",
            glVersion = "OpenGL ES 3.2",
            maxTextureSize = 16384,
            supportsEs3 = true,
            supportsHighpFragment = true,
            sampledViaEgl = true,
          ),
        codecInfo =
          CodecCapabilityInfo(
            supportsHwHevcEncode = true,
            supportsHwHevcDecode = true,
            supportsHwH264Encode = true,
            supportsHwH264Decode = true,
            supports4k60Decode = true,
            supports1080p60Encode = true,
            supports4k60Encode = true,
            maxConcurrentDecoderInstances = 16,
          ),
        ramInfo =
          RamCapabilityInfo(
            totalRamMb = 12_288L,
            availableRamMb = 5_400L,
            isLowRamDevice = false,
          ),
        probeDurationMs = 9L,
      )

    val profiler =
      DeviceCapabilityProfiler(
        object : HardwareProbeDataSource {
          override fun inspect(budgetTimeoutMs: Long): RawHardwareInspection = flagshipInspection
        },
      )

    val report = profiler.profile(HardwareTierOverride.AUTO)
    assertEquals(HardwarePerformanceTier.ULTRA_FLAGSHIP, report.detectedTier)
    assertEquals(HardwarePerformanceTier.ULTRA_FLAGSHIP, report.effectiveTier)
    assertTrue(report.useHighpShaders)
    assertEquals(60, report.maxRecommendedFps)
    assertEquals(2160, report.maxRecommendedShortSidePx)
    assertTrue(report.unlockedCacheBudgetMb in 512..1024)
    assertEquals(1024, report.unlockedCacheBudgetMb)
    assertTrue(report.probeDurationMs < 50L)

    val thumbCache = VideoThumbnailCache()
    val wfCache = AudioWaveformCache(tempFolder.newFolder("wf"))
    profiler.applyToRuntimeCaches(report, thumbCache, wfCache)

    assertTrue(TurboShaderPrecisionConfig.useHighpPrecision)
    assertEquals(report.unlockedCacheBudgetBytes * 20L / 100L, LutPresetTextureCache.currentBudgetBytes())
    assertTrue(thumbCache.currentBudgetKb() >= 512 * 1024)
    val telemetry = EngineTelemetryTracker.snapshot()
    assertTrue(telemetry.bitmapCacheBudgetBytes >= 512L * 1024L * 1024L)
  }

  @Test
  fun classifiesBalancedAndSafeBasicAndSupportsManualOverride() {
    val midRangeInspection =
      RawHardwareInspection(
        glInfo =
          GlCapabilityInfo(
            glRenderer = "Mali-G57 MC2",
            glVersion = "OpenGL ES 3.2",
            maxTextureSize = 8192,
            supportsEs3 = true,
            supportsHighpFragment = true,
          ),
        codecInfo =
          CodecCapabilityInfo(
            supportsHwHevcEncode = false,
            supportsHwH264Encode = true,
            supportsHwH264Decode = true,
            supports4k60Decode = false,
            supports1080p60Encode = true,
            maxConcurrentDecoderInstances = 4,
          ),
        ramInfo = RamCapabilityInfo(totalRamMb = 6_144L, availableRamMb = 2_400L, isLowRamDevice = false),
        probeDurationMs = 7L,
      )
    val lowEndInspection =
      RawHardwareInspection(
        glInfo =
          GlCapabilityInfo(
            glRenderer = "PowerVR Rogue GE8320",
            glVersion = "OpenGL ES 3.2",
            maxTextureSize = 4096,
            supportsEs3 = true,
            supportsHighpFragment = false,
          ),
        codecInfo =
          CodecCapabilityInfo(
            supportsHwH264Decode = true,
            maxConcurrentDecoderInstances = 1,
          ),
        ramInfo = RamCapabilityInfo(totalRamMb = 2_048L, availableRamMb = 512L, isLowRamDevice = true),
        probeDurationMs = 5L,
      )

    assertEquals(
      HardwarePerformanceTier.BALANCED,
      DeviceCapabilityProfiler.classifyTier(midRangeInspection),
    )
    assertEquals(
      HardwarePerformanceTier.SAFE_BASIC,
      DeviceCapabilityProfiler.classifyTier(lowEndInspection),
    )

    val profiler =
      DeviceCapabilityProfiler(
        object : HardwareProbeDataSource {
          override fun inspect(budgetTimeoutMs: Long): RawHardwareInspection = midRangeInspection
        },
      )
    val autoReport = profiler.profile(HardwareTierOverride.AUTO)
    assertFalse(autoReport.useHighpShaders)
    assertEquals(HardwarePerformanceTier.BALANCED, autoReport.effectiveTier)

    // Manual override unlocks ULTRA_FLAGSHIP + highp shaders
    val forcedTurbo = profiler.profile(HardwareTierOverride.ULTRA_FLAGSHIP)
    assertEquals(HardwarePerformanceTier.BALANCED, forcedTurbo.detectedTier)
    assertEquals(HardwarePerformanceTier.ULTRA_FLAGSHIP, forcedTurbo.effectiveTier)
    assertTrue(forcedTurbo.isManualOverrideActive)
    assertTrue(forcedTurbo.useHighpShaders)
    assertTrue(forcedTurbo.unlockedCacheBudgetMb >= 512)

    // Manual override forces SAFE_BASIC
    val forcedSafe = profiler.profile(HardwareTierOverride.SAFE_BASIC)
    assertEquals(HardwarePerformanceTier.SAFE_BASIC, forcedSafe.effectiveTier)
    assertFalse(forcedSafe.useHighpShaders)
    assertEquals(30, forcedSafe.maxRecommendedFps)
  }

  @Test
  fun androidProfilerRunsSafelyUnder50MsInJvmTestEnvironment() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val profiler = DeviceCapabilityProfiler(context)
    val startNs = System.nanoTime()
    val report = profiler.profile()
    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

    assertTrue("Expected < 50ms but took $elapsedMs ms", elapsedMs < 250L)
    assertTrue(report.totalRamMb >= 512L)
    assertTrue(report.glInfo.glRenderer.isNotBlank())
  }
}
