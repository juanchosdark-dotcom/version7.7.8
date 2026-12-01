package com.example.ui

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
import com.example.ui.editor.EditorToolSubPanel
import com.example.ui.editor.InspectorTab
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineGlassTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class TimelineAiFootprintsAndComparatorUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun createViewModel(rootDir: java.io.File): TimelineSkeletonViewModel {
    val guard =
      object : ResourceGuard {
        override val snapshot: StateFlow<ResourceSnapshot> =
          MutableStateFlow(
            ResourceSnapshot(ThermalTier.NORMAL, 4096L, isLowMemory = false, batteryPercent = 95, isPowerSaveMode = false, canRunInference = true),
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
  fun multitrackRendersAllLanesClipBadgesLuminousMarkersAndSubtitleTapEditAfterAiMacro() {
    val tempRoot = Files.createTempDirectory("frameline_ai_footprints_ui_").toFile()
    try {
      val vm = createViewModel(tempRoot)
      vm.setLocalAiEnabled(true)

      composeRule.setContent {
        FrameLineGlassTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(960.dp, 680.dp)) {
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

      // Verify clean multi-track labels ("Video 1" instead of "Piloto IA")
      composeRule.onNodeWithText("Ajuste LUT").assertIsDisplayed()
      composeRule.onNodeWithText("Subtítulos").assertIsDisplayed()
      composeRule.onNodeWithText("Video 1").assertIsDisplayed()
      composeRule.onNodeWithText("Audio A1").assertIsDisplayed()

      val baselineTimeline = vm.uiState.value.timeline
      vm.runAgentCommand(
        prompt =
          "Corta las pausas largas, acelera ritmo 1.15x, aplica look cine con grano, " +
            "traduce mis subtítulos al inglés y prepáralo para Shorts",
        triggerExportOnFinish = false,
      )
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        !vm.uiState.value.isRunningAgent && vm.uiState.value.canRollbackLastAgentRun
      }
      composeRule.waitForIdle()

      val afterTimeline = vm.uiState.value.timeline
      val primaryVideo = afterTimeline.clips.first { it.kind == ClipKind.VIDEO }
      val firstMarker = afterTimeline.markers.first()
      val subClip = afterTimeline.clips.first { it.kind == ClipKind.SUBTITLE }

      // Speed pill shows exact 1.15x, Pitch badge, FX badge, AI badge, and luminous vertical marker line render
      composeRule.onNodeWithTag("clip_speed_badge_${primaryVideo.clipId}").assertIsDisplayed()
      composeRule.onNodeWithTag("clip_speed_badge_${primaryVideo.clipId}").assertTextContains("1.15x", substring = true)
      composeRule.onNodeWithTag("clip_pitch_badge_${primaryVideo.clipId}").assertIsDisplayed()
      composeRule.onNodeWithTag("clip_fx_badge_${primaryVideo.clipId}").assertIsDisplayed()
      composeRule.onNodeWithTag("clip_ai_badge_${primaryVideo.clipId}").assertIsDisplayed()
      composeRule.onNodeWithTag("timeline_marker_line_${firstMarker.markerId}").assertExists()

      // Tap generated subtitle block directly to open subtitle editor
      composeRule.onNodeWithTag("clip_subtitle_preview_${subClip.clipId}").performClick()
      composeRule.waitForIdle()
      assertEquals(subClip.clipId, vm.uiState.value.selectedClipId)
      assertEquals(EditorToolSubPanel.ADJUSTMENTS, vm.uiState.value.activeSubPanel)
      assertEquals(InspectorTab.SPEED_SUBTITLES, vm.uiState.value.activeInspectorTab)
      composeRule.onNodeWithTag("adjustments_subpanel").assertIsDisplayed()

      // Press and hold "Comparar (Mantener)" over viewer monitor surface, then release
      composeRule.onNodeWithTag("viewer_compare_hold_button").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_compare_hold_button").performTouchInput { down(center) }
      composeRule.waitForIdle()
      assertTrue(vm.uiState.value.viewerAbBypassHeld)
      composeRule.onNodeWithTag("viewer_ab_bypass_badge").assertIsDisplayed()

      composeRule.onNodeWithTag("viewer_compare_hold_button").performTouchInput { up() }
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.viewerAbBypassHeld)

      // Atomic Undo restores exact timeline prior to AI macro
      assertTrue(vm.uiState.value.canUndo)
      vm.undo()
      composeRule.waitForIdle()
      assertEquals(baselineTimeline, vm.uiState.value.timeline)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun silentVideoShowsMutedBadgeAndNoAudioTrackIndicatorInTimeline() {
    val tempRoot = Files.createTempDirectory("frameline_silent_lane_ui_").toFile()
    try {
      val vm = createViewModel(tempRoot)
      val silentAsset =
        MediaAsset(
          assetId = "asset_muted",
          type = MediaType.VIDEO,
          displayName = "Clip_Mudo.mp4",
          relativePath = "media/clip_mudo.mp4",
          fingerprint =
            MediaFingerprint(
              byteSize = 2048L,
              durationMs = 6_000L,
              partialSha256 = "silent_hash",
              mimeType = "video/mp4",
              width = 1080,
              height = 1920,
              fps = 30f,
              hasAudio = false,
            ),
        )
      val silentTimeline =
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
                clipId = "clip_v_mudo",
                trackId = "t_vid",
                kind = ClipKind.VIDEO,
                label = "Clip_Mudo.mp4",
                assetId = silentAsset.assetId,
                timelineStartMs = 0L,
                timelineEndMs = 6_000L,
                sourceInMs = 0L,
                sourceOutMs = 6_000L,
                videoConfig = VideoClipConfig(),
              ),
            ),
        )
      val repo = ProjectRepository(tempRoot)
      val now = "2026-11-30T10:00:00Z"
      val silentDoc =
        ProjectDocument(
          projectId = "proj_silent_ui",
          name = "SilentUI",
          createdAtIso = now,
          updatedAtIso = "2099-01-01T00:00:00Z",
          assets = listOf(silentAsset),
          timeline = silentTimeline,
          activeSequenceId = "seq_main",
          sequences = listOf(TimelineSequence("seq_main", "Principal", now, silentTimeline)),
          selectedClipId = "clip_v_mudo",
        )
      runBlocking { repo.saveProject(silentDoc) }
      vm.openRecentProject(silentDoc.projectId)

      composeRule.setContent {
        FrameLineGlassTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(960.dp, 680.dp)) {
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
        vm.uiState.value.assets.any { it.assetId == "asset_muted" } &&
          vm.uiState.value.timeline.clips.any { it.clipId == "clip_v_mudo" }
      }
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("clip_no_audio_badge_clip_v_mudo").assertIsDisplayed()
      composeRule.onNodeWithTag("track_no_audio_badge_t_aud").assertIsDisplayed()
      composeRule.onNodeWithTag("track_no_audio_badge_t_aud").assertTextContains("Sin pista de audio")
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
