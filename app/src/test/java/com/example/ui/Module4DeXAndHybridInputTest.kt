package com.example.ui

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ergonomics.InputDeviceMode
import com.example.core.model.ClipKind
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorToolSubPanel
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1440dp-h1080dp")
class Module4DeXAndHybridInputTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `samsung dex monitor and freeform live resizing preserve ~50pct timeline and avoid clipped controls`() {
    val tempRoot = Files.createTempDirectory("frameline_dex_resize_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.selectClip("clip_v1")
      vm.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS)

      // Start on large external DeX monitor (1440 x 900 dp)
      var windowSize by mutableStateOf(DpSize(1440.dp, 900.dp))

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(windowSize.width, windowSize.height)) {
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
      composeRule.onNodeWithTag("editor_landscape_layout").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_monitor_surface").assertIsDisplayed()
      composeRule.onNodeWithTag("transport_controls_tray").assertIsDisplayed()
      composeRule.onNodeWithTag("adjustments_subpanel").assertIsDisplayed()
      composeRule.onNodeWithTag("multitrack_timeline_deck").assertIsDisplayed()

      val monitorViewerBounds =
        composeRule.onNodeWithTag("viewer_monitor_surface").fetchSemanticsNode().boundsInRoot
      val monitorTimelineBounds =
        composeRule.onNodeWithTag("multitrack_timeline_deck").fetchSemanticsNode().boundsInRoot
      val monitorInspectorBounds =
        composeRule.onNodeWithTag("adjustments_subpanel").fetchSemanticsNode().boundsInRoot
      // Upper panes sit above the multitrack deck; lower timeline occupies ~50% height cleanly.
      assertTrue(monitorViewerBounds.bottom <= monitorTimelineBounds.top + 8f)
      assertTrue(monitorInspectorBounds.bottom <= monitorTimelineBounds.top + 8f)
      assertTrue(
        "Monitor timeline height should be ~50% of editor (was ${monitorTimelineBounds.height}px)",
        monitorTimelineBounds.height >= 360f,
      )

      // Live resize to compact freeform DeX window (880 x 480 dp)
      composeRule.runOnUiThread { windowSize = DpSize(880.dp, 480.dp) }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("editor_landscape_layout").assertIsDisplayed()
      composeRule.onNodeWithTag("compact_landscape_transport_strip").assertIsDisplayed()
      composeRule.onNodeWithTag("adjustments_subpanel").assertIsDisplayed()
      composeRule.onNodeWithTag("multitrack_timeline_deck").assertIsDisplayed()

      // Live resize to compact square/portrait freeform DeX window (480 x 500 dp)
      composeRule.runOnUiThread { windowSize = DpSize(480.dp, 500.dp) }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("editor_portrait_layout").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_monitor_surface").assertIsDisplayed()
      composeRule.onNodeWithTag("multitrack_timeline_deck").assertIsDisplayed()
      assertEquals("clip_v1", vm.uiState.value.selectedClipId)
      assertEquals(EditorToolSubPanel.ADJUSTMENTS, vm.uiState.value.activeSubPanel)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `mouse wheel zoom, double-click move, zoom buttons, and keyboard shortcuts respect subtitle text focus`() {
    val tempRoot = Files.createTempDirectory("frameline_dex_input_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      val subClip = vm.uiState.value.timeline.clips.first { it.kind == ClipKind.SUBTITLE }
      val subClipId = subClip.clipId
      var composeHostView: View? = null

      composeRule.setContent {
        FrameLineTheme {
          composeHostView = LocalView.current
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1280.dp, 800.dp)) {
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

      // 1. Dedicated zoom +/- controls and Ctrl + Mouse Wheel zoom switch mode to KEYBOARD_MOUSE
      assertEquals(1.0f, vm.uiState.value.ergonomics.zoomScale, 0.001f)
      composeRule.onNodeWithTag("timeline_zoom_in_button").assertIsDisplayed().performClick()
      composeRule.waitForIdle()
      val afterZoomButton = vm.uiState.value.ergonomics.zoomScale
      assertTrue("Zoom in button should increase scale (was $afterZoomButton)", afterZoomButton > 1.15f)

      val deckBounds = composeRule.onNodeWithTag("multitrack_timeline_deck").fetchSemanticsNode().boundsInRoot
      composeRule.runOnUiThread {
        val now = SystemClock.uptimeMillis()
        val props =
          arrayOf(
            MotionEvent.PointerProperties().apply {
              id = 0
              toolType = MotionEvent.TOOL_TYPE_MOUSE
            },
          )
        val coords =
          arrayOf(
            MotionEvent.PointerCoords().apply {
              x = deckBounds.center.x
              y = deckBounds.center.y
              setAxisValue(MotionEvent.AXIS_VSCROLL, 2f)
            },
          )
        val wheelEvent =
          MotionEvent.obtain(
            now,
            now,
            MotionEvent.ACTION_SCROLL,
            1,
            props,
            coords,
            KeyEvent.META_CTRL_ON,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_MOUSE,
            0,
          )
        composeHostView?.dispatchGenericMotionEvent(wheelEvent)
        wheelEvent.recycle()
      }
      composeRule.waitForIdle()
      assertEquals(InputDeviceMode.KEYBOARD_MOUSE, vm.uiState.value.ergonomics.inputMode)
      assertTrue(
        "Ctrl + wheel up should zoom in further (was ${vm.uiState.value.ergonomics.zoomScale})",
        vm.uiState.value.ergonomics.zoomScale > afterZoomButton,
      )

      // Horizontal mouse scroll on timeline deck works cleanly too
      composeRule.onNodeWithTag("multitrack_timeline_deck").performMouseInput {
        moveTo(center)
        scroll(2f, ScrollWheel.Horizontal)
      }
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("timeline_zoom_out_button").assertIsDisplayed().performClick()
      composeRule.waitForIdle()
      assertTrue(vm.uiState.value.ergonomics.zoomScale < 1.35f)

      // 2. Mouse single click selects clip_v1; double-click + drag on unobstructed clip_sub1 moves it horizontally
      vm.selectClip(null)
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("clip_block_clip_v1").performMouseInput {
        click(center)
      }
      composeRule.waitForIdle()
      assertEquals("clip_v1", vm.uiState.value.selectedClipId)

      val initialSubStart = vm.uiState.value.timeline.clips.first { it.clipId == subClipId }.timelineStartMs
      composeRule.onNodeWithTag("clip_block_$subClipId").performMouseInput {
        advanceEventTime(450L)
        click(center)
        advanceEventTime(90L)
        press()
        moveBy(Offset(25f, 0f))
        moveBy(Offset(65f, 0f))
        release()
      }
      composeRule.waitForIdle()
      val movedSubStart = vm.uiState.value.timeline.clips.first { it.clipId == subClipId }.timelineStartMs
      assertTrue(
        "Double-click mouse drag must move clip horizontally (start=$movedSubStart, initial=$initialSubStart, status=${vm.uiState.value.lastStatusMessage}, mode=${vm.uiState.value.ergonomics.inputMode})",
        movedSubStart > initialSubStart,
      )

      // 3. Keyboard shortcuts: Ctrl+Z undo & Ctrl+Y redo work when no text field is focused
      composeRule.onNodeWithTag("editor_landscape_layout").performKeyInput {
        withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
      }
      composeRule.waitForIdle()
      assertEquals(initialSubStart, vm.uiState.value.timeline.clips.first { it.clipId == subClipId }.timelineStartMs)

      composeRule.onNodeWithTag("editor_landscape_layout").performKeyInput {
        withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) }
      }
      composeRule.waitForIdle()
      assertEquals(movedSubStart, vm.uiState.value.timeline.clips.first { it.clipId == subClipId }.timelineStartMs)

      // 4. Select subtitle clip -> focus inline subtitle text field -> typing Space, 's', Backspace/Delete must edit text,
      //    NOT split/delete clips or steal keystrokes!
      vm.selectClip(subClipId)
      composeRule.runOnUiThread {
        if (vm.uiState.value.activeSubPanel != EditorToolSubPanel.ADJUSTMENTS) {
          vm.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS)
        }
      }
      composeRule.waitForIdle()
      val clipCountBeforeTyping = vm.uiState.value.timeline.clips.size
      val originalText = subClip.subtitleConfig!!.text

      composeRule.onNodeWithTag("inspector_subtitle_text_field").assertIsDisplayed().performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("inspector_subtitle_text_field").performTextInput(" mundo")
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("inspector_subtitle_text_field").performKeyInput {
        pressKey(Key.Spacebar)
        pressKey(Key.Backspace)
        pressKey(Key.Delete)
      }
      composeRule.waitForIdle()

      val updatedSub = vm.uiState.value.timeline.clips.firstOrNull { it.clipId == subClipId }
      assertNotNull("Subtitle clip must NOT be deleted when pressing Backspace/Delete inside text field", updatedSub)
      assertEquals(clipCountBeforeTyping, vm.uiState.value.timeline.clips.size)
      assertTrue(
        "Typing into subtitle field should preserve original text + typed text (was '${updatedSub!!.subtitleConfig?.text}')",
        updatedSub.subtitleConfig?.text?.contains(originalText) == true &&
          updatedSub.subtitleConfig.text.contains("mundo"),
      )

      // 5. Pressing Escape exits subtitle text focus -> Delete shortcut now deletes the selected subtitle clip cleanly
      composeRule.onNodeWithTag("inspector_subtitle_text_field").performKeyInput {
        pressKey(Key.Escape)
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("editor_landscape_layout").performKeyInput {
        pressKey(Key.Delete)
      }
      composeRule.waitForIdle()
      assertNull(
        "After Escape clears text focus, Delete key removes selected clip",
        vm.uiState.value.timeline.clips.firstOrNull { it.clipId == subClipId },
      )
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
