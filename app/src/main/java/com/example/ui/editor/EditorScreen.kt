package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.ergonomics.KeyboardShortcutMapper
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.playback.PreviewPlayerState
import com.example.core.model.ClipKind
import com.example.ui.theme.ObsidianMatte
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
  uiState: TimelineSkeletonUiState,
  previewState: PreviewPlayerState,
  viewModel: TimelineSkeletonViewModel,
  onOpenMediaPicker: () -> Unit,
  modifier: Modifier = Modifier,
  onNavigateBack: (() -> Unit)? = null,
) {
  val context = LocalContext.current
  val focusManager = LocalFocusManager.current
  val editorFocusRequester = remember { FocusRequester() }
  val textInputFocusTracker = remember { TextInputFocusTracker() }
  val markerDefaultPrefix = stringResource(R.string.label_marker_default)
  val sharedEditorState by viewModel.editorState.collectAsStateWithLifecycle()

  LaunchedEffect(Unit) {
    runCatching { editorFocusRequester.requestFocus() }
  }

  LaunchedEffect(sharedEditorState.stateRevision) {
    viewModel.ensureEditorSyncedWithRenderPlan()
  }

  val visibleTrackIds =
    uiState.timeline.tracks.filter { it.isVisible }.mapTo(mutableSetOf()) { it.trackId }
  val overlayTrackIds =
    uiState.timeline.tracks.filter { it.isOverlay && it.isVisible }.mapTo(mutableSetOf()) { it.trackId }
  val activeAtPlayhead = uiState.timeline.activeClipsAt(uiState.timeline.playheadMs)
  val activeOverlayClips =
    activeAtPlayhead.filter {
      it.kind == ClipKind.VIDEO &&
        (it.trackId in overlayTrackIds || (it.videoConfig?.isOverlayContent == true && it.trackId in visibleTrackIds))
    }
  val activeVideoClip =
    uiState.selectedClip?.takeIf {
      it.kind == ClipKind.VIDEO &&
        it.trackId in visibleTrackIds &&
        it.trackId !in overlayTrackIds &&
        it.videoConfig?.isOverlayContent != true
    } ?: activeAtPlayhead.firstOrNull {
      it.kind == ClipKind.VIDEO &&
        it.trackId in visibleTrackIds &&
        it.trackId !in overlayTrackIds &&
        it.videoConfig?.isOverlayContent != true
    }
  val activeSubtitleClip =
    activeAtPlayhead.firstOrNull { it.kind == ClipKind.SUBTITLE && it.trackId in visibleTrackIds }
  val activeSubtitleText = activeSubtitleClip?.subtitleConfig?.text
  val activeAdjustmentClip =
    run {
      val trackOrderById = uiState.timeline.tracks.associate { it.trackId to it.order }
      val covering =
        activeAtPlayhead
          .filter {
            it.kind == ClipKind.ADJUSTMENT &&
              it.trackId in visibleTrackIds &&
              it.adjustmentConfig?.let { cfg ->
                !TimelineRenderPlanner.isNeutralAdjustment(cfg, uiState.savedLutPresets)
              } == true
          }
          .sortedWith(
            compareBy(
              { trackOrderById[it.trackId] ?: Int.MAX_VALUE },
              { it.timelineStartMs },
              { it.clipId },
            ),
          )
      if (covering.isNotEmpty()) {
        val mergedCfg =
          TimelineRenderPlanner.mergeAdjustmentConfigs(
            covering.mapNotNull { it.adjustmentConfig },
            uiState.savedLutPresets,
          )
        covering.first().copy(adjustmentConfig = mergedCfg)
      } else {
        uiState.selectedClip?.takeIf { it.kind == ClipKind.ADJUSTMENT && it.trackId in visibleTrackIds }
      }
    }
  val keyframeableClip =
    uiState.selectedClip?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.AUDIO }
  val hasActiveSubPanel =
    uiState.selectedClip != null &&
      uiState.activeSubPanel != EditorToolSubPanel.NONE &&
      (uiState.activeSubPanel != EditorToolSubPanel.KEYFRAMES || keyframeableClip != null)

  CompositionLocalProvider(LocalTextInputFocusTracker provides textInputFocusTracker) {
  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(ObsidianMatte)
        .focusRequester(editorFocusRequester)
        .focusable()
        .onPreviewKeyEvent { keyEvent ->
          if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
          if (textInputFocusTracker.isAnyTextFieldFocused) {
            if (keyEvent.key == Key.Escape) {
              focusManager.clearFocus()
              runCatching { editorFocusRequester.requestFocus() }
              return@onPreviewKeyEvent true
            }
            return@onPreviewKeyEvent false
          }
          val action =
            KeyboardShortcutMapper.mapKey(
              key = keyEvent.key,
              isCtrlPressed = keyEvent.isCtrlPressed,
              isShiftPressed = keyEvent.isShiftPressed,
            )
          if (action != null) {
            viewModel.handleShortcutAction(action)
            true
          } else {
            false
          }
        },
  ) {
    val rootMaxWidth = maxWidth
    val rootMaxHeight = maxHeight
    val isLandscapeLayout = rootMaxWidth > rootMaxHeight && rootMaxWidth >= 440.dp
    val isWideThreePane = isLandscapeLayout && rootMaxWidth >= 960.dp && rootMaxHeight >= 400.dp
    val isUltraWideDesktop = isLandscapeLayout && rootMaxWidth >= 1200.dp

    Column(modifier = Modifier.fillMaxSize()) {
      StudioHeaderBar(
        projectName = uiState.projectName,
        playheadMs = uiState.timeline.playheadMs,
        totalDurationMs = uiState.timeline.totalDurationMs,
        inputMode = uiState.ergonomics.inputMode,
        renderSettings = uiState.renderSettings,
        canUndo = uiState.canUndo,
        canRedo = uiState.canRedo,
        onUndo = viewModel::undo,
        onRedo = viewModel::redo,
        onSetPreviewQuality = viewModel::setPreviewQuality,
        onToggleProxies = viewModel::toggleUseProxiesForPreview,
        onOpenShortcuts = { viewModel.setShortcutsDialogOpen(true) },
        compactSingleRow = isLandscapeLayout,
        hardwareTier = uiState.hardwareProfile.effectiveTier,
        onNavigateBack = onNavigateBack,
      )

      val density = LocalDensity.current
      val viewConfig = LocalViewConfiguration.current
      var isToolsExpanded by remember { mutableStateOf(uiState.selectedClipId != null) }
      var isToolsMenuOpen by remember { mutableStateOf(false) }
      var bubbleDragOffsetPx by remember { mutableStateOf(Offset.Zero) }
      var bubbleBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
      var listBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
      var bodyCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

      LaunchedEffect(uiState.selectedClipId) {
        isToolsExpanded = uiState.selectedClipId != null
      }
      LaunchedEffect(previewState.isPlaying) {
        if (previewState.isPlaying) {
          isToolsExpanded = false
        }
      }

      val latestIsExpanded by rememberUpdatedState(isToolsExpanded)
      val latestIsMenuOpen by rememberUpdatedState(isToolsMenuOpen)
      val latestBubbleBounds by rememberUpdatedState(bubbleBoundsInRoot)
      val latestListBounds by rememberUpdatedState(listBoundsInRoot)
      val latestSelectedClipId by rememberUpdatedState(uiState.selectedClipId)

      BoxWithConstraints(
        modifier =
          Modifier
            .weight(1f)
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
              if (coords.isAttached) {
                bodyCoords = coords
              }
            }
            .pointerInput(Unit) {
              awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!latestIsExpanded || latestIsMenuOpen) return@awaitEachGesture
                val coords = bodyCoords
                val downRootPos =
                  if (coords != null && coords.isAttached) {
                    coords.localToRoot(down.position)
                  } else {
                    down.position
                  }
                val insideBubble = latestBubbleBounds != Rect.Zero && latestBubbleBounds.contains(downRootPos)
                val insideList = latestListBounds != Rect.Zero && latestListBounds.contains(downRootPos)
                if (insideBubble || insideList) return@awaitEachGesture
                val clipIdAtDown = latestSelectedClipId
                var movedBeyondSlop = false
                while (true) {
                  val event = awaitPointerEvent(PointerEventPass.Initial)
                  if (event.changes.count { it.pressed } > 1) {
                    movedBeyondSlop = true
                    break
                  }
                  val change = event.changes.firstOrNull { it.id == down.id } ?: break
                  if ((change.position - down.position).getDistance() > viewConfig.touchSlop) {
                    movedBeyondSlop = true
                  }
                  if (!change.pressed) break
                }
                if (!movedBeyondSlop && !latestIsMenuOpen && latestIsExpanded) {
                  val clipIdAtUp = latestSelectedClipId
                  if (clipIdAtUp == null || clipIdAtUp == clipIdAtDown) {
                    isToolsExpanded = false
                  }
                }
              }
            },
      ) {
        val bodyWidthDp = maxWidth
        val bodyHeightDp = maxHeight
        val bodyWidthPx = with(density) { bodyWidthDp.toPx() }
        val bodyHeightPx = with(density) { bodyHeightDp.toPx() }
        val bubbleSizeDp = 52.dp
        val bubbleSizePx = with(density) { bubbleSizeDp.toPx() }
        val edgeMarginPx = with(density) { 8.dp.toPx() }
        val defaultBubbleOriginPx =
          if (isLandscapeLayout) {
            val defaultY =
              if (hasActiveSubPanel) {
                (bodyHeightPx * 0.50f).coerceIn(
                  edgeMarginPx,
                  (bodyHeightPx - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx),
                )
              } else {
                edgeMarginPx
              }
            Offset(
              x = (bodyWidthPx - bubbleSizePx - with(density) { 10.dp.toPx() }).coerceAtLeast(edgeMarginPx),
              y = defaultY,
            )
          } else {
            val portraitTopPx = with(density) { 46.dp.toPx() }
            Offset(
              x = (bodyWidthPx - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx),
              y =
                portraitTopPx.coerceIn(
                  edgeMarginPx,
                  (bodyHeightPx - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx),
                ),
            )
          }

        fun clampBubblePosPx(candidate: Offset): Offset {
          val minX = edgeMarginPx
          val maxX = (bodyWidthPx - bubbleSizePx - edgeMarginPx).coerceAtLeast(minX)
          val minY = edgeMarginPx
          val maxY = (bodyHeightPx - bubbleSizePx - edgeMarginPx).coerceAtLeast(minY)
          return Offset(
            x = candidate.x.coerceIn(minX, maxX),
            y = candidate.y.coerceIn(minY, maxY),
          )
        }

        val currentBubblePosPx = clampBubblePosPx(defaultBubbleOriginPx + bubbleDragOffsetPx)

        LaunchedEffect(bodyWidthPx, bodyHeightPx, defaultBubbleOriginPx) {
          if (bubbleDragOffsetPx != Offset.Zero) {
            bubbleDragOffsetPx = clampBubblePosPx(defaultBubbleOriginPx + bubbleDragOffsetPx) - defaultBubbleOriginPx
          }
        }

        if (isLandscapeLayout) {
            val bodyHeight = maxHeight
            val timelineOuterPadding = 6.dp
            val upperRowWeight = 0.50f
            val timelineWeight = 0.50f

            Column(
              modifier = Modifier.fillMaxSize().testTag("editor_landscape_layout"),
            ) {
              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .weight(upperRowWeight)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                if (isWideThreePane && hasActiveSubPanel) {
                  Media3PreviewPlayerCard(
                    previewController = viewModel.previewController,
                    previewState = previewState,
                    deviceProfile = uiState.deviceProfile,
                    activeVideoClip = activeVideoClip,
                    activeAdjustmentClip = activeAdjustmentClip,
                    activeSubtitleText = activeSubtitleText,
                    activeSubtitleClip = activeSubtitleClip,
                    playheadMs = uiState.timeline.playheadMs,
                    onRetryPreview = viewModel::retryPreviewPlayback,
                    onDismissError = viewModel::dismissPreviewError,
                    onOpenMediaPicker = onOpenMediaPicker,
                    viewerViewport = uiState.viewerViewport,
                    onToggleViewerZoomPan = viewModel::toggleViewerZoomPanMode,
                    onToggleViewerRuleOfThirds = viewModel::toggleViewerRuleOfThirds,
                    onToggleViewerSafeMargins = viewModel::toggleViewerSafeMargins,
                    onToggleViewerCenterSnap = viewModel::toggleViewerMagneticCenterSnap,
                    onViewerTransformChange = viewModel::setViewerTransform,
                    onResetViewerViewport = viewModel::resetViewerViewport,
                    customLutPresets = uiState.savedLutPresets,
                    abBypassHeld = uiState.viewerAbBypassHeld,
                    abSplitEnabled = uiState.viewerAbSplitEnabled,
                    abSplitFraction = uiState.viewerAbSplitFraction,
                    histogramEnabled = uiState.viewerHistogramEnabled,
                    onAbBypassHeldChange = viewModel::setViewerAbBypassHeld,
                    onToggleAbSplit = viewModel::toggleViewerAbSplit,
                    onAbSplitFractionChange = viewModel::setViewerAbSplitFraction,
                    onToggleHistogram = viewModel::toggleViewerHistogram,
                    overlayClips = activeOverlayClips,
                    selectedOverlayClipId = uiState.selectedClipId,
                    projectRootDir = viewModel.projectRootDir,
                    assets = uiState.assets,
                    onSelectOverlayClip = viewModel::selectClip,
                    onBeginOverlayTransform = viewModel::beginClipEditTransaction,
                    onUpdateOverlayTransform = viewModel::commitViewerOverlayTransform,
                    onEndOverlayTransform = viewModel::endClipEditTransaction,
                    onSelectSubtitleClip = viewModel::selectClip,
                    onBeginSubtitleTransform = viewModel::beginClipEditTransaction,
                    onUpdateSubtitleTransform = viewModel::commitViewerSubtitleTransform,
                    onEndSubtitleTransform = viewModel::endClipEditTransaction,
                    fillAvailableHeight = true,
                    compactDiagnostics = true,
                    outerHorizontalPadding = 2.dp,
                    outerVerticalPadding = 0.dp,
                    modifier = Modifier.weight(if (isUltraWideDesktop) 0.46f else 0.42f),
                  )

                  ActivePreviewSummaryCard(
                    uiState = uiState,
                    previewState = previewState,
                    onBeginScrub = viewModel::beginTimelineScrub,
                    onPlayheadScrub = viewModel::scrubPlayheadWithSnap,
                    onEndScrub = viewModel::endTimelineScrub,
                    onSeekToStart = viewModel::seekToStart,
                    onStepBackFrame = viewModel::stepFrameBackward,
                    onTogglePlayPause = viewModel::togglePlayPausePreview,
                    onStepForwardFrame = viewModel::stepFrameForward,
                    onToggleLoop = viewModel::togglePreviewLoop,
                    onToggleSnap = viewModel::toggleSnapEnabled,
                    onOpenCacheProxyTools = { viewModel.openSheet(EditorToolSheet.CACHE_PROXY) },
                    compact = true,
                    fillAvailableHeight = true,
                    outerHorizontalPadding = 2.dp,
                    outerVerticalPadding = 0.dp,
                    modifier = Modifier.weight(if (isUltraWideDesktop) 0.22f else 0.25f),
                  )

                  ActiveEditorSubPanel(
                    uiState = uiState,
                    viewModel = viewModel,
                    fillAvailableHeight = true,
                    maxContentHeight = bodyHeight,
                    outerHorizontalPadding = 2.dp,
                    outerVerticalPadding = 0.dp,
                    modifier = Modifier.weight(if (isUltraWideDesktop) 0.32f else 0.33f),
                  )
                } else {
                  Column(
                    modifier =
                      Modifier
                        .weight(if (hasActiveSubPanel) 0.58f else 0.66f)
                        .fillMaxHeight(),
                  ) {
                    Media3PreviewPlayerCard(
                      previewController = viewModel.previewController,
                      previewState = previewState,
                      deviceProfile = uiState.deviceProfile,
                      activeVideoClip = activeVideoClip,
                      activeAdjustmentClip = activeAdjustmentClip,
                      activeSubtitleText = activeSubtitleText,
                      activeSubtitleClip = activeSubtitleClip,
                      playheadMs = uiState.timeline.playheadMs,
                      onRetryPreview = viewModel::retryPreviewPlayback,
                      onDismissError = viewModel::dismissPreviewError,
                      onOpenMediaPicker = onOpenMediaPicker,
                      viewerViewport = uiState.viewerViewport,
                      onToggleViewerZoomPan = viewModel::toggleViewerZoomPanMode,
                      onToggleViewerRuleOfThirds = viewModel::toggleViewerRuleOfThirds,
                      onToggleViewerSafeMargins = viewModel::toggleViewerSafeMargins,
                      onToggleViewerCenterSnap = viewModel::toggleViewerMagneticCenterSnap,
                      onViewerTransformChange = viewModel::setViewerTransform,
                      onResetViewerViewport = viewModel::resetViewerViewport,
                      customLutPresets = uiState.savedLutPresets,
                      abBypassHeld = uiState.viewerAbBypassHeld,
                      abSplitEnabled = uiState.viewerAbSplitEnabled,
                      abSplitFraction = uiState.viewerAbSplitFraction,
                      histogramEnabled = uiState.viewerHistogramEnabled,
                      onAbBypassHeldChange = viewModel::setViewerAbBypassHeld,
                      onToggleAbSplit = viewModel::toggleViewerAbSplit,
                      onAbSplitFractionChange = viewModel::setViewerAbSplitFraction,
                      onToggleHistogram = viewModel::toggleViewerHistogram,
                      overlayClips = activeOverlayClips,
                      selectedOverlayClipId = uiState.selectedClipId,
                      projectRootDir = viewModel.projectRootDir,
                      assets = uiState.assets,
                      onSelectOverlayClip = viewModel::selectClip,
                      onBeginOverlayTransform = viewModel::beginClipEditTransaction,
                      onUpdateOverlayTransform = viewModel::commitViewerOverlayTransform,
                      onEndOverlayTransform = viewModel::endClipEditTransaction,
                      onSelectSubtitleClip = viewModel::selectClip,
                      onBeginSubtitleTransform = viewModel::beginClipEditTransaction,
                      onUpdateSubtitleTransform = viewModel::commitViewerSubtitleTransform,
                      onEndSubtitleTransform = viewModel::endClipEditTransaction,
                      fillAvailableHeight = true,
                      compactDiagnostics = true,
                      outerHorizontalPadding = 2.dp,
                      outerVerticalPadding = 0.dp,
                      modifier = Modifier.weight(1f),
                    )

                    if (hasActiveSubPanel) {
                      CompactLandscapeTransportStrip(
                        uiState = uiState,
                        previewState = previewState,
                        onBeginScrub = viewModel::beginTimelineScrub,
                        onPlayheadScrub = viewModel::scrubPlayheadWithSnap,
                        onEndScrub = viewModel::endTimelineScrub,
                        onSeekToStart = viewModel::seekToStart,
                        onStepBackFrame = viewModel::stepFrameBackward,
                        onTogglePlayPause = viewModel::togglePlayPausePreview,
                        onStepForwardFrame = viewModel::stepFrameForward,
                        onToggleLoop = viewModel::togglePreviewLoop,
                        onToggleSnap = viewModel::toggleSnapEnabled,
                        outerHorizontalPadding = 2.dp,
                      )
                    }
                  }

                  if (hasActiveSubPanel) {
                    ActiveEditorSubPanel(
                      uiState = uiState,
                      viewModel = viewModel,
                      fillAvailableHeight = true,
                      maxContentHeight = bodyHeight,
                      outerHorizontalPadding = 2.dp,
                      outerVerticalPadding = 0.dp,
                      modifier = Modifier.weight(0.42f),
                    )
                  } else {
                    ActivePreviewSummaryCard(
                      uiState = uiState,
                      previewState = previewState,
                      onBeginScrub = viewModel::beginTimelineScrub,
                      onPlayheadScrub = viewModel::scrubPlayheadWithSnap,
                      onEndScrub = viewModel::endTimelineScrub,
                      onSeekToStart = viewModel::seekToStart,
                      onStepBackFrame = viewModel::stepFrameBackward,
                      onTogglePlayPause = viewModel::togglePlayPausePreview,
                      onStepForwardFrame = viewModel::stepFrameForward,
                      onToggleLoop = viewModel::togglePreviewLoop,
                      onToggleSnap = viewModel::toggleSnapEnabled,
                      onOpenCacheProxyTools = { viewModel.openSheet(EditorToolSheet.CACHE_PROXY) },
                      compact = true,
                      fillAvailableHeight = true,
                      outerHorizontalPadding = 2.dp,
                      outerVerticalPadding = 0.dp,
                      modifier = Modifier.weight(0.34f),
                    )
                  }
                }
              }

              MultitrackTimelineDeck(
                uiState = uiState,
                onSelectClip = viewModel::selectClip,
                onSelectMarker = viewModel::seekPlayhead,
                onBeginScrub = viewModel::beginTimelineScrub,
                onScrubPlayhead = viewModel::scrubPlayheadWithSnap,
                onEndScrub = viewModel::endTimelineScrub,
                onToggleTrackMute = viewModel::toggleTrackMute,
                onToggleTrackSolo = viewModel::toggleTrackSolo,
                onToggleTrackLocked = viewModel::toggleTrackLocked,
                onToggleTrackVisible = viewModel::toggleTrackVisible,
                onBeginClipTrim = viewModel::beginClipEditTransaction,
                onTrimClipEdge = { clipId, isStartEdge, targetMs ->
                  viewModel.trimSelectedClipEdge(
                    clipId = clipId,
                    isStartEdge = isStartEdge,
                    rawTargetMs = targetMs,
                    fromDrag = true,
                  )
                },
                onEndClipTrim = viewModel::endClipEditTransaction,
                onBeginClipMove = viewModel::beginClipEditTransaction,
                onMoveClip = { clipId, targetStartMs, targetTrackId ->
                  viewModel.moveClip(
                    clipId = clipId,
                    rawTargetStartMs = targetStartMs,
                    targetTrackId = targetTrackId,
                    fromDrag = true,
                  )
                },
                onEndClipMove = viewModel::endClipEditTransaction,
                onBeginTrackReorder = viewModel::beginTrackReorder,
                onMoveTrack = { trackId, toOrderIndex ->
                  viewModel.moveTrack(
                    trackId = trackId,
                    toOrderIndex = toOrderIndex,
                    fromDrag = true,
                  )
                },
                onEndTrackReorder = viewModel::endTrackReorder,
                canRemoveTrack = viewModel::canRemoveTrack,
                onRemoveTrack = viewModel::removeTrack,
                onDuplicateTrack = viewModel::duplicateTrack,
                customLutPresets = uiState.savedLutPresets,
                isPlaybackActive = previewState.isPlaying,
                onPointerInputDetected = viewModel::updateInputMode,
                onHoverTimelineMsChanged = viewModel::updateHoverTimelineMs,
                onZoomBy = viewModel::zoomTimelineBy,
                onSetZoom = viewModel::setTimelineZoom,
                onZoomTrackHeightBy = viewModel::zoomTimelineTrackHeightBy,
                onSetTrackHeightScale = viewModel::setTimelineTrackHeightScale,
                onResetZoomAndHeight = viewModel::resetTimelineZoomAndHeight,
                onFitZoom = { widthDp -> viewModel.fitTimelineZoom(widthDp) },
                onEraserTapClip = viewModel::eraserTapClip,
                loadClipThumbnail = viewModel::loadClipThumbnail,
                loadClipWaveform = viewModel::loadClipWaveform,
                onSelectTransitionCut = viewModel::openTransitionCutEditor,
                onAddToTrack = viewModel::openInsertForTrack,
                onAddNewTrack = { type, isOverlay -> viewModel.addTrack(type, isOverlay) },
                outerHorizontalPadding = timelineOuterPadding,
                onEditSubtitleClip = viewModel::openSubtitleEditorForClip,
                onSelectMarkerById = { markerId -> viewModel.selectMarker(markerId, seekToMarker = true) },
                onBeginMarkerMove = viewModel::beginClipEditTransaction,
                onMoveMarker = { markerId, positionMs ->
                  viewModel.moveMarker(markerId = markerId, rawPositionMs = positionMs, fromDrag = true)
                },
                onEndMarkerMove = viewModel::endClipEditTransaction,
                onNudgeSelectedMarker = viewModel::nudgeSelectedMarker,
                onUpdateSelectedMarker = { label, color ->
                  viewModel.updateSelectedMarker(label = label, color = color)
                },
                onSnapSelectedMarkerToPlayhead = viewModel::snapSelectedMarkerToPlayhead,
                onDeleteSelectedMarker = viewModel::deleteSelectedMarker,
                onClearMarkerSelection = { viewModel.selectMarker(null, seekToMarker = false) },
                onNudgeClipMove = viewModel::moveSelectedClipBy,
                onNudgeClipEnd = viewModel::nudgeSelectedClipEnd,
                onQuickSpeedChange = { speed -> viewModel.updateSelectedClipSpeed(speed, fromSliderDrag = false) },
                onQuickLutStrengthChange = { strength, fromDrag ->
                  viewModel.updateSelectedClipLutStrength(strength, fromSliderDrag = fromDrag)
                },
                onQuickOpacityChange = { opacity, fromDrag ->
                  if (uiState.selectedClip?.kind == com.example.core.model.ClipKind.ADJUSTMENT) {
                    viewModel.updateSelectedAdjustmentOpacity(opacity, fromSliderDrag = fromDrag)
                  } else {
                    viewModel.updateSelectedClipTransformParams(opacity = opacity, fromSliderDrag = fromDrag)
                  }
                },
                onQuickCenterOverlay = {
                  viewModel.updateSelectedClipTransformParams(offsetX = 0f, offsetY = 0f, fromSliderDrag = false)
                },
                onQuickAudioVolumeChange = { volume ->
                  viewModel.updateSelectedClipVolumeQuick(volume, fromSliderDrag = false)
                },
                onQuickAudioFadeChange = { fadeIn, fadeOut ->
                  viewModel.updateSelectedClipAudioParams(fadeInMs = fadeIn, fadeOutMs = fadeOut, fromSliderDrag = false)
                },
                onToggleClipMute = viewModel::toggleSelectedClipMuted,
                onEditSubtitleInline = { text -> viewModel.updateSelectedSubtitleInline(text = text) },
                onOpenFullInspector = {
                  val clip = uiState.selectedClip
                  if (clip != null) {
                    if (clip.kind == com.example.core.model.ClipKind.SUBTITLE) {
                      viewModel.openSubtitleEditorForClip(clip.clipId)
                    } else {
                      viewModel.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS)
                    }
                  }
                },
                onRevertSingleAiAdjustment = viewModel::revertSingleAiAdjustment,
                isClipAudioAvailable = { clip -> viewModel.isClipAudioAvailable(clip, uiState.assets) },
                modifier = Modifier.weight(timelineWeight),
              )
            }
        } else {
        Column(
          modifier = Modifier.fillMaxSize().testTag("editor_portrait_layout"),
        ) {
          val timelineOuterPadding = if (rootMaxWidth < 600.dp) 4.dp else 10.dp
          val portraitViewerWeight = if (rootMaxHeight < 520.dp) 0.44f else 0.50f
          val portraitLowerWeight = 1f - portraitViewerWeight

          Box(
            modifier =
              Modifier
                .fillMaxWidth()
                .weight(portraitViewerWeight),
            contentAlignment = Alignment.Center,
          ) {
            Media3PreviewPlayerCard(
              previewController = viewModel.previewController,
              previewState = previewState,
              deviceProfile = uiState.deviceProfile,
              activeVideoClip = activeVideoClip,
              activeAdjustmentClip = activeAdjustmentClip,
              activeSubtitleText = activeSubtitleText,
              activeSubtitleClip = activeSubtitleClip,
              playheadMs = uiState.timeline.playheadMs,
              onRetryPreview = viewModel::retryPreviewPlayback,
              onDismissError = viewModel::dismissPreviewError,
              onOpenMediaPicker = onOpenMediaPicker,
              viewerViewport = uiState.viewerViewport,
              onToggleViewerZoomPan = viewModel::toggleViewerZoomPanMode,
              onToggleViewerRuleOfThirds = viewModel::toggleViewerRuleOfThirds,
              onToggleViewerSafeMargins = viewModel::toggleViewerSafeMargins,
              onToggleViewerCenterSnap = viewModel::toggleViewerMagneticCenterSnap,
              onViewerTransformChange = viewModel::setViewerTransform,
              onResetViewerViewport = viewModel::resetViewerViewport,
              customLutPresets = uiState.savedLutPresets,
              abBypassHeld = uiState.viewerAbBypassHeld,
              abSplitEnabled = uiState.viewerAbSplitEnabled,
              abSplitFraction = uiState.viewerAbSplitFraction,
              histogramEnabled = uiState.viewerHistogramEnabled,
              onAbBypassHeldChange = viewModel::setViewerAbBypassHeld,
              onToggleAbSplit = viewModel::toggleViewerAbSplit,
              onAbSplitFractionChange = viewModel::setViewerAbSplitFraction,
              onToggleHistogram = viewModel::toggleViewerHistogram,
              overlayClips = activeOverlayClips,
              selectedOverlayClipId = uiState.selectedClipId,
              projectRootDir = viewModel.projectRootDir,
              assets = uiState.assets,
              onSelectOverlayClip = viewModel::selectClip,
              onBeginOverlayTransform = viewModel::beginClipEditTransaction,
              onUpdateOverlayTransform = viewModel::commitViewerOverlayTransform,
              onEndOverlayTransform = viewModel::endClipEditTransaction,
              onSelectSubtitleClip = viewModel::selectClip,
              onBeginSubtitleTransform = viewModel::beginClipEditTransaction,
              onUpdateSubtitleTransform = viewModel::commitViewerSubtitleTransform,
              onEndSubtitleTransform = viewModel::endClipEditTransaction,
              fillAvailableHeight = true,
              compactDiagnostics = hasActiveSubPanel,
              outerHorizontalPadding = if (rootMaxWidth >= 520.dp) 20.dp else 8.dp,
              outerVerticalPadding = 2.dp,
              modifier = Modifier.fillMaxSize(),
            )
          }

          ActivePreviewSummaryCard(
            uiState = uiState,
            previewState = previewState,
            onBeginScrub = viewModel::beginTimelineScrub,
            onPlayheadScrub = viewModel::scrubPlayheadWithSnap,
            onEndScrub = viewModel::endTimelineScrub,
            onSeekToStart = viewModel::seekToStart,
            onStepBackFrame = viewModel::stepFrameBackward,
            onTogglePlayPause = viewModel::togglePlayPausePreview,
            onStepForwardFrame = viewModel::stepFrameForward,
            onToggleLoop = viewModel::togglePreviewLoop,
            onToggleSnap = viewModel::toggleSnapEnabled,
            onOpenCacheProxyTools = { viewModel.openSheet(EditorToolSheet.CACHE_PROXY) },
            compact = true,
            outerHorizontalPadding = if (rootMaxWidth >= 520.dp) 20.dp else 8.dp,
          )

          BoxWithConstraints(modifier = Modifier.weight(portraitLowerWeight).fillMaxWidth()) {
            val lowerHeight = maxHeight
            Column(modifier = Modifier.fillMaxSize()) {
              MultitrackTimelineDeck(
                uiState = uiState,
                onSelectClip = viewModel::selectClip,
                onSelectMarker = viewModel::seekPlayhead,
                onBeginScrub = viewModel::beginTimelineScrub,
                onScrubPlayhead = viewModel::scrubPlayheadWithSnap,
                onEndScrub = viewModel::endTimelineScrub,
                onToggleTrackMute = viewModel::toggleTrackMute,
                onToggleTrackSolo = viewModel::toggleTrackSolo,
                onToggleTrackLocked = viewModel::toggleTrackLocked,
                onToggleTrackVisible = viewModel::toggleTrackVisible,
                onBeginClipTrim = viewModel::beginClipEditTransaction,
                onTrimClipEdge = { clipId, isStartEdge, targetMs ->
                  viewModel.trimSelectedClipEdge(
                    clipId = clipId,
                    isStartEdge = isStartEdge,
                    rawTargetMs = targetMs,
                    fromDrag = true,
                  )
                },
                onEndClipTrim = viewModel::endClipEditTransaction,
                onBeginClipMove = viewModel::beginClipEditTransaction,
                onMoveClip = { clipId, targetStartMs, targetTrackId ->
                  viewModel.moveClip(
                    clipId = clipId,
                    rawTargetStartMs = targetStartMs,
                    targetTrackId = targetTrackId,
                    fromDrag = true,
                  )
                },
                onEndClipMove = viewModel::endClipEditTransaction,
                onBeginTrackReorder = viewModel::beginTrackReorder,
                onMoveTrack = { trackId, toOrderIndex ->
                  viewModel.moveTrack(
                    trackId = trackId,
                    toOrderIndex = toOrderIndex,
                    fromDrag = true,
                  )
                },
                onEndTrackReorder = viewModel::endTrackReorder,
                canRemoveTrack = viewModel::canRemoveTrack,
                onRemoveTrack = viewModel::removeTrack,
                onDuplicateTrack = viewModel::duplicateTrack,
                customLutPresets = uiState.savedLutPresets,
                isPlaybackActive = previewState.isPlaying,
                onPointerInputDetected = viewModel::updateInputMode,
                onHoverTimelineMsChanged = viewModel::updateHoverTimelineMs,
                onZoomBy = viewModel::zoomTimelineBy,
                onSetZoom = viewModel::setTimelineZoom,
                onZoomTrackHeightBy = viewModel::zoomTimelineTrackHeightBy,
                onSetTrackHeightScale = viewModel::setTimelineTrackHeightScale,
                onResetZoomAndHeight = viewModel::resetTimelineZoomAndHeight,
                onFitZoom = { widthDp -> viewModel.fitTimelineZoom(widthDp) },
                onEraserTapClip = viewModel::eraserTapClip,
                loadClipThumbnail = viewModel::loadClipThumbnail,
                loadClipWaveform = viewModel::loadClipWaveform,
                onSelectTransitionCut = viewModel::openTransitionCutEditor,
                onAddToTrack = viewModel::openInsertForTrack,
                onAddNewTrack = { type, isOverlay -> viewModel.addTrack(type, isOverlay) },
                outerHorizontalPadding = timelineOuterPadding,
                onEditSubtitleClip = viewModel::openSubtitleEditorForClip,
                onSelectMarkerById = { markerId -> viewModel.selectMarker(markerId, seekToMarker = true) },
                onBeginMarkerMove = viewModel::beginClipEditTransaction,
                onMoveMarker = { markerId, positionMs ->
                  viewModel.moveMarker(markerId = markerId, rawPositionMs = positionMs, fromDrag = true)
                },
                onEndMarkerMove = viewModel::endClipEditTransaction,
                onNudgeSelectedMarker = viewModel::nudgeSelectedMarker,
                onUpdateSelectedMarker = { label, color ->
                  viewModel.updateSelectedMarker(label = label, color = color)
                },
                onSnapSelectedMarkerToPlayhead = viewModel::snapSelectedMarkerToPlayhead,
                onDeleteSelectedMarker = viewModel::deleteSelectedMarker,
                onClearMarkerSelection = { viewModel.selectMarker(null, seekToMarker = false) },
                onNudgeClipMove = viewModel::moveSelectedClipBy,
                onNudgeClipEnd = viewModel::nudgeSelectedClipEnd,
                onQuickSpeedChange = { speed -> viewModel.updateSelectedClipSpeed(speed, fromSliderDrag = false) },
                onQuickLutStrengthChange = { strength, fromDrag ->
                  viewModel.updateSelectedClipLutStrength(strength, fromSliderDrag = fromDrag)
                },
                onQuickOpacityChange = { opacity, fromDrag ->
                  if (uiState.selectedClip?.kind == com.example.core.model.ClipKind.ADJUSTMENT) {
                    viewModel.updateSelectedAdjustmentOpacity(opacity, fromSliderDrag = fromDrag)
                  } else {
                    viewModel.updateSelectedClipTransformParams(opacity = opacity, fromSliderDrag = fromDrag)
                  }
                },
                onQuickCenterOverlay = {
                  viewModel.updateSelectedClipTransformParams(offsetX = 0f, offsetY = 0f, fromSliderDrag = false)
                },
                onQuickAudioVolumeChange = { volume ->
                  viewModel.updateSelectedClipVolumeQuick(volume, fromSliderDrag = false)
                },
                onQuickAudioFadeChange = { fadeIn, fadeOut ->
                  viewModel.updateSelectedClipAudioParams(fadeInMs = fadeIn, fadeOutMs = fadeOut, fromSliderDrag = false)
                },
                onToggleClipMute = viewModel::toggleSelectedClipMuted,
                onEditSubtitleInline = { text -> viewModel.updateSelectedSubtitleInline(text = text) },
                onOpenFullInspector = {
                  val clip = uiState.selectedClip
                  if (clip != null) {
                    if (clip.kind == com.example.core.model.ClipKind.SUBTITLE) {
                      viewModel.openSubtitleEditorForClip(clip.clipId)
                    } else {
                      viewModel.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS)
                    }
                  }
                },
                onRevertSingleAiAdjustment = viewModel::revertSingleAiAdjustment,
                isClipAudioAvailable = { clip -> viewModel.isClipAudioAvailable(clip, uiState.assets) },
                modifier = Modifier.weight(if (hasActiveSubPanel) 0.54f else 1f),
              )

              if (hasActiveSubPanel) {
                ActiveEditorSubPanel(
                  uiState = uiState,
                  viewModel = viewModel,
                  fillAvailableHeight = true,
                  maxContentHeight = lowerHeight,
                  outerHorizontalPadding = timelineOuterPadding,
                  outerVerticalPadding = 4.dp,
                  modifier = Modifier.weight(0.46f),
                )
              }
            }
          }
        }
      }

      val listWidthDp = (bodyWidthDp * 0.56f).coerceIn(208.dp, 248.dp)
      val listWidthPx = with(density) { listWidthDp.toPx() }
      val listGapPx = with(density) { 6.dp.toPx() }
      val spaceBelowPx = (bodyHeightPx - (currentBubblePosPx.y + bubbleSizePx + listGapPx + edgeMarginPx)).coerceAtLeast(0f)
      val spaceAbovePx = (currentBubblePosPx.y - listGapPx - edgeMarginPx).coerceAtLeast(0f)
      val minDownwardComfortPx =
        with(density) {
          if (hasActiveSubPanel && isLandscapeLayout) 96.dp.toPx() else 168.dp.toPx()
        }
      val expandUpward = spaceBelowPx < minDownwardComfortPx && spaceAbovePx > spaceBelowPx
      val maxAllowedListPx =
        with(density) {
          when {
            !isLandscapeLayout -> (bodyHeightDp * 0.40f).coerceIn(160.dp, 310.dp).toPx()
            hasActiveSubPanel -> (bodyHeightDp * 0.44f).coerceIn(160.dp, 310.dp).toPx()
            else -> (bodyHeightDp * 0.72f).coerceIn(220.dp, 540.dp).toPx()
          }
        }
      val bottomZoomClearancePx =
        if (!expandUpward && isLandscapeLayout && hasActiveSubPanel && bubbleDragOffsetPx == Offset.Zero) {
          with(density) { 56.dp.toPx() }
        } else {
          0f
        }
      val availableVerticalPx =
        if (expandUpward) {
          spaceAbovePx
        } else if (bottomZoomClearancePx > 0f && spaceBelowPx - bottomZoomClearancePx >= with(density) { 120.dp.toPx() }) {
          spaceBelowPx - bottomZoomClearancePx
        } else {
          spaceBelowPx
        }
      val maxListHeightPx = availableVerticalPx.coerceAtMost(maxAllowedListPx).coerceAtLeast(with(density) { 84.dp.toPx() })
      val maxListHeightDp = with(density) { maxListHeightPx.toDp() }
      val alignListToStart =
        currentBubblePosPx.x < bodyWidthPx * 0.35f &&
          (bodyWidthPx - currentBubblePosPx.x - edgeMarginPx) >= listWidthPx
      val listXInBodyPx =
        if (alignListToStart) {
          currentBubblePosPx.x.coerceIn(edgeMarginPx, (bodyWidthPx - listWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
        } else {
          (currentBubblePosPx.x + bubbleSizePx - listWidthPx).coerceIn(edgeMarginPx, (bodyWidthPx - listWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
        }
      val listYInBodyPx =
        if (expandUpward) {
          (currentBubblePosPx.y - listGapPx - maxListHeightPx).coerceAtLeast(edgeMarginPx)
        } else {
          (currentBubblePosPx.y + bubbleSizePx + listGapPx).coerceIn(edgeMarginPx, (bodyHeightPx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
        }

      RightEditActionRail(
        uiState = uiState,
        onClearSelection = { viewModel.selectClip(null) },
        onSplitAtPlayhead = viewModel::splitAtPlayhead,
        onToggleTrimPanel = { viewModel.toggleSubPanel(EditorToolSubPanel.TRIM) },
        onToggleAdjustmentsPanel = { viewModel.toggleSubPanel(EditorToolSubPanel.ADJUSTMENTS) },
        onQuickColorLut = { viewModel.openInspectorOrToggleTab(InspectorTab.COLOR_LUT) },
        onToggleKeyframesPanel = { viewModel.toggleSubPanel(EditorToolSubPanel.KEYFRAMES) },
        onDuplicateClip = viewModel::duplicateSelectedClip,
        onToggleRipple = viewModel::toggleRippleEnabled,
        onCycleRippleScope = viewModel::cycleRippleScope,
        onToggleClipEnabled = viewModel::toggleSelectedClipEnabled,
        onToggleClipMuted = viewModel::toggleSelectedClipMuted,
        onUpdateSelectedClipVolume = viewModel::updateSelectedClipVolumeQuick,
        onBeginClipAudioEdit = viewModel::beginClipEditTransaction,
        onEndClipAudioEdit = viewModel::endClipEditTransaction,
        onDeleteClip = viewModel::deleteSelectedClip,
        onAddMarker = { viewModel.addMarkerAtPlayhead(markerDefaultPrefix) },
        onOpenAudioTools = { viewModel.openSheet(EditorToolSheet.AUDIO) },
        onOpenSubtitlesBatch = { viewModel.openSheet(EditorToolSheet.SUBTITLES) },
        onOpenAttributesSnapshots = { viewModel.openSheet(EditorToolSheet.ATTRIBUTES_SNAPSHOTS) },
        onQuickAddAudio = { viewModel.openInsertSheet(TimelineInsertKind.AUDIO) },
        onQuickAddOverlay = { viewModel.openInsertSheet(TimelineInsertKind.OVERLAY) },
        onQuickAddEffects = { viewModel.openInsertSheet(TimelineInsertKind.EFFECTS) },
        onQuickAddText = { viewModel.openInsertSheet(TimelineInsertKind.TEXT) },
        onOpenStudioLibraries = { viewModel.openStudioLibraries() },
        onFitAudioToVideo = viewModel::fitSelectedAudioToMainVideo,
        onSplitAudioAtPlayhead = viewModel::splitSelectedAudioAtPlayhead,
        onRepeatAudioToVideo = viewModel::repeatSelectedAudioToMainVideo,
        onSpeedFitAudioToVideo = viewModel::speedFitSelectedAudioToMainVideo,
        isExpanded = isToolsExpanded,
        onExpandedChange = { expanded -> isToolsExpanded = expanded },
        onDragDelta = { delta ->
          bubbleDragOffsetPx = clampBubblePosPx(defaultBubbleOriginPx + bubbleDragOffsetPx + delta) - defaultBubbleOriginPx
        },
        onBubbleBoundsChanged = { bounds -> bubbleBoundsInRoot = bounds },
        onListBoundsChanged = { bounds -> listBoundsInRoot = bounds },
        onOpenMenuStateChanged = { menuOpen -> isToolsMenuOpen = menuOpen },
        bubbleSize = bubbleSizeDp,
        bubbleOffsetPx = currentBubblePosPx,
        listOffsetPx = Offset(listXInBodyPx, listYInBodyPx),
        listWidth = listWidthDp,
        maxListHeight = maxListHeightDp,
        expandUpward = expandUpward,
        alignListToStart = alignListToStart,
      )
      }
    }
  }
  }

  when (uiState.activeSheet) {
    EditorToolSheet.AUDIO ->
      AudioToolsSheet(
        selectedClip = uiState.selectedClip,
        duckingConfig = uiState.timeline.duckingConfig,
        detectedSilences = uiState.detectedSilences,
        isAnalyzingSilence = uiState.isAnalyzingSilence,
        onUpdateClipAudio = viewModel::updateClipAudioMix,
        onUpdateDucking = viewModel::updateDuckingConfig,
        onAnalyzeSilences = viewModel::analyzeSilencesForClip,
        onRemoveDetectedSilences = viewModel::removeDetectedSilences,
        onDismiss = viewModel::closeSheet,
        tracks = uiState.timeline.tracksSorted(),
        onUpdateTrackVolume = viewModel::updateTrackVolume,
        onToggleTrackMute = viewModel::toggleTrackMute,
        onToggleTrackSolo = viewModel::toggleTrackSolo,
        onBeginTrackEdit = viewModel::beginClipEditTransaction,
        onEndTrackEdit = viewModel::endClipEditTransaction,
      )

    EditorToolSheet.SUBTITLES ->
      BatchSubtitlesSheet(
        subtitleClips = uiState.timeline.clips.filter { it.kind == ClipKind.SUBTITLE },
        savedStyles = uiState.savedSubtitleStyles,
        selectedClip = uiState.selectedClip,
        onApplyStyleToAll = viewModel::applySubtitleStyleToAll,
        onSaveStyleFromSelected = viewModel::saveCustomSubtitleStyleFromSelected,
        onGenerateBatchFromScript = viewModel::generateBatchSubtitles,
        onSaveBatchEdits = viewModel::saveBatchSubtitleEdits,
        onAutoGenerateSubtitles = { viewModel.autoGenerateSubtitlesForTimeline() },
        onDismiss = viewModel::closeSheet,
      )

    EditorToolSheet.ATTRIBUTES_SNAPSHOTS ->
      AttributesAndSnapshotsSheet(
        selectedClip = uiState.selectedClip,
        availableCategories = viewModel.availableAttributesForSelected(),
        clipboard = uiState.attributeClipboard,
        snapshots = uiState.snapshots,
        sequences = uiState.sequences,
        activeSequenceId = uiState.activeSequenceId,
        onCopyAttributes = viewModel::copySelectedClipAttributes,
        onPasteToCompatibleClips = viewModel::pasteAttributesToCompatibleClips,
        onCreateSnapshot = viewModel::createTimelineSnapshot,
        onRestoreSnapshot = viewModel::restoreTimelineSnapshot,
        onDuplicateSequence = viewModel::duplicateTimelineAsSequence,
        onSwitchSequence = viewModel::switchTimelineSequence,
        onDismiss = viewModel::closeSheet,
      )

    EditorToolSheet.CACHE_PROXY ->
      CacheProxyToolsSheet(
        cacheStats = uiState.cacheStorageStats,
        useProxiesForPreview = uiState.renderSettings.useProxiesForPreview,
        activeProxyCount = previewState.activeProxyCount,
        hasAssets = uiState.assets.isNotEmpty(),
        isClearingCache = uiState.isClearingCache,
        proxyProgress = uiState.proxyProgress,
        onToggleUseProxies = viewModel::toggleUseProxiesForPreview,
        onGenerateProxies = viewModel::generateProxiesForAllAssets,
        onClearTempCache = viewModel::clearTemporaryCache,
        onDismiss = viewModel::closeSheet,
      )

    EditorToolSheet.STUDIO_LIBRARY ->
      StudioLibrariesSheet(
        activeTab = uiState.activeStudioLibraryTab,
        selectedClip = uiState.selectedClip,
        canUndo = uiState.canUndo,
        statusMessage = uiState.lastStatusMessage,
        onSelectTab = viewModel::selectStudioLibraryTab,
        onApplyLookPreset = viewModel::applyCinemaLookPreset,
        onApplyCaptionTemplate = viewModel::applyCaptionTemplate,
        onInsertGraphicOverlay = { overlayId -> viewModel.insertGraphicOverlayPreset(overlayId) },
        onApplyMotionPreset = viewModel::applyMotionPreset,
        onUndo = viewModel::undo,
        onDismiss = viewModel::closeSheet,
      )

    EditorToolSheet.NONE -> Unit
  }

  uiState.selectedTransitionCut?.let { transitionCut ->
    TransitionEditorSheet(
      cut = transitionCut,
      onApplyTransition = viewModel::applyTransitionAtCut,
      onDismiss = viewModel::dismissTransitionCutEditor,
    )
  }

  if (uiState.showShortcutsDialog) {
    KeyboardShortcutsDialog(
      onDismiss = { viewModel.setShortcutsDialogOpen(false) },
    )
  }

  uiState.activeInsertRequest?.let { insertReq ->
    val targetTrack = insertReq.targetTrackId?.let { id -> uiState.timeline.tracks.find { it.trackId == id } }
    TimelineInsertSheet(
      request = insertReq,
      targetTrack = targetTrack,
      assets = uiState.assets,
      savedLutPresets = uiState.savedLutPresets,
      mediaDirectory = viewModel.resolveMediaDirectory(),
      onImportAudioUri = { uri ->
        viewModel.importAudioAndInsertAtPlayhead(
          uri = uri,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onExtractAudioFromVideoAsset = { assetId ->
        viewModel.extractAudioFromVideoAssetAtPlayhead(
          assetId = assetId,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onExtractAudioFromVideoUri = { uri ->
        viewModel.extractAudioFromVideoUriAtPlayhead(
          context = context,
          uri = uri,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onInsertRecordedVoiceover = { outFile ->
        viewModel.insertRecordedVoiceoverAtPlayhead(
          audioFile = outFile,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onImportOverlayImageUri = { uri ->
        viewModel.importOverlayImageAtPlayhead(
          uri = uri,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onInsertStickerOrLogo = { preset ->
        viewModel.insertStickerOrLogoAtPlayhead(
          stickerId = preset.id,
          title = preset.title,
          isLogo = preset.isLogo,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onImportPipVideoUri = { uri ->
        viewModel.importPipVideoAtPlayhead(
          uri = uri,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onInsertAssetAsPip = { assetId ->
        viewModel.insertAssetAsPipAtPlayhead(
          assetId = assetId,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onInsertAdjustmentEffect = { label, config, durationMs ->
        viewModel.insertAdjustmentEffectAtPlayhead(
          label = label,
          config = config,
          durationMs = durationMs,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
        )
      },
      onInsertTextSubtitle = { text, stylePreset, durationMs ->
        viewModel.insertTextSubtitleAtPlayhead(
          text = text,
          stylePreset = stylePreset,
          targetTrackId = insertReq.targetTrackId,
          anchorMs = insertReq.anchorMs,
          durationMs = durationMs,
        )
      },
      onDismiss = viewModel::dismissInsertSheet,
    )
  }
}

@Composable
private fun ActiveEditorSubPanel(
  uiState: TimelineSkeletonUiState,
  viewModel: TimelineSkeletonViewModel,
  fillAvailableHeight: Boolean,
  maxContentHeight: Dp,
  outerHorizontalPadding: Dp,
  outerVerticalPadding: Dp,
  modifier: Modifier = Modifier,
) {
  when (uiState.activeSubPanel) {
    EditorToolSubPanel.TRIM -> {
      val maxBound = uiState.selectedClip?.let { viewModel.maxSourceDurationForClip(it) } ?: 10_000L
      TrimRangeSubPanel(
        selectedClip = uiState.selectedClip,
        maxSourceDurationMs = maxBound,
        onBeginEdit = viewModel::beginClipEditTransaction,
        onTrimRangeChange = viewModel::updateSelectedClipTrimRange,
        onEndEdit = viewModel::endClipEditTransaction,
        onTrimStartToPlayhead = viewModel::trimSelectedStartToPlayhead,
        onTrimEndToPlayhead = viewModel::trimSelectedEndToPlayhead,
        onClose = viewModel::closeSubPanel,
        modifier = modifier,
        fillAvailableHeight = fillAvailableHeight,
        maxContentHeight = maxContentHeight,
        outerHorizontalPadding = outerHorizontalPadding,
        outerVerticalPadding = outerVerticalPadding,
      )
    }

    EditorToolSubPanel.ADJUSTMENTS ->
      ClipInspectorPanel(
        selectedClip = uiState.selectedClip,
        activeTab = uiState.activeInspectorTab,
        onSelectTab = viewModel::selectInspectorTab,
        onBeginEdit = viewModel::beginClipEditTransaction,
        onEndEdit = viewModel::endClipEditTransaction,
        onUpdateTransform = viewModel::updateSelectedClipTransformParams,
        onRotate90 = viewModel::rotateSelectedClipBy90,
        onUpdateColor = {
          brightness,
          contrast,
          saturation,
          exposure,
          temperature,
          vignette,
          lutPresetId,
          clearLutPreset,
          lutStrength,
          tint,
          shadows,
          midtones,
          highlights,
          blendOpacity,
          whites,
          blacks,
          vibrance,
          liftX,
          liftY,
          gammaX,
          gammaY,
          gainX,
          gainY,
          depthBlur,
          depthBlurRadius,
          depthBlurFeather,
          depthBlurMode,
          depthFocusX,
          depthFocusY,
          depthFocusRange,
          chromaticAberration,
          glitchIntensity,
          fromSliderDrag ->
          viewModel.updateSelectedClipColorParams(
            brightness = brightness,
            contrast = contrast,
            saturation = saturation,
            exposure = exposure,
            temperature = temperature,
            vignette = vignette,
            lutPresetId = lutPresetId,
            clearLutPreset = clearLutPreset,
            lutStrength = lutStrength,
            tint = tint,
            shadows = shadows,
            midtones = midtones,
            highlights = highlights,
            blendOpacity = blendOpacity,
            whites = whites,
            blacks = blacks,
            vibrance = vibrance,
            liftX = liftX,
            liftY = liftY,
            gammaX = gammaX,
            gammaY = gammaY,
            gainX = gainX,
            gainY = gainY,
            depthBlur = depthBlur,
            depthBlurRadius = depthBlurRadius,
            depthBlurFeather = depthBlurFeather,
            depthBlurMode = depthBlurMode,
            depthFocusX = depthFocusX,
            depthFocusY = depthFocusY,
            depthFocusRange = depthFocusRange,
            chromaticAberration = chromaticAberration,
            glitchIntensity = glitchIntensity,
            fromSliderDrag = fromSliderDrag,
          )
        },
        onSelectLutPreset = { presetId -> viewModel.applyLutPresetToSelected(presetId) },
        savedLutPresets = uiState.savedLutPresets,
        onSaveLutPreset = viewModel::saveCustomLutPreset,
        onDeleteLutPreset = viewModel::deleteCustomLutPreset,
        onAddRackFocusKeyframe = viewModel::addRackFocusKeyframeAtPlayhead,
        onUpdateAudio = viewModel::updateSelectedClipAudioParams,
        onUpdateSpeed = viewModel::updateSelectedClipSpeed,
        onUpdateSpeedCurve = viewModel::updateSelectedClipSpeedCurve,
        onApplySpeedRampPreset = viewModel::applySelectedSpeedRampPreset,
        onTogglePreservePitch = viewModel::setSelectedClipPreserveAudioPitch,
        onUpdateSubtitle = viewModel::updateSelectedSubtitleInline,
        onUpdateSubtitleExtended = viewModel::updateSelectedSubtitleInline,
        onUpdateSubtitleTiming = viewModel::updateSelectedSubtitleTiming,
        onSplitSubtitle = viewModel::splitSelectedSubtitle,
        onMergeSubtitleWithNext = viewModel::mergeSelectedSubtitleWithNext,
        onAutoGenerateSubtitles = { viewModel.autoGenerateSubtitlesForTimeline() },
        onApplyEffectChainPreset = viewModel::applyEffectChainPreset,
        onUpdateShaderParams = { vr, fg, hg, sh, rb, sc, drag ->
          viewModel.updateSelectedClipColorParams(
            vignetteRadius = vr,
            filmGrain = fg,
            highlightGlow = hg,
            sharpen = sh,
            radialBlur = rb,
            sCurveContrast = sc,
            fromSliderDrag = drag,
          )
        },
        onResetTab = viewModel::resetInspectorCategory,
        onResetAll = viewModel::resetSelectedClipAdjustments,
        onOpenAudioSheet = { viewModel.openSheet(EditorToolSheet.AUDIO) },
        onOpenSubtitlesSheet = { viewModel.openSheet(EditorToolSheet.SUBTITLES) },
        onClose = viewModel::closeSubPanel,
        modifier = modifier,
        fillAvailableHeight = fillAvailableHeight,
        maxContentHeight = maxContentHeight,
        outerHorizontalPadding = outerHorizontalPadding,
        outerVerticalPadding = outerVerticalPadding,
      )

    EditorToolSubPanel.KEYFRAMES ->
      uiState.selectedClip
        ?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.AUDIO }
        ?.let { keyframeableClip ->
          KeyframeInspectorStrip(
            selectedClip = keyframeableClip,
            playheadMs = uiState.timeline.playheadMs,
            onAddKeyframe = viewModel::addOrUpdateKeyframeAtPlayhead,
            onSeekToMs = viewModel::seekPlayhead,
            onJumpPreviousKeyframe = viewModel::jumpToPreviousKeyframe,
            onJumpNextKeyframe = viewModel::jumpToNextKeyframe,
            onMoveKeyframe = viewModel::moveSelectedClipKeyframe,
            onUpdateInterpolation = viewModel::setSelectedKeyframeInterpolation,
            onRemoveKeyframe = viewModel::removeKeyframeFromSelected,
            onClearKeyframes = viewModel::clearSelectedClipKeyframes,
            onBeginEdit = viewModel::beginClipEditTransaction,
            onUpdateKeyframeProperties = {
                scale,
                opacity,
                offsetX,
                offsetY,
                rotationDegrees,
                volume,
                depthBlur,
                depthFocusX,
                depthFocusY,
                depthFocusRange,
                fromSliderDrag,
              ->
              viewModel.updateSelectedClipKeyframeProperties(
                scale = scale,
                opacity = opacity,
                offsetX = offsetX,
                offsetY = offsetY,
                rotationDegrees = rotationDegrees,
                volume = volume,
                depthBlur = depthBlur,
                depthFocusX = depthFocusX,
                depthFocusY = depthFocusY,
                depthFocusRange = depthFocusRange,
                fromSliderDrag = fromSliderDrag,
              )
            },
            onUpdateBezierControlPoints = viewModel::updateSelectedKeyframeBezierControlPoints,
            onUpdateKeyframeShaderProperties = {
                vignette,
                vignetteRadius,
                filmGrain,
                highlightGlow,
                chromaticAberration,
                sharpen,
                radialBlur,
                sCurveContrast,
                glitchIntensity,
                temperature,
                tint,
                fromSliderDrag,
              ->
              viewModel.updateSelectedClipKeyframeProperties(
                vignette = vignette,
                vignetteRadius = vignetteRadius,
                filmGrain = filmGrain,
                highlightGlow = highlightGlow,
                chromaticAberration = chromaticAberration,
                sharpen = sharpen,
                radialBlur = radialBlur,
                sCurveContrast = sCurveContrast,
                glitchIntensity = glitchIntensity,
                temperature = temperature,
                tint = tint,
                fromSliderDrag = fromSliderDrag,
              )
            },
            onEndEdit = viewModel::endClipEditTransaction,
            onClose = viewModel::closeSubPanel,
            modifier = modifier,
            fillAvailableHeight = fillAvailableHeight,
            maxContentHeight = maxContentHeight,
            outerHorizontalPadding = outerHorizontalPadding,
            outerVerticalPadding = outerVerticalPadding,
          )
        }

    EditorToolSubPanel.NONE -> Unit
  }
}
