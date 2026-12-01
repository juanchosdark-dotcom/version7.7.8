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
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ergonomics.TimelineViewportErgonomics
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
@Config(sdk = [36], qualifiers = "w1280dp-h850dp")
class Module2GesturesPinchAndTracksTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `double-tap unlocks clip move and re-locks immediately on release while 1-tap only selects`() {
    val tempRoot = Files.createTempDirectory("frameline_mod2_doubletap_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1000.dp, 800.dp)) {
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

      val startMsBefore = vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.timelineStartMs
      val trackBefore = vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.trackId

      // 1. Single tap selects clip without altering startMs or trackId
      composeRule.onNodeWithTag("clip_block_clip_a1").performClick()
      composeRule.waitForIdle()
      assertEquals("clip_a1", vm.uiState.value.selectedClipId)
      assertEquals(startMsBefore, vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.timelineStartMs)

      // Advance past double-tap window so the subsequent swipe is evaluated as an independent 1-finger gesture
      composeRule.mainClock.advanceTimeBy(450L)

      // 2. Single-finger swipe across clip navigates safely without dragging clip
      composeRule.onNodeWithTag("clip_block_clip_a1").performTouchInput {
        swipeRight(startX = centerX - 20f, endX = centerX + 90f)
      }
      composeRule.waitForIdle()
      assertEquals(startMsBefore, vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.timelineStartMs)
      assertEquals(trackBefore, vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.trackId)

      // 3. Double-tap + drag unlocks move mode, moves clip, and commits 1 undo
      val undoBeforeDoubleTapMove = vm.uiState.value.undoStepsCount
      composeRule.onNodeWithTag("clip_block_clip_a1").performTouchInput {
        down(center)
        advanceEventTime(30L)
        up()
        advanceEventTime(60L)
        down(center)
        moveBy(Offset(30f, 0f))
        moveBy(Offset(95f, 0f))
        up()
      }
      composeRule.waitForIdle()

      val movedStartMs = vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.timelineStartMs
      assertTrue("Double-tap drag should advance clip start (was $movedStartMs vs $startMsBefore)", movedStartMs > startMsBefore)
      assertEquals(undoBeforeDoubleTapMove + 1, vm.uiState.value.undoStepsCount)

      // 4. Immediately after release, move mode must be re-locked so 1-finger swipe does NOT move clip again
      composeRule.onNodeWithTag("clip_block_clip_a1").performTouchInput {
        swipeLeft(startX = centerX + 20f, endX = centerX - 80f)
      }
      composeRule.waitForIdle()
      assertEquals(
        "After releasing double-tap drag, move mode must lock again so 1-finger swipe does not drag clip",
        movedStartMs,
        vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }.timelineStartMs,
      )
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `double-tap on track drag handle reorders tracks and re-locks on release`() {
    val tempRoot = Files.createTempDirectory("frameline_mod2_track_dt_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      val secondTrack = vm.addTrack(TrackType.VIDEO, isOverlay = true)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1000.dp, 800.dp)) {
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

      val v1Bounds = composeRule.onNodeWithTag("track_drag_handle_t_vid").fetchSemanticsNode().boundsInRoot
      val targetBounds =
        composeRule.onNodeWithTag("track_drag_handle_${secondTrack.trackId}").fetchSemanticsNode().boundsInRoot
      val tracksInitial = vm.uiState.value.timeline.tracksSorted().map { it.trackId }
      val stepY =
        (targetBounds.center.y - v1Bounds.center.y) /
          (tracksInitial.indexOf(secondTrack.trackId) - tracksInitial.indexOf("t_vid")).coerceAtLeast(1)

      composeRule.onNodeWithTag("track_drag_handle_t_vid").performTouchInput {
        down(center)
        advanceEventTime(25L)
        up()
        advanceEventTime(65L)
        down(center)
        moveBy(Offset(0f, stepY * 0.65f))
        moveBy(Offset(0f, stepY * 0.65f))
        up()
      }
      composeRule.waitForIdle()

      val reordered = vm.uiState.value.timeline.tracksSorted().map { it.trackId }
      assertNotEquals("Double-tap drag on track handle must reorder tracks", tracksInitial, reordered)

      // Subsequent 1-finger swipe must not reorder
      composeRule.onNodeWithTag("track_drag_handle_t_vid").performTouchInput {
        down(center)
        moveBy(Offset(0f, -stepY * 1.3f))
        up()
      }
      composeRule.waitForIdle()
      assertEquals(reordered, vm.uiState.value.timeline.tracksSorted().map { it.trackId })
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `vertical pinch scales track height and landscape DeX allocates half screen to tracks`() {
    val tempRoot = Files.createTempDirectory("frameline_mod2_pinch_50_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.insertTextSubtitleAtPlayhead(
        text = "Subtítulo nítido de estudio",
        stylePreset = vm.uiState.value.savedSubtitleStyles.first(),
        anchorMs = 0L,
        durationMs = 2_400L,
      )
      val initialPlayheadMs = vm.uiState.value.timeline.playheadMs

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1100.dp, 720.dp)) {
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

      // Verify ~50% landscape/DeX split between upper studio area and lower multitrack deck
      composeRule.onNodeWithTag("editor_landscape_layout").assertIsDisplayed()
      val bodyBounds = composeRule.onNodeWithTag("editor_landscape_layout").fetchSemanticsNode().boundsInRoot
      val timelineBounds = composeRule.onNodeWithTag("multitrack_timeline_deck").fetchSemanticsNode().boundsInRoot
      val bodyHeight = bodyBounds.height.coerceAtLeast(1f)
      val timelineShare = timelineBounds.height / bodyHeight
      assertTrue(
        "Multitrack area should take ~50% of usable body height in landscape/DeX (was $timelineShare)",
        timelineShare in 0.45f..0.56f,
      )

      // Subtitle inline text block renders visibly inside its clip
      val subClip = vm.uiState.value.timeline.clips.first { it.subtitleConfig != null }
      composeRule.onNodeWithTag("clip_subtitle_preview_${subClip.clipId}", useUnmergedTree = true).assertIsDisplayed()

      // Two-finger vertical pinch-out expands trackHeightScale without changing playhead
      assertEquals(1.0f, vm.uiState.value.ergonomics.trackHeightScale, 0.001f)
      composeRule.onNodeWithTag("multitrack_timeline_deck").performTouchInput {
        val c = center
        pinch(
          start0 = c - Offset(0f, 36f),
          end0 = c - Offset(0f, 130f),
          start1 = c + Offset(0f, 36f),
          end1 = c + Offset(0f, 130f),
        )
      }
      composeRule.waitForIdle()

      val expandedTrackScale = vm.uiState.value.ergonomics.trackHeightScale
      assertTrue(
        "Vertical pinch-out must increase trackHeightScale above 1.0 (was $expandedTrackScale)",
        expandedTrackScale > 1.15f && expandedTrackScale <= TimelineViewportErgonomics.MAX_TRACK_HEIGHT_SCALE,
      )
      assertEquals(initialPlayheadMs, vm.uiState.value.timeline.playheadMs)

      // Two-finger vertical pinch-in contracts trackHeightScale smoothly
      composeRule.onNodeWithTag("multitrack_timeline_deck").performTouchInput {
        val c = center
        pinch(
          start0 = c - Offset(0f, 130f),
          end0 = c - Offset(0f, 36f),
          start1 = c + Offset(0f, 130f),
          end1 = c + Offset(0f, 36f),
        )
      }
      composeRule.waitForIdle()
      val contractedTrackScale = vm.uiState.value.ergonomics.trackHeightScale
      assertTrue(
        "Vertical pinch-in must decrease trackHeightScale from $expandedTrackScale (was $contractedTrackScale)",
        contractedTrackScale < expandedTrackScale,
      )

      // Reset pill restores both temporal zoomScale and trackHeightScale to 1.0f
      vm.setTimelineTrackHeightScale(1.45f)
      vm.setTimelineZoom(1.4f)
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("timeline_zoom_reset_pill").assertIsDisplayed().performClick()
      composeRule.waitForIdle()
      assertEquals(1.0f, vm.uiState.value.ergonomics.zoomScale, 0.001f)
      assertEquals(1.0f, vm.uiState.value.ergonomics.trackHeightScale, 0.001f)
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
