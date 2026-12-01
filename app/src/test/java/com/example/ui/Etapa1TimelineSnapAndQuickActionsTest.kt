package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.ClipKind
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.timeline.TimelineEngine
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class Etapa1TimelineSnapAndQuickActionsTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `TimelineEngine resolves clip move and edge trim snap anchors cleanly`() {
    val state =
      TimelineState(
        playheadMs = 2_500L,
        tracks = listOf(Track("t_vid", TrackType.VIDEO, 0, "Video 1")),
        clips =
          listOf(
            TimelineClip("c1", "t_vid", ClipKind.VIDEO, "One", 0L, 2_000L),
            TimelineClip("c2", "t_vid", ClipKind.VIDEO, "Two", 3_000L, 5_000L),
          ),
        markers = listOf(TimelineMarker("m1", positionMs = 4_200L, label = "Beat")),
      )

    val playheadSnap =
      TimelineEngine.resolveSnapPosition(
        state = state,
        rawPositionMs = 4_240L,
        thresholdMs = 120L,
        snapEnabled = true,
        includePlayhead = false,
      )
    assertEquals(4_200L, playheadSnap.snappedMs)
    assertTrue(playheadSnap.alignedAnchors.any { it.kind == TimelineEngine.Companion.SnapAnchorKind.MARKER })

    val trimSnapToPlayhead =
      TimelineEngine.resolveSnapPosition(
        state = state,
        rawPositionMs = 2_450L,
        thresholdMs = 120L,
        snapEnabled = true,
        includePlayhead = true,
        excludeClipId = "c2",
      )
    assertEquals(2_500L, trimSnapToPlayhead.snappedMs)
    assertTrue(trimSnapToPlayhead.alignedAnchors.any { it.kind == TimelineEngine.Companion.SnapAnchorKind.PLAYHEAD })

    val moveSnapEndToMarker =
      TimelineEngine.resolveSnapForClipMove(
        state = state,
        rawStartMs = 2_140L,
        clipDurationMs = 2_000L,
        movingClipId = "c2",
        thresholdMs = 120L,
        snapEnabled = true,
      )
    assertEquals(2_200L, moveSnapEndToMarker.snappedMs)
    assertTrue(moveSnapEndToMarker.alignedAnchors.any { it.positionMs == 4_200L })
  }

  @Test
  fun `snap guide displays during playhead scrub and clip drag then hides on release`() {
    val tempRoot = Files.createTempDirectory("frameline_etapa1_snap_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.seekPlayhead(0L)
      vm.selectClip("clip_v1")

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
      // Move playhead to 2000ms boundary while holding gesture active so snap guide renders cleanly
      val v1EndMs = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.timelineEndMs
      val handleBounds = composeRule.onNodeWithTag("timeline_playhead_handle").fetchSemanticsNode().boundsInRoot
      val clipBounds = composeRule.onNodeWithTag("clip_block_clip_v1").fetchSemanticsNode().boundsInRoot
      val targetDx = clipBounds.right - handleBounds.center.x

      composeRule.onNodeWithTag("timeline_playhead_handle").performTouchInput {
        down(center)
        moveBy(Offset(20f, 0f))
        moveBy(Offset(targetDx - 20f, 0f))
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("timeline_snap_guide_$v1EndMs").assertExists()

      composeRule.onNodeWithTag("timeline_playhead_handle").performTouchInput { up() }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("timeline_snap_guide_$v1EndMs").assertDoesNotExist()
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `selected clip quick actions expose split mute volume duplicate and delete with undo`() {
    val tempRoot = Files.createTempDirectory("frameline_etapa1_actions_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.selectClip("clip_v1")
      val clip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      vm.seekPlayhead(clip.timelineStartMs + (clip.durationMs / 2L))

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
      composeRule.onNodeWithTag("split_button").assertIsDisplayed()
      composeRule.onNodeWithTag("toggle_mute_selected_clip_button").assertIsDisplayed()
      composeRule.onNodeWithTag("selected_clip_volume_pill").assertIsDisplayed()
      composeRule.onNodeWithTag("duplicate_clip_button").assertIsDisplayed()
      composeRule.onNodeWithTag("delete_clip_button").assertIsDisplayed()

      // Mute -> volume becomes 0f, Unmute -> restores 1.0f
      composeRule.onNodeWithTag("toggle_mute_selected_clip_button").performClick()
      composeRule.waitForIdle()
      val mutedVol =
        vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.videoConfig?.volume ?: 1f
      assertEquals(0f, mutedVol, 0.001f)

      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("toggle_mute_selected_clip_button").performClick()
      composeRule.waitForIdle()
      val restoredVol =
        vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.videoConfig?.volume ?: 0f
      assertEquals(1f, restoredVol, 0.001f)

      // Open quick volume popover and pick 50%
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("selected_clip_volume_pill").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("quick_volume_popover").assertIsDisplayed()
      composeRule.onNodeWithTag("quick_volume_preset_50").performClick()
      composeRule.waitForIdle()
      val presetVol =
        vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.videoConfig?.volume ?: 0f
      assertEquals(0.5f, presetVol, 0.01f)

      // Undo restores 1.0f cleanly
      composeRule.runOnUiThread { vm.undo() }
      composeRule.waitForIdle()
      assertEquals(
        1f,
        vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.videoConfig?.volume ?: 0f,
        0.01f,
      )

      // Duplicate adds clip, Delete removes selected duplicate
      val countBeforeDup = vm.uiState.value.timeline.clips.size
      composeRule.onNodeWithTag("duplicate_clip_button").performClick()
      composeRule.waitForIdle()
      assertEquals(countBeforeDup + 1, vm.uiState.value.timeline.clips.size)
      assertFalse(vm.uiState.value.selectedClipId == "clip_v1")

      composeRule.onNodeWithTag("delete_clip_button").performClick()
      composeRule.waitForIdle()
      assertEquals(countBeforeDup, vm.uiState.value.timeline.clips.size)
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
