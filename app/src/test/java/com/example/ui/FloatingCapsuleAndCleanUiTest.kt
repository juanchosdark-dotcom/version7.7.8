package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1500dp-h1000dp")
class FloatingCapsuleAndCleanUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `editor header and viewer remove superfluous labels while preserving core controls`() {
    val tempRoot = Files.createTempDirectory("frameline_clean_ui_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1280.dp, 820.dp)) {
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

      composeRule.onNodeWithTag("input_mode_badge").assertDoesNotExist()
      assertTrue(composeRule.onAllNodesWithText("540p").fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodesWithText("SIN SEÑAL").fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodesWithText("Antes").fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodesWithText("Después").fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodesWithText("Antes / Bypass").fetchSemanticsNodes().isEmpty())

      composeRule.onNodeWithTag("header_timecode_readout").assertIsDisplayed()
      composeRule.onNodeWithTag("undo_button").assertIsDisplayed()
      composeRule.onNodeWithTag("redo_button").assertIsDisplayed()
      composeRule.onNodeWithTag("quick_playback_settings_button").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_hud_expand_toggle").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("viewer_ab_bypass_button").assertIsDisplayed()
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `floating scissors bubble drags freely expands top to bottom flips near bottom and collapses cleanly`() {
    val tempRoot = Files.createTempDirectory("frameline_scissors_lifecycle_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      var forcePlaying by mutableStateOf(false)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1100.dp, 820.dp)) {
            EditorScreen(
              uiState = uiState,
              previewState = previewState.copy(isPlaying = forcePlaying),
              viewModel = vm,
              onOpenMediaPicker = {},
            )
          }
        }
      }

      composeRule.waitForIdle()

      // 1. Collapsed state renders ONLY the compact circular scissors button (no bars/labels)
      composeRule.onNodeWithTag("right_edit_action_rail").assertIsDisplayed()
      composeRule.onNodeWithTag("floating_contextual_dock").assertIsDisplayed()
      composeRule.onNodeWithTag("tools_capsule_toggle_button").assertIsDisplayed()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()
      val initialBubbleBounds =
        composeRule.onNodeWithTag("tools_capsule_toggle_button").fetchSemanticsNode().boundsInRoot
      assertTrue(
        "Collapsed scissors button must be circular (w=${initialBubbleBounds.width}, h=${initialBubbleBounds.height})",
        abs(initialBubbleBounds.width - initialBubbleBounds.height) <= 2f,
      )

      // 2. Dragging the circular bubble moves it across screen WITHOUT toggling open
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performTouchInput {
        down(center)
        moveBy(Offset(-220f, 120f))
        moveBy(Offset(-80f, 40f))
        up()
      }
      composeRule.waitForIdle()
      val draggedBubbleBounds =
        composeRule.onNodeWithTag("tools_capsule_toggle_button").fetchSemanticsNode().boundsInRoot
      assertTrue(
        "Bubble should move left after drag (${draggedBubbleBounds.left} vs ${initialBubbleBounds.left})",
        draggedBubbleBounds.left < initialBubbleBounds.left - 120f,
      )
      assertTrue(
        "Bubble should move down after drag (${draggedBubbleBounds.top} vs ${initialBubbleBounds.top})",
        draggedBubbleBounds.top > initialBubbleBounds.top + 80f,
      )
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()

      // 3. Tapping the bubble expands the vertical tool list top-to-bottom below it
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Línea de tiempo")
      val listDownBounds =
        composeRule.onNodeWithTag("floating_contextual_dock").fetchSemanticsNode().boundsInRoot
      assertTrue(
        "Expanded vertical list should deploy below bubble (listTop=${listDownBounds.top}, bubbleBottom=${draggedBubbleBounds.bottom})",
        listDownBounds.top >= draggedBubbleBounds.bottom - 2f,
      )

      // 4. Tapping the circular scissors button again collapses the list
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()

      // 5. Re-open then tap outside on viewer collapses the list
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_monitor_surface").performTouchInput {
        click(Offset(x = center.x * 0.25f, y = center.y * 0.5f))
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()

      // 6. Drag bubble near bottom edge -> opening adapts upward so list never clips off-screen
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performTouchInput {
        down(center)
        moveBy(Offset(0f, 520f))
        up()
      }
      composeRule.waitForIdle()
      val bottomBubbleBounds =
        composeRule.onNodeWithTag("tools_capsule_toggle_button").fetchSemanticsNode().boundsInRoot
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performClick()
      composeRule.waitForIdle()
      val listUpBounds =
        composeRule.onNodeWithTag("floating_contextual_dock").fetchSemanticsNode().boundsInRoot
      val containerBounds =
        composeRule.onNodeWithTag("editor_landscape_layout").fetchSemanticsNode().boundsInRoot
      assertTrue(
        "Near bottom edge, list should flip above bubble (listBottom=${listUpBounds.bottom}, bubbleTop=${bottomBubbleBounds.top})",
        listUpBounds.bottom <= bottomBubbleBounds.top + 2f,
      )
      assertTrue(
        "Upward-flipped list must remain inside top container bound",
        listUpBounds.top >= containerBounds.top - 1f,
      )

      // 7. Selecting a video clip shows full untruncated vertical rows and collapses upon executing an action
      composeRule.runOnUiThread { vm.selectClip("clip_v1") }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Vídeo")
      composeRule.onNodeWithText("Dividir").assertIsDisplayed()
      composeRule.onNodeWithText("Inspector").assertIsDisplayed()
      composeRule.onNodeWithText("Eliminar").assertIsDisplayed()

      composeRule.onNodeWithTag("toggle_enable_button").performScrollTo().performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()

      // 8. Selecting subtitle clip offers Subtítulos row
      composeRule.runOnUiThread { vm.selectClip("clip_sub1") }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed().assertTextEquals("Subtítulo")
      composeRule.onNodeWithTag("open_subtitles_chip").assertIsDisplayed()
      assertTrue(composeRule.onAllNodesWithText("Subtítulos").fetchSemanticsNodes().isNotEmpty())

      // 9. Starting playback auto-collapses back to the circular scissors icon
      composeRule.runOnUiThread { forcePlaying = true }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("tools_capsule_toggle_button").assertIsDisplayed()
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertDoesNotExist()
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `floating scissors bubble and list stay inside bounds on dex resize and preserve half screen timeline`() {
    val tempRoot = Files.createTempDirectory("frameline_dex_scissors_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.selectClip("clip_v1")
      var windowWidth by mutableStateOf(1440.dp)
      var windowHeight by mutableStateOf(900.dp)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(windowWidth, windowHeight)) {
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
      val timelineHeightPx =
        composeRule.onNodeWithTag("multitrack_timeline_deck").fetchSemanticsNode().size.height
      val rootHeightPx =
        composeRule.onNodeWithTag("editor_landscape_layout").fetchSemanticsNode().size.height
      assertTrue(
        "Multitrack deck should occupy ~50% of landscape editor body (got $timelineHeightPx / $rootHeightPx)",
        timelineHeightPx.toFloat() >= rootHeightPx.toFloat() * 0.45f,
      )

      // Drag bubble toward bottom-left before resizing DeX window
      composeRule.onNodeWithTag("tools_capsule_toggle_button").performTouchInput {
        down(center)
        moveBy(Offset(-300f, 380f))
        up()
      }
      composeRule.waitForIdle()

      listOf(
        1440.dp to 900.dp,
        880.dp to 480.dp,
        480.dp to 500.dp,
      ).forEach { (w, h) ->
        composeRule.runOnUiThread {
          windowWidth = w
          windowHeight = h
        }
        composeRule.waitForIdle()

        val bubbleBounds =
          composeRule.onNodeWithTag("tools_capsule_toggle_button").fetchSemanticsNode().boundsInRoot
        val listBounds =
          composeRule.onNodeWithTag("floating_contextual_dock").fetchSemanticsNode().boundsInRoot
        val containerTag = if (w > h) "editor_landscape_layout" else "editor_portrait_layout"
        val containerBounds =
          composeRule.onNodeWithTag(containerTag).fetchSemanticsNode().boundsInRoot

        assertTrue(
          "Bubble left (${bubbleBounds.left}) must remain within container (${containerBounds.left}) at ${w}x$h",
          bubbleBounds.left >= containerBounds.left - 1f,
        )
        assertTrue(
          "Bubble right (${bubbleBounds.right}) must remain within container (${containerBounds.right}) at ${w}x$h",
          bubbleBounds.right <= containerBounds.right + 1f,
        )
        assertTrue(
          "Bubble bottom (${bubbleBounds.bottom}) must remain within container (${containerBounds.bottom}) at ${w}x$h",
          bubbleBounds.bottom <= containerBounds.bottom + 1f,
        )
        assertTrue(
          "List left (${listBounds.left}) must remain within container (${containerBounds.left}) at ${w}x$h",
          listBounds.left >= containerBounds.left - 1f,
        )
        assertTrue(
          "List right (${listBounds.right}) must remain within container (${containerBounds.right}) at ${w}x$h",
          listBounds.right <= containerBounds.right + 1f,
        )
        assertTrue(
          "List bottom (${listBounds.bottom}) must remain within container (${containerBounds.bottom}) at ${w}x$h",
          listBounds.bottom <= containerBounds.bottom + 1f,
        )
      }
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
