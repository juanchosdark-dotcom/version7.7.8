package com.example.ui

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.ProjectDocument
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineSequence
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineGlassTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class LumaPrecisionTimelineUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun createViewModel(rootDir: File): TimelineSkeletonViewModel {
    val guard =
      object : ResourceGuard {
        override val snapshot: StateFlow<ResourceSnapshot> =
          MutableStateFlow(
            ResourceSnapshot(
              ThermalTier.NORMAL,
              4096L,
              isLowMemory = false,
              batteryPercent = 95,
              isPowerSaveMode = false,
              canRunInference = true,
            ),
          )
        override val deviceProfile: StateFlow<DeviceProfile> =
          MutableStateFlow(DeviceProfile(tier = DeviceMemoryTier.PERFORMANCE))

        override fun refreshNow(settings: LocalAiSettings): ResourceSnapshot = snapshot.value
        override fun resolveDeviceProfile(settings: LocalAiSettings): DeviceProfile = deviceProfile.value
        override fun startMonitoring(settings: LocalAiSettings) = Unit
        override fun stopMonitoring() = Unit
      }
    return TimelineSkeletonViewModel(
      projectRootDir = rootDir,
      thumbnailCache = VideoThumbnailCache(),
      resourceGuard = guard,
      localEditAssistant = LocalEditAssistant(guard),
      projectRepository = ProjectRepository(rootDir),
      tempCacheStorageManager = TempCacheStorageManager(rootDir, rootDir),
      aiOrchestrator = FrameLineAiOrchestrator(),
    )
  }

  @Test
  fun directTrimHandlesAndIndependentDragGripWorkAcrossVideoSubtitleAndOverlayWithUndo() {
    val tempRoot = Files.createTempDirectory("frameline_luma_trim_drag_ui_").toFile()
    try {
      val vm = createViewModel(tempRoot)
      vm.insertStickerOrLogoAtPlayhead(
        stickerId = "frameline_logo",
        title = "Logo Studio",
        isLogo = true,
        durationMs = 3_000L,
      )
      val overlayClipId = vm.uiState.value.timeline.clips.first { it.videoConfig?.overlayKind == OverlayContentKind.LOGO }.clipId
      vm.selectClip(null)

      composeRule.setContent {
        FrameLineGlassTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1020.dp, 760.dp)) {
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

      // 1. Video clip right trim handle drag shortens clip_v1 and undo restores
      composeRule.runOnUiThread { vm.selectClip("clip_v1") }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_quick_inspector_bar").assertIsDisplayed()
      val v1EndBefore = vm.uiState.value.selectedClip!!.timelineEndMs
      composeRule.onNodeWithTag("trim_handle_end_clip_v1").performTouchInput {
        swipeLeft(startX = centerX, endX = centerX - 110f)
      }
      composeRule.waitForIdle()
      val v1EndAfter = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.timelineEndMs
      assertTrue("Expected clip_v1 end to shorten after handle drag (before=$v1EndBefore, after=$v1EndAfter)", v1EndAfter < v1EndBefore)
      composeRule.runOnUiThread { vm.undo() }
      composeRule.waitForIdle()
      assertEquals(v1EndBefore, vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.timelineEndMs)

      // 2. Subtitle trim handle drag + independent horizontal drag grip move
      composeRule.runOnUiThread { vm.selectClip("clip_sub1") }
      composeRule.waitForIdle()
      val subBefore = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }
      composeRule.onNodeWithTag("trim_handle_end_clip_sub1").performTouchInput {
        swipeRight(startX = centerX, endX = centerX + 90f)
      }
      composeRule.waitForIdle()
      val subAfterTrim = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }
      assertTrue("Subtitle end should extend after right trim drag", subAfterTrim.timelineEndMs > subBefore.timelineEndMs)

      val subStartBeforeDrag = subAfterTrim.timelineStartMs
      composeRule.onNodeWithTag("clip_drag_grip_clip_sub1").performTouchInput {
        down(center)
        moveBy(Offset(140f, 0f))
        up()
      }
      composeRule.waitForIdle()
      val subAfterDrag = vm.uiState.value.timeline.clips.first { it.clipId == "clip_sub1" }
      assertTrue("Subtitle start should shift horizontally via drag grip (before=$subStartBeforeDrag, after=${subAfterDrag.timelineStartMs})", subAfterDrag.timelineStartMs > subStartBeforeDrag)

      // 3. Graphic overlay trim handle + non-audio strict guard in ContextualQuickInspectorBar
      composeRule.runOnUiThread { vm.selectClip(overlayClipId) }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("quick_inspector_clip_mode").assertIsDisplayed()
      composeRule.onNodeWithTag("quick_clip_opacity_button").assertExists()
      composeRule.onNodeWithTag("quick_clip_audio_mute_button").assertDoesNotExist()
      composeRule.onNodeWithTag("quick_clip_audio_volume_button").assertDoesNotExist()
      composeRule.onNodeWithTag("quick_clip_audio_fade_button").assertDoesNotExist()

      val ovEndBefore = vm.uiState.value.timeline.clips.first { it.clipId == overlayClipId }.timelineEndMs
      composeRule.onNodeWithTag("trim_handle_end_$overlayClipId").performTouchInput {
        swipeRight(startX = centerX, endX = centerX + 80f)
      }
      composeRule.waitForIdle()
      val ovEndAfter = vm.uiState.value.timeline.clips.first { it.clipId == overlayClipId }.timelineEndMs
      assertTrue("Overlay right trim handle should extend duration", ovEndAfter > ovEndBefore)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun markerHorizontalDragSelectionInlineEditSingleDeleteAndSingleAiEffectRevertWithComparator() {
    val tempRoot = Files.createTempDirectory("frameline_luma_marker_ai_ui_").toFile()
    try {
      val vm = createViewModel(tempRoot)
      vm.setLocalAiEnabled(true)
      val existingMarkerIds = vm.uiState.value.timeline.markers.map { it.markerId }.toSet()
      vm.addMarkerAtPlayhead("Manual")
      val manualMarkerId = vm.uiState.value.timeline.markers.first { it.markerId !in existingMarkerIds }.markerId

      composeRule.setContent {
        FrameLineGlassTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1020.dp, 760.dp)) {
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

      // 1. Tap & drag marker horizontally on ruler -> updates position without moving clips
      val markerBeforeMs = vm.uiState.value.timeline.markers.first { it.markerId == manualMarkerId }.positionMs
      composeRule.onNodeWithTag("marker_pin_$manualMarkerId").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("quick_inspector_marker_mode").assertIsDisplayed()

      composeRule.onNodeWithTag("marker_pin_$manualMarkerId").performTouchInput {
        swipeRight(startX = centerX, endX = centerX + 120f)
      }
      composeRule.waitForIdle()
      val markerAfterMs = vm.uiState.value.timeline.markers.first { it.markerId == manualMarkerId }.positionMs
      assertTrue("Dragging marker pin should shift positionMs (before=$markerBeforeMs, after=$markerAfterMs)", markerAfterMs > markerBeforeMs)

      // 2. Nudge & edit label via quick marker inspector, then delete ONLY that marker
      composeRule.onNodeWithTag("quick_marker_nudge_right_button").performClick()
      composeRule.waitForIdle()
      assertEquals(markerAfterMs + 100L, vm.uiState.value.selectedMarker!!.positionMs)

      composeRule.onNodeWithTag("quick_marker_edit_label_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("quick_marker_label_input").performTextReplacement("Corte Beat")
      composeRule.onNodeWithTag("quick_marker_label_save_button").performClick()
      composeRule.waitForIdle()
      assertEquals("Corte Beat", vm.uiState.value.selectedMarker!!.label)

      composeRule.onNodeWithTag("delete_selected_marker_button").performClick()
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.timeline.markers.any { it.markerId == manualMarkerId })

      // 3. Run AI macro -> select AI video clip -> revert ONE individual AI effect while preserving siblings
      val baselineBeforeAi = vm.uiState.value.timeline
      vm.runAgentCommand(
        prompt = "Corta las pausas largas, acelera ritmo 1.15x, aplica look cine con grano y traduce mis subtítulos al inglés",
        triggerExportOnFinish = false,
      )
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        !vm.uiState.value.isRunningAgent && vm.uiState.value.appliedAiAdjustments.size >= 2
      }
      composeRule.waitForIdle()

      val afterAiVideo = vm.uiState.value.timeline.clips.first { it.kind == ClipKind.VIDEO }
      composeRule.runOnUiThread { vm.selectClip(afterAiVideo.clipId) }
      composeRule.waitForIdle()

      val adjustmentsBefore = vm.uiState.value.appliedAiAdjustments
      val targetSingleAdj =
        adjustmentsBefore.firstOrNull { it.targetClipId == afterAiVideo.clipId }
          ?: adjustmentsBefore.first()
      composeRule.onNodeWithTag("ai_adjustment_pill_${targetSingleAdj.adjustmentId}").assertExists()
      composeRule.onNodeWithTag("revert_ai_adjustment_${targetSingleAdj.adjustmentId}").performClick()
      composeRule.waitForIdle()

      assertFalse(
        "Reverted single AI adjustment should be removed",
        vm.uiState.value.appliedAiAdjustments.any { it.adjustmentId == targetSingleAdj.adjustmentId },
      )
      assertTrue(
        "Sibling AI adjustments must remain active after reverting a single AI effect",
        vm.uiState.value.appliedAiAdjustments.isNotEmpty(),
      )

      // 4. "Comparar (Mantener)" hold & release + Undo restores timeline state
      composeRule.onNodeWithTag("viewer_compare_hold_button").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_compare_hold_button").performTouchInput { down(center) }
      composeRule.waitForIdle()
      assertTrue(vm.uiState.value.viewerAbBypassHeld)
      composeRule.onNodeWithTag("viewer_compare_hold_button").performTouchInput { up() }
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.viewerAbBypassHeld)

      // Verify audio waveform rendered on active audio clip & lane labels intact
      composeRule.onNodeWithText("Ajuste LUT").assertIsDisplayed()
      composeRule.onNodeWithText("Subtítulos").assertIsDisplayed()
      composeRule.onNodeWithText("Video 1").assertIsDisplayed()
      composeRule.onNodeWithText("Audio A1").assertIsDisplayed()
      val activeAudioClip = vm.uiState.value.timeline.clips.first { it.kind == ClipKind.AUDIO }
      composeRule.onNodeWithTag("clip_audio_waveform_${activeAudioClip.clipId}", useUnmergedTree = true).assertExists()

      // Undo restores state before single revert, redo reapplies it
      val timelineAfterSingleRevert = vm.uiState.value.timeline
      composeRule.runOnUiThread { vm.undo() }
      composeRule.waitForIdle()
      assertNotEquals(timelineAfterSingleRevert, vm.uiState.value.timeline)
      composeRule.runOnUiThread { vm.redo() }
      composeRule.waitForIdle()
      assertEquals(timelineAfterSingleRevert, vm.uiState.value.timeline)
      assertNotEquals(baselineBeforeAi, timelineAfterSingleRevert)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun silentClipNeverShowsAudioWaveformOrQuickAudioControls() {
    val tempRoot = Files.createTempDirectory("frameline_luma_silent_ui_").toFile()
    try {
      val vm = createViewModel(tempRoot)
      val silentAsset =
        MediaAsset(
          assetId = "asset_silent",
          type = MediaType.VIDEO,
          displayName = "B_Roll_Mudo.mp4",
          relativePath = "media/broll_mudo.mp4",
          fingerprint =
            MediaFingerprint(
              byteSize = 2048L,
              durationMs = 5_000L,
              partialSha256 = "silent_broll_hash",
              mimeType = "video/mp4",
              width = 1080,
              height = 1920,
              fps = 30f,
              hasAudio = false,
            ),
        )
      val timeline =
        TimelineState(
          tracks =
            listOf(
              Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste LUT"),
              Track("t_sub", TrackType.SUBTITLE, 1, "Subtítulos"),
              Track("t_vid", TrackType.VIDEO, 2, "Video 1"),
              Track("t_aud", TrackType.AUDIO, 3, "Audio A1"),
            ),
          clips =
            listOf(
              TimelineClip(
                clipId = "clip_silent_vid",
                trackId = "t_vid",
                kind = ClipKind.VIDEO,
                label = "B_Roll_Mudo.mp4",
                assetId = silentAsset.assetId,
                timelineStartMs = 0L,
                timelineEndMs = 5_000L,
                sourceInMs = 0L,
                sourceOutMs = 5_000L,
                videoConfig = VideoClipConfig(),
              ),
            ),
        )
      val repo = ProjectRepository(tempRoot)
      val now = "2026-11-30T10:00:00Z"
      val doc =
        ProjectDocument(
          projectId = "proj_silent_luma",
          name = "SilentLuma",
          createdAtIso = now,
          updatedAtIso = "2099-01-01T00:00:00Z",
          assets = listOf(silentAsset),
          timeline = timeline,
          activeSequenceId = "seq_main",
          sequences = listOf(TimelineSequence("seq_main", "Principal", now, timeline)),
          selectedClipId = "clip_silent_vid",
        )
      runBlocking { repo.saveProject(doc) }
      vm.openRecentProject(doc.projectId)

      composeRule.setContent {
        FrameLineGlassTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1020.dp, 760.dp)) {
            EditorScreen(
              uiState = uiState,
              previewState = previewState,
              viewModel = vm,
              onOpenMediaPicker = {},
            )
          }
        }
      }
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        vm.uiState.value.assets.any { it.assetId == "asset_silent" } &&
          vm.uiState.value.selectedClipId == "clip_silent_vid"
      }
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("clip_no_audio_badge_clip_silent_vid").assertIsDisplayed()
      composeRule.onNodeWithTag("track_no_audio_badge_t_aud").assertIsDisplayed()
      composeRule.onNodeWithTag("track_no_audio_badge_t_aud").assertTextContains("Sin pista de audio")
      composeRule.onNodeWithTag("clip_audio_waveform_clip_silent_vid").assertDoesNotExist()
      composeRule.onNodeWithTag("quick_inspector_clip_mode").assertIsDisplayed()
      composeRule.onNodeWithTag("quick_clip_audio_mute_button").assertDoesNotExist()
      composeRule.onNodeWithTag("quick_clip_audio_volume_button").assertDoesNotExist()
      composeRule.onNodeWithTag("quick_clip_audio_fade_button").assertDoesNotExist()
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
