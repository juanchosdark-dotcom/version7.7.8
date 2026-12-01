package com.example.core.ergonomics

import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure ergonomic math helpers for magnetic snapping, stylus fine-scrubbing sensitivity,
 * focal-anchored pinch-to-zoom, fit-to-timeline zoom calculation, and drag auto-scroll.
 */
object TimelineErgonomicsHelper {

  data class DragAutoScrollConfig(
    val horizontalEdgeZonePx: Float,
    val verticalEdgeZonePx: Float,
    val horizontalMaxSpeedPxPerSec: Float,
    val verticalMaxSpeedPxPerSec: Float,
  )

  data class DragAutoScrollVelocity(
    val vxPxPerSec: Float,
    val vyPxPerSec: Float,
  ) {
    val isActive: Boolean
      get() = vxPxPerSec != 0f || vyPxPerSec != 0f
  }

  data class DragEdgeArmState(
    val leftArmed: Boolean = false,
    val rightArmed: Boolean = false,
    val topArmed: Boolean = false,
    val bottomArmed: Boolean = false,
  )

  data class DragClipTarget(
    val rawTargetStartMs: Long,
    val targetTrackId: String?,
    val totalCanvasDeltaYPx: Float,
  )

  fun defaultDragAutoScrollConfig(
    inputMode: InputDeviceMode,
    density: Float,
  ): DragAutoScrollConfig {
    val safeDensity = if (density.isFinite() && density > 0f) density else 1f
    return when (inputMode) {
      InputDeviceMode.KEYBOARD_MOUSE ->
        DragAutoScrollConfig(
          horizontalEdgeZonePx = 36f * safeDensity,
          verticalEdgeZonePx = 30f * safeDensity,
          horizontalMaxSpeedPxPerSec = 620f * safeDensity,
          verticalMaxSpeedPxPerSec = 360f * safeDensity,
        )
      InputDeviceMode.TOUCH,
      InputDeviceMode.STYLUS,
      ->
        DragAutoScrollConfig(
          horizontalEdgeZonePx = 44f * safeDensity,
          verticalEdgeZonePx = 36f * safeDensity,
          horizontalMaxSpeedPxPerSec = 520f * safeDensity,
          verticalMaxSpeedPxPerSec = 320f * safeDensity,
        )
    }
  }

  fun effectiveEdgeZonePx(
    preferredEdgeZonePx: Float,
    viewportExtentPx: Float,
  ): Float {
    if (!preferredEdgeZonePx.isFinite() || !viewportExtentPx.isFinite() || viewportExtentPx <= 0f) {
      return 0f
    }
    return min(preferredEdgeZonePx.coerceAtLeast(0f), (viewportExtentPx * 0.24f).coerceAtLeast(0f))
  }

  fun updateDragEdgeArmState(
    currentArm: DragEdgeArmState,
    startViewportX: Float,
    startViewportY: Float,
    currentViewportX: Float,
    currentViewportY: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    config: DragAutoScrollConfig,
    armSlopPx: Float = 4f,
  ): DragEdgeArmState {
    val hZone = effectiveEdgeZonePx(config.horizontalEdgeZonePx, viewportWidthPx)
    val vZone = effectiveEdgeZonePx(config.verticalEdgeZonePx, viewportHeightPx)
    val safeSlop = armSlopPx.coerceAtLeast(0f)

    val leftArmed =
      currentArm.leftArmed ||
        (hZone > 0f && (currentViewportX > hZone || currentViewportX < startViewportX - safeSlop))
    val rightArmed =
      currentArm.rightArmed ||
        (hZone > 0f && (currentViewportX < (viewportWidthPx - hZone) || currentViewportX > startViewportX + safeSlop))
    val topArmed =
      currentArm.topArmed ||
        (vZone > 0f && (currentViewportY > vZone || currentViewportY < startViewportY - safeSlop))
    val bottomArmed =
      currentArm.bottomArmed ||
        (vZone > 0f && (currentViewportY < (viewportHeightPx - vZone) || currentViewportY > startViewportY + safeSlop))

    return DragEdgeArmState(
      leftArmed = leftArmed,
      rightArmed = rightArmed,
      topArmed = topArmed,
      bottomArmed = bottomArmed,
    )
  }

  fun computeEdgeAxisVelocityPxPerSec(
    pointerPosPx: Float,
    viewportExtentPx: Float,
    preferredEdgeZonePx: Float,
    maxSpeedPxPerSec: Float,
    negativeEdgeArmed: Boolean,
    positiveEdgeArmed: Boolean,
    canScrollNegative: Boolean,
    canScrollPositive: Boolean,
  ): Float {
    if (!pointerPosPx.isFinite() || !viewportExtentPx.isFinite() || viewportExtentPx <= 0f || maxSpeedPxPerSec <= 0f) {
      return 0f
    }
    val zonePx = effectiveEdgeZonePx(preferredEdgeZonePx, viewportExtentPx)
    if (zonePx <= 1f) return 0f

    if (negativeEdgeArmed && canScrollNegative && pointerPosPx < zonePx) {
      val depth = ((zonePx - pointerPosPx) / zonePx).coerceIn(0f, 1f)
      val eased = 0.20f * depth + 0.80f * depth * depth
      return -maxSpeedPxPerSec * eased
    }
    val positiveStart = viewportExtentPx - zonePx
    if (positiveEdgeArmed && canScrollPositive && pointerPosPx > positiveStart) {
      val depth = ((pointerPosPx - positiveStart) / zonePx).coerceIn(0f, 1f)
      val eased = 0.20f * depth + 0.80f * depth * depth
      return maxSpeedPxPerSec * eased
    }
    return 0f
  }

  fun computeDragAutoScrollVelocity(
    pointerViewportX: Float,
    pointerViewportY: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    edgeArmState: DragEdgeArmState,
    horizontalScrollValue: Int,
    horizontalScrollMax: Int,
    verticalScrollValue: Int,
    verticalScrollMax: Int,
    config: DragAutoScrollConfig,
  ): DragAutoScrollVelocity {
    val vx =
      computeEdgeAxisVelocityPxPerSec(
        pointerPosPx = pointerViewportX,
        viewportExtentPx = viewportWidthPx,
        preferredEdgeZonePx = config.horizontalEdgeZonePx,
        maxSpeedPxPerSec = config.horizontalMaxSpeedPxPerSec,
        negativeEdgeArmed = edgeArmState.leftArmed,
        positiveEdgeArmed = edgeArmState.rightArmed,
        canScrollNegative = horizontalScrollValue > 0,
        canScrollPositive = horizontalScrollValue < horizontalScrollMax,
      )
    val vy =
      computeEdgeAxisVelocityPxPerSec(
        pointerPosPx = pointerViewportY,
        viewportExtentPx = viewportHeightPx,
        preferredEdgeZonePx = config.verticalEdgeZonePx,
        maxSpeedPxPerSec = config.verticalMaxSpeedPxPerSec,
        negativeEdgeArmed = edgeArmState.topArmed,
        positiveEdgeArmed = edgeArmState.bottomArmed,
        canScrollNegative = verticalScrollValue > 0,
        canScrollPositive = verticalScrollValue < verticalScrollMax,
      )
    return DragAutoScrollVelocity(vxPxPerSec = vx, vyPxPerSec = vy)
  }

  /**
   * Computes synchronized target timeline start (ms) and compatible destination track ID
   * by combining direct pointer displacement with accumulated viewport scroll offsets.
   */
  fun resolveDragTargetDuringAutoScroll(
    dragStartClipMs: Long,
    dragStartTrackIndex: Int,
    currentFallbackTrackId: String,
    expectedTrackType: TrackType,
    sortedTracks: List<Track>,
    pointerDeltaX: Float,
    pointerDeltaY: Float,
    scrollDeltaX: Float,
    scrollDeltaY: Float,
    pxPerSecond: Float,
    trackStepPx: Float,
    inputMode: InputDeviceMode,
    directDrag: Boolean = true,
  ): DragClipTarget {
    val deltaMs =
      if (pxPerSecond > 0f && pxPerSecond.isFinite()) {
        val pointerSensitivity =
          if (directDrag && inputMode == InputDeviceMode.KEYBOARD_MOUSE) {
            1.0f
          } else {
            inputMode.scrubSensitivity
          }
        val effectiveDeltaPx = pointerDeltaX * pointerSensitivity + scrollDeltaX
        ((effectiveDeltaPx / pxPerSecond) * 1000f).roundToLong()
      } else {
        0L
      }
    val rawTargetStartMs = (dragStartClipMs + deltaMs).coerceAtLeast(0L)

    val totalCanvasDeltaYPx = pointerDeltaY + scrollDeltaY
    val safeTrackStepPx = trackStepPx.coerceAtLeast(1f)
    val rowShift = (totalCanvasDeltaYPx / safeTrackStepPx).roundToInt()
    val candidateTrackId =
      if (sortedTracks.isNotEmpty()) {
        val candidateIdx = (dragStartTrackIndex + rowShift).coerceIn(0, sortedTracks.lastIndex)
        sortedTracks[candidateIdx]
          .takeIf { it.type == expectedTrackType && !it.isLocked }
          ?.trackId
      } else {
        null
      }

    return DragClipTarget(
      rawTargetStartMs = rawTargetStartMs,
      targetTrackId = candidateTrackId ?: currentFallbackTrackId,
      totalCanvasDeltaYPx = totalCanvasDeltaYPx,
    )
  }

  /**
   * Snaps [rawPositionMs] to the closest marker or clip boundary within [thresholdMs]
   * when [snapEnabled] is true.
   */
  fun applySnapIfEnabled(
    rawPositionMs: Long,
    state: TimelineState,
    thresholdMs: Long,
    snapEnabled: Boolean,
    includePlayhead: Boolean = false,
    excludeClipId: String? = null,
  ): Long =
    com.example.core.timeline.TimelineEngine.resolveSnapPosition(
      state = state,
      rawPositionMs = rawPositionMs,
      thresholdMs = thresholdMs,
      snapEnabled = snapEnabled,
      includePlayhead = includePlayhead,
      excludeClipId = excludeClipId,
    ).snappedMs

  /**
   * Magnetic snap for dragging a clip of [clipDurationMs] excluding [movingClipId]'s own edges.
   * Snaps either the clip start or clip end to playhead, markers, `0L`, or neighboring clip edges.
   */
  fun applySnapForClipMove(
    rawStartMs: Long,
    clipDurationMs: Long,
    movingClipId: String,
    state: TimelineState,
    thresholdMs: Long,
    snapEnabled: Boolean,
  ): Long =
    com.example.core.timeline.TimelineEngine.resolveSnapForClipMove(
      state = state,
      rawStartMs = rawStartMs,
      clipDurationMs = clipDurationMs,
      movingClipId = movingClipId,
      thresholdMs = thresholdMs,
      snapEnabled = snapEnabled,
    ).snappedMs

  /**
   * Converts horizontal pointer drag distance in pixels into timeline milliseconds,
   * scaling down automatically when using a Stylus for frame-accurate positioning.
   */
  fun pointerDeltaPxToTimelineMs(
    deltaPx: Float,
    pxPerSecond: Float,
    inputMode: InputDeviceMode,
    directDrag: Boolean = false,
  ): Long {
    if (pxPerSecond <= 0f) return 0L
    val rawMs = (deltaPx / pxPerSecond) * 1000f
    val sensitivity =
      if (directDrag && inputMode == InputDeviceMode.KEYBOARD_MOUSE) {
        1.0f
      } else {
        inputMode.scrubSensitivity
      }
    return (rawMs * sensitivity).roundToLong()
  }

  fun clampZoom(currentScale: Float, factor: Float): Float {
    val safeCurrent = if (currentScale.isFinite() && currentScale > 0f) currentScale else 1.0f
    val safeFactor = if (factor.isFinite() && factor > 0f) factor else 1.0f
    return (safeCurrent * safeFactor).coerceIn(
      TimelineViewportErgonomics.MIN_ZOOM,
      TimelineViewportErgonomics.MAX_ZOOM,
    )
  }

  fun clampTrackHeightScale(currentScale: Float, factor: Float): Float {
    val safeCurrent = if (currentScale.isFinite() && currentScale > 0f) currentScale else 1.0f
    val safeFactor = if (factor.isFinite() && factor > 0f) factor else 1.0f
    return (safeCurrent * safeFactor).coerceIn(
      TimelineViewportErgonomics.MIN_TRACK_HEIGHT_SCALE,
      TimelineViewportErgonomics.MAX_TRACK_HEIGHT_SCALE,
    )
  }

  /**
   * Computes the horizontal scroll offset (px) that keeps the timeline moment under
   * [focalViewportX] anchored during a pinch-to-zoom transition from [oldZoom] to [newZoom].
   */
  fun calculateFocalAnchoredScrollPx(
    currentScrollPx: Float,
    focalViewportX: Float,
    oldZoom: Float,
    newZoom: Float,
  ): Int {
    if (!oldZoom.isFinite() || !newZoom.isFinite() || oldZoom <= 0f || newZoom <= 0f) {
      return currentScrollPx.coerceAtLeast(0f).roundToInt()
    }
    val ratio = newZoom / oldZoom
    val safeFocalX = focalViewportX.coerceAtLeast(0f)
    val safeScroll = currentScrollPx.coerceAtLeast(0f)
    return ((safeScroll + safeFocalX) * ratio - safeFocalX)
      .roundToInt()
      .coerceAtLeast(0)
  }

  /**
   * Computes a zoom scale so the active timeline duration ([totalDurationMs]) fits cleanly
   * inside [viewportWidthDp] without horizontal overflow, clamped to valid zoom bounds.
   */
  fun calculateFitZoomScale(
    viewportWidthDp: Float,
    totalDurationMs: Long,
    baseDpPerSecond: Float = 56f,
    paddingFraction: Float = 0.94f,
  ): Float {
    if (viewportWidthDp <= 0f || totalDurationMs <= 0L || baseDpPerSecond <= 0f) return 1.0f
    val durationSec = (totalDurationMs / 1000f).coerceAtLeast(1f)
    val targetDpPerSecond = (viewportWidthDp * paddingFraction.coerceIn(0.5f, 1f)) / durationSec
    return (targetDpPerSecond / baseDpPerSecond).coerceIn(
      TimelineViewportErgonomics.MIN_ZOOM,
      TimelineViewportErgonomics.MAX_ZOOM,
    )
  }

  data class ViewerPanSnapResult(
    val panNormalizedX: Float,
    val panNormalizedY: Float,
    val snappedToCenterX: Boolean,
    val snappedToCenterY: Boolean,
  )

  fun clampViewerZoom(currentScale: Float, factor: Float): Float {
    val safeCurrent =
      if (currentScale.isFinite() && currentScale > 0f) currentScale else ViewerViewportState.MIN_ZOOM
    val safeFactor = if (factor.isFinite() && factor > 0f) factor else 1.0f
    return (safeCurrent * safeFactor).coerceIn(
      ViewerViewportState.MIN_ZOOM,
      ViewerViewportState.MAX_ZOOM,
    )
  }

  fun applyViewerCenterSnap(
    rawPanNormalizedX: Float,
    rawPanNormalizedY: Float,
    zoomScale: Float,
    magneticCenterSnap: Boolean,
    snapThreshold: Float = ViewerViewportState.CENTER_SNAP_THRESHOLD,
  ): ViewerPanSnapResult {
    val safeZoom =
      if (zoomScale.isFinite()) {
        zoomScale.coerceIn(ViewerViewportState.MIN_ZOOM, ViewerViewportState.MAX_ZOOM)
      } else {
        ViewerViewportState.MIN_ZOOM
      }
    val maxPan = ((safeZoom - 1f) * 0.5f + 0.25f).coerceIn(0.25f, 1.75f)
    val clampedX =
      if (rawPanNormalizedX.isFinite()) rawPanNormalizedX.coerceIn(-maxPan, maxPan) else 0f
    val clampedY =
      if (rawPanNormalizedY.isFinite()) rawPanNormalizedY.coerceIn(-maxPan, maxPan) else 0f

    val safeThreshold = snapThreshold.coerceAtLeast(0f)
    val snapX = magneticCenterSnap && abs(clampedX) <= safeThreshold
    val snapY = magneticCenterSnap && abs(clampedY) <= safeThreshold
    return ViewerPanSnapResult(
      panNormalizedX = if (snapX) 0f else clampedX,
      panNormalizedY = if (snapY) 0f else clampedY,
      snappedToCenterX = snapX,
      snappedToCenterY = snapY,
    )
  }
}
