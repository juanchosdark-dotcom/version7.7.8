package com.example.core.media

import android.graphics.Matrix
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import com.example.core.media.engine.ChromaticGlitchGlEffect
import com.example.core.media.engine.ClipTransitionGlEffect
import com.example.core.media.engine.CompiledCompositionResult
import com.example.core.media.engine.CompositionCompiler
import com.example.core.media.engine.DynamicLiveColorGradingGlEffect
import com.example.core.media.engine.ExportBitmapLifecycleGuard
import com.example.core.media.engine.KeyframeMedia3Effects
import com.example.core.media.engine.PlannedOverlaySegment
import com.example.core.media.engine.PlannedSubtitleOverlay
import com.example.core.media.engine.SelectiveDepthBlurEffect
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.media.model.PreviewQualityProfile
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.ClipTransition
import com.example.core.model.EvaluatedClipProperties
import com.example.core.model.ExportConfig
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.SubtitleAlignment
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.TransitionType
import com.example.core.model.VideoClipConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CompositionCompilerTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Before
  fun resetGuardBefore() {
    ExportBitmapLifecycleGuard.resetForTesting()
  }

  @After
  fun resetGuardAfter() {
    ExportBitmapLifecycleGuard.resetForTesting()
  }

  @Test
  fun compile_usesProxyOnlyForPreviewAndAlwaysOriginalForExport() {
    val rootDir = tempFolder.newFolder("portable_proj")
    val mediaFile = File(rootDir, "media/clip1.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val proxyFile = File(rootDir, "proxies/clip1_proxy.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2))
    }

    val asset =
      MediaAsset(
        assetId = "a1",
        type = MediaType.VIDEO,
        displayName = "clip1.mp4",
        relativePath = "media/${mediaFile.name}",
        proxyRelativePath = "proxies/${proxyFile.name}",
        fingerprint = MediaFingerprint(4L, 3_000L, "abc", "video/mp4"),
      )

    val timeline =
      TimelineState(
        tracks = listOf(Track("v1", TrackType.VIDEO, 0, "Video")),
        clips =
          listOf(
            TimelineClip(
              clipId = "c1",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "clip1",
              timelineStartMs = 0L,
              timelineEndMs = 3_000L,
              sourceInMs = 0L,
              sourceOutMs = 3_000L,
              assetId = "a1",
              isEnabled = true,
            ),
            TimelineClip(
              clipId = "c_off",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "disabled",
              timelineStartMs = 3_000L,
              timelineEndMs = 5_000L,
              sourceInMs = 0L,
              sourceOutMs = 2_000L,
              assetId = "a1",
              isEnabled = false,
            ),
          ),
      )

    val compiler = CompositionCompiler()

    val previewResult =
      compiler.compile(
        timeline = timeline,
        assets = listOf(asset),
        projectRootDir = rootDir,
        renderTarget =
          MediaRenderTarget.Preview(
            profile = PreviewQualityProfile.DRAFT_360P,
            useProxies = true,
          ),
      ) as CompiledCompositionResult.Ready

    assertEquals(1, previewResult.totalVideoItems)
    assertEquals(1, previewResult.usedProxyCount)

    val exportResult =
      compiler.compile(
        timeline = timeline,
        assets = listOf(asset),
        projectRootDir = rootDir,
        renderTarget = MediaRenderTarget.Export(ExportPreset.HD_1080P_H264.config),
      ) as CompiledCompositionResult.Ready

    assertEquals(1, exportResult.totalVideoItems)
    assertEquals(0, exportResult.usedProxyCount)
    assertTrue(exportResult.composition.sequences.isNotEmpty())
  }

  @Test
  fun compile_appliesClippingConfigurationKeyframesAndAdjustmentEffects() {
    val rootDir = tempFolder.newFolder("export_fx_proj")
    val mediaFile = File(rootDir, "media/clip_trimmed.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4, 5))
    }

    val asset =
      MediaAsset(
        assetId = "a1",
        type = MediaType.VIDEO,
        displayName = "clip_trimmed.mp4",
        relativePath = "media/${mediaFile.name}",
        fingerprint = MediaFingerprint(5L, 8_000L, "def", "video/mp4"),
      )

    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("v1", TrackType.VIDEO, 0, "Video"),
            Track("adj1", TrackType.ADJUSTMENT, 1, "Color"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "c_trim",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "trimmed",
              timelineStartMs = 0L,
              timelineEndMs = 3_500L,
              sourceInMs = 1_200L,
              sourceOutMs = 4_700L,
              assetId = "a1",
              videoConfig =
                VideoClipConfig(
                  scale = 1.2f,
                  offsetX = 0.1f,
                  opacity = 0.85f,
                  keyframes =
                    listOf(
                      ClipKeyframe("kf1", offsetMs = 0L, scale = 1.0f, opacity = 0.8f),
                      ClipKeyframe("kf2", offsetMs = 2_000L, scale = 1.25f, offsetX = 0.15f, opacity = 0.9f),
                    ),
                ),
            ),
            TimelineClip(
              clipId = "c_adj",
              trackId = "adj1",
              kind = ClipKind.ADJUSTMENT,
              label = "IA Color",
              timelineStartMs = 0L,
              timelineEndMs = 4_000L,
              adjustmentConfig =
                AdjustmentClipConfig(
                  brightness = 0.12f,
                  contrast = 1.15f,
                  saturation = 1.20f,
                  temperature = 0.25f,
                ),
            ),
          ),
      )

    val exportResult =
      CompositionCompiler().compile(
        timeline = timeline,
        assets = listOf(asset),
        projectRootDir = rootDir,
        renderTarget = MediaRenderTarget.Export(ExportPreset.HD_1080P_H264.config),
      ) as CompiledCompositionResult.Ready

    val videoItem = exportResult.composition.sequences.first().editedMediaItems.first()
    assertEquals(1_200L, videoItem.mediaItem.clippingConfiguration.startPositionMs)
    assertEquals(4_700L, videoItem.mediaItem.clippingConfiguration.endPositionMs)
    // MatrixTransformation + unified DynamicLiveColorGradingGlEffect + per-item Presentation = 3
    assertEquals(3, exportResult.appliedVideoEffectCount)
    assertTrue(videoItem.effects.videoEffects[0] is MatrixTransformation)
    assertTrue(videoItem.effects.videoEffects[1] is DynamicLiveColorGradingGlEffect)
    assertTrue(videoItem.effects.videoEffects[2] is Presentation)
  }

  @Test
  fun compile_includesSubtitleOverlayEffectAndSplitsPartialAdjustments() {
    val rootDir = tempFolder.newFolder("sub_adj_proj")
    val mediaFile = File(rootDir, "media/clip.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val asset =
      MediaAsset(
        assetId = "a1",
        type = MediaType.VIDEO,
        displayName = "clip.mp4",
        relativePath = "media/${mediaFile.name}",
        fingerprint = MediaFingerprint(4L, 6_000L, "ghi", "video/mp4"),
      )

    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("adj", TrackType.ADJUSTMENT, 0, "Color"),
            Track("sub", TrackType.SUBTITLE, 1, "Subs"),
            Track("v1", TrackType.VIDEO, 2, "Video"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "v1",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "Clip",
              timelineStartMs = 0L,
              timelineEndMs = 5_000L,
              sourceInMs = 0L,
              sourceOutMs = 5_000L,
              assetId = "a1",
            ),
            TimelineClip(
              clipId = "adj_mid",
              trackId = "adj",
              kind = ClipKind.ADJUSTMENT,
              label = "Mid Color",
              timelineStartMs = 1_000L,
              timelineEndMs = 3_500L,
              adjustmentConfig = AdjustmentClipConfig(contrast = 1.2f),
            ),
            TimelineClip(
              clipId = "sub_1",
              trackId = "sub",
              kind = ClipKind.SUBTITLE,
              label = "Title",
              timelineStartMs = 500L,
              timelineEndMs = 3_000L,
              subtitleConfig = SubtitleClipConfig(text = "Hola FrameLine"),
            ),
          ),
      )

    val exportResult =
      CompositionCompiler().compile(
        timeline = timeline,
        assets = listOf(asset),
        projectRootDir = rootDir,
        renderTarget = MediaRenderTarget.Export(ExportPreset.HD_1080P_H264.config),
      ) as CompiledCompositionResult.Ready

    // Video split into 3 segments: [0..1000], [1000..3500], [3500..5000]
    assertEquals(3, exportResult.totalVideoItems)
    assertNotNull(exportResult.renderPlan)
    assertEquals(1, exportResult.renderPlan!!.subtitleOverlays.size)
    assertTrue(exportResult.composition.effects.videoEffects.any { it is OverlayEffect })
  }

  @Test
  fun subtitleBitmapOverlay_rendersFull1080x1920AndNeverRecyclesActiveBitmaps() {
    val subtitles =
      listOf(
        PlannedSubtitleOverlay(
          clipId = "sub_1",
          timelineStartMs = 0L,
          timelineEndMs = 1_000L,
          config = SubtitleClipConfig(text = "Primero", alignment = SubtitleAlignment.BOTTOM_CENTER),
        ),
        PlannedSubtitleOverlay(
          clipId = "sub_2",
          timelineStartMs = 1_000L,
          timelineEndMs = 2_000L,
          config = SubtitleClipConfig(text = "Segundo", alignment = SubtitleAlignment.TOP_CENTER),
        ),
      )

    val overlay =
      CompositionCompiler.TimelineSubtitleBitmapOverlay(
        subtitles = subtitles,
        frameWidth = 1080,
        frameHeight = 1920,
      )

    val firstBmp = overlay.getBitmap(100_000L)
    assertEquals(1080, firstBmp.width)
    assertEquals(1920, firstBmp.height)
    assertFalse(firstBmp.isRecycled)

    // Same subtitle segment -> reuses exact same bitmap without reallocating
    val sameBmp = overlay.getBitmap(500_000L)
    assertSame(firstBmp, sameBmp)

    // Next subtitle segment -> produces a distinct bitmap without recycling the prior one
    val secondBmp = overlay.getBitmap(1_200_000L)
    assertEquals(1080, secondBmp.width)
    assertEquals(1920, secondBmp.height)
    assertNotSame(firstBmp, secondBmp)
    assertFalse(firstBmp.isRecycled)
    assertFalse(secondBmp.isRecycled)

    overlay.release()
    assertTrue(firstBmp.isRecycled)
    assertTrue(secondBmp.isRecycled)
  }

  @Test
  fun graphicBitmapOverlay_renders1080x1920CroppedAndKeyframedWithoutPrematureRecycle() {
    val overlayClip =
      TimelineClip(
        clipId = "ov_sticker",
        trackId = "ov1",
        kind = ClipKind.VIDEO,
        label = "Sticker",
        timelineStartMs = 0L,
        timelineEndMs = 3_000L,
        sourceInMs = 0L,
        sourceOutMs = 3_000L,
        videoConfig =
          VideoClipConfig(
            overlayKind = OverlayContentKind.STICKER,
            stickerId = "rec_badge",
            cropLeft = 0.1f,
            cropTop = 0.1f,
            cropRight = 0.9f,
            cropBottom = 0.9f,
            keyframes =
              listOf(
                ClipKeyframe("k1", offsetMs = 0L, scale = 0.8f, offsetX = -0.2f),
                ClipKeyframe("k2", offsetMs = 2_000L, scale = 1.4f, offsetX = 0.2f),
              ),
          ),
      )

    val segment =
      PlannedOverlaySegment(
        clip = overlayClip,
        trackId = "ov1",
        trackOrder = 0,
        timelineStartMs = 0L,
        timelineEndMs = 3_000L,
        asset = null,
        mediaSource = null,
        overlayKind = OverlayContentKind.STICKER,
        stickerId = "rec_badge",
      )

    val overlay =
      CompositionCompiler.TimelineGraphicOverlayBitmapOverlay(
        overlays = listOf(segment),
        frameWidth = 1080,
        frameHeight = 1920,
      )

    val bmpAtStart = overlay.getBitmap(0L)
    assertEquals(1080, bmpAtStart.width)
    assertEquals(1920, bmpAtStart.height)
    assertFalse(bmpAtStart.isRecycled)

    // Unchanged timestamp -> exact cached bitmap
    assertSame(bmpAtStart, overlay.getBitmap(0L))

    // Animated keyframes across multiple timestamps never recycle prior active bitmaps
    val bmpAtMid = overlay.getBitmap(500_000L)
    assertFalse(bmpAtStart.isRecycled)
    assertFalse(bmpAtMid.isRecycled)
    assertNotSame(bmpAtStart, bmpAtMid)

    val bmpAtLate = overlay.getBitmap(1_000_000L)
    assertFalse(bmpAtStart.isRecycled)
    assertFalse(bmpAtMid.isRecycled)
    assertFalse(bmpAtLate.isRecycled)

    // After keyframe end, properties stop changing -> content signature avoids unnecessary redraw
    val bmpAfterEnd1 = overlay.getBitmap(2_200_000L)
    val bmpAfterEnd2 = overlay.getBitmap(2_500_000L)
    assertSame(bmpAfterEnd1, bmpAfterEnd2)

    overlay.release()
    assertTrue(bmpAtStart.isRecycled)
    assertTrue(bmpAtMid.isRecycled)
    assertTrue(bmpAtLate.isRecycled)
  }

  @Test
  fun compileExport_addsPerItemPresentation_frameDropOnlyAboveTargetFps_andTrailingGapForLateOverlay() {
    val rootDir = tempFolder.newFolder("export_fps_gap_proj")
    val file60 = File(rootDir, "media/clip60.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val file30 = File(rootDir, "media/clip30.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(5, 6, 7, 8))
    }

    val asset60 =
      MediaAsset(
        assetId = "a60",
        type = MediaType.VIDEO,
        displayName = "clip60.mp4",
        relativePath = "media/${file60.name}",
        fingerprint = MediaFingerprint(4L, 5_000L, "fps60", "video/mp4", width = 1080, height = 1920, fps = 60f),
      )
    val asset30 =
      MediaAsset(
        assetId = "a30",
        type = MediaType.VIDEO,
        displayName = "clip30.mp4",
        relativePath = "media/${file30.name}",
        fingerprint = MediaFingerprint(4L, 5_000L, "fps30", "video/mp4", width = 1080, height = 1920, fps = 30f),
      )

    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("v1", TrackType.VIDEO, 0, "Video"),
            Track("sub", TrackType.SUBTITLE, 1, "Subs"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "c60",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "60fps",
              timelineStartMs = 0L,
              timelineEndMs = 1_000L,
              sourceInMs = 0L,
              sourceOutMs = 1_000L,
              assetId = "a60",
            ),
            TimelineClip(
              clipId = "c30",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "30fps",
              timelineStartMs = 1_000L,
              timelineEndMs = 2_000L,
              sourceInMs = 0L,
              sourceOutMs = 1_000L,
              assetId = "a30",
            ),
            TimelineClip(
              clipId = "sub_tail",
              trackId = "sub",
              kind = ClipKind.SUBTITLE,
              label = "Outro",
              timelineStartMs = 1_500L,
              timelineEndMs = 4_000L,
              subtitleConfig = SubtitleClipConfig(text = "Final"),
            ),
          ),
      )

    val exportResult =
      CompositionCompiler().compile(
        timeline = timeline,
        assets = listOf(asset60, asset30),
        projectRootDir = rootDir,
        renderTarget = MediaRenderTarget.Export(ExportPreset.HD_1080P_H264.config), // 30 fps
      ) as CompiledCompositionResult.Ready

    val videoItems = exportResult.composition.sequences.first().editedMediaItems
    // 2 video clips + 1 trailing gap item covering 2000..4000ms for the subtitle
    assertEquals(3, videoItems.size)

    val fx60 = videoItems[0].effects.videoEffects
    assertTrue(fx60.first() is FrameDropEffect)
    assertTrue(fx60.last() is Presentation)

    val fx30 = videoItems[1].effects.videoEffects
    assertTrue(fx30.none { it is FrameDropEffect })
    assertTrue(fx30.last() is Presentation)

    val trailingGap = videoItems[2]
    assertEquals(2_000_000L, trailingGap.durationUs)
    assertEquals(null, trailingGap.mediaItem.localConfiguration)
  }

  @Test
  fun keyframeMedia3Effects_validatesCropNdcBoundsEvenPixelsAndFiniteTransformMatrices() {
    // Non-finite and inverted crop bounds clamp strictly inside OpenGL NDC [-1f, 1f] (+Y up)
    val badCropCfg =
      VideoClipConfig(
        cropLeft = Float.NaN,
        cropTop = -0.5f,
        cropRight = 0.01f, // smaller than left + min span
        cropBottom = Float.POSITIVE_INFINITY,
      )
    val ndcFallback = KeyframeMedia3Effects.computeSafeCropNdc(badCropCfg)
    assertNotNull(ndcFallback)
    assertTrue(ndcFallback!!.left in -1.0f..1.0f)
    assertTrue(ndcFallback.right in -1.0f..1.0f)
    assertTrue(ndcFallback.bottom in -1.0f..1.0f)
    assertTrue(ndcFallback.top in -1.0f..1.0f)
    assertTrue(ndcFallback.right > ndcFallback.left)
    assertTrue(ndcFallback.top > ndcFallback.bottom)

    // Fractional crop over 720p and 1080p sources snaps to even Media3 Crop output dimensions
    val fractionalCropCfg =
      VideoClipConfig(
        cropLeft = 0.123f,
        cropTop = 0.111f,
        cropRight = 0.857f,
        cropBottom = 0.873f,
      )
    listOf(720 to 1280, 1080 to 1920, 1081 to 1921).forEach { (srcW, srcH) ->
      val crop = KeyframeMedia3Effects.buildCropEffect(fractionalCropCfg, sourceWidth = srcW, sourceHeight = srcH)
      assertNotNull(crop)
      val outSize = crop!!.configure(srcW, srcH)
      assertTrue("Expected even cropped width for ${srcW}x$srcH, got ${outSize.width}", outSize.width % 2 == 0)
      assertTrue("Expected even cropped height for ${srcW}x$srcH, got ${outSize.height}", outSize.height % 2 == 0)
      assertTrue(outSize.width >= 16)
      assertTrue(outSize.height >= 16)
    }

    // Non-finite or zero-scale evaluated properties produce finite invertible transform matrix
    val matrix =
      KeyframeMedia3Effects.buildTransformMatrix(
        EvaluatedClipProperties(
          offsetMs = 0L,
          scale = 0.0f,
          opacity = Float.NaN,
          offsetX = Float.NaN,
          offsetY = Float.NEGATIVE_INFINITY,
          rotationDegrees = Float.POSITIVE_INFINITY,
          volume = 1.0f,
        ),
      )
    val values = FloatArray(9)
    matrix.getValues(values)
    assertTrue(values.all { it.isFinite() })
    assertEquals(0.1f, values[Matrix.MSCALE_X], 0.0001f)
    assertEquals(0.1f, values[Matrix.MSCALE_Y], 0.0001f)
  }

  @Test
  fun compileExport_720p1080pAndOddConfigWithCropAndActiveEffects_produceEvenValidDimensions() {
    val rootDir = tempFolder.newFolder("export_720p_1080p_fx")
    val mediaFile = File(rootDir, "media/clip_fx.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val asset =
      MediaAsset(
        assetId = "a_fx",
        type = MediaType.VIDEO,
        displayName = "clip_fx.mp4",
        relativePath = "media/${mediaFile.name}",
        fingerprint = MediaFingerprint(4L, 4_000L, "fx", "video/mp4", width = 1080, height = 1920, fps = 30f),
      )
    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("v1", TrackType.VIDEO, 0, "Video"),
            Track("adj1", TrackType.ADJUSTMENT, 1, "Color"),
            Track("sub1", TrackType.SUBTITLE, 2, "Subs"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "c_fx",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "Cropped FX",
              timelineStartMs = 0L,
              timelineEndMs = 3_000L,
              sourceInMs = 0L,
              sourceOutMs = 3_000L,
              assetId = "a_fx",
              videoConfig =
                VideoClipConfig(
                  cropLeft = 0.11f,
                  cropTop = 0.13f,
                  cropRight = 0.88f,
                  cropBottom = 0.89f,
                  scale = 1.15f,
                  offsetX = 0.05f,
                  offsetY = -0.05f,
                  rotationDegrees = 12f,
                  contrast = 1.2f,
                  lutPresetId = BuiltInLutPresets.TEAL_ORANGE.id,
                  lutStrength = 0.8f,
                  depthBlur = 0.45f,
                  chromaticAberration = 0.25f,
                  glitchIntensity = 0.15f,
                  transitionIn = ClipTransition(TransitionType.FADE_BLACK, 400L),
                ),
            ),
            TimelineClip(
              clipId = "adj_fx",
              trackId = "adj1",
              kind = ClipKind.ADJUSTMENT,
              label = "Look",
              timelineStartMs = 0L,
              timelineEndMs = 3_000L,
              adjustmentConfig = AdjustmentClipConfig(brightness = 0.1f, saturation = 1.1f),
            ),
            TimelineClip(
              clipId = "sub_fx",
              trackId = "sub1",
              kind = ClipKind.SUBTITLE,
              label = "Sub",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              subtitleConfig = SubtitleClipConfig(text = "720p & 1080p"),
            ),
          ),
      )

    val targets =
      listOf(
        ExportPreset.SOCIAL_720P_H264.config to (720 to 1280),
        ExportPreset.HD_1080P_H264.config to (1080 to 1920),
        ExportConfig(presetName = "odd_custom", width = 721, height = 1281, fps = 0) to (720 to 1280),
      )

    val compiler = CompositionCompiler()
    for ((config, expectedSize) in targets) {
      val compiled =
        compiler.compile(
          timeline = timeline,
          assets = listOf(asset),
          projectRootDir = rootDir,
          renderTarget = MediaRenderTarget.Export(config),
        ) as CompiledCompositionResult.Ready

      val itemEffects = compiled.composition.sequences.first().editedMediaItems.first().effects.videoEffects
      val crop = itemEffects.filterIsInstance<Crop>().single()
      val croppedSize = crop.configure(1080, 1920)
      assertEquals(0, croppedSize.width % 2)
      assertEquals(0, croppedSize.height % 2)

      assertTrue(itemEffects.any { it is MatrixTransformation })
      assertTrue(itemEffects.any { it is DynamicLiveColorGradingGlEffect })
      assertTrue(itemEffects.any { it is SelectiveDepthBlurEffect })
      assertTrue(itemEffects.any { it is ClipTransitionGlEffect })
      assertTrue(itemEffects.any { it is ChromaticGlitchGlEffect })

      val itemPresentation = itemEffects.last() as Presentation
      val presentedSize = itemPresentation.configure(croppedSize.width, croppedSize.height)
      assertEquals(expectedSize.first, presentedSize.width)
      assertEquals(expectedSize.second, presentedSize.height)
      assertEquals(0, presentedSize.width % 2)
      assertEquals(0, presentedSize.height % 2)

      val compPresentation = compiled.composition.effects.videoEffects.filterIsInstance<Presentation>().single()
      val compSize = compPresentation.configure(presentedSize.width, presentedSize.height)
      assertEquals(expectedSize.first, compSize.width)
      assertEquals(expectedSize.second, compSize.height)
    }
  }

  @Test
  fun exportBitmapLifecycleGuard_defersOverlayBitmapRecyclingDuringActiveExportAndFlushesOnRelease() {
    val subOverlay =
      CompositionCompiler.TimelineSubtitleBitmapOverlay(
        subtitles =
          listOf(
            PlannedSubtitleOverlay(
              clipId = "sub_guard",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              config = SubtitleClipConfig(text = "Protected export subtitle"),
            ),
          ),
        frameWidth = 1080,
        frameHeight = 1920,
      )
    val graphicSeg =
      PlannedOverlaySegment(
        clip =
          TimelineClip(
            clipId = "ov_guard",
            trackId = "ov1",
            kind = ClipKind.VIDEO,
            label = "Badge",
            timelineStartMs = 0L,
            timelineEndMs = 2_000L,
            sourceInMs = 0L,
            sourceOutMs = 2_000L,
            videoConfig = VideoClipConfig(overlayKind = OverlayContentKind.STICKER, stickerId = "rec_badge"),
          ),
        trackId = "ov1",
        trackOrder = 0,
        timelineStartMs = 0L,
        timelineEndMs = 2_000L,
        asset = null,
        mediaSource = null,
        overlayKind = OverlayContentKind.STICKER,
        stickerId = "rec_badge",
      )
    val graphicOverlay =
      CompositionCompiler.TimelineGraphicOverlayBitmapOverlay(
        overlays = listOf(graphicSeg),
        frameWidth = 1080,
        frameHeight = 1920,
      )

    val lease = ExportBitmapLifecycleGuard.acquireExportLease()
    assertTrue(ExportBitmapLifecycleGuard.isExportProtected())

    val subBmp = subOverlay.getBitmap(200_000L)
    val graphicBmp = graphicOverlay.getBitmap(200_000L)
    assertFalse(subBmp.isRecycled)
    assertFalse(graphicBmp.isRecycled)

    // Releasing overlays while an export lease is held defers recycling safely
    subOverlay.release()
    graphicOverlay.release()
    assertFalse(subBmp.isRecycled)
    assertFalse(graphicBmp.isRecycled)
    assertTrue(ExportBitmapLifecycleGuard.isExportProtected())

    // Late getBitmap() calls after release must still return a non-recycled safe bitmap
    assertFalse(subOverlay.getBitmap(300_000L).isRecycled)
    assertFalse(graphicOverlay.getBitmap(300_000L).isRecycled)

    // Closing the export lease flushes all deferred bitmaps cleanly
    lease.close()
    assertFalse(ExportBitmapLifecycleGuard.isExportProtected())
    assertTrue(subBmp.isRecycled)
    assertTrue(graphicBmp.isRecycled)
  }
}
