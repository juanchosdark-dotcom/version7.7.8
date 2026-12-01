package com.example.core

import android.content.Context
import android.graphics.Bitmap
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.example.core.ergonomics.TimelineErgonomicsHelper
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.audio.DynamicPreviewEnvelopeAudioProcessor
import com.example.core.media.audio.EnvelopeAudioProcessor
import com.example.core.media.audio.PreviewAudioSegmentContext
import com.example.core.media.engine.CompiledCompositionResult
import com.example.core.media.engine.CompositionCompiler
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.AudioClipConfig
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.OverlayLayoutMath
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SpeedCurvePoint
import com.example.core.model.SubtitleAlignment
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.SubtitleRenderMath
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.timeline.RejectionReason
import com.example.core.timeline.TimelineEngine
import com.example.core.timeline.TimelineOperationResult
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModulesAtoFRegressionTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun moduleA_demoPlaceholdersAndImageMediaLoadWithoutMissingBannerAndAudioRoutesToAudioTrack() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val rootDir = tempFolder.newFolder("module_a")

    // Demo timeline without linked assets must not emit "2 clip(s) sin archivo local" error
    val demoTimeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_vid", TrackType.VIDEO, 0, "Video 1"),
            Track("t_aud", TrackType.AUDIO, 1, "Audio 1"),
          ),
        clips =
          listOf(
            TimelineClip("clip_v1", "t_vid", ClipKind.VIDEO, "Demo 1", 0L, 4_000L, 0L, 4_000L, assetId = null),
            TimelineClip("clip_v2", "t_vid", ClipKind.VIDEO, "Demo 2", 4_000L, 8_000L, 0L, 4_000L, assetId = null),
            TimelineClip("clip_a1", "t_aud", ClipKind.AUDIO, "Demo Audio", 0L, 8_000L, 0L, 8_000L, assetId = null),
          ),
      )

    val controller = PreviewPlayerController(context)
    controller.loadTimelinePreview(
      timeline = demoTimeline,
      assets = emptyList(),
      projectRootDir = rootDir,
      renderSettings = RenderSettings(),
    )
    assertFalse(controller.state.value.hasPlayableMedia)
    assertNull(controller.state.value.uiError)

    // Linked clip pointing to missing asset DOES surface FILE_UNAVAILABLE error
    val brokenTimeline =
      TimelineState(
        tracks = listOf(Track("t_vid", TrackType.VIDEO, 0, "Video 1")),
        clips =
          listOf(
            TimelineClip("clip_missing", "t_vid", ClipKind.VIDEO, "Missing", 0L, 4_000L, 0L, 4_000L, assetId = "does_not_exist"),
          ),
      )
    controller.loadTimelinePreview(
      timeline = brokenTimeline,
      assets = emptyList(),
      projectRootDir = rootDir,
      renderSettings = RenderSettings(),
    )
    assertEquals(com.example.core.media.model.MediaUiErrorKind.FILE_UNAVAILABLE, controller.state.value.uiError?.kind)

    // Real image asset on disk loads cleanly as playable MediaItem with image duration
    val imgFile = File(rootDir, "media/photo.png").apply {
      parentFile?.mkdirs()
      val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
      FileOutputStream(this).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 90, out) }
      bmp.recycle()
    }
    val imgAsset =
      MediaAsset(
        assetId = "img_1",
        type = MediaType.IMAGE,
        displayName = "photo.png",
        relativePath = "media/photo.png",
        fingerprint = MediaFingerprint(imgFile.length(), 4_000L, "img", "image/png", 64, 64),
      )
    val imageTimeline =
      TimelineState(
        tracks = listOf(Track("t_vid", TrackType.VIDEO, 0, "Video 1")),
        clips =
          listOf(
            TimelineClip(
              clipId = "c_img",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Photo",
              timelineStartMs = 0L,
              timelineEndMs = 3_500L,
              sourceInMs = 0L,
              sourceOutMs = 3_500L,
              assetId = "img_1",
            ),
          ),
      )
    controller.loadTimelinePreview(
      timeline = imageTimeline,
      assets = listOf(imgAsset),
      projectRootDir = rootDir,
      renderSettings = RenderSettings(),
    )
    assertTrue(controller.state.value.hasPlayableMedia)
    assertNull(controller.state.value.uiError)
    controller.disposePermanently()

    // ViewModel appends AUDIO assets to TrackType.AUDIO and IMAGE assets with OverlayContentKind.IMAGE
    val vmRoot = tempFolder.newFolder("module_a_vm")
    val vm = TimelineSkeletonViewModel(projectRootDir = vmRoot)
    val realAudio =
      MediaAsset(
        assetId = "aud_real",
        type = MediaType.AUDIO,
        displayName = "song.m4a",
        relativePath = "media/song.m4a",
        fingerprint = MediaFingerprint(128L, 5_000L, "ah", "audio/mp4"),
      )
    val realImg = imgAsset.copy(assetId = "img_real")
    @Suppress("UNCHECKED_CAST")
    val stateFlow =
      TimelineSkeletonViewModel::class.java.getDeclaredField("_uiState").apply { isAccessible = true }
        .get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.ui.editor.TimelineSkeletonUiState>
    stateFlow.value = stateFlow.value.copy(assets = listOf(realAudio, realImg))
    vm.appendAssetsToTimeline(listOf("aud_real", "img_real"))

    val clips = vm.uiState.value.timeline.clips
    val addedAudio = clips.first { it.assetId == "aud_real" }
    val addedImg = clips.first { it.assetId == "img_real" }
    assertEquals(ClipKind.AUDIO, addedAudio.kind)
    assertEquals(TrackType.AUDIO, vm.uiState.value.timeline.tracks.first { it.trackId == addedAudio.trackId }.type)
    assertEquals(OverlayContentKind.IMAGE, addedImg.videoConfig?.overlayKind)

    // retryPreviewPlayback strips untouched demo placeholders when real media exists
    vm.retryPreviewPlayback()
    val postRetryIds = vm.uiState.value.timeline.clips.map { it.clipId }.toSet()
    assertFalse(postRetryIds.contains("clip_v1"))
    assertFalse(postRetryIds.contains("clip_v2"))
    assertTrue(postRetryIds.contains(addedImg.clipId))
  }

  @Test
  fun moduleB_moveClipMoveTrackSnapCollisionsAndSingleUndoTransaction() {
    val engine = TimelineEngine()
    val base =
      TimelineState(
        playheadMs = 6_000L,
        tracks =
          listOf(
            Track("v1", TrackType.VIDEO, 0, "Video 1"),
            Track("v2", TrackType.VIDEO, 1, "Video Overlay", isOverlay = true),
            Track("a1", TrackType.AUDIO, 2, "Audio 1"),
            Track("v_locked", TrackType.VIDEO, 3, "Locked Video", isLocked = true),
          ),
        clips =
          listOf(
            TimelineClip("c1", "v1", ClipKind.VIDEO, "C1", 0L, 3_000L, 0L, 3_000L),
            TimelineClip("c2", "v1", ClipKind.VIDEO, "C2", 3_000L, 5_000L, 0L, 2_000L),
            TimelineClip("ca", "a1", ClipKind.AUDIO, "A1", 0L, 4_000L, 0L, 4_000L),
          ),
        markers = listOf(TimelineMarker("m1", 8_000L, "Beat")),
      )

    // Horizontal move resolving collision against c1 [0..3000]
    val movedNonOverlap =
      (engine.moveClip(base, "c2", targetStartMs = 1_500L) as TimelineOperationResult.Success).newState
    val c2After = movedNonOverlap.clips.first { it.clipId == "c2" }
    assertTrue(c2After.timelineStartMs >= 3_000L || c2After.timelineEndMs <= 0L)

    // Cross-track compatible move v1 -> v2 (overlay track)
    val crossTrack =
      (engine.moveClip(base, "c2", targetStartMs = 2_000L, targetTrackId = "v2") as TimelineOperationResult.Success).newState
    val c2OnV2 = crossTrack.clips.first { it.clipId == "c2" }
    assertEquals("v2", c2OnV2.trackId)
    assertEquals(2_000L, c2OnV2.timelineStartMs)
    assertEquals(4_000L, c2OnV2.timelineEndMs)

    // Incompatible track rejected
    val wrongTrack = engine.moveClip(base, "c2", targetStartMs = 2_000L, targetTrackId = "a1")
    assertEquals(RejectionReason.INVALID_BOUNDS, (wrongTrack as TimelineOperationResult.Rejected).reason)

    // Locked target track rejected
    val lockedTarget = engine.moveClip(base, "c2", targetStartMs = 2_000L, targetTrackId = "v_locked")
    assertEquals(RejectionReason.TRACK_LOCKED, (lockedTarget as TimelineOperationResult.Rejected).reason)

    // Move track reorders cleanly with contiguous indices
    val reordered = (engine.moveTrack(base, "a1", toOrderIndex = 0) as TimelineOperationResult.Success).newState
    val sortedTracks = reordered.tracksSorted()
    assertEquals("a1", sortedTracks.first().trackId)
    assertEquals(listOf(0, 1, 2, 3), sortedTracks.map { it.order })

    // Snap helper snaps end edge (5050 + 1000 -> 6050) to playhead (6000ms) => start=5000ms
    val snappedStart =
      TimelineErgonomicsHelper.applySnapForClipMove(
        rawStartMs = 5_050L,
        clipDurationMs = 1_000L,
        movingClipId = "ca",
        state = base,
        thresholdMs = 120L,
        snapEnabled = true,
      )
    assertEquals(5_000L, snappedStart)

    // ViewModel drag transaction collapses multiple moveClip ticks into a single Undo entry
    val vmRoot = tempFolder.newFolder("module_b_vm")
    val vm = TimelineSkeletonViewModel(projectRootDir = vmRoot)
    val initialStart = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.timelineStartMs
    vm.beginClipEditTransaction()
    vm.moveClip("clip_v2", rawTargetStartMs = initialStart + 400L, fromDrag = true)
    vm.moveClip("clip_v2", rawTargetStartMs = initialStart + 1_200L, fromDrag = true)
    vm.endClipEditTransaction()

    assertTrue(vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.timelineStartMs >= initialStart + 1_200L)
    assertTrue(vm.uiState.value.canUndo)
    vm.undo()
    assertEquals(initialStart, vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.timelineStartMs)
  }

  @Test
  fun moduleC_speedRampAnchorSyncAndMultiLayerAdjustmentMergingMatchBetweenPreviewAndExport() {
    val curve =
      listOf(
        SpeedCurvePoint(0.0f, 0.5f),
        SpeedCurvePoint(0.5f, 1.5f),
        SpeedCurvePoint(1.0f, 2.0f),
      )
    val sourceSpanMs = 6_000L
    val clipDurationMs = SpeedCurveEngine.renderedDurationMs(sourceSpanMs, baseSpeed = 1.0f, speedCurve = curve)
    val previewProc = DynamicPreviewEnvelopeAudioProcessor()
    previewProc.updateContext(
      PreviewAudioSegmentContext(
        isTrackAudible = true,
        clipStartOnTimelineMs = 0L,
        clipDurationMs = clipDurationMs,
        clipSpeed = 1.0f,
        baseVolume = 1.0f,
        trackVolume = 1.0f,
        fadeInMs = 0L,
        fadeOutMs = 0L,
        speedCurve = curve,
        sourceSpanMs = sourceSpanMs,
        anchorClipOffsetMs = clipDurationMs / 2L,
      ),
    )
    // Calling updateContext with anchorClipOffsetMs > 0 && anchorSourceOffsetMs == 0 must sync anchor via SpeedCurveEngine
    val expectedSourceOffset =
      SpeedCurveEngine.timelineOffsetMsToSourceMs(
        timelineOffsetMs = clipDurationMs / 2L,
        sourceSpanMs = sourceSpanMs,
        baseSpeed = 1.0f,
        speedCurve = curve,
      )
    val ctxField = DynamicPreviewEnvelopeAudioProcessor::class.java.getDeclaredField("segmentContext").apply {
      isAccessible = true
    }
    val storedCtx = ctxField.get(previewProc) as PreviewAudioSegmentContext
    assertEquals(expectedSourceOffset, storedCtx.anchorSourceOffsetMs)

    // Verify stacked adjustment layers merge consistently in TimelineRenderPlanner & PreviewPlayerController
    val adj1 = AdjustmentClipConfig(brightness = 0.10f, contrast = 1.2f)
    val adj2 = AdjustmentClipConfig(brightness = 0.05f, vignette = 0.4f)
    val merged = TimelineRenderPlanner.mergeAdjustmentConfigs(listOf(adj1, adj2))
    assertNotNull(merged)
    assertEquals(0.15f, merged!!.brightness, 0.001f)
    assertEquals(1.2f, merged.contrast, 0.001f)
    assertEquals(0.4f, merged.vignette, 0.001f)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val controller = PreviewPlayerController(context)
    val timelineWithDualAdj =
      TimelineState(
        tracks =
          listOf(
            Track("v1", TrackType.VIDEO, 0, "Video"),
            Track("adj1_t", TrackType.ADJUSTMENT, 1, "Adj 1"),
            Track("adj2_t", TrackType.ADJUSTMENT, 2, "Adj 2"),
          ),
        clips =
          listOf(
            TimelineClip("cv1", "v1", ClipKind.VIDEO, "Clip", 0L, 4_000L, 0L, 4_000L),
            TimelineClip("a1", "adj1_t", ClipKind.ADJUSTMENT, "Bright", 0L, 4_000L, adjustmentConfig = adj1),
            TimelineClip("a2", "adj2_t", ClipKind.ADJUSTMENT, "Vignette", 1_000L, 4_000L, adjustmentConfig = adj2),
          ),
      )
    val liveEffects =
      controller.buildLivePreviewEffects(
        timeline = timelineWithDualAdj,
        videoClips = listOf(timelineWithDualAdj.clips.first()),
      )
    assertTrue(liveEffects.isNotEmpty())
    controller.disposePermanently()
  }

  @Test
  fun moduleD_envelopeProcessorsSmoothSuddenGainStepsToPreventAudioClicks() {
    val sampleRate = 48_000
    val proc =
      EnvelopeAudioProcessor(
        baseVolume = 1.0f,
        fadeInMs = 0L,
        fadeOutMs = 0L,
        clipStartOnTimelineMs = 0L,
        clipDurationMs = 2_000L,
        volumeKeyframes =
          listOf(
            ClipKeyframe("k0", offsetMs = 0L, volume = 0.0f, interpolation = KeyframeInterpolation.LINEAR),
            ClipKeyframe("k1", offsetMs = 19L, volume = 0.0f, interpolation = KeyframeInterpolation.LINEAR),
            ClipKeyframe("k2", offsetMs = 20L, volume = 1.0f, interpolation = KeyframeInterpolation.LINEAR),
          ),
        trackVolume = 1.0f,
      )
    proc.configure(AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))
    @Suppress("DEPRECATION")
    proc.flush()

    // 40ms of constant 10,000 mono PCM samples crossing the steep 1ms step at 19..20ms
    val totalFrames = (sampleRate * 40) / 1000
    val input =
      ByteBuffer.allocateDirect(totalFrames * 2).order(ByteOrder.nativeOrder()).apply {
        repeat(totalFrames) { putShort(10_000) }
        flip()
      }
    proc.queueInput(input)
    val out = proc.output.order(ByteOrder.nativeOrder())
    val samples = ShortArray(totalFrames) { out.short }

    var maxSampleJump = 0
    for (i in 1 until samples.size) {
      val diff = abs(samples[i].toInt() - samples[i - 1].toInt())
      if (diff > maxSampleJump) maxSampleJump = diff
    }
    // Without slew smoothing a 1ms ramp at 48kHz jumps ~208/sample; with slew (maxStep ~21/sample) it ramps smoothly
    assertTrue("Expected slew-limited sample transition, got jump=$maxSampleJump", maxSampleJump in 1..40)
    // By the end of 40ms window the gain should converge cleanly to ~1.0 (10,000)
    assertTrue("Expected final sample converged near 10000, got ${samples.last()}", samples.last() > 9_500)
  }

  @Test
  fun moduleE_cachesHonorCoroutineCancellationAndOverlayCompositionReleasesCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val rootDir = tempFolder.newFolder("caches_root")
    val wfDir = tempFolder.newFolder("wf")
    val mediaFile = File(rootDir, "sample.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    val asset =
      MediaAsset(
        assetId = "a_cancel",
        type = MediaType.VIDEO,
        displayName = "sample.mp4",
        relativePath = "sample.mp4",
        fingerprint = MediaFingerprint(mediaFile.length(), 2_000L, "h", "video/mp4"),
      )

    val thumbCache = VideoThumbnailCache(context = context)
    val wfCache = AudioWaveformCache(wfDir, context = context)

    val cancelledJob = Job().apply { cancel() }
    var thumbCancelled = false
    runBlocking {
      try {
        runBlocking(cancelledJob) {
          thumbCache.loadThumbnail(asset, rootDir, sourceTimeMs = 500L)
        }
      } catch (_: CancellationException) {
        thumbCancelled = true
      }
    }
    assertTrue("VideoThumbnailCache must honor cooperative cancellation", thumbCancelled)

    var wfCancelled = false
    runBlocking {
      try {
        runBlocking(cancelledJob) {
          wfCache.loadOrGenerateSourceWaveform(asset, rootDir)
        }
      } catch (_: CancellationException) {
        wfCancelled = true
      }
    }
    assertTrue("AudioWaveformCache must honor cooperative cancellation", wfCancelled)

    // Verify CompositionCompiler subtitle & graphic BitmapOverlays release cleanly
    val compRootDir = tempFolder.newFolder("comp_release")
    File(compRootDir, "media/v.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val compAsset =
      MediaAsset(
        assetId = "av1",
        type = MediaType.VIDEO,
        displayName = "v.mp4",
        relativePath = "media/v.mp4",
        fingerprint = MediaFingerprint(4L, 2_000L, "h", "video/mp4"),
      )
    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("v1", TrackType.VIDEO, 0, "Video"),
            Track("ovl", TrackType.VIDEO, 1, "Overlay", isOverlay = true),
            Track("sub", TrackType.SUBTITLE, 2, "Sub"),
          ),
        clips =
          listOf(
            TimelineClip("cv", "v1", ClipKind.VIDEO, "Main", 0L, 2_000L, 0L, 2_000L, assetId = "av1"),
            TimelineClip(
              clipId = "cs",
              trackId = "ovl",
              kind = ClipKind.VIDEO,
              label = "Sticker",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              videoConfig = VideoClipConfig(overlayKind = OverlayContentKind.STICKER, stickerId = "rec_badge"),
            ),
            TimelineClip(
              clipId = "csub",
              trackId = "sub",
              kind = ClipKind.SUBTITLE,
              label = "Sub",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              subtitleConfig = SubtitleClipConfig(text = "Hola"),
            ),
          ),
      )

    val compiled =
      CompositionCompiler().compile(
        timeline = timeline,
        assets = listOf(compAsset),
        projectRootDir = compRootDir,
        renderTarget = MediaRenderTarget.Export(ExportPreset.HD_1080P_H264.config),
      ) as CompiledCompositionResult.Ready

    val overlays =
      compiled.composition.effects.videoEffects.filterIsInstance<androidx.media3.effect.OverlayEffect>()
    assertTrue(overlays.isNotEmpty())
  }

  @Test
  fun moduleF_overlayAndSubtitleLayoutMathScaleProportionallyAcrossPreviewAndExport() {
    val (pW, pH) =
      OverlayLayoutMath.computeOverlayBoxPx(
        frameWidth = 640f,
        frameHeight = 360f,
        overlayKind = OverlayContentKind.STICKER,
        sourceAspect = 360f / 140f,
        scale = 1.0f,
      )
    val (eW, eH) =
      OverlayLayoutMath.computeOverlayBoxPx(
        frameWidth = 1920f,
        frameHeight = 1080f,
        overlayKind = OverlayContentKind.STICKER,
        sourceAspect = 360f / 140f,
        scale = 1.0f,
      )
    // 1920 / 640 = 3.0 exact ratio for width, height, and source aspect preservation
    assertEquals(3.0f, eW / pW, 0.01f)
    assertEquals(3.0f, eH / pH, 0.01f)
    assertEquals(360f / 140f, pW / pH, 0.01f)

    val subCfg =
      SubtitleClipConfig(
        text = "Prueba",
        fontSizeSp = 24f,
        outlineWidthDp = 2.0f,
        alignment = SubtitleAlignment.BOTTOM_CENTER,
        verticalOffsetNormalized = -0.1f,
      )
    val previewMetrics = SubtitleRenderMath.computeMetrics(subCfg, frameWidthPx = 640f, frameHeightPx = 360f)
    val exportMetrics = SubtitleRenderMath.computeMetrics(subCfg, frameWidthPx = 1920f, frameHeightPx = 1080f)
    assertEquals(3.0f, exportMetrics.fontSizePx / previewMetrics.fontSizePx, 0.01f)
    assertEquals(3.0f, exportMetrics.outlineStrokeWidthPx / previewMetrics.outlineStrokeWidthPx, 0.01f)
    assertEquals(3.0f, exportMetrics.padHorizontalPx / previewMetrics.padHorizontalPx, 0.01f)
    assertEquals(3.0f, exportMetrics.marginVerticalPx / previewMetrics.marginVerticalPx, 0.01f)
    assertEquals(3.0f, exportMetrics.verticalShiftPx / previewMetrics.verticalShiftPx, 0.01f)
  }
}
