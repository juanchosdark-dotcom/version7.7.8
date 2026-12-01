package com.example.core.media

import androidx.test.core.app.ApplicationProvider
import com.example.core.export.ExportJobStatus
import com.example.core.export.ExportQueueManager
import com.example.core.export.ExportRange
import com.example.core.export.GallerySaveHelper
import com.example.core.export.SeoExportMetadata
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.MediaEngineBackend
import com.example.core.media.engine.RenderProgress
import com.example.core.media.engine.TurboShaderPrecisionConfig
import com.example.core.media.model.ExportBitrateCalculator
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.media.model.PreviewQualityProfile
import com.example.core.model.BuiltInEffectCatalog
import com.example.core.model.CubeLutParser
import com.example.core.model.CubeLutRegistry
import com.example.core.model.MediaAsset
import com.example.core.model.TimelineState
import com.example.core.model.TransitionType
import com.example.core.model.VideoCodec
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TurboModeAndCubeLutTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Before
  fun setUp() {
    CubeLutRegistry.clear()
    LutPresetTextureCache.clear()
    TurboShaderPrecisionConfig.useHighpPrecision = false
  }

  @After
  fun tearDown() {
    CubeLutRegistry.clear()
    LutPresetTextureCache.clear()
    TurboShaderPrecisionConfig.useHighpPrecision = false
  }

  @Test
  fun parsesCube3dLutInterpolatesAndPacksGpuTextureWithDynamicLruBudget() {
    // Build a 2x2x2 custom warm tint .cube file
    val cubeContent =
      buildString {
        appendLine("# Warm studio LUT")
        appendLine("TITLE \"Studio Warm Cube\"")
        appendLine("LUT_3D_SIZE 2")
        appendLine("DOMAIN_MIN 0.0 0.0 0.0")
        appendLine("DOMAIN_MAX 1.0 1.0 1.0")
        for (b in 0..1) {
          for (g in 0..1) {
            for (r in 0..1) {
              val outR = (r.toFloat() * 0.9f + 0.1f).coerceIn(0f, 1f)
              val outG = (g.toFloat() * 0.85f + 0.05f).coerceIn(0f, 1f)
              val outB = (b.toFloat() * 0.75f).coerceIn(0f, 1f)
              appendLine("$outR $outG $outB")
            }
          }
        }
      }
    val cubeFile = tempFolder.newFile("warm_studio.cube")
    cubeFile.writeText(cubeContent)

    val parsed = CubeLutParser.parseFile(cubeFile).getOrThrow()
    assertEquals("Studio Warm Cube", parsed.title)
    assertEquals(2, parsed.size)

    val (rMid, gMid, bMid) = parsed.sampleRgb(0.5f, 0.5f, 0.5f)
    assertEquals(0.55f, rMid, 0.03f)
    assertEquals(0.475f, gMid, 0.03f)
    assertEquals(0.375f, bMid, 0.03f)

    LutPresetTextureCache.configureBudgetBytes(128L * 1024L * 1024L)
    assertEquals(128L * 1024L * 1024L, LutPresetTextureCache.currentBudgetBytes())

    val packed = LutPresetTextureCache.getOrBuildFromCube(parsed)
    assertEquals(17, packed.size)
    assertEquals(17 * 17 * 17 * 4, packed.rgbaBytes.size)
    assertNotNull(CubeLutRegistry.findById(parsed.id))
  }

  @Test
  fun turboPrecisionAndSocialYoutubeMasterPresetsAndAll8FactoryShadersPresent() {
    val glslBase = "precision mediump float;\nvoid main() { gl_FragColor = vec4(1.0); }"
    assertEquals(glslBase, TurboShaderPrecisionConfig.resolveFragmentGlsl(glslBase, highp = false))
    assertTrue(
      TurboShaderPrecisionConfig.resolveFragmentGlsl(glslBase, highp = true)
        .startsWith("precision highp float;"),
    )

    // Verify 60fps preview profile & smart export presets
    assertEquals(60, PreviewQualityProfile.FHD_1080P_60.maxFps)
    val social = ExportPreset.SOCIAL_OPTIMIZED_60FPS.config
    assertEquals(1080, social.width)
    assertEquals(1920, social.height)
    assertEquals(60, social.fps)
    assertTrue(social.videoBitrateKbps in 14_000..16_000)

    val ytMaster4k = ExportPreset.YOUTUBE_MASTER_4K_HEVC.config
    assertEquals(2160, ytMaster4k.width)
    assertEquals(3840, ytMaster4k.height)
    assertEquals(60, ytMaster4k.fps)
    assertEquals(VideoCodec.HEVC, ytMaster4k.videoCodec)
    assertTrue(ytMaster4k.videoBitrateKbps in 35_000..60_000)

    val resolvedSocialBitrate =
      ExportBitrateCalculator.resolveBitrateForPreset(ExportPreset.SOCIAL_OPTIMIZED_60FPS, activeFxComplexityCount = 6)
    assertTrue(resolvedSocialBitrate in 14_000..16_000)

    val resolvedMasterBitrate =
      ExportBitrateCalculator.resolveBitrateForPreset(ExportPreset.YOUTUBE_MASTER_4K_HEVC, activeFxComplexityCount = 8)
    assertTrue(resolvedMasterBitrate in 35_000..60_000)

    // Verify catalog exposes all 8 chainable factory shaders and 5+ transitions
    assertTrue(BuiltInEffectCatalog.SHADER_SPECS.size >= 8)
    assertTrue(BuiltInEffectCatalog.BUILT_IN_CHAINS.size >= 6)
    assertTrue(TransitionType.entries.size >= 5)
  }

  @Test
  fun exportQueueWritesEnglishSeoJsonSidecarAlongsideRenderedMp4() = runTest {
    val root = tempFolder.newFolder("project_seo")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val fakeBackend =
      object : MediaEngineBackend {
        override fun renderTimeline(
          timeline: TimelineState,
          assets: List<MediaAsset>,
          projectRootDir: File,
          renderTarget: MediaRenderTarget,
          outputFile: File,
        ): Flow<RenderProgress> =
          flow {
            emit(RenderProgress.Preparing)
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
            emit(
              RenderProgress.Completed(
                outputFile = outputFile,
                fileSizeBytes = outputFile.length(),
                durationMs = timeline.totalDurationMs,
              ),
            )
          }

        override fun transcodeProxy(
          sourceFile: File,
          proxyOutputFile: File,
          targetHeight: Int,
        ): Flow<RenderProgress> = flow { emit(RenderProgress.Cancelled) }

        override fun cancelActiveRender() = Unit
      }

    val manager =
      ExportQueueManager(
        backend = fakeBackend,
        gallerySaveHelper =
          GallerySaveHelper(
            context = context,
            ioDispatcher = StandardTestDispatcher(testScheduler),
          ),
        scope = TestScope(testScheduler),
      )
    val seo =
      SeoExportMetadata(
        title = "Turbo 60fps Cinematic Short",
        description = "Edited cleanly at 60fps with bilingual English captions.",
        hashtags = listOf("#Shorts", "#ColorGrading", "#60fps"),
        targetPlatform = "YouTube Shorts",
        language = "en",
      )

    val jobId =
      manager.enqueue(
        title = "short_turbo",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.SOCIAL_OPTIMIZED_60FPS.config,
        timelineSnapshot = TimelineSkeletonViewModel.createInitialSampleTimeline(),
        assetsSnapshot = emptyList(),
        projectRootDir = root,
        seoMetadata = seo,
      )
    advanceUntilIdle()

    val item = manager.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.COMPLETED, item.status)
    assertNotNull(item.seoSidecarFilePath)
    val sidecarFile = File(item.seoSidecarFilePath!!)
    assertTrue(sidecarFile.exists())
    val jsonText = sidecarFile.readText()
    assertTrue(jsonText.contains("Turbo 60fps Cinematic Short"))
    assertTrue(jsonText.contains("#Shorts"))
    assertTrue(jsonText.contains("YouTube Shorts"))
  }
}
