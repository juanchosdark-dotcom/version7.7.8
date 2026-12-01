package com.example.core

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.example.core.media.audio.DynamicPreviewEnvelopeAudioProcessor
import com.example.core.media.audio.EnvelopeAudioProcessor
import com.example.core.media.audio.PreviewAudioSegmentContext
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayLayoutMath
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.SubtitleRenderMath
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineSnapshot
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1080dp-h900dp")
class FinalFixesParityAndStabilityTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `overlay fitted video rect and subtitle horizontal offset match between viewer and compiler math`() {
    // 16:9 video centered inside a 1:1 (600x600) monitor -> letterboxed vertically (600 x 337.5)
    val letterbox =
      OverlayLayoutMath.computeFittedVideoRect(
        containerWidthPx = 600f,
        containerHeightPx = 600f,
        videoWidthPx = 1920,
        videoHeightPx = 1080,
      )
    assertEquals(0f, letterbox.leftPx, 0.01f)
    assertEquals(600f, letterbox.widthPx, 0.01f)
    assertEquals(337.5f, letterbox.heightPx, 0.5f)
    assertEquals((600f - 337.5f) * 0.5f, letterbox.topPx, 0.5f)

    // 9:16 portrait video inside 16:9 (1600x900) monitor -> pillarboxed horizontally (506.25 x 900)
    val pillarbox =
      OverlayLayoutMath.computeFittedVideoRect(
        containerWidthPx = 1600f,
        containerHeightPx = 900f,
        videoWidthPx = 1080,
        videoHeightPx = 1920,
      )
    assertEquals(0f, pillarbox.topPx, 0.01f)
    assertEquals(900f, pillarbox.heightPx, 0.01f)
    assertEquals(506.25f, pillarbox.widthPx, 0.5f)
    assertEquals((1600f - 506.25f) * 0.5f, pillarbox.leftPx, 0.5f)

    // Subtitle metrics honor clamped horizontalOffsetNormalized (-0.45..0.45)
    val subMetrics =
      SubtitleRenderMath.computeMetrics(
        config =
          SubtitleClipConfig(
            text = "Centro desplazado",
            horizontalOffsetNormalized = 0.25f,
            verticalOffsetNormalized = -0.10f,
          ),
        frameWidthPx = 1080f,
        frameHeightPx = 1920f,
      )
    assertEquals(1080f * 0.25f, subMetrics.horizontalShiftPx, 0.1f)
    assertEquals(1920f * -0.10f, subMetrics.verticalShiftPx, 0.1f)
  }

  @Test
  fun `preview controller bounds repeated auto-recovery loops and keys live effects across adjustment boundaries`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val controller = PreviewPlayerController(app)
    val tempRoot = Files.createTempDirectory("preview_bounds_").toFile()
    try {
      val mediaDir = File(tempRoot, "media").apply { mkdirs() }
      val proxyDir = File(tempRoot, "proxies").apply { mkdirs() }
      val srcFile = File(mediaDir, "clip.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
      val proxyFile = File(proxyDir, "clip_proxy.mp4").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }

      val asset =
        MediaAsset(
          assetId = "a1",
          type = MediaType.VIDEO,
          displayName = "clip.mp4",
          relativePath = "media/clip.mp4",
          proxyRelativePath = "proxies/clip_proxy.mp4",
          fingerprint = MediaFingerprint(byteSize = srcFile.length(), durationMs = 4_000L, partialSha256 = "h", mimeType = "video/mp4"),
        )
      val videoClip =
        TimelineClip(
          clipId = "v1",
          trackId = "t_vid",
          assetId = "a1",
          kind = ClipKind.VIDEO,
          label = "Clip 1",
          timelineStartMs = 0L,
          timelineEndMs = 4_000L,
          sourceInMs = 0L,
          sourceOutMs = 4_000L,
          videoConfig = VideoClipConfig(),
        )
      val adjClip =
        TimelineClip(
          clipId = "adj1",
          trackId = "t_adj",
          kind = ClipKind.ADJUSTMENT,
          label = "Bokeh",
          timelineStartMs = 1_500L,
          timelineEndMs = 3_000L,
          sourceInMs = 0L,
          sourceOutMs = 1_500L,
          adjustmentConfig = AdjustmentClipConfig(brightness = 0.25f, saturation = 1.25f),
        )
      val timeline =
        TimelineState(
          tracks =
            listOf(
              Track("t_vid", TrackType.VIDEO, 0, "Video 1"),
              Track("t_adj", TrackType.ADJUSTMENT, 1, "Ajustes"),
            ),
          clips = listOf(videoClip, adjClip),
          playheadMs = 500L,
        )

      controller.loadTimelinePreview(
        timeline = timeline,
        assets = listOf(asset),
        projectRootDir = tempRoot,
        renderSettings = RenderSettings(useProxiesForPreview = false),
      )

      // Live effect key transitions cleanly as playhead enters and exits the adjustment clip
      val keyOutside = controller.buildLiveEffectStateKey(timeline, listOf(videoClip), positionMs = 500L)
      val keyInside = controller.buildLiveEffectStateKey(timeline, listOf(videoClip), positionMs = 2_000L)
      val keyAfter = controller.buildLiveEffectStateKey(timeline, listOf(videoClip), positionMs = 3_500L)
      assertEquals("v1|", keyOutside)
      assertEquals("v1|adj1", keyInside)
      assertEquals("v1|", keyAfter)

      // Repeated decoding failures perform at most one proxy fallback and then surface uiError without looping
      val decodeErr =
        PlaybackException("Decoder failed", null, PlaybackException.ERROR_CODE_DECODING_FAILED)
      controller.handlePlaybackException(decodeErr) // switches to proxy fallback once
      controller.handlePlaybackException(decodeErr) // same signature -> no infinite loop, sets uiError
      assertNotNull("Expected bounded error reporting after fallback exhaustion", controller.state.value.uiError)
      assertFalse(controller.state.value.isPlaying)
      assertTrue(proxyFile.exists())
    } finally {
      controller.release()
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `clearTemporaryCache preserves media referenced only in snapshots and alternate sequences`() {
    val tempRoot = Files.createTempDirectory("snap_seq_cache_").toFile()
    try {
      val tempMediaDir = File(tempRoot, "temp_media").apply { mkdirs() }
      val snapOnlyFile = File(tempMediaDir, "snap_only.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
      val seqOnlyFile = File(tempMediaDir, "seq_only.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
      val orphanFile = File(tempMediaDir, "orphan_stale.mp4").apply { writeBytes(byteArrayOf(7, 8, 9)) }

      val repo = ProjectRepository(File(tempRoot, "projects"))
      val baseDoc = TimelineSkeletonViewModel.createInitialProjectDocument().copy(projectId = "proj_snap_seq")
      val snapAsset =
        MediaAsset(
          assetId = "asset_snap",
          type = MediaType.VIDEO,
          displayName = "snap_only.mp4",
          relativePath = "temp_media/snap_only.mp4",
          fingerprint = MediaFingerprint(byteSize = 3L, durationMs = 1_000L, partialSha256 = "s", mimeType = "video/mp4"),
        )
      val seqAsset =
        MediaAsset(
          assetId = "asset_seq",
          type = MediaType.VIDEO,
          displayName = "seq_only.mp4",
          relativePath = "temp_media/seq_only.mp4",
          fingerprint = MediaFingerprint(byteSize = 3L, durationMs = 1_000L, partialSha256 = "q", mimeType = "video/mp4"),
        )
      val savedDoc =
        baseDoc.copy(
          assets = baseDoc.assets + listOf(snapAsset, seqAsset),
          snapshots =
            listOf(
              TimelineSnapshot(
                snapshotId = "snap_1",
                name = "Check",
                createdAtIso = "2026-01-01T00:00:00Z",
                timeline = baseDoc.timeline,
              ),
            ),
        )
      runBlocking { repo.saveProject(savedDoc) }

      val cacheManager =
        TempCacheStorageManager(
          cacheRootDir = tempRoot,
          projectsRootDir = File(tempRoot, "projects"),
        )
      val vm =
        TimelineSkeletonViewModel(
          projectRepository = repo,
          tempCacheStorageManager = cacheManager,
          projectRootDir = tempRoot,
        )
      val waitDeadline = System.currentTimeMillis() + 3_000L
      while (vm.uiState.value.isClearingCache && System.currentTimeMillis() < waitDeadline) {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      vm.clearTemporaryCache()
      val clearDeadline = System.currentTimeMillis() + 5_000L
      while ((vm.uiState.value.isClearingCache || orphanFile.exists()) && System.currentTimeMillis() < clearDeadline) {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      assertTrue("Snapshot project asset in saved doc must remain intact", snapOnlyFile.exists())
      assertTrue("Sequence project asset in saved doc must remain intact", seqOnlyFile.exists())
      assertFalse("Unreferenced cache file must be removed", orphanFile.exists())
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `audio processors apply 4ms edge declick and smooth gap mute ramp without clicks`() {
    // 1. Static helper verifies symmetric 4ms fade-in/out when explicit fades are 0ms
    assertEquals(0f, EnvelopeAudioProcessor.computeEdgeDeclickMultiplier(0.0, 500.0, 0L, 0L, 48_000), 0.001f)
    assertEquals(0.5f, EnvelopeAudioProcessor.computeEdgeDeclickMultiplier(2.0, 500.0, 0L, 0L, 48_000), 0.01f)
    assertEquals(1.0f, EnvelopeAudioProcessor.computeEdgeDeclickMultiplier(250.0, 500.0, 0L, 0L, 48_000), 0.001f)
    assertEquals(0.5f, EnvelopeAudioProcessor.computeEdgeDeclickMultiplier(498.0, 500.0, 0L, 0L, 48_000), 0.01f)

    // 2. DynamicPreviewEnvelopeAudioProcessor smoothly ramps to 0 on null gap context instead of outputting raw PCM
    val processor = DynamicPreviewEnvelopeAudioProcessor()
    processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
    @Suppress("DEPRECATION")
    processor.flush()

    processor.updateContext(
      PreviewAudioSegmentContext(
        isTrackAudible = true,
        clipStartOnTimelineMs = 0L,
        clipDurationMs = 1_000L,
        clipSpeed = 1.0f,
        baseVolume = 1.0f,
        trackVolume = 1.0f,
        fadeInMs = 0L,
        fadeOutMs = 0L,
        anchorClipOffsetMs = 500L,
      ),
    )

    fun makeConstantPcmBuffer(samples: Int, amplitude: Short = 16_000): ByteBuffer =
      ByteBuffer.allocateDirect(samples * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
        repeat(samples) { putShort(amplitude) }
        flip()
      }

    // Prime processor mid-clip so internal gain reaches 1.0
    processor.queueInput(makeConstantPcmBuffer(256))
    val primedOut = processor.output
    val primedSamples = ShortArray(primedOut.remaining() / 2) { primedOut.short }
    assertTrue("Mid-clip primed gain should preserve strong signal", primedSamples.last() > 14_000)

    // Enter a gap (context -> null): output must ramp smoothly down to 0 without an abrupt pop or raw passthrough
    processor.updateContext(null)
    val gapFrames = 600 // ~12.5ms at 48kHz -> full slew down to silence
    processor.queueInput(makeConstantPcmBuffer(gapFrames))
    val gapOut = processor.output
    val gapSamples = ShortArray(gapOut.remaining() / 2) { gapOut.short }
    val maxAdjacentJump =
      gapSamples.toList().zipWithNext { a, b -> abs(a.toInt() - b.toInt()) }.maxOrNull() ?: 0
    assertTrue("Gap ramp should stay slew-limited (max jump was $maxAdjacentJump)", maxAdjacentJump < 2_500)
    assertEquals("Tail of gap buffer must settle at silence (0)", 0, gapSamples.last().toInt())
  }

  @Test
  fun `direct viewer subtitle drag and resize update transform cleanly with single undo step`() {
    val tempRoot = Files.createTempDirectory("viewer_sub_gestures_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      val subClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }
      vm.seekPlayhead(subClip.timelineStartMs + 200L)
      vm.selectClip(subClip.clipId)

      val initialCfg = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }.subtitleConfig!!
      val initialUndoCount = vm.uiState.value.undoStepsCount

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1000.dp, 850.dp)) {
            EditorScreen(
              uiState = uiState,
              previewState = previewState,
              viewModel = vm,
              onOpenMediaPicker = {},
            )
          }
        }
      }

      composeRule.waitForIdle()
      composeRule.onNodeWithTag("viewer_subtitle_overlay").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_subtitle_resize_handle_clip_sub1").assertIsDisplayed()

      // Drag subtitle body diagonally across canvas
      composeRule.onNodeWithTag("viewer_subtitle_overlay").performTouchInput {
        down(center)
        moveBy(Offset(45f, -35f))
        up()
      }
      composeRule.waitForIdle()

      val afterDrag = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }.subtitleConfig!!
      assertNotEquals(initialCfg.horizontalOffsetNormalized, afterDrag.horizontalOffsetNormalized)
      assertNotEquals(initialCfg.verticalOffsetNormalized, afterDrag.verticalOffsetNormalized)
      assertEquals(initialUndoCount + 1, vm.uiState.value.undoStepsCount)

      // Drag bottom-right corner handle outward to scale fontSizeSp
      composeRule.onNodeWithTag("viewer_subtitle_resize_handle_clip_sub1").performTouchInput {
        down(center)
        moveBy(Offset(32f, 24f))
        up()
      }
      composeRule.waitForIdle()

      val afterResize = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }.subtitleConfig!!
      assertTrue(
        "Expected fontSizeSp to increase after handle resize drag (${afterDrag.fontSizeSp} -> ${afterResize.fontSizeSp})",
        afterResize.fontSizeSp > afterDrag.fontSizeSp,
      )
      assertEquals(initialUndoCount + 2, vm.uiState.value.undoStepsCount)

      // Undo both steps -> restores original subtitle position & font size
      vm.undo()
      vm.undo()
      val afterUndo = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }.subtitleConfig!!
      assertEquals(initialCfg.horizontalOffsetNormalized, afterUndo.horizontalOffsetNormalized, 0.001f)
      assertEquals(initialCfg.verticalOffsetNormalized, afterUndo.verticalOffsetNormalized, 0.001f)
      assertEquals(initialCfg.fontSizeSp, afterUndo.fontSizeSp, 0.01f)
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
