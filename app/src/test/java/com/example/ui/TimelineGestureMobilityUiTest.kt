package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.TrackType
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1080dp-h900dp")
class TimelineGestureMobilityUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `cross-track clip drag and track reorder stay continuous without cancelling pointerInput`() {
    val tempRoot = Files.createTempDirectory("frameline_drag_ui_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      val secondVideoTrack = vm.addTrack(TrackType.VIDEO, isOverlay = true)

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

      // Determine vertical row step between first track and newly created video overlay track
      val tracksInitial = vm.uiState.value.timeline.tracksSorted()
      val v1Idx = tracksInitial.indexOfFirst { it.trackId == "t_vid" }
      val targetTrackIdx = tracksInitial.indexOfFirst { it.trackId == secondVideoTrack.trackId }
      val v1Bounds = composeRule.onNodeWithTag("track_drag_handle_t_vid").fetchSemanticsNode().boundsInRoot
      val targetBounds =
        composeRule.onNodeWithTag("track_drag_handle_${secondVideoTrack.trackId}").fetchSemanticsNode().boundsInRoot
      val dyToTargetTrack = targetBounds.center.y - v1Bounds.center.y

      val initialStartMs = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.timelineStartMs
      val initialTrackId = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }.trackId

      // 0. Single-finger swipe without long-press or double-tap must NOT move clip accidentally
      composeRule.onNodeWithTag("clip_block_clip_v1").performTouchInput {
        down(center)
        moveBy(Offset(60f, 30f))
        up()
      }
      composeRule.waitForIdle()
      val clipAfterSingleSwipe = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      assertEquals("Single-touch swipe must not alter clip start", initialStartMs, clipAfterSingleSwipe.timelineStartMs)
      assertEquals("Single-touch swipe must not alter clip track", initialTrackId, clipAfterSingleSwipe.trackId)

      // 1. Long-press unlocks cross-track drag on clip_block_clip_v1 horizontally + vertically onto secondVideoTrack
      val undoBeforeClipDrag = vm.uiState.value.undoStepsCount
      composeRule.onNodeWithTag("clip_block_clip_v1").performTouchInput {
        down(center)
        advanceEventTime(550L)
        moveBy(Offset(25f, 0f))
        moveBy(Offset(70f, dyToTargetTrack * 0.5f))
        moveBy(Offset(40f, dyToTargetTrack * 0.5f))
        up()
      }
      composeRule.waitForIdle()

      val movedClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      assertEquals(
        "Clip must survive cross-track drag without cancelling pointerInput",
        secondVideoTrack.trackId,
        movedClip.trackId,
      )
      assertTrue(
        "Clip horizontal position must advance during cross-track drag (start=${movedClip.timelineStartMs})",
        movedClip.timelineStartMs > 0L,
      )
      assertEquals(
        "Cross-track drag must commit 1 undo entry on release",
        undoBeforeClipDrag + 1,
        vm.uiState.value.undoStepsCount,
      )

      // 2. Single-finger swipe on track handle must NOT reorder tracks accidentally
      val orderBeforeTrackDrag = vm.uiState.value.timeline.tracksSorted().map { it.trackId }
      composeRule.onNodeWithTag("track_drag_handle_t_vid").performTouchInput {
        down(center)
        moveBy(Offset(0f, 96f))
        up()
      }
      composeRule.waitForIdle()
      assertEquals(
        "Single-touch swipe on track handle must not reorder tracks",
        orderBeforeTrackDrag,
        vm.uiState.value.timeline.tracksSorted().map { it.trackId },
      )

      // 3. Long-press vertical drag on track_drag_handle_t_vid unlocks reorder and commits 1 undo entry
      val undoBeforeTrackDrag = vm.uiState.value.undoStepsCount
      val rowStepPx =
        if (targetTrackIdx != v1Idx) {
          (targetBounds.center.y - v1Bounds.center.y) / (targetTrackIdx - v1Idx).toFloat()
        } else {
          96f
        }
      composeRule.onNodeWithTag("track_drag_handle_t_vid").performTouchInput {
        down(center)
        advanceEventTime(550L)
        moveBy(Offset(0f, rowStepPx * 0.6f))
        moveBy(Offset(0f, rowStepPx * 0.6f))
        up()
      }
      composeRule.waitForIdle()

      val orderAfterTrackDrag = vm.uiState.value.timeline.tracksSorted().map { it.trackId }
      assertNotEquals("Long-press track reorder handle drag should reorder tracks", orderBeforeTrackDrag, orderAfterTrackDrag)
      assertEquals(
        "Track reorder drag must commit 1 undo entry on release",
        undoBeforeTrackDrag + 1,
        vm.uiState.value.undoStepsCount,
      )
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
