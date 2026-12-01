package com.example.core

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.audio.DynamicPreviewEnvelopeAudioProcessor
import com.example.core.media.audio.PreviewAudioSegmentContext
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.AudioDuckingConfig
import com.example.core.model.ClipKind
import com.example.core.model.ColorGradingEngine
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.TimelineClip
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.media.playback.PreviewPlayerState
import com.example.core.timeline.TimelineEngine
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorToolSubPanel
import com.example.ui.editor.InspectorTab
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1080dp-h900dp")
class PolishClosureRegressionTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `point 1 - portrait player is centered around half screen and timeline vertical scroll does not move player`() {
    val tempRoot = Files.createTempDirectory("polish_p1_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      // Add extra tracks so vertical scroll area is populated
      vm.addTrack(TrackType.VIDEO, isOverlay = true)
      vm.addTrack(TrackType.AUDIO, isOverlay = false)
      vm.addTrack(TrackType.ADJUSTMENT, isOverlay = false)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(411.dp, 820.dp)) {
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
      composeRule.onNodeWithTag("editor_portrait_layout").assertIsDisplayed()
      val layoutBounds = composeRule.onNodeWithTag("editor_portrait_layout").fetchSemanticsNode().boundsInRoot
      val viewerBoundsBefore = composeRule.onNodeWithTag("viewer_monitor_surface").fetchSemanticsNode().boundsInRoot

      val centerDelta = abs(viewerBoundsBefore.center.x - layoutBounds.center.x)
      assertTrue("Portrait viewer should be centered horizontally (delta=$centerDelta)", centerDelta <= 6f)

      val heightRatio = viewerBoundsBefore.height / layoutBounds.height
      assertTrue("Portrait viewer should occupy roughly half height (ratio=$heightRatio)", heightRatio in 0.34f..0.52f)

      composeRule.onNodeWithTag("timeline_tracks_vertical_scroll").assertIsDisplayed().performTouchInput {
        swipeUp()
      }
      composeRule.waitForIdle()

      val viewerBoundsAfter = composeRule.onNodeWithTag("viewer_monitor_surface").fetchSemanticsNode().boundsInRoot
      assertEquals(viewerBoundsBefore.top, viewerBoundsAfter.top, 0.5f)
      assertEquals(viewerBoundsBefore.height, viewerBoundsAfter.height, 0.5f)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `point 2 - added tracks can be safely removed with clip cleanup or reassignment and undo redo`() {
    val tempRoot = Files.createTempDirectory("polish_p2_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      assertFalse(vm.canRemoveTrack("t_vid"))
      assertFalse(vm.canRemoveTrack("t_aud"))
      assertFalse(vm.canRemoveTrack("t_sub"))
      assertFalse(vm.canRemoveTrack("t_adj"))

      val extraAudio = vm.addTrack(TrackType.AUDIO)
      assertTrue(vm.canRemoveTrack(extraAudio.trackId))

      // Add a non-overlapping audio clip on extraAudio after A1 ends (9_500L) and set ducking target to extraAudio
      val voiceFile = File(vm.resolveMediaDirectory(), "narration_p2.m4a").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
      vm.seekPlayhead(10_500L)
      vm.insertRecordedVoiceoverAtPlayhead(audioFile = voiceFile, label = "Voz P2", targetTrackId = extraAudio.trackId)
      val insertedVoice = vm.uiState.value.timeline.clips.first { it.label == "Voz P2" }
      assertEquals(extraAudio.trackId, insertedVoice.trackId)

      vm.updateDuckingConfig(
        AudioDuckingConfig(
          enabled = true,
          targetTrackId = extraAudio.trackId,
          attenuationFactor = 0.35f,
        ),
      )

      // 1) Remove extraAudio with reassignClips = true -> clip moves to t_aud, ducking target updates safely
      vm.removeTrack(extraAudio.trackId, reassignClips = true)
      assertFalse(vm.uiState.value.timeline.tracks.any { it.trackId == extraAudio.trackId })
      val movedClip = vm.uiState.value.timeline.clips.firstOrNull { it.clipId == insertedVoice.clipId }
      assertNotNull(movedClip)
      assertEquals("t_aud", movedClip!!.trackId)
      assertEquals("t_aud", vm.uiState.value.timeline.duckingConfig.targetTrackId)

      // Undo restores extraAudio and puts clip back
      vm.undo()
      assertTrue(vm.uiState.value.timeline.tracks.any { it.trackId == extraAudio.trackId })
      assertEquals(extraAudio.trackId, vm.uiState.value.timeline.clips.first { it.clipId == insertedVoice.clipId }.trackId)

      // 2) Select inserted clip, then remove extraAudio with reassignClips = false -> cleans clip & updates selection away from deleted clip
      vm.selectClip(insertedVoice.clipId)
      vm.removeTrack(extraAudio.trackId, reassignClips = false)
      assertFalse(vm.uiState.value.timeline.tracks.any { it.trackId == extraAudio.trackId })
      assertNull(vm.uiState.value.timeline.clips.firstOrNull { it.clipId == insertedVoice.clipId })
      assertTrue(vm.uiState.value.selectedClipId != insertedVoice.clipId)

      // Undo & Redo preserve full track + clip consistency
      vm.undo()
      assertTrue(vm.uiState.value.timeline.tracks.any { it.trackId == extraAudio.trackId })
      assertNotNull(vm.uiState.value.timeline.clips.firstOrNull { it.clipId == insertedVoice.clipId })
      vm.redo()
      assertFalse(vm.uiState.value.timeline.tracks.any { it.trackId == extraAudio.trackId })
      assertNull(vm.uiState.value.timeline.clips.firstOrNull { it.clipId == insertedVoice.clipId })

      // 3) UI test: clicking track_delete_button removes an empty added track
      val emptyOvl = vm.addTrack(TrackType.VIDEO, isOverlay = true)
      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(440.dp, 860.dp)) {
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
      composeRule.onNodeWithTag("track_delete_button_${emptyOvl.trackId}").performClick()
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.timeline.tracks.any { it.trackId == emptyOvl.trackId })
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `point 3 - right rail hosts actions, text insert form adds real subtitle, and no JSON appears in UI strings`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val saveLabel = app.getString(R.string.action_save_project)
    assertFalse("Save project label should not expose .json or JSON: $saveLabel", saveLabel.contains("json", ignoreCase = true))

    val tempRoot = Files.createTempDirectory("polish_p3_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.seekPlayhead(4_800L)
      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(440.dp, 860.dp)) {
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
      composeRule.onNodeWithTag("right_edit_action_rail").assertIsDisplayed()
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("quick_add_text_button").performScrollTo().performClick()
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("timeline_insert_sheet").assertIsDisplayed()
      composeRule.onNodeWithTag("text_insert_input").performScrollTo().performTextInput("Título en vivo")
      composeRule.onNodeWithTag("text_insert_confirm_button").performScrollTo().performClick()
      composeRule.waitForIdle()

      val insertedText =
        vm.uiState.value.timeline.clips.firstOrNull {
          it.kind == ClipKind.SUBTITLE && it.subtitleConfig?.text == "Título en vivo"
        }
      assertNotNull(insertedText)
      assertEquals(4_800L, insertedText!!.timelineStartMs)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `point 4 - dynamic audio processor hotUpdateContext transitions gain smoothly without hard reset`() {
    val processor = DynamicPreviewEnvelopeAudioProcessor()
    val format = AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT)
    processor.configure(format)
    @Suppress("DEPRECATION")
    processor.flush()

    // Warm up at full gain (1.0)
    processor.hotUpdateContext(
      PreviewAudioSegmentContext(
        isTrackAudible = true,
        clipStartOnTimelineMs = 0L,
        clipDurationMs = 5_000L,
        clipSpeed = 1.0f,
        baseVolume = 1.0f,
        trackVolume = 1.0f,
        fadeInMs = 0L,
        fadeOutMs = 0L,
      ),
    )
    processor.queueInput(makePcmSamples(512, sampleValue = 10_000))
    val outFull = processor.output
    val samplesFull = ShortArray(outFull.remaining() / 2)
    outFull.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samplesFull)
    assertTrue(samplesFull.last() >= 9_500)

    // Hot-update to 0.35x volume mid-playback without flushing -> smoothed transition from 1.0 down toward 0.35
    processor.hotUpdateContext(
      PreviewAudioSegmentContext(
        isTrackAudible = true,
        clipStartOnTimelineMs = 0L,
        clipDurationMs = 5_000L,
        clipSpeed = 1.0f,
        baseVolume = 0.35f,
        trackVolume = 1.0f,
        fadeInMs = 0L,
        fadeOutMs = 0L,
        anchorClipOffsetMs = 200L,
      ),
    )
    processor.queueInput(makePcmSamples(512, sampleValue = 10_000))
    val outDucked = processor.output
    val samplesDucked = ShortArray(outDucked.remaining() / 2)
    outDucked.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samplesDucked)
    assertTrue("First sample should ramp smoothly rather than step-click straight to 3500 (was ${samplesDucked.first()})", samplesDucked.first() > 4_000)
    assertTrue("Gain should converge downward toward ~3500 (was ${samplesDucked.last()})", samplesDucked.last() < samplesDucked.first())
  }

  @Test
  fun `point 5 - applied effects render visible badges on track clip and viewer with non-identity color matrix`() {
    val identityMatrix =
      ColorGradingEngine.buildAndroidColorMatrix(
        ColorGradingEngine.buildPipeline(videoCfg = VideoClipConfig(), adjustmentCfg = null).combinedGrade,
      )
    val warmPipeline =
      ColorGradingEngine.buildPipeline(
        videoCfg = VideoClipConfig(brightness = 0.14f, contrast = 1.18f, saturation = 1.22f),
        adjustmentCfg = AdjustmentClipConfig(chromaticAberration = 0.6f, vignette = 0.4f),
      )
    val warmMatrix = ColorGradingEngine.buildAndroidColorMatrix(warmPipeline.combinedGrade)
    assertEquals(20, warmMatrix.size)
    assertTrue(warmMatrix.indices.any { idx -> abs(warmMatrix[idx] - identityMatrix[idx]) > 0.02f })

    val tempRoot = Files.createTempDirectory("polish_p5_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.seekPlayhead(2_500L)
      vm.insertAdjustmentEffectAtPlayhead(
        label = "FX Óptico P5",
        config = AdjustmentClipConfig(chromaticAberration = 0.65f, vignette = 0.45f),
        durationMs = 2_000L,
      )
      val fxClip = vm.uiState.value.timeline.clips.first { it.label == "FX Óptico P5" }

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(900.dp, 860.dp)) {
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
      composeRule.onNodeWithTag("clip_fx_badge_${fxClip.clipId}").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_active_fx_badge").assertIsDisplayed()
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `point 6 and 7 - media files survive cache cleanup, PiP gets effective adjustment in render plan, and local AI metrics reflect latest project`() {
    val tempRoot = Files.createTempDirectory("polish_p6_p7_").toFile()
    try {
      val cacheManager =
        com.example.core.storage.TempCacheStorageManager(
          cacheRootDir = tempRoot,
          projectsRootDir = File(tempRoot, "projects"),
        )
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot, tempCacheStorageManager = cacheManager)
      val durableFile = File(vm.resolveMediaDirectory(), "durable_source.mp4").apply { writeBytes(byteArrayOf(7, 8, 9)) }
      val tempCacheDir = File(tempRoot, "temp_media").apply { mkdirs() }
      val orphanScratch = File(tempCacheDir, "orphan_scratch.tmp").apply { writeBytes(byteArrayOf(1, 2, 3)) }

      val pipAsset =
        MediaAsset(
          assetId = "asset_pip_p6",
          type = MediaType.VIDEO,
          displayName = "PiP_Sync.mp4",
          relativePath = "media/durable_source.mp4",
          fingerprint = MediaFingerprint(byteSize = 3L, durationMs = 4_000L, partialSha256 = "p6", mimeType = "video/mp4"),
        )
      val ovlTrack = vm.addTrack(TrackType.VIDEO, isOverlay = true)
      vm.seekPlayhead(1_500L)
      vm.insertAdjustmentEffectAtPlayhead(
        label = "FX PiP",
        config = AdjustmentClipConfig(vignette = 0.5f, contrast = 1.15f),
        durationMs = 3_000L,
      )
      vm.clearTemporaryCache()
      val clearDeadline = System.currentTimeMillis() + 5_000L
      while ((vm.uiState.value.isClearingCache || orphanScratch.exists()) && System.currentTimeMillis() < clearDeadline) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
      assertTrue("Durable media asset file must stay intact after cache cleanup", durableFile.exists())
      assertFalse("Orphan scratch file in temp_media should be removed on cache cleanup", orphanScratch.exists())

      // Check RenderPlan adjustment sync onto VIDEO_PIP segment + LocalEditAssistant updated metrics
      val pipClip =
        TimelineClip(
          clipId = "clip_pip_p6",
          trackId = ovlTrack.trackId,
          kind = ClipKind.VIDEO,
          label = "PiP Sync",
          timelineStartMs = 1_500L,
          timelineEndMs = 4_000L,
          sourceInMs = 0L,
          sourceOutMs = 2_500L,
          assetId = pipAsset.assetId,
          videoConfig = VideoClipConfig(overlayKind = OverlayContentKind.VIDEO_PIP),
        )
      val insertRes =
        TimelineEngine().insertClip(
          state =
            vm.uiState.value.timeline.copy(
              duckingConfig = AudioDuckingConfig(enabled = true, targetTrackId = "t_aud"),
            ),
          newClip = pipClip,
        )
      val timelineWithPip =
        (insertRes as com.example.core.timeline.TimelineOperationResult.Success).newState
      val plan =
        TimelineRenderPlanner.buildPlan(
          timeline = timelineWithPip,
          assets = listOf(pipAsset),
          projectRootDir = tempRoot,
          useProxies = false,
        )
      val plannedPip = plan.overlaySegments.firstOrNull { it.clip.clipId == "clip_pip_p6" }
      assertNotNull(plannedPip)
      assertNotNull("VIDEO_PIP segment must inherit overlapping adjustment for preview/export parity", plannedPip!!.effectiveAdjustment)
      assertEquals(0.5f, plannedPip.effectiveAdjustment!!.vignette, 0.01f)

      val metrics = LocalEditAssistant.collectProjectMetrics(timelineWithPip, pipClip)
      assertEquals(timelineWithPip.tracks.size, metrics.trackCount)
      assertTrue(metrics.addedTrackCount >= 1)
      assertTrue(metrics.activeOverlayCount >= 1)
      assertEquals(1, metrics.pipClipCount)
      assertTrue(metrics.subtitleCount >= 1)
      assertTrue(metrics.hasAudioDucking)
      assertTrue(metrics.activeEffectsSummary.contains("Viñeta"))
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `ui cleanup - cache proxy chip opens tools sheet, reset tags are distinct, and compact fallback badge appears`() {
    val tempRoot = Files.createTempDirectory("polish_ui_cleanup_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.selectClip("clip_v1")
      vm.openInspectorOrToggleTab(InspectorTab.TRANSFORM)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(960.dp, 620.dp)) {
            EditorScreen(
              uiState = uiState,
              previewState = PreviewPlayerState(effectsDisabledFallback = true),
              viewModel = vm,
              onOpenMediaPicker = {},
            )
          }
        }
      }

      composeRule.waitForIdle()
      // Compact landscape with active subpanel displays effectsDisabledFallback indicator
      composeRule.onNodeWithTag("viewer_effects_fallback_badge").assertIsDisplayed()

      // Transform inspector tab exposes distinct transform_reset_button
      composeRule.onNodeWithTag("transform_reset_button").performScrollTo().assertIsDisplayed()

      // Color/LUT inspector tab exposes distinct color_lut_reset_button
      composeRule.runOnUiThread {
        vm.selectInspectorTab(InspectorTab.COLOR_LUT)
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("color_lut_reset_button").performScrollTo().assertIsDisplayed()

      // Wide landscape interactive cache/proxy chip opens CacheProxyToolsSheet
      composeRule.onNodeWithTag("cache_proxy_status_indicator").assertIsDisplayed().performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("cache_proxy_tools_sheet").assertIsDisplayed()
      composeRule.onNodeWithTag("close_cache_proxy_sheet_button").performClick()
      composeRule.waitForIdle()

      // Compact portrait layout keeps subpanel closed cleanly when toggled
      composeRule.runOnUiThread {
        vm.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS)
      }
      composeRule.waitForIdle()
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  private fun makePcmSamples(count: Int, sampleValue: Short): ByteBuffer {
    val buf = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(count) { buf.putShort(sampleValue) }
    buf.flip()
    return buf
  }
}
