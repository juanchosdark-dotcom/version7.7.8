package com.example.core.ai

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerType
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.DeviceResourceGuard
import com.example.core.ai.local.LocalRhythmAndSilenceAssistant
import com.example.core.ergonomics.InputDeviceMode
import com.example.core.ergonomics.KeyboardShortcutMapper
import com.example.core.ergonomics.ShortcutAction
import com.example.core.ergonomics.TimelineErgonomicsHelper
import com.example.core.ergonomics.TimelineViewportErgonomics
import com.example.core.ergonomics.ViewerViewportState
import com.example.core.model.ClipKind
import com.example.core.model.MarkerColor
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiAndErgonomicsTest {

  @Test
  fun `resource guard blocks when module disabled or thermal severe or low memory`() {
    val disabledReason =
      DeviceResourceGuard.evaluatePolicy(
        settings = LocalAiSettings(enabled = false),
        thermalTier = ThermalTier.NORMAL,
        isLowMemory = false,
        isPowerSave = false,
        batteryPercent = 90,
      )
    assertNotNull(disabledReason)

    val thermalBlocked =
      DeviceResourceGuard.evaluatePolicy(
        settings = LocalAiSettings(enabled = true, maxAllowedThermalTier = ThermalTier.MODERATE),
        thermalTier = ThermalTier.SEVERE,
        isLowMemory = false,
        isPowerSave = false,
        batteryPercent = 85,
      )
    assertNotNull(thermalBlocked)

    val lowMemBlocked =
      DeviceResourceGuard.evaluatePolicy(
        settings = LocalAiSettings(enabled = true),
        thermalTier = ThermalTier.NORMAL,
        isLowMemory = true,
        isPowerSave = false,
        batteryPercent = 85,
      )
    assertNotNull(lowMemBlocked)
  }

  @Test
  fun `resource guard respects battery saver override and allows normal conditions`() {
    val blockedOnSaver =
      DeviceResourceGuard.evaluatePolicy(
        settings = LocalAiSettings(enabled = true, allowOnBatterySaver = false),
        thermalTier = ThermalTier.MODERATE,
        isLowMemory = false,
        isPowerSave = true,
        batteryPercent = 60,
      )
    assertNotNull(blockedOnSaver)

    val allowedWithOverride =
      DeviceResourceGuard.evaluatePolicy(
        settings = LocalAiSettings(enabled = true, allowOnBatterySaver = true),
        thermalTier = ThermalTier.MODERATE,
        isLowMemory = false,
        isPowerSave = true,
        batteryPercent = 10,
      )
    assertNull(allowedWithOverride)
  }

  @Test
  fun `beat onset detector finds strong peaks and enforces cooldown spacing`() {
    // 40 windows of 20ms = 800ms; baseline RMS = 0.05f with spikes at 300ms, 340ms (within cooldown), and 700ms
    val windows =
      (0 until 40).map { idx ->
        val ts = idx * 20L
        val rms =
          when (ts) {
            300L -> 0.35f
            340L -> 0.40f // skipped because minBeatSpacingMs = 350ms
            700L -> 0.38f
            else -> 0.05f
          }
        ts to rms
      }

    val beats =
      LocalRhythmAndSilenceAssistant.detectBeatOnsetsFromRmsWindows(
        rmsWindows = windows,
        sensitivityMultiplier = 1.65f,
        minBeatSpacingMs = 350L,
      )

    assertEquals(2, beats.size)
    assertEquals(300L, beats[0].positionMs)
    assertEquals(700L, beats[1].positionMs)
    assertTrue(beats[0].strength > 1.65f)
  }

  @Test
  fun `keyboard shortcut mapper resolves timeline actions accurately`() {
    assertEquals(
      ShortcutAction.PLAY_PAUSE,
      KeyboardShortcutMapper.mapKey(Key.Spacebar, isCtrlPressed = false, isShiftPressed = false),
    )
    assertEquals(
      ShortcutAction.SPLIT_AT_PLAYHEAD,
      KeyboardShortcutMapper.mapKey(Key.B, isCtrlPressed = true, isShiftPressed = false),
    )
    assertEquals(
      ShortcutAction.SPLIT_AT_PLAYHEAD,
      KeyboardShortcutMapper.mapKey(Key.S, isCtrlPressed = false, isShiftPressed = false),
    )
    assertEquals(
      ShortcutAction.UNDO,
      KeyboardShortcutMapper.mapKey(Key.Z, isCtrlPressed = true, isShiftPressed = false),
    )
    assertEquals(
      ShortcutAction.STEP_BACK_FRAME,
      KeyboardShortcutMapper.mapKey(Key.DirectionLeft, isCtrlPressed = false, isShiftPressed = true),
    )
    assertEquals(
      ShortcutAction.STEP_FORWARD_COARSE,
      KeyboardShortcutMapper.mapKey(Key.L, isCtrlPressed = false, isShiftPressed = false),
    )
    assertEquals(
      ShortcutAction.DELETE_CLIP,
      KeyboardShortcutMapper.mapKey(Key.Delete, isCtrlPressed = false, isShiftPressed = false),
    )
    assertEquals(
      ShortcutAction.ZOOM_IN,
      KeyboardShortcutMapper.mapKey(Key.Plus, isCtrlPressed = false, isShiftPressed = false),
    )
  }

  @Test
  fun `ergonomics helper scales stylus scrubbing and snaps to markers and clip boundaries`() {
    val state =
      TimelineState(
        tracks = listOf(Track(trackId = "t1", type = TrackType.VIDEO, order = 0, name = "V1")),
        clips =
          listOf(
            TimelineClip(
              clipId = "c1",
              trackId = "t1",
              kind = ClipKind.VIDEO,
              label = "Clip 1",
              timelineStartMs = 1_000L,
              timelineEndMs = 4_000L,
            ),
          ),
        markers =
          listOf(
            TimelineMarker(
              markerId = "m1",
              positionMs = 2_500L,
              label = "Beat",
              color = MarkerColor.AMBER,
            ),
          ),
      )

    // Within 160ms touch threshold -> snaps to marker 2500ms
    val snappedTouch =
      TimelineErgonomicsHelper.applySnapIfEnabled(
        rawPositionMs = 2_420L,
        state = state,
        thresholdMs = InputDeviceMode.TOUCH.snapThresholdMs,
        snapEnabled = true,
      )
    assertEquals(2_500L, snappedTouch)

    // Outside 45ms stylus threshold -> stays precise at 2420ms
    val preciseStylus =
      TimelineErgonomicsHelper.applySnapIfEnabled(
        rawPositionMs = 2_420L,
        state = state,
        thresholdMs = InputDeviceMode.STYLUS.snapThresholdMs,
        snapEnabled = true,
      )
    assertEquals(2_420L, preciseStylus)

    // Stylus scales drag delta by 0.25x compared to touch 1.0x
    val touchDeltaMs =
      TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
        deltaPx = 100f,
        pxPerSecond = 100f,
        inputMode = InputDeviceMode.TOUCH,
      )
    val stylusDeltaMs =
      TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
        deltaPx = 100f,
        pxPerSecond = 100f,
        inputMode = InputDeviceMode.STYLUS,
      )
    assertEquals(1_000L, touchDeltaMs)
    assertEquals(250L, stylusDeltaMs)

    assertEquals(
      InputDeviceMode.STYLUS,
      InputDeviceMode.fromPointerType(PointerType.Stylus),
    )
    assertEquals(
      InputDeviceMode.STYLUS,
      InputDeviceMode.fromPointerType(PointerType.Eraser),
    )
    assertEquals(
      TimelineViewportErgonomics.MAX_ZOOM,
      TimelineErgonomicsHelper.clampZoom(3.5f, 2.0f),
      0.001f,
    )
    assertEquals(
      TimelineViewportErgonomics.MIN_ZOOM,
      TimelineErgonomicsHelper.clampZoom(0.3f, 0.2f),
      0.001f,
    )
    assertEquals(
      1.0f,
      TimelineErgonomicsHelper.clampZoom(Float.NaN, Float.POSITIVE_INFINITY),
      0.001f,
    )
  }

  @Test
  fun `ergonomics helper preserves focal point scroll offset and computes fit zoom scale`() {
    // At zoom=1.0, scroll=200px, focal point=150px -> timeline px = 350px.
    // Zooming to 2.0x should place that same timeline moment at scroll=500px (500 + 150 = 650? Wait: (200+150)*2 - 150 = 550px!).
    val zoomedInScroll =
      TimelineErgonomicsHelper.calculateFocalAnchoredScrollPx(
        currentScrollPx = 200f,
        focalViewportX = 150f,
        oldZoom = 1.0f,
        newZoom = 2.0f,
      )
    assertEquals(550, zoomedInScroll)

    // Zooming back out 2.0 -> 1.0 returns to 200px
    val zoomedOutScroll =
      TimelineErgonomicsHelper.calculateFocalAnchoredScrollPx(
        currentScrollPx = zoomedInScroll.toFloat(),
        focalViewportX = 150f,
        oldZoom = 2.0f,
        newZoom = 1.0f,
      )
    assertEquals(200, zoomedOutScroll)

    // Fit zoom for a 20s timeline inside 300dp viewport: 300 * 0.94 / 20 = 14.1 dp/s -> 14.1 / 56 = ~0.2518f
    val fitLong =
      TimelineErgonomicsHelper.calculateFitZoomScale(
        viewportWidthDp = 300f,
        totalDurationMs = 20_000L,
      )
    assertEquals((300f * 0.94f / 20f) / 56f, fitLong, 0.005f)

    // Very short timeline clamps cleanly at MAX_ZOOM (5.0f)
    val fitShort =
      TimelineErgonomicsHelper.calculateFitZoomScale(
        viewportWidthDp = 800f,
        totalDurationMs = 1_000L,
      )
    assertEquals(TimelineViewportErgonomics.MAX_ZOOM, fitShort, 0.001f)
  }

  @Test
  fun `viewmodel fitTimelineZoom adapts scale cleanly within ergonomic bounds`() {
    val tempRoot = java.nio.file.Files.createTempDirectory("frameline_fit_zoom_").toFile()
    try {
      val vm = com.example.ui.editor.TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.fitTimelineZoom(viewportWidthDp = 240f)
      val scale = vm.uiState.value.ergonomics.zoomScale
      assertTrue(scale in TimelineViewportErgonomics.MIN_ZOOM..TimelineViewportErgonomics.MAX_ZOOM)
      assertTrue(scale < 1.0f)

      vm.setTimelineZoom(1.0f)
      assertEquals(1.0f, vm.uiState.value.ergonomics.zoomScale, 0.001f)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `viewer viewport helper clamps zoom and applies magnetic center snap accurately`() {
    assertEquals(
      ViewerViewportState.MAX_ZOOM,
      TimelineErgonomicsHelper.clampViewerZoom(3.2f, 2.0f),
      0.001f,
    )
    assertEquals(
      ViewerViewportState.MIN_ZOOM,
      TimelineErgonomicsHelper.clampViewerZoom(1.1f, 0.4f),
      0.001f,
    )
    assertEquals(
      ViewerViewportState.MIN_ZOOM,
      TimelineErgonomicsHelper.clampViewerZoom(Float.NaN, Float.POSITIVE_INFINITY),
      0.001f,
    )

    // Within center threshold -> snaps X and Y to 0f
    val snappedBoth =
      TimelineErgonomicsHelper.applyViewerCenterSnap(
        rawPanNormalizedX = 0.02f,
        rawPanNormalizedY = -0.03f,
        zoomScale = 2.0f,
        magneticCenterSnap = true,
      )
    assertEquals(0f, snappedBoth.panNormalizedX, 0.0001f)
    assertEquals(0f, snappedBoth.panNormalizedY, 0.0001f)
    assertTrue(snappedBoth.snappedToCenterX)
    assertTrue(snappedBoth.snappedToCenterY)

    // Outside threshold on X, inside on Y -> snaps Y only
    val snappedYOnly =
      TimelineErgonomicsHelper.applyViewerCenterSnap(
        rawPanNormalizedX = 0.25f,
        rawPanNormalizedY = 0.01f,
        zoomScale = 2.0f,
        magneticCenterSnap = true,
      )
    assertEquals(0.25f, snappedYOnly.panNormalizedX, 0.0001f)
    assertEquals(0f, snappedYOnly.panNormalizedY, 0.0001f)
    assertFalse(snappedYOnly.snappedToCenterX)
    assertTrue(snappedYOnly.snappedToCenterY)

    // With magnetic snap disabled -> preserves exact offset and clamps to maxPan
    val unsnappedClamped =
      TimelineErgonomicsHelper.applyViewerCenterSnap(
        rawPanNormalizedX = 0.02f,
        rawPanNormalizedY = 5.0f,
        zoomScale = 2.0f,
        magneticCenterSnap = false,
      )
    assertEquals(0.02f, unsnappedClamped.panNormalizedX, 0.0001f)
    assertEquals(0.75f, unsnappedClamped.panNormalizedY, 0.0001f)
    assertFalse(unsnappedClamped.snappedToCenterX)
    assertFalse(unsnappedClamped.snappedToCenterY)
  }

  @Test
  fun `viewmodel toggles viewer guides, zoom pan transform, and reset cleanly`() {
    val tempRoot = java.nio.file.Files.createTempDirectory("frameline_viewer_vp_").toFile()
    try {
      val vm = com.example.ui.editor.TimelineSkeletonViewModel(projectRootDir = tempRoot)
      assertFalse(vm.uiState.value.viewerViewport.isZoomPanEnabled)
      assertFalse(vm.uiState.value.viewerViewport.showRuleOfThirds)
      assertFalse(vm.uiState.value.viewerViewport.showSafeMargins)
      assertTrue(vm.uiState.value.viewerViewport.magneticCenterSnap)

      vm.toggleViewerZoomPanMode()
      vm.toggleViewerRuleOfThirds()
      vm.toggleViewerSafeMargins()
      assertTrue(vm.uiState.value.viewerViewport.isZoomPanEnabled)
      assertTrue(vm.uiState.value.viewerViewport.showRuleOfThirds)
      assertTrue(vm.uiState.value.viewerViewport.showSafeMargins)

      vm.setViewerTransform(zoomScale = 2.2f, panNormalizedX = 0.01f, panNormalizedY = 0.18f)
      val transformed = vm.uiState.value.viewerViewport
      assertEquals(2.2f, transformed.zoomScale, 0.001f)
      assertEquals(0f, transformed.panNormalizedX, 0.0001f)
      assertEquals(0.18f, transformed.panNormalizedY, 0.0001f)
      assertTrue(transformed.isSnappedToCenterX)
      assertFalse(transformed.isSnappedToCenterY)
      assertTrue(transformed.isTransformed)

      vm.toggleViewerMagneticCenterSnap()
      assertFalse(vm.uiState.value.viewerViewport.magneticCenterSnap)

      vm.resetViewerViewport()
      val reset = vm.uiState.value.viewerViewport
      assertEquals(1.0f, reset.zoomScale, 0.001f)
      assertEquals(0f, reset.panNormalizedX, 0.0001f)
      assertEquals(0f, reset.panNormalizedY, 0.0001f)
      assertFalse(reset.isTransformed)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `drag auto scroll activates smoothly near all edges for DeX mouse and touch while respecting safe center and bounds`() {
    val touchCfg = TimelineErgonomicsHelper.defaultDragAutoScrollConfig(InputDeviceMode.TOUCH, density = 1f)
    val dexCfg = TimelineErgonomicsHelper.defaultDragAutoScrollConfig(InputDeviceMode.KEYBOARD_MOUSE, density = 1f)
    assertTrue(dexCfg.horizontalMaxSpeedPxPerSec > 0f)
    assertTrue(touchCfg.verticalMaxSpeedPxPerSec > 0f)

    // Safe center -> zero velocity on both axes
    val armedAll =
      TimelineErgonomicsHelper.DragEdgeArmState(
        leftArmed = true,
        rightArmed = true,
        topArmed = true,
        bottomArmed = true,
      )
    val centerVel =
      TimelineErgonomicsHelper.computeDragAutoScrollVelocity(
        pointerViewportX = 200f,
        pointerViewportY = 120f,
        viewportWidthPx = 400f,
        viewportHeightPx = 240f,
        edgeArmState = armedAll,
        horizontalScrollValue = 150,
        horizontalScrollMax = 600,
        verticalScrollValue = 80,
        verticalScrollMax = 300,
        config = touchCfg,
      )
    assertFalse(centerVel.isActive)
    assertEquals(0f, centerVel.vxPxPerSec, 0.001f)
    assertEquals(0f, centerVel.vyPxPerSec, 0.001f)

    // Near right + bottom edge in DeX -> positive vx and vy
    val bottomRightVel =
      TimelineErgonomicsHelper.computeDragAutoScrollVelocity(
        pointerViewportX = 395f,
        pointerViewportY = 236f,
        viewportWidthPx = 400f,
        viewportHeightPx = 240f,
        edgeArmState = armedAll,
        horizontalScrollValue = 150,
        horizontalScrollMax = 600,
        verticalScrollValue = 80,
        verticalScrollMax = 300,
        config = dexCfg,
      )
    assertTrue(bottomRightVel.vxPxPerSec > 0f)
    assertTrue(bottomRightVel.vyPxPerSec > 0f)

    // Near left + top edge -> negative vx and vy when scroll > 0
    val topLeftVel =
      TimelineErgonomicsHelper.computeDragAutoScrollVelocity(
        pointerViewportX = 4f,
        pointerViewportY = 3f,
        viewportWidthPx = 400f,
        viewportHeightPx = 240f,
        edgeArmState = armedAll,
        horizontalScrollValue = 150,
        horizontalScrollMax = 600,
        verticalScrollValue = 80,
        verticalScrollMax = 300,
        config = touchCfg,
      )
    assertTrue(topLeftVel.vxPxPerSec < 0f)
    assertTrue(topLeftVel.vyPxPerSec < 0f)

    // Clamped at scroll bounds (0 / max) -> zero velocity
    val clampedBoundsVel =
      TimelineErgonomicsHelper.computeDragAutoScrollVelocity(
        pointerViewportX = 4f,
        pointerViewportY = 238f,
        viewportWidthPx = 400f,
        viewportHeightPx = 240f,
        edgeArmState = armedAll,
        horizontalScrollValue = 0,
        horizontalScrollMax = 600,
        verticalScrollValue = 300,
        verticalScrollMax = 300,
        config = touchCfg,
      )
    assertEquals(0f, clampedBoundsVel.vxPxPerSec, 0.001f)
    assertEquals(0f, clampedBoundsVel.vyPxPerSec, 0.001f)

    // Starting inside right edge and dragging inward (left) does not arm right edge until clearing or moving right
    val initialArm = TimelineErgonomicsHelper.DragEdgeArmState()
    val pullLeftFromRightEdge =
      TimelineErgonomicsHelper.updateDragEdgeArmState(
        currentArm = initialArm,
        startViewportX = 390f,
        startViewportY = 120f,
        currentViewportX = 375f,
        currentViewportY = 120f,
        viewportWidthPx = 400f,
        viewportHeightPx = 240f,
        config = touchCfg,
      )
    assertFalse(pullLeftFromRightEdge.rightArmed)
    val clearedIntoCenter =
      TimelineErgonomicsHelper.updateDragEdgeArmState(
        currentArm = pullLeftFromRightEdge,
        startViewportX = 390f,
        startViewportY = 120f,
        currentViewportX = 300f,
        currentViewportY = 120f,
        viewportWidthPx = 400f,
        viewportHeightPx = 240f,
        config = touchCfg,
      )
    assertTrue(clearedIntoCenter.rightArmed)
  }

  @Test
  fun `synchronized drag resolution accumulates horizontal and vertical auto scroll into startMs and target track`() {
    val tracks =
      listOf(
        Track(trackId = "t_v2", name = "V2", type = TrackType.VIDEO, order = 0, isOverlay = true),
        Track(trackId = "t_v1", name = "V1", type = TrackType.VIDEO, order = 1),
        Track(trackId = "t_aud", name = "A1", type = TrackType.AUDIO, order = 2),
        Track(trackId = "t_v_locked", name = "V_Lock", type = TrackType.VIDEO, order = 3, isLocked = true),
        Track(trackId = "t_v3", name = "V3", type = TrackType.VIDEO, order = 4, isOverlay = true),
      )

    // Drag starts on t_v2 (index 0) at 2_000ms. Pointer moves right +100px and down +160px to bottom edge,
    // then auto-scroll adds +250px horizontally and +160px vertically (pxPerSecond=100, trackStepPx=80).
    // Expected: totalX = 350px => +3_500ms => 5_500ms; totalY = 320px => rowShift=4 => track index 4 ("t_v3").
    val resolvedRightDown =
      TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
        dragStartClipMs = 2_000L,
        dragStartTrackIndex = 0,
        currentFallbackTrackId = "t_v2",
        expectedTrackType = TrackType.VIDEO,
        sortedTracks = tracks,
        pointerDeltaX = 100f,
        pointerDeltaY = 160f,
        scrollDeltaX = 250f,
        scrollDeltaY = 160f,
        pxPerSecond = 100f,
        trackStepPx = 80f,
        inputMode = InputDeviceMode.KEYBOARD_MOUSE,
        directDrag = true,
      )
    assertEquals(5_500L, resolvedRightDown.rawTargetStartMs)
    assertEquals("t_v3", resolvedRightDown.targetTrackId)
    assertEquals(320f, resolvedRightDown.totalCanvasDeltaYPx, 0.001f)

    // Dragging over locked or incompatible track (index 2 AUDIO or index 3 locked VIDEO) keeps fallback track
    val overLockedTrack =
      TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
        dragStartClipMs = 2_000L,
        dragStartTrackIndex = 0,
        currentFallbackTrackId = "t_v1",
        expectedTrackType = TrackType.VIDEO,
        sortedTracks = tracks,
        pointerDeltaX = 0f,
        pointerDeltaY = 120f,
        scrollDeltaX = 120f,
        scrollDeltaY = 120f, // totalY = 240 => rowShift = 3 (t_v_locked)
        pxPerSecond = 100f,
        trackStepPx = 80f,
        inputMode = InputDeviceMode.TOUCH,
        directDrag = true,
      )
    assertEquals(3_200L, overLockedTrack.rawTargetStartMs)
    assertEquals("t_v1", overLockedTrack.targetTrackId)

    // Scrolling left past 0 clamps startMs cleanly at 0L
    val clampedZero =
      TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
        dragStartClipMs = 1_000L,
        dragStartTrackIndex = 4,
        currentFallbackTrackId = "t_v3",
        expectedTrackType = TrackType.VIDEO,
        sortedTracks = tracks,
        pointerDeltaX = -80f,
        pointerDeltaY = -160f,
        scrollDeltaX = -200f,
        scrollDeltaY = -160f, // rowShift = -4 => index 0 ("t_v2")
        pxPerSecond = 100f,
        trackStepPx = 80f,
        inputMode = InputDeviceMode.TOUCH,
        directDrag = true,
      )
    assertEquals(0L, clampedZero.rawTargetStartMs)
    assertEquals("t_v2", clampedZero.targetTrackId)
  }

  @Test
  fun `magnetic snap remains active during and after auto scroll clip drag`() {
    val tempRoot = java.nio.file.Files.createTempDirectory("frameline_autoscroll_snap_").toFile()
    try {
      val vm = com.example.ui.editor.TimelineSkeletonViewModel(projectRootDir = tempRoot)
      vm.updateInputMode(InputDeviceMode.KEYBOARD_MOUSE)
      // Ensure snap is enabled (default true) and set playhead at 10_000ms
      assertTrue(vm.uiState.value.ergonomics.snapEnabled)
      vm.seekPlayhead(10_000L)

      val tracks = vm.uiState.value.timeline.tracksSorted()
      val clip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      val startTrackIdx = tracks.indexOfFirst { it.trackId == clip.trackId }

      // Simulate horizontal auto-scroll bringing clip_v1 close to playhead at 10_000ms (raw = 9_960ms)
      val resolved =
        TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
          dragStartClipMs = clip.timelineStartMs,
          dragStartTrackIndex = startTrackIdx,
          currentFallbackTrackId = clip.trackId,
          expectedTrackType = TrackType.VIDEO,
          sortedTracks = tracks,
          pointerDeltaX = 196f,
          pointerDeltaY = 0f,
          scrollDeltaX = 800f,
          scrollDeltaY = 0f, // 996px / 100 px/s = 9_960ms
          pxPerSecond = 100f,
          trackStepPx = 80f,
          inputMode = InputDeviceMode.KEYBOARD_MOUSE,
          directDrag = true,
        )
      assertEquals(9_960L, resolved.rawTargetStartMs)

      val beforeUndoCount = vm.uiState.value.undoStepsCount
      vm.beginClipEditTransaction()
      vm.moveClip(
        clipId = clip.clipId,
        rawTargetStartMs = resolved.rawTargetStartMs,
        targetTrackId = resolved.targetTrackId,
        fromDrag = true,
      )
      val snappedMidDrag = vm.uiState.value.timeline.clips.first { it.clipId == clip.clipId }
      assertEquals(10_000L, snappedMidDrag.timelineStartMs)

      vm.endClipEditTransaction()
      val settled = vm.uiState.value.timeline.clips.first { it.clipId == clip.clipId }
      assertEquals(10_000L, settled.timelineStartMs)
      assertEquals(beforeUndoCount + 1, vm.uiState.value.undoStepsCount)
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
