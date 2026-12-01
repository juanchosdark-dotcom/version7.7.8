package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorToolSubPanel
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class ContextualDockAndTimelinePolishUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `contextual action deck adapts tools per selected clip kind and clears selection`() {
    val tempRoot = Files.createTempDirectory("frameline_context_dock_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.selectClip("clip_v1")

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
      // Video clip selected -> Color/LUT + Keyframes + Audio tools visible
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Vídeo")
      composeRule.onNodeWithTag("open_lut_quick_button").assertExists()
      composeRule.onNodeWithTag("open_keyframes_panel_button").assertExists()
      composeRule.onNodeWithTag("open_audio_tools_chip").assertExists()
      composeRule.onNodeWithTag("clear_clip_selection_button").assertIsDisplayed()

      // Switch to audio clip -> Color/LUT hidden, Keyframes + Audio tools remain
      composeRule.runOnUiThread { vm.selectClip("clip_a1") }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Audio")
      composeRule.onNodeWithTag("open_lut_quick_button").assertDoesNotExist()
      composeRule.onNodeWithTag("open_keyframes_panel_button").assertExists()
      composeRule.onNodeWithTag("open_audio_tools_chip").assertExists()

      // Switch to subtitle clip -> Color/LUT and Keyframes hidden, Subtitles chip shown
      composeRule.runOnUiThread { vm.selectClip("clip_sub1") }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Subtítulo")
      composeRule.onNodeWithTag("open_lut_quick_button").assertDoesNotExist()
      composeRule.onNodeWithTag("open_keyframes_panel_button").assertDoesNotExist()
      composeRule.onNodeWithTag("open_subtitles_chip").assertExists()

      // Tap clear selection -> switches to Timeline mode and hides clip-only actions
      composeRule.onNodeWithTag("clear_clip_selection_button").performClick()
      composeRule.waitForIdle()
      assertNull(vm.uiState.value.selectedClipId)
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Línea de tiempo")
      composeRule.onNodeWithTag("clear_clip_selection_button").assertDoesNotExist()
      composeRule.onNodeWithTag("open_trim_panel_button").assertDoesNotExist()
      composeRule.onNodeWithTag("delete_clip_button").assertDoesNotExist()
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `viewer bezel sits cleanly above monitor frame and playhead scrubbing stays responsive`() {
    val tempRoot = Files.createTempDirectory("frameline_viewer_bezel_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.selectClip("clip_v1")
      vm.seekPlayhead(1_000L)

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
      val bezelBounds =
        composeRule.onNodeWithTag("viewer_thirds_toggle").fetchSemanticsNode().boundsInRoot
      val monitorBounds =
        composeRule.onNodeWithTag("viewer_monitor_surface").fetchSemanticsNode().boundsInRoot
      assertTrue(
        "Viewer HUD bezel controls should sit above monitor frame without overlapping video (bezel bottom=${bezelBounds.bottom}, monitor top=${monitorBounds.top})",
        bezelBounds.bottom <= monitorBounds.top + 1f,
      )

      val beforePlayheadMs = vm.uiState.value.timeline.playheadMs
      composeRule.onNodeWithTag("timeline_playhead_handle").performTouchInput {
        swipeRight(startX = centerX, endX = centerX + 90f)
      }
      composeRule.waitForIdle()
      assertTrue(
        "Playhead handle scrub should advance playhead (before=$beforePlayheadMs, after=${vm.uiState.value.timeline.playheadMs})",
        vm.uiState.value.timeline.playheadMs > beforePlayheadMs,
      )
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `editor starts unselected with clean timeline and hides audio controls on non-audio overlays`() {
    val tempRoot = Files.createTempDirectory("frameline_m3_context_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)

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
      // 1. Default unselected state: clean viewport & timeline, only compact scissors bubble shown
      assertNull(vm.uiState.value.selectedClipId)
      assertEquals(EditorToolSubPanel.NONE, vm.uiState.value.activeSubPanel)
      composeRule.onNodeWithTag("tools_capsule_toggle_button").assertIsDisplayed()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Línea de tiempo")
      composeRule.onNodeWithTag("trim_subpanel").assertDoesNotExist()
      composeRule.onNodeWithTag("adjustments_subpanel").assertDoesNotExist()
      composeRule.onNodeWithTag("keyframes_subpanel").assertDoesNotExist()
      composeRule.onNodeWithTag("quick_add_audio_button").assertExists()
      composeRule.onNodeWithTag("quick_add_overlay_button").assertExists()
      composeRule.onNodeWithTag("quick_add_effects_button").assertExists()

      // 2. Guard prevents opening clip subpanel when nothing is selected
      composeRule.runOnUiThread { vm.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS) }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("adjustments_subpanel").assertDoesNotExist()

      // 3. Insert non-audio overlay (logo) -> hides audio/speed controls, keeps Transform & Color/LUT
      composeRule.onNodeWithTag("quick_add_overlay_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("overlay_sticker_frameline_logo").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Overlay")
      composeRule.onNodeWithTag("adjustments_subpanel").assertExists()
      composeRule.onNodeWithTag("inspector_tab_TRANSFORM").assertExists()
      composeRule.onNodeWithTag("inspector_tab_COLOR_LUT").assertExists()
      composeRule.onNodeWithTag("inspector_tab_AUDIO").assertDoesNotExist()
      composeRule.onNodeWithTag("inspector_tab_SPEED_SUBTITLES").assertDoesNotExist()
      composeRule.onNodeWithTag("toggle_mute_selected_clip_button").assertDoesNotExist()
      composeRule.onNodeWithTag("selected_clip_volume_pill").assertDoesNotExist()

      // 4. Open keyframes on video clip, then switch to subtitle -> closes keyframes cleanly
      composeRule.runOnUiThread {
        vm.selectClip("clip_v1")
        vm.toggleSubPanel(EditorToolSubPanel.KEYFRAMES)
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("keyframes_subpanel").assertExists()

      composeRule.runOnUiThread { vm.selectClip("clip_sub1") }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("keyframes_subpanel").assertDoesNotExist()

      // 5. Clear selection while inspector is open -> inspector closes cleanly
      composeRule.runOnUiThread {
        vm.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS)
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("adjustments_subpanel").assertExists()

      composeRule.onNodeWithTag("clear_clip_selection_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("adjustments_subpanel").assertDoesNotExist()
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Línea de tiempo")
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
