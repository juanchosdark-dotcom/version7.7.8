package com.example.core.media

import android.graphics.Bitmap
import androidx.media3.common.Effect
import androidx.media3.effect.MatrixTransformation
import com.example.core.media.audio.AudioFadeCurve
import com.example.core.media.audio.AudioTrackMixer
import com.example.core.media.engine.AdaptiveSharpenZoomBlurGlEffect
import com.example.core.media.engine.ChromaticGlitchGlEffect
import com.example.core.media.engine.CinematicFinishGlEffect
import com.example.core.media.engine.CompiledCompositionResult
import com.example.core.media.engine.CompositionCompiler
import com.example.core.media.engine.DynamicLiveColorGradingGlEffect
import com.example.core.media.engine.ExportBitmapLifecycleGuard
import com.example.core.media.engine.KeyframeMedia3Effects
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.Media3EngineBackend
import com.example.core.media.engine.PlannedMediaSource
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.engine.TransitionVisualMath
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.model.ExportBitrateCalculator
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.model.BuiltInEffectCatalog
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.ClipTransition
import com.example.core.model.ColorGradeBounds
import com.example.core.model.ColorGradingEngine
import com.example.core.model.ExportConfig
import com.example.core.model.ExportQualityTier
import com.example.core.model.ExportResolutionOption
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.ShaderEffectType
import com.example.core.model.SpeedCurvePoint
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.TransitionType
import com.example.core.model.VideoClipConfig
import com.example.core.model.VideoCodec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TurboEngineAndEffectsTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Before
  fun setUp() {
    EngineTelemetryTracker.reset()
    ExportBitmapLifecycleGuard.resetForTesting()
    LutPresetTextureCache.clear()
  }

  @After
  fun tearDown() {
    LutPresetTextureCache.clear()
    ExportBitmapLifecycleGuard.resetForTesting()
    EngineTelemetryTracker.reset()
  }

  @Test
  fun exportBitrateCalculator_scalesAcrossResolutionsFpsCodecAndComplexity() {
    val cfg720_24_std =
      ExportBitrateCalculator.buildCustomExportConfig(
        resolution = ExportResolutionOption.HD_720P,
        isVertical = true,
        fps = 24,
        videoCodec = VideoCodec.H264,
        qualityTier = ExportQualityTier.STANDARD,
        activeFxComplexityCount = 0,
      )
    val cfg1080_30_high =
      ExportBitrateCalculator.buildCustomExportConfig(
        resolution = ExportResolutionOption.FHD_1080P,
        isVertical = true,
        fps = 30,
        videoCodec = VideoCodec.H264,
        qualityTier = ExportQualityTier.HIGH,
        activeFxComplexityCount = 0,
      )
    val cfg4k_60_ultra =
      ExportBitrateCalculator.buildCustomExportConfig(
        resolution = ExportResolutionOption.UHD_4K,
        isVertical = false,
        fps = 60,
        videoCodec = VideoCodec.H264,
        qualityTier = ExportQualityTier.ULTRA,
        activeFxComplexityCount = 4,
      )
    val cfg4k_60_hevc =
      ExportBitrateCalculator.buildCustomExportConfig(
        resolution = ExportResolutionOption.UHD_4K,
        isVertical = false,
        fps = 60,
        videoCodec = VideoCodec.HEVC,
        qualityTier = ExportQualityTier.ULTRA,
        activeFxComplexityCount = 4,
      )

    assertEquals(720 to 1280, cfg720_24_std.width to cfg720_24_std.height)
    assertEquals(24, cfg720_24_std.fps)
    assertEquals(1080 to 1920, cfg1080_30_high.width to cfg1080_30_high.height)
    assertEquals(3840 to 2160, cfg4k_60_ultra.width to cfg4k_60_ultra.height)
    assertTrue(cfg720_24_std.videoBitrateKbps < cfg1080_30_high.videoBitrateKbps)
    assertTrue(cfg1080_30_high.videoBitrateKbps < cfg4k_60_ultra.videoBitrateKbps)
    assertTrue(cfg4k_60_hevc.videoBitrateKbps < cfg4k_60_ultra.videoBitrateKbps)
  }

  @Test
  fun hardwareFallbackLadder_stepsDown4kTo1080pThen60fpsTo30fpsThenHevcToH264() {
    val start4k60Hevc = ExportPreset.UHD_4K_HEVC.config
    val step1 = Media3EngineBackend.computeNextHardwareFallbackConfig(start4k60Hevc)
    assertNotNull(step1)
    assertEquals(1080, step1!!.first.width)
    assertEquals(1920, step1.first.height)
    assertEquals(60, step1.first.fps)
    assertTrue(step1.second.contains("4K"))

    val step2 = Media3EngineBackend.computeNextHardwareFallbackConfig(step1.first)
    assertNotNull(step2)
    assertEquals(30, step2!!.first.fps)
    assertTrue(step2.second.contains("60 fps"))

    val step3 = Media3EngineBackend.computeNextHardwareFallbackConfig(step2.first)
    assertNotNull(step3)
    assertEquals(VideoCodec.H264, step3!!.first.videoCodec)
    assertTrue(step3.second.contains("H.264"))

    val step4 = Media3EngineBackend.computeNextHardwareFallbackConfig(step3.first)
    assertNull(step4)
  }

  @Test
  fun builtInEffectCatalog_registersAll8ShadersAndAppliesChainNonDestructively() {
    assertEquals(8, BuiltInEffectCatalog.SHADER_SPECS.size)
    val registeredTypes = BuiltInEffectCatalog.SHADER_SPECS.map { it.type }.toSet()
    assertEquals(ShaderEffectType.entries.toSet(), registeredTypes)

    val cineChain = BuiltInEffectCatalog.findChainById("chain_cine_kodak")
    assertNotNull(cineChain)
    val applied = cineChain!!.applyToVideoConfig(VideoClipConfig())
    assertEquals("kodak_2383", applied.lutPresetId)
    assertTrue(applied.filmGrain > 0.1f)
    assertTrue(applied.highlightGlow > 0.1f)
    assertTrue(applied.sCurveContrast > 0.1f)
    assertTrue(applied.vignette > 0.1f)
  }

  @Test
  fun colorPipeline_sCurveContrastMatchesCpuEvaluation() {
    val cfg = VideoClipConfig(sCurveContrast = 0.6f)
    val pipeline = ColorGradingEngine.buildPipeline(videoCfg = cfg, adjustmentCfg = null)
    val darkOut = ColorGradingEngine.evaluatePixelThroughPipeline(0.2f, 0.2f, 0.2f, pipeline)
    val brightOut = ColorGradingEngine.evaluatePixelThroughPipeline(0.8f, 0.8f, 0.8f, pipeline)
    // S-Curve darkens shadows (< 0.2) and boosts highlights (> 0.8)
    assertTrue(darkOut[0] < 0.2f)
    assertTrue(brightOut[0] > 0.8f)
  }

  @Test
  fun keyframeEvaluator_supportsCubicBezierAndShaderInterpolation() {
    val clip =
      TimelineClip(
        clipId = "v1",
        trackId = "t1",
        kind = ClipKind.VIDEO,
        label = "clip",
        timelineStartMs = 0L,
        timelineEndMs = 2_000L,
        sourceInMs = 0L,
        sourceOutMs = 2_000L,
        assetId = "a1",
        videoConfig =
          VideoClipConfig(
            keyframes =
              listOf(
                ClipKeyframe(
                  keyframeId = "k0",
                  offsetMs = 0L,
                  scale = 1.0f,
                  interpolation = KeyframeInterpolation.CUBIC_BEZIER,
                  bezierX1 = 0.16f,
                  bezierY1 = 1.0f,
                  bezierX2 = 0.30f,
                  bezierY2 = 1.0f,
                  filmGrain = 0.0f,
                  highlightGlow = 0.0f,
                  sCurveContrast = 0.0f,
                ),
                ClipKeyframe(
                  keyframeId = "k1",
                  offsetMs = 1_000L,
                  scale = 2.0f,
                  filmGrain = 0.8f,
                  highlightGlow = 0.6f,
                  sCurveContrast = 0.5f,
                ),
              ),
          ),
      )

    val evalAt250 = clip.evaluatePropertiesAt(250L)
    // Snappy Bézier curve reaches > 1.5x well before linear midpoint (1.25x)
    assertTrue("Expected Bézier scale > 1.45, got ${evalAt250.scale}", evalAt250.scale > 1.45f)
    assertTrue(evalAt250.filmGrain > 0.35f)
    assertTrue(evalAt250.highlightGlow > 0.25f)
    assertTrue(evalAt250.sCurveContrast > 0.2f)

    // Effects builder attaches CinematicFinishGlEffect when keyframed filmGrain/highlightGlow exist
    val effects =
      KeyframeMedia3Effects.buildEffectsForClip(
        clip = clip,
        adjustment = null,
        sourceWidth = 1080,
        sourceHeight = 1920,
      )
    assertTrue(effects.any { it is CinematicFinishGlEffect })

    val sharpClip =
      clip.copy(
        videoConfig = VideoClipConfig(sharpen = 0.5f, radialBlur = 0.3f),
      )
    val sharpEffects =
      KeyframeMedia3Effects.buildEffectsForClip(
        clip = sharpClip,
        adjustment = null,
        sourceWidth = 1080,
        sourceHeight = 1920,
      )
    assertTrue(sharpEffects.any { it is AdaptiveSharpenZoomBlurGlEffect })
  }

  @Test
  fun equalPowerAudioCrossfade_maintainsConstantPowerSumOfSquares() {
    val dur = 1_000L
    val fadeInStart = 0L
    val fadeOutStart = 0L
    for (step in 0..10) {
      val tMs = step * 100L
      val gIn =
        AudioTrackMixer.computeFadeGain(
          clipRelativeMs = fadeInStart + tMs,
          clipDurationMs = dur,
          fadeInMs = dur,
          fadeOutMs = 0L,
          curve = AudioFadeCurve.EQUAL_POWER,
        )
      val gOut =
        AudioTrackMixer.computeFadeGain(
          clipRelativeMs = fadeOutStart + tMs,
          clipDurationMs = dur,
          fadeInMs = 0L,
          fadeOutMs = dur,
          curve = AudioFadeCurve.EQUAL_POWER,
        )
      val power = gIn * gIn + gOut * gOut
      assertTrue("Equal-power sum at $tMs ms expected ~1.0 but was $power", abs(power - 1f) < 0.015f)
      val expectedIn = sin((tMs.toDouble() / dur.toDouble()) * (PI * 0.5)).toFloat()
      assertEquals(expectedIn, gIn, 0.01f)
    }
  }

  @Test
  fun renderPlannerAndTransitionMath_wireOverlappingAudioAndNewTransitions() {
    val asset =
      MediaAsset(
        assetId = "a1",
        type = MediaType.VIDEO,
        displayName = "sample.mp4",
        relativePath = "media/sample.mp4",
        fingerprint = MediaFingerprint(128L, 10_000L, "sha", "video/mp4", 1080, 1920, 60f, hasAudio = true),
      )
    val dummyDir = File("/tmp")
    val clip1 =
      TimelineClip(
        clipId = "c1",
        trackId = "v1",
        kind = ClipKind.VIDEO,
        label = "A",
        timelineStartMs = 0L,
        timelineEndMs = 3_000L,
        sourceInMs = 0L,
        sourceOutMs = 3_000L,
        assetId = "a1",
        videoConfig =
          VideoClipConfig(
            transitionOut = ClipTransition(TransitionType.ZOOM_IN, durationMs = 600L),
          ),
      )
    val clip2 =
      TimelineClip(
        clipId = "c2",
        trackId = "v1",
        kind = ClipKind.VIDEO,
        label = "B",
        timelineStartMs = 3_000L,
        timelineEndMs = 6_000L,
        sourceInMs = 3_000L,
        sourceOutMs = 6_000L,
        assetId = "a1",
        videoConfig =
          VideoClipConfig(
            transitionIn = ClipTransition(TransitionType.SLIDE_UP, durationMs = 600L),
          ),
      )
    val timeline =
      TimelineState(
        tracks = listOf(Track("v1", TrackType.VIDEO, 0, "V1")),
        clips = listOf(clip1, clip2),
      )
    val plan =
      TimelineRenderPlanner.buildPlan(
        timeline = timeline,
        assets = listOf(asset),
        sourceResolver = { PlannedMediaSource(externalUri = "file:///tmp/${it.relativePath}") },
      )
    val overlap = plan.transitionOverlaps.single()
    assertEquals(600L, overlap.durationMs)
    assertEquals(2_400L, overlap.timelineStartMs)
    assertEquals(3_000L, overlap.timelineEndMs)
    assertEquals(0, overlap.outgoingLane)
    assertEquals(1, overlap.incomingLane)
    assertEquals(5_400L, plan.totalPlannedDurationMs)
    assertEquals(0, plan.primaryVideoSegments[0].compositorLane)
    assertEquals(1, plan.primaryVideoSegments[1].compositorLane)
    assertEquals(0L to 3_000L, plan.primaryVideoSegments[0].targetTimelineStartMs to plan.primaryVideoSegments[0].targetTimelineEndMs)
    assertEquals(2_400L to 5_400L, plan.primaryVideoSegments[1].targetTimelineStartMs to plan.primaryVideoSegments[1].targetTimelineEndMs)
    assertEquals(AudioFadeCurve.EQUAL_POWER, plan.primaryVideoSegments[0].audioFadeCurve)
    assertEquals(AudioFadeCurve.EQUAL_POWER, plan.primaryVideoSegments[1].audioFadeCurve)
    assertTrue(plan.primaryVideoSegments[0].audioFadeOutMs >= 600L)
    assertTrue(plan.primaryVideoSegments[1].audioFadeInMs >= 600L)

    val slideUpState =
      TransitionVisualMath.evaluate(
        transitionIn = ClipTransition(TransitionType.SLIDE_UP, 600L),
        transitionOut = null,
        offsetMs = 0L,
        clipDurationMs = 3_000L,
      )
    assertTrue(slideUpState.slideOffsetYFraction > 0.9f)

    val zoomInMid =
      TransitionVisualMath.evaluate(
        transitionIn = ClipTransition(TransitionType.ZOOM_IN, 600L),
        transitionOut = null,
        offsetMs = 300L,
        clipDurationMs = 3_000L,
      )
    assertTrue(zoomInMid.zoomFactor < 1.0f)
  }

  @Test
  fun full8ShaderChainWithLutAndSpeedCurve_buildsAllPassesAndPrunesNeutral() {
    val all8Clip =
      TimelineClip(
        clipId = "v_chain",
        trackId = "t1",
        kind = ClipKind.VIDEO,
        label = "Full FX",
        timelineStartMs = 0L,
        timelineEndMs = 4_000L,
        sourceInMs = 0L,
        sourceOutMs = 4_000L,
        assetId = "a1",
        speedCurve = listOf(SpeedCurvePoint(0f, 0.5f), SpeedCurvePoint(0.5f, 2.5f), SpeedCurvePoint(1f, 0.75f)),
        videoConfig =
          VideoClipConfig(
            lutPresetId = BuiltInLutPresets.FILM_2383.id,
            lutStrength = 0.85f,
            vignette = 0.45f,
            filmGrain = 0.35f,
            highlightGlow = 0.4f,
            chromaticAberration = 0.25f,
            sharpen = 0.5f,
            radialBlur = 0.3f,
            sCurveContrast = 0.4f,
            glitchIntensity = 0.2f,
            temperature = 0.15f,
            tint = -0.1f,
          ),
      )

    val specs = KeyframeMedia3Effects.resolveActiveShaderSpecs(all8Clip.videoConfig, null)
    assertEquals(8, specs.size)
    assertEquals(ShaderEffectType.entries.toSet(), specs.map { it.type }.toSet())

    val effects: List<Effect> =
      KeyframeMedia3Effects.buildEffectsForClip(
        clip = all8Clip,
        adjustment = null,
        sourceWidth = 2160,
        sourceHeight = 3840,
      )
    assertTrue(effects.any { it is DynamicLiveColorGradingGlEffect })
    assertTrue(effects.any { it is AdaptiveSharpenZoomBlurGlEffect })
    assertTrue(effects.any { it is ChromaticGlitchGlEffect })
    assertTrue(effects.any { it is CinematicFinishGlEffect })

    val neutralClip = all8Clip.copy(clipId = "v_neutral", speedCurve = emptyList(), videoConfig = VideoClipConfig())
    assertTrue(KeyframeMedia3Effects.resolveActiveShaderSpecs(neutralClip.videoConfig, null).isEmpty())
    assertTrue(KeyframeMedia3Effects.buildEffectsForClip(neutralClip, null).isEmpty())
  }

  @Test
  fun bezierSimultaneousKeyframes_interpolateTransformOpacityAndAllShaderUniforms() {
    val clip =
      TimelineClip(
        clipId = "v_bezier",
        trackId = "t1",
        kind = ClipKind.VIDEO,
        label = "Bezier Simultaneous",
        timelineStartMs = 0L,
        timelineEndMs = 2_000L,
        sourceInMs = 0L,
        sourceOutMs = 2_000L,
        assetId = "a1",
        videoConfig =
          VideoClipConfig(
            keyframes =
              listOf(
                ClipKeyframe(
                  keyframeId = "k0",
                  offsetMs = 0L,
                  scale = 1.0f,
                  offsetX = 0.0f,
                  offsetY = 0.0f,
                  rotationDegrees = 0f,
                  opacity = 1.0f,
                  interpolation = KeyframeInterpolation.CUBIC_BEZIER,
                  bezierX1 = 0.12f,
                  bezierY1 = 0.95f,
                  bezierX2 = 0.24f,
                  bezierY2 = 1.0f,
                  vignette = 0.1f,
                  filmGrain = 0.0f,
                  chromaticAberration = 0.0f,
                  sharpen = 0.1f,
                  radialBlur = 0.0f,
                  glitchIntensity = 0.0f,
                ),
                ClipKeyframe(
                  keyframeId = "k1",
                  offsetMs = 2_000L,
                  scale = 2.0f,
                  offsetX = 0.4f,
                  offsetY = -0.2f,
                  rotationDegrees = 90f,
                  opacity = 0.4f,
                  vignette = 0.7f,
                  filmGrain = 0.6f,
                  chromaticAberration = 0.5f,
                  sharpen = 0.9f,
                  radialBlur = 0.6f,
                  glitchIntensity = 0.4f,
                ),
              ),
          ),
      )

    val evalAt500 = clip.evaluatePropertiesAt(500L)
    assertTrue(evalAt500.scale > 1.55f)
    assertTrue(evalAt500.offsetX > 0.22f)
    assertTrue(evalAt500.offsetY < -0.10f)
    assertTrue(evalAt500.rotationDegrees > 50f)
    assertTrue(evalAt500.opacity < 0.7f)
    assertTrue(evalAt500.vignette > 0.4f)
    assertTrue(evalAt500.chromaticAberration > 0.25f)
    assertTrue(evalAt500.sharpen > 0.5f)
    assertTrue(evalAt500.radialBlur > 0.3f)
    assertTrue(evalAt500.glitchIntensity > 0.2f)

    val fx = KeyframeMedia3Effects.buildEffectsForClip(clip, null, sourceWidth = 1080, sourceHeight = 1920)
    assertTrue(fx.any { it is MatrixTransformation })
    assertTrue(fx.any { it is DynamicLiveColorGradingGlEffect })
    assertTrue(fx.any { it is AdaptiveSharpenZoomBlurGlEffect })
    assertTrue(fx.any { it is ChromaticGlitchGlEffect })
    assertTrue(fx.any { it is CinematicFinishGlEffect })
  }

  @Test
  fun compositionCompiler_buildsDualSequencesAndCompositorSettingsForTransitions_andProtectsBitmaps() {
    val rootDir = tempFolder.newFolder("dual_transition_proj")
    val mediaFile = File(rootDir, "media/cut.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4, 5))
    }
    val asset =
      MediaAsset(
        assetId = "a1",
        type = MediaType.VIDEO,
        displayName = "cut.mp4",
        relativePath = "media/${mediaFile.name}",
        fingerprint = MediaFingerprint(5L, 12_000L, "sha", "video/mp4", 2160, 3840, 60f, hasAudio = true),
      )

    val timeline =
      TimelineState(
        tracks = listOf(Track("v1", TrackType.VIDEO, 0, "Main")),
        clips =
          listOf(
            TimelineClip(
              clipId = "c1",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "Clip 1",
              timelineStartMs = 0L,
              timelineEndMs = 3_000L,
              sourceInMs = 0L,
              sourceOutMs = 3_000L,
              assetId = "a1",
              videoConfig = VideoClipConfig(transitionOut = ClipTransition(TransitionType.SLIDE_LEFT, 500L)),
            ),
            TimelineClip(
              clipId = "c2",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "Clip 2",
              timelineStartMs = 3_000L,
              timelineEndMs = 6_000L,
              sourceInMs = 3_000L,
              sourceOutMs = 6_000L,
              assetId = "a1",
              videoConfig = VideoClipConfig(transitionIn = ClipTransition(TransitionType.SLIDE_LEFT, 500L)),
            ),
            TimelineClip(
              clipId = "c3",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "Clip 3",
              timelineStartMs = 6_000L,
              timelineEndMs = 9_000L,
              sourceInMs = 6_000L,
              sourceOutMs = 9_000L,
              assetId = "a1",
              videoConfig = VideoClipConfig(transitionIn = ClipTransition(TransitionType.CROSS_DISSOLVE, 400L)),
            ),
          ),
      )

    val lease = ExportBitmapLifecycleGuard.acquireExportLease()
    val protectedBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
    ExportBitmapLifecycleGuard.deferOrRecycle(protectedBitmap)
    assertFalse(protectedBitmap.isRecycled)

    val compiled =
      CompositionCompiler().compile(
        timeline = timeline,
        assets = listOf(asset),
        projectRootDir = rootDir,
        renderTarget = MediaRenderTarget.Export(ExportPreset.UHD_4K_HEVC.config),
      ) as CompiledCompositionResult.Ready

    // 3000 + 3000 + 3000 - 500 - 400 = 8100ms
    val plan = requireNotNull(compiled.renderPlan)
    assertEquals(8_100L, plan.totalPlannedDurationMs)
    assertEquals(2, plan.transitionOverlaps.size)
    assertTrue(compiled.composition.sequences.size >= 2)
    assertNotNull(compiled.composition.videoCompositorSettings)

    val settings = compiled.composition.videoCompositorSettings
    val lane0Segs = plan.primaryVideoSegments.filter { it.compositorLane == 0 }
    // Verify CompositorTransitionEvaluator: Slide Out at 2750ms shifts Lane 0 left, Gap hides Lane 0 while Lane 1 plays, Dissolve In fades Lane 0 back on top
    val slideMid =
      CompositionCompiler.CompositorTransitionEvaluator.evaluateLane0OverlaySettings(
        presentationTimeUs = 2_750_000L,
        lane0Segments = lane0Segs,
        overlaps = plan.transitionOverlaps,
      )
    assertTrue(slideMid.backgroundFrameAnchor.first < -0.5f)
    val lane1Solo =
      CompositionCompiler.CompositorTransitionEvaluator.evaluateLane0OverlaySettings(
        presentationTimeUs = 3_500_000L,
        lane0Segments = lane0Segs,
        overlaps = plan.transitionOverlaps,
      )
    assertEquals(0f, lane1Solo.alphaScale, 0.001f)
    val dissolveInMid =
      CompositionCompiler.CompositorTransitionEvaluator.evaluateLane0OverlaySettings(
        presentationTimeUs = 5_300_000L,
        lane0Segments = lane0Segs,
        overlaps = plan.transitionOverlaps,
      )
    assertTrue(dissolveInMid.alphaScale in 0.25f..0.75f)
    val outSize = settings.getOutputSize(emptyList())
    assertEquals(2160, outSize.width)
    assertEquals(3840, outSize.height)

    lease.close()
    assertTrue(protectedBitmap.isRecycled)
  }

  @Test
  fun lutCacheBudgetEviction_bufferReuse_andExportTelemetryRecordPeakMbAndFps() {
    val lutA = LutPresetTextureCache.getOrBuild(BuiltInLutPresets.TEAL_ORANGE)
    val lutB = LutPresetTextureCache.getOrBuild(BuiltInLutPresets.FILM_2383)
    assertNotNull(lutA)
    assertNotNull(lutB)
    assertTrue(LutPresetTextureCache.entryCount() >= 2)
    val bytesPerEntry = lutA!!.rgbaBytes.size
    assertTrue(bytesPerEntry > 10_000)

    // Repeated direct ByteBuffer acquisitions rewind to 0 and match packed byte size
    val buf1 = lutA.toDirectByteBuffer()
    val buf2 = lutA.toDirectByteBuffer()
    assertEquals(bytesPerEntry, buf1.remaining())
    assertEquals(bytesPerEntry, buf2.remaining())

    // Enforcing a strict 1-entry budget trims older LUT cleanly while updating telemetry
    LutPresetTextureCache.trimToBudgetBytes(bytesPerEntry)
    assertEquals(1, LutPresetTextureCache.entryCount())
    assertTrue(LutPresetTextureCache.currentUsedBytes() <= bytesPerEntry.toLong())

    EngineTelemetryTracker.recordCompileTime(durationMs = 14L, shaderPassCount = 4)
    EngineTelemetryTracker.recordPreviewFrame(frameTimeMs = 16.6f, targetFps = 60)
    EngineTelemetryTracker.recordExportMetrics(renderWallMs = 2_000L, renderedMediaDurationMs = 4_000L, targetFps = 60)
    EngineTelemetryTracker.recordPoolReuse(3L)
    EngineTelemetryTracker.recordEncoderSelection("c2.qti.hevc.encoder", isHardware = true)

    val snap = EngineTelemetryTracker.snapshot()
    assertEquals(14L, snap.lastCompileDurationMs)
    assertEquals(4, snap.activeShaderPassCount)
    assertEquals(60, snap.previewTargetFps)
    assertTrue(snap.measuredPreviewFps > 45f)
    assertEquals(60, snap.lastExportTargetFps)
    assertEquals(120f, snap.measuredExportFps, 1.0f)
    assertTrue(snap.peakCacheBytes >= bytesPerEntry.toLong())
    assertEquals(3L, snap.bufferPoolReuseCount)
    assertTrue(snap.lastEncoderIsHardware)
    assertEquals(ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS, 0.65f, 0.001f)

    // Verify fallback ladder preserves FX complexity & triggers across 4K landscape too
    val landscape4k =
      ExportBitrateCalculator.buildCustomExportConfig(
        resolution = ExportResolutionOption.UHD_4K,
        isVertical = false,
        fps = 60,
        videoCodec = VideoCodec.HEVC,
        qualityTier = ExportQualityTier.ULTRA,
        activeFxComplexityCount = 6,
      )
    val fallback = Media3EngineBackend.computeNextHardwareFallbackConfig(landscape4k, activeFxComplexityCount = 6)
    assertNotNull(fallback)
    assertEquals(1920 to 1080, fallback!!.first.width to fallback.first.height)
  }
}
