package com.example.ui.editor

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.core.timeline.TimelineEngine
import com.example.R
import com.example.core.ai.api.DeviceProfile
import com.example.core.ergonomics.InputDeviceMode
import com.example.core.ergonomics.TimelineErgonomicsHelper
import com.example.core.ergonomics.TimelineViewportErgonomics
import com.example.core.media.audio.AudioTrackMixer
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.playback.ThumbnailLoadResult
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKind
import com.example.core.model.DuckingWindow
import com.example.core.model.LutPreset
import com.example.core.model.MarkerColor
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.ui.theme.LiquidGlassElevated
import com.example.ui.theme.LiquidGlassSurface
import com.example.ui.theme.LocalGlassSurfaceConfig
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.rememberSpecularBorderBrush
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val BASE_PX_PER_SECOND_DP = 56.dp
private val DEFAULT_TRACK_ROW_HEIGHT = 68.dp
private val TIMELINE_START_INSET_DP = 4.dp

@Composable
fun MultitrackTimelineDeck(
  uiState: TimelineSkeletonUiState,
  onSelectClip: (String?) -> Unit,
  onSelectMarker: (Long) -> Unit,
  onBeginScrub: () -> Unit,
  onScrubPlayhead: (Long) -> Unit,
  onEndScrub: () -> Unit,
  onToggleTrackMute: (String) -> Unit,
  onToggleTrackSolo: (String) -> Unit,
  onToggleTrackLocked: (String) -> Unit,
  onToggleTrackVisible: (String) -> Unit,
  onBeginClipTrim: () -> Unit,
  onTrimClipEdge: (clipId: String, isStartEdge: Boolean, targetMs: Long) -> Unit,
  onEndClipTrim: () -> Unit,
  onPointerInputDetected: (InputDeviceMode) -> Unit,
  onHoverTimelineMsChanged: (Long?) -> Unit,
  onZoomBy: (Float) -> Unit,
  onSetZoom: ((Float) -> Unit)? = null,
  onZoomTrackHeightBy: (Float) -> Unit = {},
  onSetTrackHeightScale: ((Float) -> Unit)? = null,
  onResetZoomAndHeight: (() -> Unit)? = null,
  onFitZoom: (Float) -> Unit = {},
  onEraserTapClip: (String) -> Unit,
  loadClipThumbnail: suspend (String?, Long) -> ThumbnailLoadResult?,
  loadClipWaveform: suspend (String?, Long, Long, Int) -> FloatArray? = { _, _, _, _ -> null },
  onSelectTransitionCut: (leftClipId: String, rightClipId: String) -> Unit = { _, _ -> },
  onAddToTrack: (track: Track, useTrackEnd: Boolean) -> Unit = { _, _ -> },
  onAddNewTrack: (type: TrackType, isOverlay: Boolean) -> Unit = { _, _ -> },
  onBeginClipMove: () -> Unit = {},
  onMoveClip: (clipId: String, targetStartMs: Long, targetTrackId: String?) -> Unit = { _, _, _ -> },
  onEndClipMove: () -> Unit = {},
  onBeginTrackReorder: () -> Unit = {},
  onMoveTrack: (trackId: String, toOrderIndex: Int) -> Unit = { _, _ -> },
  onEndTrackReorder: () -> Unit = {},
  canRemoveTrack: (trackId: String) -> Boolean = { false },
  onRemoveTrack: (trackId: String, reassignClips: Boolean) -> Unit = { _, _ -> },
  onDuplicateTrack: (trackId: String) -> Unit = {},
  customLutPresets: List<LutPreset> = uiState.savedLutPresets,
  isPlaybackActive: Boolean = false,
  ergonomics: TimelineViewportErgonomics = uiState.ergonomics,
  outerHorizontalPadding: Dp = 12.dp,
  onEditSubtitleClip: (String) -> Unit = onSelectClip,
  onSelectMarkerById: (String) -> Unit = {},
  onBeginMarkerMove: () -> Unit = {},
  onMoveMarker: (markerId: String, positionMs: Long) -> Unit = { _, _ -> },
  onEndMarkerMove: () -> Unit = {},
  onNudgeSelectedMarker: (Long) -> Unit = {},
  onUpdateSelectedMarker: (label: String?, color: MarkerColor?) -> Unit = { _, _ -> },
  onSnapSelectedMarkerToPlayhead: () -> Unit = {},
  onDeleteSelectedMarker: () -> Unit = {},
  onClearMarkerSelection: () -> Unit = {},
  onNudgeClipMove: (Long) -> Unit = {},
  onNudgeClipEnd: (Long) -> Unit = {},
  onQuickSpeedChange: (Float) -> Unit = {},
  onQuickLutStrengthChange: (Float, Boolean) -> Unit = { _, _ -> },
  onQuickOpacityChange: (Float, Boolean) -> Unit = { _, _ -> },
  onQuickCenterOverlay: () -> Unit = {},
  onQuickAudioVolumeChange: (Float) -> Unit = {},
  onQuickAudioFadeChange: (Long, Long) -> Unit = { _, _ -> },
  onToggleClipMute: () -> Unit = {},
  onEditSubtitleInline: (String) -> Unit = {},
  onOpenFullInspector: () -> Unit = {},
  onRevertSingleAiAdjustment: (String) -> Unit = {},
  isClipAudioAvailable: (TimelineClip) -> Boolean = { clip ->
    when (clip.kind) {
      ClipKind.AUDIO -> true
      ClipKind.VIDEO ->
        clip.videoConfig?.overlayKind != OverlayContentKind.IMAGE &&
          clip.videoConfig?.overlayKind != OverlayContentKind.STICKER &&
          clip.videoConfig?.overlayKind != OverlayContentKind.LOGO &&
          clip.videoConfig?.stickerId.isNullOrBlank()
      ClipKind.SUBTITLE, ClipKind.ADJUSTMENT -> false
    }
  },
  modifier: Modifier = Modifier,
) {
  val trackColors = LocalTrackColors.current
  val glass = LocalGlassSurfaceConfig.current
  val density = LocalDensity.current
  val coroutineScope = rememberCoroutineScope()
  val timeline = uiState.timeline
  val audibilityMap = remember(timeline.tracks) { AudioTrackMixer.resolveTrackAudibility(timeline.tracks) }
  val assetById = remember(uiState.assets) { uiState.assets.associateBy { it.assetId } }
  val hasSilentVideoOnly =
    remember(timeline.clips, assetById) {
      val enabledVideos = timeline.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }
      val enabledAudios = timeline.clips.filter { it.kind == ClipKind.AUDIO && it.isEnabled }
      enabledVideos.isNotEmpty() &&
        enabledAudios.isEmpty() &&
        enabledVideos.all { clip -> clip.assetId?.let { assetById[it]?.fingerprint?.hasAudio } == false }
    }
  val aiModifiedClipIds =
    remember(uiState.appliedAiAdjustments, timeline.clips) {
      val fromAdjustments = uiState.appliedAiAdjustments.mapNotNullTo(mutableSetOf()) { it.targetClipId }
      val hasAiSubtitleRun =
        uiState.appliedAiAdjustments.any {
          it.category == "TRANSLATE_AND_ADD_BILINGUAL_SUBTITLES" ||
            it.category == "GENERATE_AUTO_CAPTIONS" ||
            it.category == "AUTO_SUBTITLES"
        }
      timeline.clips.forEach { clip ->
        if (clip.clipId.startsWith("clip_ai_") ||
          clip.clipId.startsWith("sub_en_") ||
          clip.label.startsWith("IA ·") ||
          clip.label.contains("IA")
        ) {
          fromAdjustments += clip.clipId
        } else if (hasAiSubtitleRun && clip.kind == ClipKind.SUBTITLE) {
          fromAdjustments += clip.clipId
        }
      }
      fromAdjustments
    }
  val duckingWindows =
    remember(timeline.tracks, timeline.clips, timeline.duckingConfig) {
      AudioTrackMixer.computeDuckingWindows(timeline)
    }
  val horizontalScroll = rememberScrollState()
  val verticalScroll = rememberScrollState()
  val totalTimelineMs = (timeline.totalDurationMs + 3_000L).coerceAtLeast(10_000L)
  val startInsetPx = with(density) { TIMELINE_START_INSET_DP.toPx() }
  val latestPlayheadMs by rememberUpdatedState(timeline.playheadMs)
  val latestInputMode by rememberUpdatedState(ergonomics.inputMode)
  val latestZoomScale by rememberUpdatedState(ergonomics.zoomScale)
  val latestTrackHeightScale by rememberUpdatedState(ergonomics.trackHeightScale)
  val latestOnZoomBy by rememberUpdatedState(onZoomBy)
  val latestOnSetZoom by rememberUpdatedState(onSetZoom)
  val latestOnZoomTrackHeightBy by rememberUpdatedState(onZoomTrackHeightBy)
  val latestOnSetTrackHeightScale by rememberUpdatedState(onSetTrackHeightScale)
  val latestOnPointerInputDetected by rememberUpdatedState(onPointerInputDetected)
  val sortedTracks = timeline.tracksSorted()
  val latestSortedTracks by rememberUpdatedState(sortedTracks)
  val hoverColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
  val haptic = LocalHapticFeedback.current
  var isPinchGestureActive by remember { mutableStateOf(false) }
  var isScrubbingPlayhead by remember { mutableStateOf(false) }
  var draggingClipId by remember { mutableStateOf<String?>(null) }
  var draggingTargetTrackId by remember { mutableStateOf<String?>(null) }
  val dragCoordinator = remember { DragAutoScrollCoordinator() }
  var deckCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var horizontalTracksViewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var verticalViewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  val latestOnMoveClip by rememberUpdatedState(onMoveClip)
  var armedClipId by remember { mutableStateOf<String?>(null) }
  var dragInitialClipStartMs by remember { mutableStateOf<Long?>(null) }
  var trimmingClipId by remember { mutableStateOf<String?>(null) }
  var trimmingIsStartEdge by remember { mutableStateOf<Boolean?>(null) }
  var trimInitialEdgeMs by remember { mutableStateOf<Long?>(null) }
  var draggingMarkerId by remember { mutableStateOf<String?>(null) }
  var dragMarkerInitialMs by remember { mutableStateOf<Long?>(null) }
  var reorderingTrackId by remember { mutableStateOf<String?>(null) }
  var armedTrackId by remember { mutableStateOf<String?>(null) }
  var gestureScrollLockCount by remember { mutableIntStateOf(0) }
  val immediateScrollLockCounter = remember { AtomicInteger(0) }
  val setGestureScrollLock =
    remember {
      { locked: Boolean ->
        val next = immediateScrollLockCounter.updateAndGet { cur -> (cur + if (locked) 1 else -1).coerceAtLeast(0) }
        gestureScrollLockCount = next
      }
    }
  val parentScrollBlocker =
    remember {
      object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
          if (immediateScrollLockCounter.get() > 0 || isPinchGestureActive) available else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
          if (immediateScrollLockCounter.get() > 0 || isPinchGestureActive) available else Offset.Zero
      }
    }
  var lastPinchFocalViewportX by remember { mutableStateOf<Float?>(null) }
  var lastPinchFocalViewportY by remember { mutableStateOf<Float?>(null) }
  var lastAnchoredZoomScale by remember { mutableStateOf(ergonomics.zoomScale) }
  var lastAnchoredTrackHeightScale by remember { mutableStateOf(ergonomics.trackHeightScale) }
  var fitScrollResetPending by remember { mutableStateOf(false) }
  var lastHapticSnapMsSet by remember { mutableStateOf<Set<Long>>(emptySet()) }

  val activeGestureClip =
    (draggingClipId ?: trimmingClipId)?.let { id -> timeline.clips.firstOrNull { it.clipId == id } }
  val activeGestureMarker =
    draggingMarkerId?.let { id -> timeline.markers.firstOrNull { it.markerId == id } }
  val snapPositionsMs =
    when {
      activeGestureMarker != null && ergonomics.snapEnabled -> {
        TimelineEngine.findAlignedSnapAnchors(
          state = timeline,
          targetPositionsMs = listOf(activeGestureMarker.positionMs),
          toleranceMs = TimelineEngine.DEFAULT_VISUAL_SNAP_TOLERANCE_MS,
          includePlayhead = true,
          excludeClipId = null,
        ).map { it.positionMs }.distinct()
      }
      activeGestureClip != null && ergonomics.snapEnabled -> {
        val targetEdges =
          when {
            trimmingClipId == activeGestureClip.clipId && trimmingIsStartEdge == true ->
              listOf(activeGestureClip.timelineStartMs)
            trimmingClipId == activeGestureClip.clipId && trimmingIsStartEdge == false ->
              listOf(activeGestureClip.timelineEndMs)
            else ->
              listOf(activeGestureClip.timelineStartMs, activeGestureClip.timelineEndMs)
          }
        TimelineEngine.findAlignedSnapAnchors(
          state = timeline,
          targetPositionsMs = targetEdges,
          toleranceMs = TimelineEngine.DEFAULT_VISUAL_SNAP_TOLERANCE_MS,
          includePlayhead = true,
          excludeClipId = activeGestureClip.clipId,
        ).map { it.positionMs }.distinct()
      }
      isScrubbingPlayhead && ergonomics.snapEnabled -> {
        TimelineEngine.findAlignedSnapAnchors(
          state = timeline,
          targetPositionsMs = listOf(timeline.playheadMs),
          toleranceMs = TimelineEngine.DEFAULT_VISUAL_SNAP_TOLERANCE_MS,
          includePlayhead = false,
          excludeClipId = null,
        ).map { it.positionMs }.distinct()
      }
      else -> emptyList()
    }

  val activeSnapGestureKey =
    when {
      draggingMarkerId != null -> "marker:$draggingMarkerId"
      draggingClipId != null -> "drag:$draggingClipId"
      trimmingClipId != null -> "trim:$trimmingClipId:$trimmingIsStartEdge"
      isScrubbingPlayhead -> "scrub"
      else -> null
    }
  val activeSnapMsSet = snapPositionsMs.toSet()
  LaunchedEffect(activeSnapGestureKey, activeSnapMsSet) {
    if (activeSnapGestureKey == null) {
      lastHapticSnapMsSet = emptySet()
    } else {
      val newlySnapped = activeSnapMsSet - lastHapticSnapMsSet
      if (newlySnapped.isNotEmpty()) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
      }
      lastHapticSnapMsSet = activeSnapMsSet
    }
  }

  val deckBorderBrush = rememberSpecularBorderBrush(accentStrength = 0.40f)
  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = outerHorizontalPadding)
        .clip(RoundedCornerShape(14.dp))
        .background(LiquidGlassSurface.copy(alpha = glass.panelAlpha))
        .border(glass.borderWidth, deckBorderBrush, RoundedCornerShape(14.dp))
        .testTag("multitrack_timeline_deck"),
  ) {
    val headerWidth =
      when {
        maxWidth >= 680.dp -> 140.dp
        maxWidth >= 420.dp -> 124.dp
        maxWidth >= 360.dp -> 96.dp
        else -> 92.dp
      }
    val headerWidthPx = with(density) { headerWidth.toPx() }
    val trackViewportWidthDp = (maxWidth - headerWidth).coerceAtLeast(160.dp)
    val basePxPerSecondDp = if (trackViewportWidthDp < 280.dp) 44.dp else BASE_PX_PER_SECOND_DP
    val pxPerSecondDp = basePxPerSecondDp * ergonomics.zoomScale
    val pxPerSecond = with(density) { pxPerSecondDp.toPx() }
    val playheadOffsetDp = TIMELINE_START_INSET_DP + msToDp(timeline.playheadMs, pxPerSecondDp)
    val rulerHeight = if (maxHeight < 210.dp) 34.dp else 40.dp
    val footerHeight = 40.dp
    val showQuickInspector =
      uiState.activeSubPanel == EditorToolSubPanel.NONE &&
        (uiState.selectedMarker != null || uiState.selectedClip != null || uiState.appliedAiAdjustments.isNotEmpty()) &&
        (maxHeight >= 185.dp || uiState.selectedMarker != null || uiState.appliedAiAdjustments.isNotEmpty())
    val quickBarReserve = if (showQuickInspector) 46.dp else 0.dp
    val trackCount = timeline.tracks.size.coerceAtLeast(1)
    val baseTrackRowHeight =
      ((maxHeight - rulerHeight - footerHeight - quickBarReserve) / trackCount.coerceAtMost(4).toFloat())
        .coerceIn(54.dp, 88.dp)
    val trackRowHeight =
      (baseTrackRowHeight * ergonomics.trackHeightScale).coerceIn(48.dp, 152.dp)
    val contentCanvasWidthDp = msToDp(totalTimelineMs, pxPerSecondDp).coerceAtLeast(trackViewportWidthDp)
    val canvasWidthDp = TIMELINE_START_INSET_DP + contentCanvasWidthDp
    val rulerTotalMs =
      ((contentCanvasWidthDp.value / pxPerSecondDp.value) * 1000f)
        .roundToLong()
        .coerceAtLeast(totalTimelineMs)
    val latestHeaderWidthPx by rememberUpdatedState(headerWidthPx)
    val rulerHeightPx = with(density) { rulerHeight.toPx() }
    val latestRulerHeightPx by rememberUpdatedState(rulerHeightPx)
    val trackViewportWidthPx = with(density) { trackViewportWidthDp.toPx() }
    val trackDividerDp = 1.dp
    val trackStepDp = trackRowHeight + trackDividerDp
    val trackStepPx = with(density) { trackStepDp.toPx() }.coerceAtLeast(32f)
    val latestPxPerSecond by rememberUpdatedState(pxPerSecond)
    val latestTrackStepPx by rememberUpdatedState(trackStepPx)
    val latestPinchActiveForAutoScroll by rememberUpdatedState(isPinchGestureActive)

    val activeAutoScrollClipId = draggingClipId
    LaunchedEffect(activeAutoScrollClipId) {
      if (activeAutoScrollClipId == null) return@LaunchedEffect
      var lastFrameNanos = withFrameNanos { it }
      while (isActive) {
        val nowNanos = withFrameNanos { it }
        val dtSeconds = ((nowNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrameNanos = nowNanos

        val session = dragCoordinator.session ?: break
        if (session.clipId != activeAutoScrollClipId || latestPinchActiveForAutoScroll) break

        val hCoords = horizontalTracksViewportCoords
        val vCoords = verticalViewportCoords
        if (hCoords == null || !hCoords.isAttached || vCoords == null || !vCoords.isAttached) {
          continue
        }

        val hOrigin = hCoords.positionInRoot()
        val vOrigin = vCoords.positionInRoot()
        val viewportW = hCoords.size.width.toFloat()
        val viewportH = vCoords.size.height.toFloat()
        val pointerViewportX = session.currentRootPos.x - hOrigin.x
        val pointerViewportY = session.currentRootPos.y - vOrigin.y
        val startViewportX = session.startRootPos.x - hOrigin.x
        val startViewportY = session.startRootPos.y - vOrigin.y

        val config =
          TimelineErgonomicsHelper.defaultDragAutoScrollConfig(
            inputMode = latestInputMode,
            density = density.density,
          )
        session.edgeArmState =
          TimelineErgonomicsHelper.updateDragEdgeArmState(
            currentArm = session.edgeArmState,
            startViewportX = startViewportX,
            startViewportY = startViewportY,
            currentViewportX = pointerViewportX,
            currentViewportY = pointerViewportY,
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH,
            config = config,
          )

        val velocity =
          TimelineErgonomicsHelper.computeDragAutoScrollVelocity(
            pointerViewportX = pointerViewportX,
            pointerViewportY = pointerViewportY,
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH,
            edgeArmState = session.edgeArmState,
            horizontalScrollValue = horizontalScroll.value,
            horizontalScrollMax = horizontalScroll.maxValue,
            verticalScrollValue = verticalScroll.value,
            verticalScrollMax = verticalScroll.maxValue,
            config = config,
          )

        if (velocity.isActive && dtSeconds > 0f) {
          val rawDx = velocity.vxPxPerSec * dtSeconds
          val rawDy = velocity.vyPxPerSec * dtSeconds
          val prevScrollX = horizontalScroll.value
          val prevScrollY = verticalScroll.value
          if (abs(rawDx) > 0.01f) {
            horizontalScroll.scrollBy(rawDx)
          }
          if (abs(rawDy) > 0.01f) {
            verticalScroll.scrollBy(rawDy)
          }
          if (horizontalScroll.value != prevScrollX || verticalScroll.value != prevScrollY) {
            val resolved =
              TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
                dragStartClipMs = session.startClipMs,
                dragStartTrackIndex = session.startTrackIndex,
                currentFallbackTrackId = session.activeTargetTrackId,
                expectedTrackType = session.expectedTrackType,
                sortedTracks = latestSortedTracks,
                pointerDeltaX = session.currentRootPos.x - session.startRootPos.x,
                pointerDeltaY = session.currentRootPos.y - session.startRootPos.y,
                scrollDeltaX = (horizontalScroll.value - session.startScrollX).toFloat(),
                scrollDeltaY = (verticalScroll.value - session.startScrollY).toFloat(),
                pxPerSecond = latestPxPerSecond,
                trackStepPx = latestTrackStepPx,
                inputMode = latestInputMode,
                directDrag = true,
              )
            dragCoordinator.visualTotalDeltaYPx = resolved.totalCanvasDeltaYPx
            val nextTrackId = resolved.targetTrackId ?: session.activeTargetTrackId
            session.activeTargetTrackId = nextTrackId
            if (resolved.rawTargetStartMs != session.lastDispatchedStartMs ||
              nextTrackId != session.lastDispatchedTrackId
            ) {
              session.lastDispatchedStartMs = resolved.rawTargetStartMs
              session.lastDispatchedTrackId = nextTrackId
              draggingTargetTrackId = nextTrackId
              latestOnMoveClip(session.clipId, resolved.rawTargetStartMs, nextTrackId)
            }
          }
        }
      }
    }

    LaunchedEffect(ergonomics.zoomScale) {
      val prevZoom = lastAnchoredZoomScale
      val newZoom = ergonomics.zoomScale
      lastAnchoredZoomScale = newZoom
      if (fitScrollResetPending) {
        fitScrollResetPending = false
        lastPinchFocalViewportX = null
        horizontalScroll.scrollTo(0)
      } else if (abs(newZoom - prevZoom) > 0.0005f) {
        val anchorX = lastPinchFocalViewportX ?: (trackViewportWidthPx * 0.35f)
        val targetScrollPx =
          TimelineErgonomicsHelper.calculateFocalAnchoredScrollPx(
            currentScrollPx = horizontalScroll.value.toFloat(),
            focalViewportX = anchorX,
            oldZoom = prevZoom,
            newZoom = newZoom,
          )
        horizontalScroll.scrollTo(targetScrollPx)
        if (horizontalScroll.value != targetScrollPx) {
          withFrameNanos { }
          horizontalScroll.scrollTo(targetScrollPx)
        }
      }
    }

    LaunchedEffect(ergonomics.trackHeightScale) {
      val prevHeightScale = lastAnchoredTrackHeightScale
      val newHeightScale = ergonomics.trackHeightScale
      lastAnchoredTrackHeightScale = newHeightScale
      if (abs(newHeightScale - prevHeightScale) > 0.0005f) {
        val anchorY = lastPinchFocalViewportY ?: 0f
        val targetVerticalPx =
          TimelineErgonomicsHelper.calculateFocalAnchoredScrollPx(
            currentScrollPx = verticalScroll.value.toFloat(),
            focalViewportX = anchorY,
            oldZoom = prevHeightScale,
            newZoom = newHeightScale,
          )
        verticalScroll.scrollTo(targetVerticalPx)
        if (verticalScroll.value != targetVerticalPx) {
          withFrameNanos { }
          verticalScroll.scrollTo(targetVerticalPx)
        }
      }
    }

    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .onGloballyPositioned { deckCoords = it }
          .nestedScroll(parentScrollBlocker)
          .pointerInput(Unit) {
            awaitPointerEventScope {
              while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val dc = deckCoords
                if (dc != null && dc.isAttached) {
                  for (change in event.changes) {
                    val rootPos = dc.localToRoot(change.position)
                    if (change.pressed) {
                      dragCoordinator.pointerRootPositions[change.id] = rootPos
                    } else {
                      dragCoordinator.pointerRootPositions.remove(change.id)
                    }
                  }
                  val activeSession = dragCoordinator.session
                  if (activeSession != null) {
                    dragCoordinator.pointerRootPositions[activeSession.pointerId]?.let { pos ->
                      activeSession.currentRootPos = pos
                    }
                  }
                }
                if (event.type == PointerEventType.Scroll) {
                  val firstChange = event.changes.firstOrNull()
                  val scrollDelta = firstChange?.scrollDelta ?: Offset.Zero
                  if (abs(scrollDelta.x) > 0.001f || abs(scrollDelta.y) > 0.001f) {
                    latestOnPointerInputDetected(InputDeviceMode.KEYBOARD_MOUSE)
                    val modifiers = event.keyboardModifiers
                    val isZoomModifier = modifiers.isCtrlPressed || modifiers.isMetaPressed || modifiers.isAltPressed
                    if (isZoomModifier) {
                      val dominantDelta = if (abs(scrollDelta.y) >= abs(scrollDelta.x)) -scrollDelta.y else -scrollDelta.x
                      if (abs(dominantDelta) > 0.001f) {
                        val factor = 1.15f.pow(dominantDelta.coerceIn(-4f, 4f))
                        val nextZoom = TimelineErgonomicsHelper.clampZoom(latestZoomScale, factor)
                        val pointerPos = firstChange?.position ?: Offset.Zero
                        lastPinchFocalViewportX = (pointerPos.x - latestHeaderWidthPx - startInsetPx).coerceAtLeast(0f)
                        val setter = latestOnSetZoom
                        if (setter != null) {
                          setter(nextZoom)
                        } else {
                          latestOnZoomBy(factor)
                        }
                        event.changes.forEach { it.consume() }
                      }
                    } else if (modifiers.isShiftPressed && abs(scrollDelta.y) > 0.001f) {
                      val hDeltaPx = scrollDelta.y * 72f
                      coroutineScope.launch { horizontalScroll.scrollBy(hDeltaPx) }
                      event.changes.forEach { it.consume() }
                    } else if (abs(scrollDelta.x) > 0.001f) {
                      val hDeltaPx = scrollDelta.x * 72f
                      coroutineScope.launch { horizontalScroll.scrollBy(hDeltaPx) }
                      if (abs(scrollDelta.y) <= 0.001f) {
                        event.changes.forEach { it.consume() }
                      }
                    } else if (verticalScroll.maxValue == 0 && abs(scrollDelta.y) > 0.001f) {
                      val hDeltaPx = scrollDelta.y * 64f
                      coroutineScope.launch { horizontalScroll.scrollBy(hDeltaPx) }
                      event.changes.forEach { it.consume() }
                    }
                  }
                }
              }
            }
          }
          .pointerInput(Unit) {
            awaitEachGesture {
              val firstDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
              latestOnPointerInputDetected(InputDeviceMode.fromPointerType(firstDown.type))
              var virtualZoom = latestZoomScale
              var virtualTrackHeight = latestTrackHeightScale
              try {
                do {
                  val event = awaitPointerEvent(PointerEventPass.Initial)
                  event.changes.firstOrNull()?.type?.let { type ->
                    latestOnPointerInputDetected(InputDeviceMode.fromPointerType(type))
                  }
                  val pressedChanges = event.changes.filter { it.pressed }
                  if (pressedChanges.size >= 2) {
                    if (!isPinchGestureActive) {
                      isPinchGestureActive = true
                      armedClipId = null
                      armedTrackId = null
                      virtualZoom = latestZoomScale
                      virtualTrackHeight = latestTrackHeightScale
                    }
                    val p0 = pressedChanges[0]
                    val p1 = pressedChanges[1]
                    val curDx = abs(p1.position.x - p0.position.x)
                    val prevDx = abs(p1.previousPosition.x - p0.previousPosition.x)
                    val curDy = abs(p1.position.y - p0.position.y)
                    val prevDy = abs(p1.previousPosition.y - p0.previousPosition.y)
                    val rawZoomChange = event.calculateZoom()
                    val centroid = event.calculateCentroid(useCurrent = true)

                    val isDominantHorizontal = curDx > curDy * 1.45f
                    val isDominantVertical = curDy > curDx * 1.45f

                    val horizontalFactor =
                      when {
                        isDominantHorizontal && rawZoomChange.isFinite() && rawZoomChange > 0f ->
                          rawZoomChange.coerceIn(0.75f, 1.35f)
                        !isDominantVertical && prevDx > 24f && curDx > 24f ->
                          (curDx / prevDx).coerceIn(0.80f, 1.25f)
                        else -> 1.0f
                      }

                    val verticalFactor =
                      when {
                        isDominantVertical && rawZoomChange.isFinite() && rawZoomChange > 0f ->
                          rawZoomChange.coerceIn(0.75f, 1.35f)
                        !isDominantHorizontal && prevDy > 24f && curDy > 24f ->
                          (curDy / prevDy).coerceIn(0.80f, 1.25f)
                        else -> 1.0f
                      }

                    if (abs(horizontalFactor - 1f) > 0.002f) {
                      val prevZoom = virtualZoom
                      val nextZoom = TimelineErgonomicsHelper.clampZoom(prevZoom, horizontalFactor)
                      if (abs(nextZoom - prevZoom) > 0.0005f) {
                        virtualZoom = nextZoom
                        val focalViewportX = (centroid.x - latestHeaderWidthPx - startInsetPx).coerceAtLeast(0f)
                        lastPinchFocalViewportX = focalViewportX
                        val setter = latestOnSetZoom
                        if (setter != null) {
                          setter(nextZoom)
                        } else {
                          latestOnZoomBy(horizontalFactor)
                        }
                      }
                    }

                    if (abs(verticalFactor - 1f) > 0.002f) {
                      val prevHeight = virtualTrackHeight
                      val nextHeight =
                        TimelineErgonomicsHelper.clampTrackHeightScale(prevHeight, verticalFactor)
                      if (abs(nextHeight - prevHeight) > 0.0005f) {
                        virtualTrackHeight = nextHeight
                        lastPinchFocalViewportY = (centroid.y - latestRulerHeightPx).coerceAtLeast(0f)
                        val heightSetter = latestOnSetTrackHeightScale
                        if (heightSetter != null) {
                          heightSetter(nextHeight)
                        } else {
                          latestOnZoomTrackHeightBy(verticalFactor)
                        }
                      }
                    }
                    // Consume all pointer changes during multi-touch pinch so trim/scrub/scroll never fire.
                    event.changes.forEach { it.consume() }
                  } else if (isPinchGestureActive) {
                    // Keep remaining finger lifts suppressed until all touches are released.
                    event.changes.forEach { it.consume() }
                  }
                } while (event.changes.any { it.pressed })
              } finally {
                isPinchGestureActive = false
              }
            }
          },
    ) {
      val scrollLockActive =
        isPinchGestureActive ||
          draggingClipId != null ||
          draggingMarkerId != null ||
          trimmingClipId != null ||
          reorderingTrackId != null ||
          gestureScrollLockCount > 0 ||
          immediateScrollLockCounter.get() > 0
      val horizontalScrollLockActive = scrollLockActive
      val isDecodeThrottled =
        isPlaybackActive ||
          isScrubbingPlayhead ||
          isPinchGestureActive ||
          draggingClipId != null ||
          draggingMarkerId != null ||
          trimmingClipId != null
      val latestPinchActive by rememberUpdatedState(isPinchGestureActive)
      Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxWidth().height(rulerHeight)) {
          Row(modifier = Modifier.fillMaxSize()) {
          Box(
            modifier =
              Modifier
                .width(headerWidth)
                .fillMaxHeight()
                .background(LiquidGlassElevated.copy(alpha = glass.elevatedAlpha)),
            contentAlignment = Alignment.CenterStart,
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = formatTimecode(timeline.playheadMs),
                style = StudioTabularTypography.badgeNumeric.copy(fontSize = 11.sp),
                color = StudioElectricCyan,
                maxLines = 1,
              )
              if (timeline.markers.isNotEmpty()) {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerLowest,
                  shape = RoundedCornerShape(999.dp),
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Default.Schedule,
                      contentDescription = stringResource(R.string.label_markers),
                      tint = MaterialTheme.colorScheme.secondary,
                      modifier = Modifier.size(10.dp),
                    )
                    Text(
                      text = timeline.markers.size.toString(),
                      style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontFeatureSettings = "tnum"),
                      fontWeight = FontWeight.SemiBold,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
            Box(
              modifier =
                Modifier
                  .align(Alignment.CenterEnd)
                  .width(1.dp)
                  .fillMaxHeight()
                  .background(MaterialTheme.colorScheme.outlineVariant),
            )
          }

          Box(
            modifier =
              Modifier
                .weight(1f)
                .fillMaxHeight(),
          ) {
            Box(
              modifier =
                Modifier
                  .fillMaxSize()
                  .clipToBounds()
                  .horizontalScroll(horizontalScroll, enabled = !horizontalScrollLockActive)
                  .background(ObsidianVoid.copy(alpha = glass.panelAlpha))
                  .pointerInput(pxPerSecond, startInsetPx) {
                    awaitPointerEventScope {
                      while (true) {
                        val event = awaitPointerEvent()
                        val first = event.changes.firstOrNull()
                        if (first != null && event.changes.count { it.pressed } <= 1 && !latestPinchActive) {
                          onPointerInputDetected(InputDeviceMode.fromPointerType(first.type))
                          when (event.type) {
                            PointerEventType.Move -> {
                              val hoverMs =
                                (((first.position.x - startInsetPx) / pxPerSecond) * 1000f)
                                  .roundToLong()
                                  .coerceAtLeast(0L)
                              onHoverTimelineMsChanged(hoverMs)
                            }
                            PointerEventType.Exit -> onHoverTimelineMsChanged(null)
                            else -> Unit
                          }
                        }
                      }
                    }
                  }
                  .pointerInput(pxPerSecond, startInsetPx) {
                    var accumMs = 0f
                    detectHorizontalDragGestures(
                      onDragStart = { offset ->
                        if (latestPinchActive) return@detectHorizontalDragGestures
                        setGestureScrollLock(true)
                        isScrubbingPlayhead = true
                        onBeginScrub()
                        accumMs = (((offset.x - startInsetPx) / pxPerSecond) * 1000f).coerceAtLeast(0f)
                        onScrubPlayhead(accumMs.roundToLong())
                      },
                      onDragEnd = {
                        accumMs = latestPlayheadMs.toFloat()
                        isScrubbingPlayhead = false
                        onEndScrub()
                        setGestureScrollLock(false)
                      },
                      onDragCancel = {
                        isScrubbingPlayhead = false
                        onEndScrub()
                        setGestureScrollLock(false)
                      },
                      onHorizontalDrag = { change, dragAmount ->
                        if (latestPinchActive || change.isConsumed) return@detectHorizontalDragGestures
                        onPointerInputDetected(InputDeviceMode.fromPointerType(change.type))
                        change.consume()
                        val deltaMs =
                          TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
                            deltaPx = dragAmount,
                            pxPerSecond = pxPerSecond,
                            inputMode = latestInputMode,
                          )
                        accumMs = (accumMs + deltaMs).coerceAtLeast(0f)
                        onScrubPlayhead(accumMs.roundToLong())
                      },
                    )
                  }
                  .pointerInput(pxPerSecond, startInsetPx) {
                    detectTapGestures { offset ->
                      if (latestPinchActive) return@detectTapGestures
                      isScrubbingPlayhead = true
                      onBeginScrub()
                      val tapMs = (((offset.x - startInsetPx) / pxPerSecond) * 1000f).roundToLong().coerceAtLeast(0L)
                      onScrubPlayhead(tapMs)
                      isScrubbingPlayhead = false
                      onEndScrub()
                    }
                  },
            ) {
              Box(modifier = Modifier.width(canvasWidthDp).fillMaxHeight()) {
                TimeRulerCanvas(
                  totalMs = rulerTotalMs,
                  playheadMs = timeline.playheadMs,
                  hoverMs = ergonomics.hoverTimelineMs,
                  startInsetPx = startInsetPx,
                  playheadColor = trackColors.playhead,
                  hoverColor = hoverColor,
                  majorTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                  minorTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.34f),
                  labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.fillMaxSize(),
                )

                snapPositionsMs.forEach { snapMs ->
                  val snapX = TIMELINE_START_INSET_DP + msToDp(snapMs, pxPerSecondDp)
                  Box(
                    modifier =
                      Modifier
                        .offset(x = snapX)
                        .width(1.5.dp)
                        .fillMaxHeight()
                        .zIndex(2.4f)
                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.92f)),
                  )
                  Box(
                    modifier =
                      Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = (snapX - 3.dp).coerceAtLeast(0.dp), y = (-1).dp)
                        .size(7.dp)
                        .zIndex(2.5f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary),
                  )
                }

                timeline.markers.forEach { marker ->
                  key("pin_${marker.markerId}") {
                    MarkerPin(
                      marker = marker,
                      color = markerColorFor(marker.color),
                      offsetX = TIMELINE_START_INSET_DP + msToDp(marker.positionMs, pxPerSecondDp),
                      rulerHeight = rulerHeight,
                      isSelected = uiState.selectedMarkerId == marker.markerId,
                      pxPerSecond = pxPerSecond,
                      inputMode = latestInputMode,
                      isPinchActive = isPinchGestureActive,
                      onGestureScrollLockChanged = setGestureScrollLock,
                      onClick = {
                        onSelectMarker(marker.positionMs)
                        onSelectMarkerById(marker.markerId)
                      },
                      onBeginDrag = {
                        draggingMarkerId = marker.markerId
                        dragMarkerInitialMs = marker.positionMs
                        onSelectMarkerById(marker.markerId)
                        onBeginMarkerMove()
                      },
                      onDragMove = { targetMs -> onMoveMarker(marker.markerId, targetMs) },
                      onEndDrag = {
                        draggingMarkerId = null
                        dragMarkerInitialMs = null
                        onEndMarkerMove()
                      },
                      onPointerInputDetected = onPointerInputDetected,
                    )
                  }
                }
              }
            }

            val scrollOffsetDp = with(density) { horizontalScroll.value.toDp() }
            val yieldToSelectedMarker =
              draggingMarkerId != null ||
                (uiState.selectedMarker?.let { abs(it.positionMs - timeline.playheadMs) <= 350L } == true)
            PlayheadRulerHandle(
              playheadOffsetDp = playheadOffsetDp - scrollOffsetDp,
              playheadMs = timeline.playheadMs,
              pxPerSecond = pxPerSecond,
              inputMode = latestInputMode,
              isPinchActive = isPinchGestureActive,
              yieldToMarker = yieldToSelectedMarker,
              playheadColor = trackColors.playhead,
              outlineColor = MaterialTheme.colorScheme.surfaceContainerLowest,
              onGestureScrollLockChanged = setGestureScrollLock,
              onBeginScrub = {
                isScrubbingPlayhead = true
                onBeginScrub()
              },
              onScrubPlayhead = onScrubPlayhead,
              onEndScrub = {
                isScrubbingPlayhead = false
                onEndScrub()
              },
              onPointerInputDetected = onPointerInputDetected,
            )
          }
          }
        }

        SpecularDivider()

        val totalTracksHeightDp = trackStepDp * sortedTracks.size.coerceAtLeast(1)
        val trackIndexById = sortedTracks.mapIndexed { index, track -> track.trackId to index }.toMap()

        Column(
          modifier =
            Modifier
              .weight(1f)
              .fillMaxWidth()
              .onGloballyPositioned { verticalViewportCoords = it }
              .verticalScroll(verticalScroll, enabled = !scrollLockActive)
              .testTag("timeline_tracks_vertical_scroll"),
        ) {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .height(totalTracksHeightDp),
          ) {
          Column(
            modifier =
              Modifier
                .width(headerWidth)
                .fillMaxHeight(),
          ) {
            sortedTracks.forEachIndexed { trackIndex, track ->
              key(track.trackId) {
                val trackClips = timeline.clipsForTrack(track.trackId)
                val isReorderingThisTrack = reorderingTrackId == track.trackId
                val hasDraggingClipOnTrack = trackClips.any { it.clipId == draggingClipId }
                val isSelectedTrack = uiState.selectedClip?.trackId == track.trackId
                val isDragTargetTrack = draggingClipId != null && draggingTargetTrackId == track.trackId

                Box(
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .height(trackRowHeight)
                      .zIndex(if (isReorderingThisTrack || hasDraggingClipOnTrack) 3f else 0f)
                      .then(
                        if (isReorderingThisTrack) {
                          Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else if (isDragTargetTrack) {
                          Modifier.border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f))
                        } else {
                          Modifier
                        },
                      ),
                ) {
                  TrackHeaderCell(
                    track = track,
                    trackIndex = trackIndex,
                    totalTracks = sortedTracks.size,
                    headerWidth = headerWidth,
                    trackStepPx = trackStepPx,
                    isPinchActive = isPinchGestureActive,
                    isReordering = isReorderingThisTrack,
                    isMoveArmed = armedTrackId == track.trackId,
                    isTrackSelected = isSelectedTrack,
                    canRemove = canRemoveTrack(track.trackId),
                    clipCount = trackClips.size,
                    onToggleMute = { onToggleTrackMute(track.trackId) },
                    onToggleSolo = { onToggleTrackSolo(track.trackId) },
                    onToggleLocked = { onToggleTrackLocked(track.trackId) },
                    onToggleVisible = { onToggleTrackVisible(track.trackId) },
                    onAddAtPlayhead = { onAddToTrack(track, false) },
                    onDuplicateTrack = { onDuplicateTrack(track.trackId) },
                    onRemoveTrack = { reassignClips -> onRemoveTrack(track.trackId, reassignClips) },
                    onGestureScrollLockChanged = setGestureScrollLock,
                    onArmedStateChanged = { armed ->
                      armedTrackId = if (armed) {
                        armedClipId = null
                        track.trackId
                      } else if (armedTrackId == track.trackId) {
                        null
                      } else {
                        armedTrackId
                      }
                    },
                    onReorderingStateChanged = { active ->
                      if (active) {
                        armedTrackId = null
                        armedClipId = null
                        reorderingTrackId = track.trackId
                        onBeginTrackReorder()
                      } else {
                        if (reorderingTrackId == track.trackId) {
                          reorderingTrackId = null
                        }
                        onEndTrackReorder()
                      }
                    },
                    onMoveTrackToIndex = { targetIdx ->
                      onMoveTrack(track.trackId, targetIdx)
                    },
                    onPointerInputDetected = onPointerInputDetected,
                  )
                }
                HorizontalDivider(thickness = trackDividerDp, color = MaterialTheme.colorScheme.outlineVariant)
              }
            }
          }

          Box(
            modifier =
              Modifier
                .weight(1f)
                .fillMaxHeight()
                .onGloballyPositioned { horizontalTracksViewportCoords = it }
                .horizontalScroll(horizontalScroll, enabled = !horizontalScrollLockActive),
          ) {
            Box(
              modifier =
                Modifier
                  .width(canvasWidthDp)
                  .fillMaxHeight()
                  .pointerInput(pxPerSecond, startInsetPx) {
                    awaitPointerEventScope {
                      while (true) {
                        val event = awaitPointerEvent()
                        val first = event.changes.firstOrNull()
                        if (first != null && event.changes.count { it.pressed } <= 1 && !latestPinchActive) {
                          if (first.type == PointerType.Mouse || first.type == PointerType.Stylus) {
                            latestOnPointerInputDetected(InputDeviceMode.fromPointerType(first.type))
                            when (event.type) {
                              PointerEventType.Move -> {
                                val hoverMs =
                                  (((first.position.x - startInsetPx) / pxPerSecond) * 1000f)
                                    .roundToLong()
                                    .coerceAtLeast(0L)
                                onHoverTimelineMsChanged(hoverMs)
                              }
                              PointerEventType.Exit -> onHoverTimelineMsChanged(null)
                              else -> Unit
                            }
                          }
                        }
                      }
                    }
                  }
                  .pointerInput(Unit) {
                    detectTapGestures {
                      armedClipId = null
                      armedTrackId = null
                      onClearMarkerSelection()
                      onSelectClip(null)
                    }
                  },
            ) {
              TimelineBeatGridCanvas(
                totalMs = rulerTotalMs,
                startInsetPx = startInsetPx,
                gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.08f),
                subGridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.03f),
                modifier = Modifier.fillMaxSize().zIndex(0.1f),
              )
              sortedTracks.forEachIndexed { trackIndex, track ->
                key(track.trackId) {
                  val trackYOffset = trackStepDp * trackIndex
                  val trackClips = timeline.clipsForTrack(track.trackId)
                  val isAudioBearing = track.type == TrackType.VIDEO || track.type == TrackType.AUDIO
                  val isTrackAudible = !isAudioBearing || audibilityMap[track.trackId] == true
                  val laneAlpha =
                    when {
                      !track.isVisible -> 0.36f
                      !isTrackAudible -> 0.48f
                      else -> 1f
                    }
                  val isReorderingThisTrack = reorderingTrackId == track.trackId || armedTrackId == track.trackId
                  val isDragTargetTrack = draggingClipId != null && draggingTargetTrackId == track.trackId
                  val isSelectedTrack = uiState.selectedClip?.trackId == track.trackId
                  val laneSurface =
                    when {
                      isDragTargetTrack -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                      track.isLocked -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f)
                      isSelectedTrack -> LiquidGlassElevated.copy(alpha = glass.elevatedAlpha)
                      trackIndex % 2 == 0 -> LiquidGlassSurface.copy(alpha = glass.panelAlpha)
                      else -> ObsidianVoid.copy(alpha = (glass.panelAlpha - 0.04f).coerceAtLeast(0.38f))
                    }

                  Box(
                    modifier =
                      Modifier
                        .offset(y = trackYOffset)
                        .fillMaxWidth()
                        .height(trackRowHeight)
                        .background(laneSurface)
                        .then(
                          when {
                            isReorderingThisTrack ->
                              Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
                            isDragTargetTrack ->
                              Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
                            else -> Modifier
                          },
                        )
                        .alpha(laneAlpha),
                  )

                  if (track.type == TrackType.AUDIO && trackClips.isEmpty() && hasSilentVideoOnly) {
                    Surface(
                      color = ObsidianVoid.copy(alpha = 0.50f),
                      shape = RoundedCornerShape(999.dp),
                      border = BorderStroke(1.dp, StudioTextSecondary.copy(alpha = 0.36f)),
                      modifier =
                        Modifier
                          .offset(
                            x = TIMELINE_START_INSET_DP + 16.dp,
                            y = trackYOffset + ((trackRowHeight - 24.dp) / 2).coerceAtLeast(4.dp),
                          )
                          .zIndex(1.1f)
                          .semantics(mergeDescendants = true) {}
                          .testTag("track_no_audio_badge_${track.trackId}"),
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                      ) {
                        Icon(
                          imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                          contentDescription = null,
                          tint = StudioTextSecondary,
                          modifier = Modifier.size(12.dp),
                        )
                        Text(
                          text = stringResource(R.string.label_no_audio_track),
                          style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                          fontWeight = FontWeight.Medium,
                          color = StudioTextPrimary,
                          maxLines = 1,
                          softWrap = false,
                        )
                      }
                    }
                  }

                  if (track.type == TrackType.VIDEO && !track.isLocked) {
                    val enabledVideoClips =
                      trackClips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }.sortedBy { it.timelineStartMs }
                    for (i in 0 until enabledVideoClips.lastIndex) {
                      val left = enabledVideoClips[i]
                      val right = enabledVideoClips[i + 1]
                      if (abs(right.timelineStartMs - left.timelineEndMs) <= 80L) {
                        val activeTransition = left.videoConfig?.transitionOut ?: right.videoConfig?.transitionIn
                        val cutOffsetDp = TIMELINE_START_INSET_DP + msToDp(left.timelineEndMs, pxPerSecondDp)
                        val badgeCd = stringResource(R.string.cd_cut_transition_badge)
                        Box(
                          modifier =
                            Modifier
                              .offset(x = (cutOffsetDp - 24.dp).coerceAtLeast(0.dp), y = trackYOffset)
                              .width(48.dp)
                              .height(trackRowHeight)
                              .zIndex(2.5f)
                              .alpha(laneAlpha)
                              .semantics { contentDescription = badgeCd }
                              .clickable(enabled = !isPinchGestureActive) {
                                onSelectTransitionCut(left.clipId, right.clipId)
                              }
                              .testTag("cut_transition_badge_${left.clipId}_${right.clipId}"),
                          contentAlignment = Alignment.Center,
                        ) {
                          Surface(
                            color =
                              if (activeTransition != null) {
                                MaterialTheme.colorScheme.secondary
                              } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f)
                              },
                            shape = RoundedCornerShape(6.dp),
                            border =
                              BorderStroke(
                                width = 1.dp,
                                color =
                                  if (activeTransition != null) {
                                    MaterialTheme.colorScheme.onSecondary
                                  } else {
                                    MaterialTheme.colorScheme.outline
                                  },
                              ),
                            shadowElevation = 2.dp,
                          ) {
                            if (activeTransition != null) {
                              Text(
                                text = "${activeTransition.durationMs}ms",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                              )
                            } else {
                              Icon(
                                imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(3.dp).size(12.dp),
                              )
                            }
                          }
                        }
                      }
                    }
                  }

                  if (!track.isLocked && track.type != TrackType.SUBTITLE) {
                    val trackMaxEndMs = trackClips.maxOfOrNull { it.timelineEndMs } ?: 0L
                    val endAddOffsetDp = TIMELINE_START_INSET_DP + msToDp(trackMaxEndMs, pxPerSecondDp) + 8.dp
                    val trackAddCd = stringResource(R.string.cd_track_add_at_end)
                    val endAccent = trackAccentColor(track)
                    Box(
                      modifier =
                        Modifier
                          .offset(x = endAddOffsetDp, y = trackYOffset)
                          .height(trackRowHeight)
                          .minimumInteractiveComponentSize()
                          .zIndex(2.5f)
                          .alpha(laneAlpha)
                          .semantics { contentDescription = trackAddCd }
                          .clickable(enabled = !isPinchGestureActive) {
                            onAddToTrack(track, true)
                          }
                          .testTag("track_end_add_button_${track.trackId}"),
                      contentAlignment = Alignment.Center,
                    ) {
                      Surface(
                        color = endAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, endAccent.copy(alpha = 0.65f)),
                        modifier = Modifier.size(30.dp),
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = endAccent,
                            modifier = Modifier.size(16.dp),
                          )
                        }
                      }
                    }
                  }

                  HorizontalDivider(
                    thickness = trackDividerDp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.offset(y = trackYOffset + trackRowHeight),
                  )
                }
              }

              snapPositionsMs.forEach { snapMs ->
                val snapX = TIMELINE_START_INSET_DP + msToDp(snapMs, pxPerSecondDp)
                Box(
                  modifier =
                    Modifier
                      .offset(x = (snapX - 2.dp).coerceAtLeast(0.dp))
                      .width(5.5.dp)
                      .fillMaxHeight()
                      .zIndex(3.5f)
                      .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f)),
                )
                Box(
                  modifier =
                    Modifier
                      .offset(x = snapX)
                      .width(1.5.dp)
                      .fillMaxHeight()
                      .zIndex(3.6f)
                      .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.96f))
                      .testTag("timeline_snap_guide_$snapMs"),
                )
                Surface(
                  color = MaterialTheme.colorScheme.secondary,
                  shape = RoundedCornerShape(999.dp),
                  shadowElevation = 2.dp,
                  modifier =
                    Modifier
                      .offset(x = (snapX - 26.dp).coerceAtLeast(2.dp), y = 3.dp)
                      .zIndex(3.7f),
                ) {
                  Text(
                    text = "${stringResource(R.string.label_snap_short)} · ${formatTimecode(snapMs)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                  )
                }
              }

              timeline.markers.forEach { marker ->
                val markerOffsetDp = TIMELINE_START_INSET_DP + msToDp(marker.positionMs, pxPerSecondDp)
                val markerColor = markerColorFor(marker.color)
                val isSelectedMarker = uiState.selectedMarkerId == marker.markerId
                val isDraggingThisMarker = draggingMarkerId == marker.markerId
                val isAiMarker =
                  marker.color == MarkerColor.CYAN ||
                    marker.label.contains("IA", ignoreCase = true) ||
                    marker.label.contains("Beat", ignoreCase = true) ||
                    marker.label.contains("Corte", ignoreCase = true) ||
                    marker.notes.contains("IA", ignoreCase = true)
                val markerCd = stringResource(R.string.cd_ai_marker_point)
                Box(
                  modifier =
                    Modifier
                      .offset(x = (markerOffsetDp - 3.dp).coerceAtLeast(0.dp))
                      .width(if (isSelectedMarker || isDraggingThisMarker) 9.dp else 7.dp)
                      .fillMaxHeight()
                      .zIndex(2.15f)
                      .background(
                        Brush.verticalGradient(
                          listOf(
                            markerColor.copy(alpha = if (isSelectedMarker || isAiMarker) 0.34f else 0.14f),
                            markerColor.copy(alpha = if (isSelectedMarker || isAiMarker) 0.18f else 0.06f),
                            markerColor.copy(alpha = if (isSelectedMarker || isAiMarker) 0.30f else 0.12f),
                          ),
                        ),
                      ),
                )
                Box(
                  modifier =
                    Modifier
                      .offset(x = markerOffsetDp)
                      .width(
                        when {
                          isDraggingThisMarker || isSelectedMarker -> 3.dp
                          isAiMarker -> 2.dp
                          else -> 1.dp
                        },
                      )
                      .fillMaxHeight()
                      .zIndex(2.2f)
                      .background(markerColor.copy(alpha = if (isAiMarker || isSelectedMarker) 0.96f else 0.62f))
                      .testTag("timeline_marker_line_${marker.markerId}"),
                )
                if (isAiMarker || isSelectedMarker) {
                  val latestMarkerPos by rememberUpdatedState(marker.positionMs)
                  var tagDragging by remember(marker.markerId) { mutableStateOf(false) }
                  Surface(
                    color = if (isSelectedMarker || tagDragging) markerColor.copy(alpha = 0.24f) else ObsidianVoid.copy(alpha = 0.54f),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(if (isSelectedMarker) 1.3.dp else 0.8.dp, markerColor.copy(alpha = 0.90f)),
                    modifier =
                      Modifier
                        .offset(x = (markerOffsetDp - 14.dp).coerceAtLeast(2.dp), y = 2.dp)
                        .zIndex(if (isSelectedMarker || tagDragging) 2.5f else 2.25f)
                        .clip(RoundedCornerShape(4.dp))
                        .semantics(mergeDescendants = true) { contentDescription = markerCd }
                        .clickable {
                          onSelectMarker(marker.positionMs)
                          onSelectMarkerById(marker.markerId)
                        }
                        .pointerInput(marker.markerId) {
                          var startPosMs = 0L
                          var accumDeltaPx = 0f
                          detectHorizontalDragGestures(
                            onDragStart = {
                              if (isPinchGestureActive) return@detectHorizontalDragGestures
                              tagDragging = true
                              setGestureScrollLock(true)
                              draggingMarkerId = marker.markerId
                              dragMarkerInitialMs = latestMarkerPos
                              startPosMs = latestMarkerPos
                              accumDeltaPx = 0f
                              onSelectMarkerById(marker.markerId)
                              onBeginMarkerMove()
                            },
                            onDragEnd = {
                              tagDragging = false
                              draggingMarkerId = null
                              dragMarkerInitialMs = null
                              onEndMarkerMove()
                              setGestureScrollLock(false)
                            },
                            onDragCancel = {
                              tagDragging = false
                              draggingMarkerId = null
                              dragMarkerInitialMs = null
                              onEndMarkerMove()
                              setGestureScrollLock(false)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                              if (isPinchGestureActive) return@detectHorizontalDragGestures
                              change.consume()
                              accumDeltaPx += dragAmount
                              val deltaMs =
                                TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
                                  deltaPx = accumDeltaPx,
                                  pxPerSecond = pxPerSecond,
                                  inputMode = latestInputMode,
                                  directDrag = true,
                                )
                              onMoveMarker(marker.markerId, (startPosMs + deltaMs).coerceAtLeast(0L))
                            },
                          )
                        }
                        .testTag("timeline_marker_tag_${marker.markerId}"),
                  ) {
                    Text(
                      text = marker.label.take(12),
                      style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontFeatureSettings = "tnum"),
                      fontWeight = FontWeight.Bold,
                      color = markerColor,
                      maxLines = 1,
                      softWrap = false,
                      modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                  }
                }
              }

              Box(
                modifier =
                  Modifier
                    .offset(x = (playheadOffsetDp - 2.dp).coerceAtLeast(0.dp))
                    .width(6.dp)
                    .fillMaxHeight()
                    .zIndex(0.9f)
                    .background(trackColors.playhead.copy(alpha = 0.18f)),
              )
              Box(
                modifier =
                  Modifier
                    .offset(x = playheadOffsetDp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .zIndex(1f)
                    .background(trackColors.playhead),
              )

              // Render clips and trim handles in a unified overlay keyed by clipId so moving a clip
              // across tracks or reordering tracks never unmounts the composable or cancels pointerInput.
              timeline.clips.forEach { clip ->
                val trackIndex = trackIndexById[clip.trackId] ?: return@forEach
                val track = sortedTracks.getOrNull(trackIndex) ?: return@forEach
                key(clip.clipId) {
                  val trackYOffset = trackStepDp * trackIndex
                  val isAudioBearing = track.type == TrackType.VIDEO || track.type == TrackType.AUDIO
                  val isTrackAudible = !isAudioBearing || audibilityMap[track.trackId] == true
                  val laneAlpha =
                    when {
                      !track.isVisible -> 0.36f
                      !isTrackAudible -> 0.48f
                      else -> 1f
                    }
                  val isSelected = clip.clipId == uiState.selectedClipId
                  val startDp = TIMELINE_START_INSET_DP + msToDp(clip.timelineStartMs, pxPerSecondDp)
                  val widthDp = msToDp(clip.durationMs, pxPerSecondDp).coerceAtLeast(30.dp)
                  val clipDuckingWindows =
                    if (timeline.duckingConfig.targetTrackId == track.trackId) {
                      AudioTrackMixer.duckingWindowsForClip(clip, duckingWindows)
                    } else {
                      emptyList()
                    }
                  val isOverlayGraphic =
                    clip.kind == ClipKind.VIDEO &&
                      (clip.videoConfig?.overlayKind == OverlayContentKind.IMAGE ||
                        clip.videoConfig?.overlayKind == OverlayContentKind.STICKER ||
                        clip.videoConfig?.overlayKind == OverlayContentKind.LOGO ||
                        !clip.videoConfig?.stickerId.isNullOrBlank() ||
                        clip.assetId?.let { assetById[it]?.type == MediaType.IMAGE } == true)
                  val hasLinkedAudio =
                    when (clip.kind) {
                      ClipKind.AUDIO -> true
                      ClipKind.VIDEO ->
                        !isOverlayGraphic &&
                          (clip.assetId?.let { assetById[it]?.fingerprint?.hasAudio } != false) &&
                          isClipAudioAvailable(clip)
                      else -> false
                    }
                  val isAiModified = clip.appliedByAi || clip.clipId in aiModifiedClipIds
                  val clipAlignedMarkers =
                    timeline.markers.filter { it.positionMs in clip.timelineStartMs..clip.timelineEndMs }

                  ClipBlock(
                    clip = clip,
                    trackIndex = trackIndex,
                    sortedTracks = latestSortedTracks,
                    trackYOffsetDp = trackYOffset,
                    laneAlpha = laneAlpha,
                    isSelected = isSelected,
                    isDragging = draggingClipId == clip.clipId,
                    isMoveArmed = armedClipId == clip.clipId,
                    isTrackLocked = track.isLocked,
                    isOverlayTrack = track.isOverlay,
                    isTrackAudible = isTrackAudible,
                    trackVolume = track.volume,
                    duckingWindows = clipDuckingWindows,
                    alignedMarkers = clipAlignedMarkers,
                    hasLinkedAudio = hasLinkedAudio,
                    isAiModified = isAiModified,
                    startDp = startDp,
                    widthDp = widthDp,
                    trackRowHeight = trackRowHeight,
                    trackStepPx = trackStepPx,
                    pxPerSecondDp = pxPerSecondDp,
                    pxPerSecond = pxPerSecond,
                    inputMode = latestInputMode,
                    isPinchActive = isPinchGestureActive,
                    dragCoordinator = dragCoordinator,
                    getHorizontalScrollPx = { horizontalScroll.value },
                    getVerticalScrollPx = { verticalScroll.value },
                    accentColor = clipAccentColor(clip.kind),
                    deviceProfile = uiState.deviceProfile,
                    customLutPresets = customLutPresets,
                    isDecodeThrottled = isDecodeThrottled,
                    interactionEnabled = !isPinchGestureActive,
                    loadClipThumbnail = loadClipThumbnail,
                    loadClipWaveform = loadClipWaveform,
                    onEditSubtitleClip = { onEditSubtitleClip(clip.clipId) },
                    onClick = {
                      if (armedClipId != clip.clipId) {
                        armedClipId = null
                      }
                      armedTrackId = null
                      onClearMarkerSelection()
                      onSelectClip(clip.clipId)
                    },
                    onEraserTap = { onEraserTapClip(clip.clipId) },
                    onGestureScrollLockChanged = setGestureScrollLock,
                    onMoveArmedChanged = { armed ->
                      armedClipId = if (armed) {
                        armedTrackId = null
                        onClearMarkerSelection()
                        onSelectClip(clip.clipId)
                        clip.clipId
                      } else if (armedClipId == clip.clipId) {
                        null
                      } else {
                        armedClipId
                      }
                    },
                    onBeginDragMove = {
                      armedClipId = null
                      armedTrackId = null
                      draggingClipId = clip.clipId
                      dragInitialClipStartMs = clip.timelineStartMs
                      draggingTargetTrackId = clip.trackId
                      onClearMarkerSelection()
                      onSelectClip(clip.clipId)
                      onBeginClipMove()
                    },
                    onDragMove = { targetStartMs, targetTrackId ->
                      draggingTargetTrackId = targetTrackId ?: clip.trackId
                      onMoveClip(clip.clipId, targetStartMs, targetTrackId)
                    },
                    onEndDragMove = {
                      dragCoordinator.session = null
                      dragCoordinator.visualTotalDeltaYPx = 0f
                      draggingClipId = null
                      dragInitialClipStartMs = null
                      draggingTargetTrackId = null
                      armedClipId = null
                      onEndClipMove()
                    },
                    onPointerInputDetected = onPointerInputDetected,
                  )

                  if (isSelected && !track.isLocked && !clip.isLocked) {
                    ClipTrimHandle(
                      clipId = clip.clipId,
                      isStartEdge = true,
                      edgeAnchorMs = clip.timelineStartMs,
                      edgeOffsetDp = startDp,
                      trackYOffsetDp = trackYOffset,
                      trackRowHeight = trackRowHeight,
                      pxPerSecond = pxPerSecond,
                      inputMode = latestInputMode,
                      isPinchActive = isPinchGestureActive,
                      onGestureScrollLockChanged = setGestureScrollLock,
                      onBeginTrim = {
                        trimmingClipId = clip.clipId
                        trimmingIsStartEdge = true
                        trimInitialEdgeMs = clip.timelineStartMs
                        onBeginClipTrim()
                      },
                      onTrimEdge = { targetMs -> onTrimClipEdge(clip.clipId, true, targetMs) },
                      onEndTrim = {
                        trimmingClipId = null
                        trimmingIsStartEdge = null
                        trimInitialEdgeMs = null
                        onEndClipTrim()
                      },
                      onPointerInputDetected = onPointerInputDetected,
                    )
                    ClipTrimHandle(
                      clipId = clip.clipId,
                      isStartEdge = false,
                      edgeAnchorMs = clip.timelineEndMs,
                      edgeOffsetDp = startDp + widthDp,
                      trackYOffsetDp = trackYOffset,
                      trackRowHeight = trackRowHeight,
                      pxPerSecond = pxPerSecond,
                      inputMode = latestInputMode,
                      isPinchActive = isPinchGestureActive,
                      onGestureScrollLockChanged = setGestureScrollLock,
                      onBeginTrim = {
                        trimmingClipId = clip.clipId
                        trimmingIsStartEdge = false
                        trimInitialEdgeMs = clip.timelineEndMs
                        onBeginClipTrim()
                      },
                      onTrimEdge = { targetMs -> onTrimClipEdge(clip.clipId, false, targetMs) },
                      onEndTrim = {
                        trimmingClipId = null
                        trimmingIsStartEdge = null
                        trimInitialEdgeMs = null
                        onEndClipTrim()
                      },
                      onPointerInputDetected = onPointerInputDetected,
                    )
                  }
                }
              }
            }
          }
        }

        // Dynamic track creator bar (`+ Pista`) anchored below tracks inside vertical scroll
        var showAddTrackMenu by remember { mutableStateOf(false) }
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .height(footerHeight)
              .background(LiquidGlassSurface.copy(alpha = glass.panelAlpha))
              .padding(horizontal = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Start,
        ) {
          val addTrackCd = stringResource(R.string.cd_add_track)
          Box {
            Surface(
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .clip(RoundedCornerShape(8.dp))
                  .semantics { contentDescription = addTrackCd }
                  .clickable { showAddTrackMenu = true }
                  .testTag("add_track_button"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.Add,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = stringResource(R.string.action_add_track),
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }

            DropdownMenu(
              expanded = showAddTrackMenu,
              onDismissRequest = { showAddTrackMenu = false },
            ) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.track_add_audio_option)) },
                leadingIcon = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                onClick = {
                  showAddTrackMenu = false
                  onAddNewTrack(TrackType.AUDIO, false)
                },
                modifier = Modifier.testTag("add_track_option_AUDIO"),
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.track_add_overlay_option)) },
                leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null) },
                onClick = {
                  showAddTrackMenu = false
                  onAddNewTrack(TrackType.VIDEO, true)
                },
                modifier = Modifier.testTag("add_track_option_OVERLAY"),
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.track_add_adjustment_option)) },
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                onClick = {
                  showAddTrackMenu = false
                  onAddNewTrack(TrackType.ADJUSTMENT, false)
                },
                modifier = Modifier.testTag("add_track_option_ADJUSTMENT"),
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.track_add_subtitle_option)) },
                leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null) },
                onClick = {
                  showAddTrackMenu = false
                  onAddNewTrack(TrackType.SUBTITLE, false)
                },
                modifier = Modifier.testTag("add_track_option_SUBTITLE"),
              )
            }
          }
        }
        }
        if (showQuickInspector) {
          SpecularDivider()
          ContextualQuickInspectorBar(
            uiState = uiState,
            isClipAudioAvailable = { clip ->
              val isOverlayGraphic =
                clip.kind == ClipKind.VIDEO &&
                  (clip.videoConfig?.overlayKind == OverlayContentKind.IMAGE ||
                    clip.videoConfig?.overlayKind == OverlayContentKind.STICKER ||
                    clip.videoConfig?.overlayKind == OverlayContentKind.LOGO ||
                    !clip.videoConfig?.stickerId.isNullOrBlank() ||
                    clip.assetId?.let { assetById[it]?.type == MediaType.IMAGE } == true)
              when (clip.kind) {
                ClipKind.AUDIO -> true
                ClipKind.VIDEO ->
                  !isOverlayGraphic &&
                    (clip.assetId?.let { assetById[it]?.fingerprint?.hasAudio } != false) &&
                    isClipAudioAvailable(clip)
                else -> false
              }
            },
            onNudgeSelectedMarker = onNudgeSelectedMarker,
            onUpdateSelectedMarker = onUpdateSelectedMarker,
            onSnapSelectedMarkerToPlayhead = onSnapSelectedMarkerToPlayhead,
            onDeleteSelectedMarker = onDeleteSelectedMarker,
            onClearMarkerSelection = onClearMarkerSelection,
            onClearClipSelection = { onSelectClip(null) },
            onNudgeClipMove = onNudgeClipMove,
            onNudgeClipEnd = onNudgeClipEnd,
            onQuickSpeedChange = onQuickSpeedChange,
            onQuickLutStrengthChange = onQuickLutStrengthChange,
            onQuickOpacityChange = onQuickOpacityChange,
            onQuickCenterOverlay = onQuickCenterOverlay,
            onQuickAudioVolumeChange = onQuickAudioVolumeChange,
            onQuickAudioFadeChange = onQuickAudioFadeChange,
            onToggleClipMute = onToggleClipMute,
            onEditSubtitleInline = onEditSubtitleInline,
            onOpenFullInspector = onOpenFullInspector,
            onRevertSingleAiAdjustment = onRevertSingleAiAdjustment,
          )
        }
      }

      val gestureClip =
        (draggingClipId ?: trimmingClipId)?.let { id -> timeline.clips.firstOrNull { it.clipId == id } }
      val gestureMarker =
        draggingMarkerId?.let { id -> timeline.markers.firstOrNull { it.markerId == id } }
      val armedMoveClip = armedClipId?.let { id -> timeline.clips.firstOrNull { it.clipId == id } }
      val activeReorderTrack = reorderingTrackId?.let { id -> sortedTracks.firstOrNull { it.trackId == id } }
      val armedReorderTrack = armedTrackId?.let { id -> sortedTracks.firstOrNull { it.trackId == id } }
      if (gestureMarker != null || gestureClip != null || activeReorderTrack != null || armedMoveClip != null || armedReorderTrack != null) {
        val hudText =
          when {
            activeReorderTrack != null ->
              stringResource(R.string.label_reordering_track, activeReorderTrack.name)
            armedReorderTrack != null ->
              stringResource(R.string.label_move_armed_hint, armedReorderTrack.name)
            gestureMarker != null -> {
              val baseDelta = dragMarkerInitialMs?.let { gestureMarker.positionMs - it }
              val deltaLabel =
                if (baseDelta != null && baseDelta != 0L) {
                  val sign = if (baseDelta > 0L) "+" else "-"
                  " · Δ$sign${String.format(Locale.US, "%.2fs", abs(baseDelta) / 1000.0)}"
                } else {
                  ""
                }
              stringResource(
                R.string.label_marker_mode_active,
                "${gestureMarker.label} · ${formatTimecode(gestureMarker.positionMs)}$deltaLabel",
              )
            }
            gestureClip != null -> {
              val trackLabel = sortedTracks.firstOrNull { it.trackId == gestureClip.trackId }?.name.orEmpty()
              val rangeLabel =
                "${formatTimecode(gestureClip.timelineStartMs)} → ${formatTimecode(gestureClip.timelineEndMs)} · ${formatClipDurationBadge(gestureClip.durationMs)}"
              val deltaLabel =
                when {
                  trimmingClipId == gestureClip.clipId && trimInitialEdgeMs != null -> {
                    val curEdge =
                      if (trimmingIsStartEdge == true) gestureClip.timelineStartMs else gestureClip.timelineEndMs
                    val diff = curEdge - trimInitialEdgeMs!!
                    val edgePrefix = if (trimmingIsStartEdge == true) "IN" else "OUT"
                    val sign = if (diff >= 0L) "+" else "-"
                    " · $edgePrefix $sign${String.format(Locale.US, "%.2fs", abs(diff) / 1000.0)}"
                  }
                  draggingClipId == gestureClip.clipId && dragInitialClipStartMs != null -> {
                    val diff = gestureClip.timelineStartMs - dragInitialClipStartMs!!
                    val sign = if (diff >= 0L) "+" else "-"
                    " · Δ$sign${String.format(Locale.US, "%.2fs", abs(diff) / 1000.0)}"
                  }
                  else -> ""
                }
              val detail =
                if (trackLabel.isNotBlank()) "$rangeLabel$deltaLabel · $trackLabel" else "$rangeLabel$deltaLabel"
              if (draggingClipId == gestureClip.clipId) {
                stringResource(R.string.label_move_mode_active, detail)
              } else {
                detail
              }
            }
            armedMoveClip != null ->
              stringResource(R.string.label_move_armed_hint, armedMoveClip.label)
            else -> ""
          }
        if (hudText.isNotBlank()) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.90f)),
            shadowElevation = 6.dp,
            modifier =
              Modifier
                .align(Alignment.TopCenter)
                .padding(top = rulerHeight + 6.dp)
                .zIndex(5f)
                .testTag("timeline_gesture_hud_pill"),
          ) {
            Text(
              text = hudText,
              style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        }
      }

      val isTrackHeightModified = abs(ergonomics.trackHeightScale - 1.0f) > 0.02f
      val isZoomModified =
        abs(ergonomics.zoomScale - 1.0f) > 0.02f || isTrackHeightModified || isPinchGestureActive
      val zoomPct = (ergonomics.zoomScale * 100f).roundToInt()
      val trackHeightPct = (ergonomics.trackHeightScale * 100f).roundToInt()
      val resetCd = stringResource(R.string.cd_reset_zoom)
      val fitCd = stringResource(R.string.cd_fit_zoom)

      Row(
        modifier =
          Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 8.dp, bottom = if (showQuickInspector) 56.dp else 6.dp)
            .zIndex(4f),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val zoomPillAlpha = (glass.elevatedAlpha + 0.04f).coerceIn(0.38f, 0.55f)
        Surface(
          color = LiquidGlassSurface.copy(alpha = zoomPillAlpha),
          shape = RoundedCornerShape(999.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          shadowElevation = 2.dp,
          modifier =
            Modifier
              .minimumInteractiveComponentSize()
              .pointerHoverIcon(PointerIcon.Hand)
              .clip(RoundedCornerShape(999.dp))
              .clickable {
                lastPinchFocalViewportX = trackViewportWidthPx * 0.35f
                onZoomBy(0.83f)
              }
              .testTag("timeline_zoom_out_button"),
        ) {
          Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Default.ZoomOut,
              contentDescription = stringResource(R.string.cd_zoom_out_timeline),
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(15.dp),
            )
          }
        }

        Surface(
          color = LiquidGlassSurface.copy(alpha = zoomPillAlpha),
          shape = RoundedCornerShape(999.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          shadowElevation = 2.dp,
          modifier =
            Modifier
              .minimumInteractiveComponentSize()
              .pointerHoverIcon(PointerIcon.Hand)
              .clip(RoundedCornerShape(999.dp))
              .clickable {
                lastPinchFocalViewportX = trackViewportWidthPx * 0.35f
                onZoomBy(1.20f)
              }
              .testTag("timeline_zoom_in_button"),
        ) {
          Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Default.ZoomIn,
              contentDescription = stringResource(R.string.cd_zoom_in_timeline),
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(15.dp),
            )
          }
        }

        if (isZoomModified) {
          Surface(
            color = LiquidGlassElevated.copy(alpha = zoomPillAlpha),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
            shadowElevation = 2.dp,
            modifier =
              Modifier
                .minimumInteractiveComponentSize()
                .pointerHoverIcon(PointerIcon.Hand)
                .clip(RoundedCornerShape(999.dp))
                .semantics { contentDescription = resetCd }
                .clickable {
                  val resetAll = onResetZoomAndHeight
                  if (resetAll != null) {
                    resetAll()
                  } else {
                    onSetZoom?.invoke(1.0f) ?: onZoomBy(1.0f / ergonomics.zoomScale.coerceAtLeast(0.1f))
                    onSetTrackHeightScale?.invoke(1.0f)
                  }
                }
                .testTag("timeline_zoom_reset_pill"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Default.RestartAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
              )
              val zoomLabel = stringResource(R.string.label_timeline_zoom_badge, zoomPct)
              val badgeText =
                if (isTrackHeightModified) {
                  "$zoomLabel · ${stringResource(R.string.label_track_height_badge, trackHeightPct)}"
                } else {
                  zoomLabel
                }
              Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        Surface(
          color = LiquidGlassSurface.copy(alpha = zoomPillAlpha),
          shape = RoundedCornerShape(999.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          shadowElevation = 2.dp,
          modifier =
            Modifier
              .minimumInteractiveComponentSize()
              .pointerHoverIcon(PointerIcon.Hand)
              .clip(RoundedCornerShape(999.dp))
              .semantics { contentDescription = fitCd }
              .clickable {
                fitScrollResetPending = true
                coroutineScope.launch { horizontalScroll.scrollTo(0) }
                onFitZoom(trackViewportWidthDp.value)
              }
              .testTag("timeline_zoom_fit_pill"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Default.FitScreen,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = stringResource(R.string.action_fit_zoom),
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}

private enum class MoveGateOutcome {
  UNLOCKED_LONG_PRESS,
  SINGLE_TAP_UP,
  SINGLE_TOUCH_SCROLL,
  ABORTED,
}

@Composable
private fun TimelineBeatGridCanvas(
  totalMs: Long,
  startInsetPx: Float,
  gridColor: Color,
  subGridColor: Color,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier) {
    val contentWidth = (size.width - startInsetPx).coerceAtLeast(1f)
    val pxPerSecond = contentWidth / (totalMs.coerceAtLeast(1L) / 1000f)
    val (majorStepMs, subDivisions) =
      when {
        pxPerSecond >= 240f -> 500L to 5
        pxPerSecond >= 115f -> 1_000L to 5
        pxPerSecond >= 55f -> 2_000L to 4
        pxPerSecond >= 26f -> 5_000L to 5
        else -> 10_000L to 5
      }

    drawLine(
      color = gridColor.copy(alpha = (gridColor.alpha * 1.8f).coerceAtMost(0.45f)),
      start = Offset(startInsetPx, 0f),
      end = Offset(startInsetPx, size.height),
      strokeWidth = 1.4f,
    )

    var currentMs = majorStepMs
    while (currentMs <= totalMs) {
      val majorX = startInsetPx + (currentMs / 1000f) * pxPerSecond
      drawLine(
        color = gridColor,
        start = Offset(majorX, 0f),
        end = Offset(majorX, size.height),
        strokeWidth = 1f,
      )
      for (sub in 1 until subDivisions) {
        val subMs = currentMs - majorStepMs + (majorStepMs * sub / subDivisions)
        if (subMs in 1L until totalMs) {
          val subX = startInsetPx + (subMs / 1000f) * pxPerSecond
          drawLine(
            color = subGridColor,
            start = Offset(subX, 0f),
            end = Offset(subX, size.height),
            strokeWidth = 0.8f,
          )
        }
      }
      currentMs += majorStepMs
    }
  }
}

@Composable
private fun TimeRulerCanvas(
  totalMs: Long,
  playheadMs: Long,
  hoverMs: Long?,
  startInsetPx: Float,
  playheadColor: Color,
  hoverColor: Color,
  majorTickColor: Color,
  minorTickColor: Color,
  labelColor: Color,
  modifier: Modifier = Modifier,
) {
  val textMeasurer = rememberTextMeasurer()
  val glass = LocalGlassSurfaceConfig.current
  val labelStyle =
    StudioTabularTypography.rulerTick.copy(
      fontSize = 9.5.sp,
      color = labelColor,
    )

  Canvas(modifier = modifier) {
    val contentWidth = (size.width - startInsetPx).coerceAtLeast(1f)
    val pxPerSecond = contentWidth / (totalMs / 1000f)

    val (majorStepMs, subDivisions) =
      when {
        pxPerSecond >= 240f -> 500L to 5
        pxPerSecond >= 115f -> 1_000L to 5
        pxPerSecond >= 55f -> 2_000L to 4
        pxPerSecond >= 26f -> 5_000L to 5
        else -> 10_000L to 5
      }

    var currentMs = 0L
    while (currentMs <= totalMs) {
      val majorX = startInsetPx + (currentMs / 1000f) * pxPerSecond
      drawLine(
        color = majorTickColor,
        start = Offset(majorX, size.height * 0.42f),
        end = Offset(majorX, size.height),
        strokeWidth = 1.8f,
      )

      val labelText = formatRulerTimeLabel(currentMs, includeTenths = majorStepMs < 1_000L)
      val measured = textMeasurer.measure(labelText, style = labelStyle)
      val drawX = (majorX + 4f).coerceAtMost((size.width - measured.size.width).coerceAtLeast(0f))
      if (majorX + measured.size.width + 4f <= size.width + 12f) {
        drawText(
          textLayoutResult = measured,
          topLeft = Offset(drawX, 3f),
        )
      }

      if (currentMs < totalMs) {
        for (sub in 1 until subDivisions) {
          val subMs = currentMs + (majorStepMs * sub / subDivisions)
          if (subMs <= totalMs) {
            val subX = startInsetPx + (subMs / 1000f) * pxPerSecond
            val isMid = subDivisions % 2 == 0 && sub == subDivisions / 2
            drawLine(
              color = if (isMid) majorTickColor.copy(alpha = 0.65f) else minorTickColor,
              start = Offset(subX, size.height * (if (isMid) 0.60f else 0.76f)),
              end = Offset(subX, size.height),
              strokeWidth = if (isMid) 1.3f else 1f,
            )
          }
        }
      }
      currentMs += majorStepMs
    }

    if (hoverMs != null) {
      val hoverX = startInsetPx + (hoverMs / 1000f) * pxPerSecond
      drawLine(
        color = hoverColor,
        start = Offset(hoverX, 0f),
        end = Offset(hoverX, size.height),
        strokeWidth = 2f,
      )
    }

    val playheadX = startInsetPx + (playheadMs / 1000f) * pxPerSecond
    if (glass.enableBlurAndGlow) {
      drawLine(
        color = playheadColor.copy(alpha = 0.16f),
        start = Offset(playheadX, 0f),
        end = Offset(playheadX, size.height),
        strokeWidth = 14f,
      )
    }
    drawLine(
      color = playheadColor.copy(alpha = 0.30f),
      start = Offset(playheadX, 0f),
      end = Offset(playheadX, size.height),
      strokeWidth = 7f,
    )
    drawLine(
      color = playheadColor,
      start = Offset(playheadX, 0f),
      end = Offset(playheadX, size.height),
      strokeWidth = 2.5f,
    )
  }
}

@Composable
private fun PlayheadRulerHandle(
  playheadOffsetDp: Dp,
  playheadMs: Long,
  pxPerSecond: Float,
  inputMode: InputDeviceMode,
  isPinchActive: Boolean,
  yieldToMarker: Boolean = false,
  playheadColor: Color,
  outlineColor: Color,
  onGestureScrollLockChanged: (Boolean) -> Unit,
  onBeginScrub: () -> Unit,
  onScrubPlayhead: (Long) -> Unit,
  onEndScrub: () -> Unit,
  onPointerInputDetected: (InputDeviceMode) -> Unit,
) {
  val latestPlayheadMs by rememberUpdatedState(playheadMs)
  val latestPxPerSecond by rememberUpdatedState(pxPerSecond)
  val latestInputMode by rememberUpdatedState(inputMode)
  val latestPinchActive by rememberUpdatedState(isPinchActive)
  val latestOnGestureScrollLockChanged by rememberUpdatedState(onGestureScrollLockChanged)
  val latestOnBeginScrub by rememberUpdatedState(onBeginScrub)
  val latestOnScrubPlayhead by rememberUpdatedState(onScrubPlayhead)
  val latestOnEndScrub by rememberUpdatedState(onEndScrub)
  val latestOnPointerInputDetected by rememberUpdatedState(onPointerInputDetected)
  var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var isDragging by remember { mutableStateOf(false) }
  val handleDesc = stringResource(R.string.cd_playhead_handle)

  Box(
    modifier =
      Modifier
        .offset(x = playheadOffsetDp - 24.dp)
        .width(48.dp)
        .height(24.dp)
        .zIndex(if (yieldToMarker) 1.5f else 3f)
        .onGloballyPositioned { handleCoords = it }
        .semantics { contentDescription = handleDesc }
        .then(
          if (yieldToMarker) {
            Modifier
          } else {
            Modifier.pointerInput(Unit) {
              awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (latestPinchActive) return@awaitEachGesture
            latestOnPointerInputDetected(InputDeviceMode.fromPointerType(down.type))
            latestOnGestureScrollLockChanged(true)
            val coordsAtStart = handleCoords
            val startRootX =
              if (coordsAtStart != null && coordsAtStart.isAttached) {
                coordsAtStart.positionInRoot().x + down.position.x
              } else {
                down.position.x
              }
            val startMs = latestPlayheadMs
            var didActivateDrag = false
            var lastDispatchedMs = Long.MIN_VALUE

            try {
              val afterSlop =
                awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                  if (!latestPinchActive && !change.isConsumed && currentEvent.changes.count { it.pressed } <= 1) {
                    didActivateDrag = true
                    isDragging = true
                    latestOnBeginScrub()
                    change.consume()
                  }
                }

              if (afterSlop != null && didActivateDrag && !latestPinchActive) {
                horizontalDrag(afterSlop.id) { change ->
                  if (latestPinchActive || change.isConsumed || currentEvent.changes.count { it.pressed } > 1) {
                    return@horizontalDrag
                  }
                  latestOnPointerInputDetected(InputDeviceMode.fromPointerType(change.type))
                  change.consume()
                  val currentCoords = handleCoords
                  val currentRootX =
                    if (currentCoords != null && currentCoords.isAttached) {
                      currentCoords.positionInRoot().x + change.position.x
                    } else {
                      change.position.x
                    }
                  val deltaPx = currentRootX - startRootX
                  val deltaMs =
                    TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
                      deltaPx = deltaPx,
                      pxPerSecond = latestPxPerSecond,
                      inputMode = latestInputMode,
                    )
                  val targetMs = (startMs + deltaMs).coerceAtLeast(0L)
                  if (targetMs != lastDispatchedMs) {
                    lastDispatchedMs = targetMs
                    latestOnScrubPlayhead(targetMs)
                  }
                }
              }
                } finally {
                  isDragging = false
                  if (didActivateDrag) {
                    latestOnEndScrub()
                  }
                  latestOnGestureScrollLockChanged(false)
                }
              }
            }
          }
        )
        .testTag("timeline_playhead_handle"),
    contentAlignment = Alignment.TopCenter,
  ) {
    Canvas(modifier = Modifier.padding(top = 2.dp).size(width = 24.dp, height = 22.dp)) {
      val w = size.width
      val h = size.height
      val capBottom = h * 0.62f
      val shieldPath =
        Path().apply {
          moveTo(3f, 0f)
          lineTo(w - 3f, 0f)
          lineTo(w - 3f, capBottom)
          lineTo(w * 0.5f, h)
          lineTo(3f, capBottom)
          close()
        }
      drawPath(
        path = shieldPath,
        brush =
          Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.92f), playheadColor),
          ),
      )
      drawPath(
        path = shieldPath,
        color = outlineColor,
        style = Stroke(width = if (isDragging) 3f else 1.8f),
      )
      drawLine(
        color = outlineColor,
        start = Offset(w * 0.5f, 3.5f),
        end = Offset(w * 0.5f, capBottom - 2f),
        strokeWidth = 2f,
      )
    }
  }
}

@Composable
private fun MarkerPin(
  marker: TimelineMarker,
  color: Color,
  offsetX: Dp,
  rulerHeight: Dp,
  isSelected: Boolean = false,
  pxPerSecond: Float = 150f,
  inputMode: InputDeviceMode = InputDeviceMode.TOUCH,
  isPinchActive: Boolean = false,
  onGestureScrollLockChanged: (Boolean) -> Unit = {},
  onClick: () -> Unit,
  onBeginDrag: () -> Unit = {},
  onDragMove: (Long) -> Unit = {},
  onEndDrag: () -> Unit = {},
  onPointerInputDetected: (InputDeviceMode) -> Unit = {},
) {
  val haptic = LocalHapticFeedback.current
  val latestMarkerPos by rememberUpdatedState(marker.positionMs)
  val latestPxPerSecond by rememberUpdatedState(pxPerSecond)
  val latestInputMode by rememberUpdatedState(inputMode)
  val latestPinchActive by rememberUpdatedState(isPinchActive)
  val latestOnBeginDrag by rememberUpdatedState(onBeginDrag)
  val latestOnDragMove by rememberUpdatedState(onDragMove)
  val latestOnEndDrag by rememberUpdatedState(onEndDrag)
  val latestOnClick by rememberUpdatedState(onClick)
  val latestOnLock by rememberUpdatedState(onGestureScrollLockChanged)
  val latestOnPointerInput by rememberUpdatedState(onPointerInputDetected)
  var pinCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var isDragging by remember { mutableStateOf(false) }
  val markerCd = stringResource(R.string.cd_drag_marker)

  Box(
    modifier =
      Modifier
        .offset(
          x = (offsetX - 24.dp).coerceAtLeast(0.dp),
          y = (rulerHeight - 22.dp).coerceAtLeast(14.dp),
        )
        .width(48.dp)
        .height(22.dp)
        .zIndex(if (isDragging || isSelected) 3.5f else 2f)
        .pointerHoverIcon(PointerIcon.Hand)
        .onGloballyPositioned { pinCoords = it }
        .semantics { contentDescription = markerCd }
        .clickable(enabled = !isPinchActive, onClick = latestOnClick)
        .pointerInput(marker.markerId) {
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (latestPinchActive) return@awaitEachGesture
            latestOnPointerInput(InputDeviceMode.fromPointerType(down.type))
            latestOnLock(true)
            val coordsAtStart = pinCoords
            val startRootX =
              if (coordsAtStart != null && coordsAtStart.isAttached) {
                coordsAtStart.positionInRoot().x + down.position.x
              } else {
                down.position.x
              }
            val initialPosMs = latestMarkerPos
            var didActivate = false
            var lastDispatchedMs = Long.MIN_VALUE

            try {
              val afterSlop =
                awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                  if (!latestPinchActive && !change.isConsumed && currentEvent.changes.count { it.pressed } <= 1) {
                    didActivate = true
                    isDragging = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnBeginDrag()
                    change.consume()
                  }
                }
              if (afterSlop != null && didActivate && !latestPinchActive) {
                horizontalDrag(afterSlop.id) { change ->
                  if (latestPinchActive || change.isConsumed || currentEvent.changes.count { it.pressed } > 1) {
                    return@horizontalDrag
                  }
                  latestOnPointerInput(InputDeviceMode.fromPointerType(change.type))
                  change.consume()
                  val currentCoords = pinCoords
                  val currentRootX =
                    if (currentCoords != null && currentCoords.isAttached) {
                      currentCoords.positionInRoot().x + change.position.x
                    } else {
                      change.position.x
                    }
                  val deltaPx = currentRootX - startRootX
                  val deltaMs =
                    TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
                      deltaPx = deltaPx,
                      pxPerSecond = latestPxPerSecond,
                      inputMode = latestInputMode,
                      directDrag = true,
                    )
                  val targetMs = (initialPosMs + deltaMs).coerceAtLeast(0L)
                  if (targetMs != lastDispatchedMs) {
                    lastDispatchedMs = targetMs
                    latestOnDragMove(targetMs)
                  }
                }
              }
            } finally {
              isDragging = false
              if (didActivate) {
                latestOnEndDrag()
              }
              latestOnLock(false)
            }
          }
        }
        .testTag("marker_pin_${marker.markerId}"),
    contentAlignment = Alignment.BottomCenter,
  ) {
    Box(
      modifier =
        Modifier
          .padding(bottom = 3.dp)
          .size(if (isDragging || isSelected) 18.dp else 15.dp)
          .clip(CircleShape)
          .background(color)
          .border(
            width = if (isDragging || isSelected) 2.dp else 1.5.dp,
            color = if (isDragging || isSelected) StudioElectricCyan else MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = CircleShape,
          ),
    )
  }
}

@Composable
private fun TrackHeaderCell(
  track: Track,
  trackIndex: Int,
  totalTracks: Int,
  headerWidth: Dp,
  trackStepPx: Float,
  isPinchActive: Boolean,
  isReordering: Boolean,
  isMoveArmed: Boolean = false,
  isTrackSelected: Boolean,
  canRemove: Boolean = false,
  clipCount: Int = 0,
  onToggleMute: () -> Unit,
  onToggleSolo: () -> Unit,
  onToggleLocked: () -> Unit,
  onToggleVisible: () -> Unit,
  onAddAtPlayhead: () -> Unit,
  onDuplicateTrack: () -> Unit = {},
  onRemoveTrack: (reassignClips: Boolean) -> Unit = {},
  onGestureScrollLockChanged: (Boolean) -> Unit,
  onArmedStateChanged: (Boolean) -> Unit = {},
  onReorderingStateChanged: (Boolean) -> Unit,
  onMoveTrackToIndex: (Int) -> Unit,
  onPointerInputDetected: (InputDeviceMode) -> Unit,
) {
  val accent = trackAccentColor(track)
  val icon =
    when {
      track.type == TrackType.VIDEO && track.isOverlay -> Icons.Default.Layers
      track.type == TrackType.VIDEO -> Icons.Default.Videocam
      track.type == TrackType.AUDIO -> Icons.Default.MusicNote
      track.type == TrackType.SUBTITLE -> Icons.Default.Subtitles
      else -> Icons.Default.Tune
    }
  val hasAudioControls = track.type == TrackType.VIDEO || track.type == TrackType.AUDIO
  val hasVisibilityControl =
    track.type == TrackType.VIDEO ||
      track.type == TrackType.SUBTITLE ||
      track.type == TrackType.ADJUSTMENT
  val addAtPlayheadCd = stringResource(R.string.cd_track_add_at_playhead)
  val reorderCd = stringResource(R.string.cd_track_reorder)
  val haptic = LocalHapticFeedback.current
  val latestTrackIndex by rememberUpdatedState(trackIndex)
  val latestTotalTracks by rememberUpdatedState(totalTracks)
  val latestTrackStepPx by rememberUpdatedState(trackStepPx)
  val latestPinchActive by rememberUpdatedState(isPinchActive)
  val latestIsMoveArmed by rememberUpdatedState(isMoveArmed)
  val latestOnGestureScrollLockChanged by rememberUpdatedState(onGestureScrollLockChanged)
  val latestOnArmedStateChanged by rememberUpdatedState(onArmedStateChanged)
  val latestOnReorderingChanged by rememberUpdatedState(onReorderingStateChanged)
  val latestOnMoveTrack by rememberUpdatedState(onMoveTrackToIndex)
  val latestOnPointerInputDetected by rememberUpdatedState(onPointerInputDetected)
  var dragHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  val headerScale by animateFloatAsState(
    targetValue = if (isReordering || isMoveArmed) 1.02f else 1f,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "track_header_scale",
  )

  Row(
    modifier =
      Modifier
        .width(headerWidth)
        .fillMaxHeight()
        .graphicsLayer {
          scaleX = headerScale
          scaleY = headerScale
        }
        .then(
          if (isReordering || isMoveArmed) {
            Modifier
              .shadow(if (isReordering) 6.dp else 3.dp, RoundedCornerShape(4.dp))
              .border(
                width = if (isReordering) 2.dp else 1.5.dp,
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(4.dp),
              )
          } else {
            Modifier
          },
        )
        .background(
          when {
            isReordering -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.54f)
            isMoveArmed -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            isTrackSelected -> LiquidGlassElevated.copy(alpha = LocalGlassSurfaceConfig.current.elevatedAlpha)
            else -> LiquidGlassSurface.copy(alpha = LocalGlassSurfaceConfig.current.panelAlpha)
          },
        ),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier =
        Modifier
          .width(if (isReordering || isMoveArmed || isTrackSelected) 4.dp else 3.dp)
          .fillMaxHeight()
          .background(if (isReordering || isMoveArmed) MaterialTheme.colorScheme.primary else accent),
    )

    if (totalTracks > 1) {
      val handleWidth =
        when {
          headerWidth >= 136.dp -> 32.dp
          headerWidth >= 120.dp -> 28.dp
          headerWidth >= 104.dp -> 22.dp
          else -> 18.dp
        }
      Box(
        modifier =
          Modifier
            .width(handleWidth)
            .fillMaxHeight()
            .onGloballyPositioned { dragHandleCoords = it }
            .semantics { contentDescription = reorderCd }
            .pointerInput(track.trackId) {
              var lastTapUpTimeMs = Long.MIN_VALUE
              var lastTapUpRootY = 0f
              awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (latestPinchActive || latestTotalTracks <= 1) return@awaitEachGesture
                latestOnPointerInputDetected(InputDeviceMode.fromPointerType(down.type))
                val coordsAtStart = dragHandleCoords
                val startRootY =
                  if (coordsAtStart != null && coordsAtStart.isAttached) {
                    coordsAtStart.positionInRoot().y + down.position.y
                  } else {
                    down.position.y
                  }
                val doubleTapSlop = (viewConfiguration.touchSlop * 2.5f).coerceAtLeast(36f)
                val isDoubleTapDown =
                  lastTapUpTimeMs != Long.MIN_VALUE &&
                    (down.uptimeMillis - lastTapUpTimeMs) in 0L..viewConfiguration.doubleTapTimeoutMillis &&
                    abs(startRootY - lastTapUpRootY) <= doubleTapSlop
                var moveUnlocked = isDoubleTapDown || latestIsMoveArmed
                var unlockedViaLongPress = false

                if (moveUnlocked) {
                  latestOnGestureScrollLockChanged(true)
                  latestOnArmedStateChanged(true)
                  if (isDoubleTapDown) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                  }
                } else {
                  var liftedTimeMs = down.uptimeMillis
                  val gateOutcome =
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                      while (true) {
                        val event = awaitPointerEvent()
                        if (latestPinchActive || event.changes.count { it.pressed } > 1) {
                          return@withTimeoutOrNull MoveGateOutcome.ABORTED
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (change == null) return@withTimeoutOrNull MoveGateOutcome.ABORTED
                        if (!change.pressed) {
                          liftedTimeMs = change.uptimeMillis
                          return@withTimeoutOrNull MoveGateOutcome.SINGLE_TAP_UP
                        }
                        if (change.isConsumed) return@withTimeoutOrNull MoveGateOutcome.ABORTED
                        val curCoords = dragHandleCoords
                        val curRootY =
                          if (curCoords != null && curCoords.isAttached) {
                            curCoords.positionInRoot().y + change.position.y
                          } else {
                            change.position.y
                          }
                        if (abs(curRootY - startRootY) > viewConfiguration.touchSlop) {
                          return@withTimeoutOrNull MoveGateOutcome.SINGLE_TOUCH_SCROLL
                        }
                      }
                      @Suppress("UNREACHABLE_CODE")
                      MoveGateOutcome.ABORTED
                    } ?: MoveGateOutcome.UNLOCKED_LONG_PRESS

                  when (gateOutcome) {
                    MoveGateOutcome.UNLOCKED_LONG_PRESS -> {
                      moveUnlocked = true
                      unlockedViaLongPress = true
                      latestOnGestureScrollLockChanged(true)
                      latestOnArmedStateChanged(true)
                      haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    MoveGateOutcome.SINGLE_TAP_UP -> {
                      lastTapUpTimeMs = liftedTimeMs
                      lastTapUpRootY = startRootY
                      return@awaitEachGesture
                    }
                    MoveGateOutcome.SINGLE_TOUCH_SCROLL,
                    MoveGateOutcome.ABORTED,
                    -> return@awaitEachGesture
                  }
                }

                val startIdx = latestTrackIndex
                var lastDispatchedIdx = startIdx
                var didActivate = false
                val dragSlop = (viewConfiguration.touchSlop * 0.35f).coerceAtLeast(3f)
                try {
                  do {
                    val event = awaitPointerEvent()
                    if (latestPinchActive || event.changes.count { it.pressed } > 1) break
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null || !change.pressed) break
                    val curCoords = dragHandleCoords
                    val curRootY =
                      if (curCoords != null && curCoords.isAttached) {
                        curCoords.positionInRoot().y + change.position.y
                      } else {
                        change.position.y
                      }
                    val deltaY = curRootY - startRootY
                    if (!didActivate && abs(deltaY) > dragSlop) {
                      didActivate = true
                      haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                      latestOnReorderingChanged(true)
                    }
                    if (didActivate) {
                      change.consume()
                      val rowShift = (deltaY / latestTrackStepPx).roundToInt()
                      val targetIdx = (startIdx + rowShift).coerceIn(0, (latestTotalTracks - 1).coerceAtLeast(0))
                      if (targetIdx != lastDispatchedIdx) {
                        lastDispatchedIdx = targetIdx
                        latestOnMoveTrack(targetIdx)
                      }
                    }
                  } while (event.changes.any { it.pressed })
                } finally {
                  if (didActivate) {
                    latestOnReorderingChanged(false)
                    latestOnArmedStateChanged(false)
                    lastTapUpTimeMs = Long.MIN_VALUE
                  } else if (isDoubleTapDown) {
                    latestOnArmedStateChanged(true)
                    lastTapUpTimeMs = Long.MIN_VALUE
                  } else if (unlockedViaLongPress || latestIsMoveArmed) {
                    latestOnArmedStateChanged(false)
                  }
                  latestOnGestureScrollLockChanged(false)
                }
              }
            }
            .testTag("track_drag_handle_${track.trackId}"),
        contentAlignment = Alignment.Center,
      ) {
        Box(
          modifier =
            Modifier
              .width(24.dp)
              .height(36.dp)
              .clip(RoundedCornerShape(6.dp))
              .background(
                when {
                  isReordering -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                  isMoveArmed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                  else -> Color.Transparent
                },
              ),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Default.DragIndicator,
            contentDescription = null,
            tint =
              if (isReordering || isMoveArmed) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
              },
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }

    Column(
      modifier = Modifier.weight(1f).fillMaxHeight().padding(end = 4.dp, top = 4.dp, bottom = 4.dp),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      val topActionSize = if (headerWidth >= 120.dp) 21.dp else 18.dp
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (headerWidth >= 120.dp) 4.dp else 2.dp),
      ) {
        Surface(
          color = accent.copy(alpha = 0.16f),
          shape = RoundedCornerShape(4.dp),
          modifier = Modifier.size(18.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = track.name,
              tint = accent,
              modifier = Modifier.size(11.dp),
            )
          }
        }
        Text(
          text = track.name,
          style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
          fontWeight = if (isTrackSelected || isReordering) FontWeight.Bold else FontWeight.SemiBold,
          color = if (isTrackSelected || isReordering) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        if (isReordering || isMoveArmed) {
          Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.testTag("track_move_active_badge_${track.trackId}"),
          ) {
            Text(
              text = stringResource(R.string.badge_move_unlocked),
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp),
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.onPrimary,
              maxLines = 1,
              modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
            )
          }
        }
        if (!track.isLocked && track.type != TrackType.SUBTITLE) {
          Surface(
            color = accent.copy(alpha = 0.16f),
            shape = RoundedCornerShape(5.dp),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
            modifier =
              Modifier
                .size(topActionSize)
                .clip(RoundedCornerShape(5.dp))
                .semantics { contentDescription = addAtPlayheadCd }
                .clickable(onClick = onAddAtPlayhead)
                .testTag("track_add_button_${track.trackId}"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(12.dp),
              )
            }
          }
        }
        TrackHeaderIconToggle(
          icon = Icons.Default.ContentCopy,
          contentDescription = stringResource(R.string.cd_track_duplicate),
          active = false,
          activeColor = accent,
          size = topActionSize,
          onClick = onDuplicateTrack,
          tag = "track_duplicate_button_${track.trackId}",
        )
        if (canRemove) {
          var showDeleteTrackMenu by remember { mutableStateOf(false) }
          Box {
            TrackHeaderIconToggle(
              icon = Icons.Default.DeleteOutline,
              contentDescription = stringResource(R.string.cd_track_delete),
              active = false,
              activeColor = MaterialTheme.colorScheme.error,
              size = topActionSize,
              onClick = {
                if (clipCount == 0) {
                  onRemoveTrack(false)
                } else {
                  showDeleteTrackMenu = true
                }
              },
              tag = "track_delete_button_${track.trackId}",
            )
            DropdownMenu(
              expanded = showDeleteTrackMenu,
              onDismissRequest = { showDeleteTrackMenu = false },
            ) {
              DropdownMenuItem(
                text = { Text(stringResource(R.string.track_delete_drop_clips)) },
                onClick = {
                  showDeleteTrackMenu = false
                  onRemoveTrack(false)
                },
                modifier = Modifier.testTag("track_delete_drop_${track.trackId}"),
              )
              DropdownMenuItem(
                text = { Text(stringResource(R.string.track_delete_reassign_clips)) },
                onClick = {
                  showDeleteTrackMenu = false
                  onRemoveTrack(true)
                },
                modifier = Modifier.testTag("track_delete_reassign_${track.trackId}"),
              )
            }
          }
        }
      }

      val toggleSize =
        when {
          headerWidth >= 136.dp -> 22.dp
          headerWidth >= 120.dp -> 20.dp
          headerWidth >= 104.dp -> 18.dp
          else -> 16.dp
        }
      Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
          horizontalArrangement = Arrangement.spacedBy(if (headerWidth >= 120.dp) 3.dp else 2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TrackHeaderIconToggle(
            icon = if (track.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
            contentDescription = stringResource(R.string.cd_track_lock),
            active = track.isLocked,
            activeColor = LocalTrackColors.current.markerAmber,
            size = toggleSize,
            onClick = onToggleLocked,
            tag = "lock_${track.trackId}",
          )

          if (hasVisibilityControl) {
            TrackHeaderIconToggle(
              icon = if (track.isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
              contentDescription = stringResource(R.string.cd_track_visibility),
              active = !track.isVisible,
              activeColor = MaterialTheme.colorScheme.error,
              size = toggleSize,
              onClick = onToggleVisible,
              tag = "visibility_${track.trackId}",
            )
          }

          if (hasAudioControls) {
            TrackHeaderIconToggle(
              icon =
                if (track.isMuted) {
                  Icons.AutoMirrored.Filled.VolumeOff
                } else {
                  Icons.AutoMirrored.Filled.VolumeUp
                },
              contentDescription = stringResource(R.string.cd_track_mute),
              active = track.isMuted,
              activeColor = MaterialTheme.colorScheme.error,
              size = toggleSize,
              onClick = onToggleMute,
              tag = "mute_${track.trackId}",
            )
            TrackHeaderTextToggle(
              label = "S",
              contentDescription = stringResource(R.string.cd_track_solo),
              active = track.isSolo,
              activeColor = LocalTrackColors.current.subtitleTrack,
              size = toggleSize,
              onClick = onToggleSolo,
              tag = "solo_${track.trackId}",
            )
          }
        }
      }
    }

    Box(
      modifier =
        Modifier
          .width(1.dp)
          .fillMaxHeight()
          .background(MaterialTheme.colorScheme.outlineVariant),
    )
  }
}

@Composable
private fun TrackHeaderIconToggle(
  icon: ImageVector,
  contentDescription: String,
  active: Boolean,
  activeColor: Color,
  size: Dp = 22.dp,
  onClick: () -> Unit,
  tag: String,
) {
  Surface(
    color =
      if (active) {
        activeColor.copy(alpha = 0.22f)
      } else {
        MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.65f)
      },
    shape = RoundedCornerShape(5.dp),
    border =
      if (active) {
        BorderStroke(1.dp, activeColor.copy(alpha = 0.85f))
      } else {
        null
      },
    modifier =
      Modifier
        .size(size)
        .clip(RoundedCornerShape(5.dp))
        .clickable(onClick = onClick)
        .testTag(tag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
        modifier = Modifier.size(12.dp),
      )
    }
  }
}

@Composable
private fun TrackHeaderTextToggle(
  label: String,
  contentDescription: String,
  active: Boolean,
  activeColor: Color,
  size: Dp = 22.dp,
  onClick: () -> Unit,
  tag: String,
) {
  Surface(
    color =
      if (active) {
        activeColor.copy(alpha = 0.22f)
      } else {
        MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.65f)
      },
    shape = RoundedCornerShape(5.dp),
    border =
      if (active) {
        BorderStroke(1.dp, activeColor.copy(alpha = 0.85f))
      } else {
        null
      },
    modifier =
      Modifier
        .size(size)
        .clip(RoundedCornerShape(5.dp))
        .semantics { this.contentDescription = contentDescription }
        .clickable(onClick = onClick)
        .testTag(tag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
        fontWeight = FontWeight.Bold,
        color = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
      )
    }
  }
}

private class ActiveClipDragSession(
  val clipId: String,
  val pointerId: PointerId,
  val expectedTrackType: TrackType,
  val startClipMs: Long,
  val startTrackIndex: Int,
  val startRootPos: Offset,
  val startScrollX: Int,
  val startScrollY: Int,
  var currentRootPos: Offset,
  var activeTargetTrackId: String,
  var lastDispatchedStartMs: Long = Long.MIN_VALUE,
  var lastDispatchedTrackId: String? = null,
  var edgeArmState: TimelineErgonomicsHelper.DragEdgeArmState = TimelineErgonomicsHelper.DragEdgeArmState(),
)

private class DragAutoScrollCoordinator {
  val pointerRootPositions = HashMap<PointerId, Offset>(4)
  var session: ActiveClipDragSession? = null
  var visualTotalDeltaYPx by mutableFloatStateOf(0f)
  var dragStartTrackIdx by mutableIntStateOf(0)
}

@Composable
private fun ClipBlock(
  clip: TimelineClip,
  trackIndex: Int,
  sortedTracks: List<Track>,
  trackYOffsetDp: Dp = 0.dp,
  laneAlpha: Float = 1f,
  isSelected: Boolean,
  isDragging: Boolean,
  isMoveArmed: Boolean = false,
  isTrackLocked: Boolean,
  isOverlayTrack: Boolean = false,
  isTrackAudible: Boolean,
  trackVolume: Float,
  duckingWindows: List<DuckingWindow>,
  alignedMarkers: List<TimelineMarker> = emptyList(),
  hasLinkedAudio: Boolean = true,
  isAiModified: Boolean = false,
  startDp: Dp,
  widthDp: Dp,
  trackRowHeight: Dp = DEFAULT_TRACK_ROW_HEIGHT,
  trackStepPx: Float = 96f,
  pxPerSecondDp: Dp,
  pxPerSecond: Float = 150f,
  inputMode: InputDeviceMode = InputDeviceMode.TOUCH,
  isPinchActive: Boolean = false,
  dragCoordinator: DragAutoScrollCoordinator,
  getHorizontalScrollPx: () -> Int,
  getVerticalScrollPx: () -> Int,
  accentColor: Color,
  deviceProfile: DeviceProfile,
  customLutPresets: List<LutPreset> = emptyList(),
  isDecodeThrottled: Boolean = false,
  interactionEnabled: Boolean = true,
  loadClipThumbnail: suspend (String?, Long) -> ThumbnailLoadResult?,
  loadClipWaveform: suspend (String?, Long, Long, Int) -> FloatArray?,
  onEditSubtitleClip: () -> Unit = {},
  onClick: () -> Unit,
  onEraserTap: () -> Unit,
  onGestureScrollLockChanged: (Boolean) -> Unit = {},
  onMoveArmedChanged: (Boolean) -> Unit = {},
  onBeginDragMove: () -> Unit = {},
  onDragMove: (targetStartMs: Long, targetTrackId: String?) -> Unit = { _, _ -> },
  onEndDragMove: () -> Unit = {},
  onPointerInputDetected: (InputDeviceMode) -> Unit = {},
) {
  val trackColors = LocalTrackColors.current
  val containerAlpha = (if (clip.isEnabled) 1f else 0.42f) * laneAlpha
  val isMoveHighlighted = isDragging || isMoveArmed
  val borderColor =
    when {
      isMoveHighlighted -> MaterialTheme.colorScheme.primary
      isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
      else -> accentColor.copy(alpha = 0.46f)
    }
  val borderWidth =
    when {
      isMoveHighlighted -> 2.5.dp
      isSelected -> 2.dp
      else -> 1.dp
    }

  val haptic = LocalHapticFeedback.current
  val latestClipStartMs by rememberUpdatedState(clip.timelineStartMs)
  val latestTrackIndex by rememberUpdatedState(trackIndex)
  val latestTrackId by rememberUpdatedState(clip.trackId)
  val latestSortedTracks by rememberUpdatedState(sortedTracks)
  val latestInputMode by rememberUpdatedState(inputMode)
  val latestPinchActive by rememberUpdatedState(isPinchActive)
  val latestInteractionEnabled by rememberUpdatedState(interactionEnabled)
  val latestTrackLocked by rememberUpdatedState(isTrackLocked)
  val latestClipLocked by rememberUpdatedState(clip.isLocked)
  val latestIsMoveArmed by rememberUpdatedState(isMoveArmed)
  val latestPxPerSecond by rememberUpdatedState(pxPerSecond)
  val latestTrackStepPx by rememberUpdatedState(trackStepPx)
  val latestOnGestureScrollLockChanged by rememberUpdatedState(onGestureScrollLockChanged)
  val latestOnMoveArmedChanged by rememberUpdatedState(onMoveArmedChanged)
  val latestOnBeginDragMove by rememberUpdatedState(onBeginDragMove)
  val latestOnDragMove by rememberUpdatedState(onDragMove)
  val latestOnEndDragMove by rememberUpdatedState(onEndDragMove)
  val latestOnEraserTap by rememberUpdatedState(onEraserTap)
  val latestOnPointerInputDetected by rememberUpdatedState(onPointerInputDetected)
  var clipCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  val dragScale by animateFloatAsState(
    targetValue =
      when {
        isDragging -> 1.035f
        isMoveArmed -> 1.02f
        else -> 1f
      },
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "clip_drag_scale",
  )

  val maxProfileFrames = VideoThumbnailCache.maxThumbnailsPerClip(deviceProfile)
  val targetFrameCount =
    when {
      maxProfileFrames <= 0 || clip.kind != ClipKind.VIDEO || clip.assetId == null -> 0
      widthDp < 84.dp -> 1
      else -> (widthDp / 52.dp).toInt().coerceIn(1, maxProfileFrames)
    }
  var settledThumbFrameCount by remember(clip.clipId) { mutableIntStateOf(targetFrameCount) }
  if (!isDecodeThrottled && settledThumbFrameCount != targetFrameCount) {
    settledThumbFrameCount = targetFrameCount
  }

  val thumbSamples by produceState<List<ThumbnailLoadResult>>(
    initialValue = emptyList(),
    key1 = clip.assetId,
    key2 = "${clip.sourceInMs}_${clip.sourceOutMs}_${settledThumbFrameCount}_${deviceProfile.tier}_${deviceProfile.allowFrameSampling}",
    key3 = isDecodeThrottled,
  ) {
    if (settledThumbFrameCount <= 0 || clip.kind != ClipKind.VIDEO || clip.assetId == null) {
      value = emptyList()
    } else if (!isDecodeThrottled) {
      val sourceSpanMs = (clip.sourceOutMs - clip.sourceInMs).coerceAtLeast(1L)
      value =
        (0 until settledThumbFrameCount).mapNotNull { idx ->
          val ratio = if (settledThumbFrameCount == 1) 0f else idx.toFloat() / settledThumbFrameCount.toFloat()
          val sampleMs = clip.sourceInMs + (sourceSpanMs * ratio).toLong()
          loadClipThumbnail(clip.assetId, sampleMs)
        }
    } else if (value.isEmpty()) {
      loadClipThumbnail(clip.assetId, clip.sourceInMs)?.let { value = listOf(it) }
    }
  }

  val supportsWaveform = hasLinkedAudio && (clip.kind == ClipKind.AUDIO || clip.kind == ClipKind.VIDEO)
  val waveformPeaks by produceState<FloatArray?>(
    initialValue = null,
    key1 = clip.assetId,
    key2 = "${clip.sourceInMs}_${clip.sourceOutMs}_${supportsWaveform}",
    key3 = isDecodeThrottled,
  ) {
    if (!supportsWaveform || clip.assetId == null) {
      value = null
    } else if (!isDecodeThrottled || value == null) {
      value =
        loadClipWaveform(
          clip.assetId,
          clip.sourceInMs,
          clip.sourceOutMs,
          AudioWaveformCache.DEFAULT_SOURCE_BUCKETS,
        )
    }
  }

  val capsuleShape = RoundedCornerShape(7.dp)
  val capsuleBaseColor = MaterialTheme.colorScheme.surfaceContainerHigh
  val capsuleWashColor =
    when {
      isMoveHighlighted -> MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 0.34f else 0.26f)
      isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
      else -> accentColor.copy(alpha = 0.16f)
    }

  val expectedTrackType =
    when (clip.kind) {
      ClipKind.VIDEO -> TrackType.VIDEO
      ClipKind.AUDIO -> TrackType.AUDIO
      ClipKind.SUBTITLE -> TrackType.SUBTITLE
      ClipKind.ADJUSTMENT -> TrackType.ADJUSTMENT
    }

  Box(
    modifier =
      Modifier
        .offset(x = startDp, y = trackYOffsetDp + 4.dp)
        .width(widthDp)
        .height((trackRowHeight - 8.dp).coerceAtLeast(42.dp))
        .zIndex(
          when {
            isDragging -> 4.5f
            isMoveArmed -> 3.2f
            isSelected -> 1.5f
            else -> 1.2f
          },
        )
        .graphicsLayer {
          translationY =
            if (isDragging) {
              dragCoordinator.visualTotalDeltaYPx -
                (latestTrackIndex - dragCoordinator.dragStartTrackIdx) * latestTrackStepPx
            } else {
              0f
            }
          scaleX = dragScale
          scaleY = dragScale
        }
        .alpha(containerAlpha)
        .then(
          if (isMoveHighlighted) {
            Modifier.shadow(
              elevation = if (isDragging) 10.dp else 5.dp,
              shape = capsuleShape,
              ambientColor = MaterialTheme.colorScheme.primary,
              spotColor = MaterialTheme.colorScheme.primary,
            )
          } else {
            Modifier
          },
        )
        .clip(capsuleShape)
        .background(capsuleBaseColor)
        .background(
          Brush.horizontalGradient(
            listOf(
              capsuleWashColor,
              capsuleBaseColor.copy(alpha = 0.94f),
            ),
          ),
        )
        .border(borderWidth, borderColor, capsuleShape)
        .pointerHoverIcon(
          if (interactionEnabled && !isTrackLocked && !clip.isLocked) PointerIcon.Hand else PointerIcon.Default,
        )
        .onGloballyPositioned { clipCoords = it }
        .clickable(enabled = interactionEnabled, onClick = onClick)
        .pointerInput(clip.clipId) {
          var lastTapUpTimeMs = Long.MIN_VALUE
          var lastTapUpRootPos = Offset.Zero
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (latestPinchActive || !latestInteractionEnabled) return@awaitEachGesture
            latestOnPointerInputDetected(InputDeviceMode.fromPointerType(down.type))
            if (down.type == PointerType.Eraser) {
              down.consume()
              latestOnEraserTap()
              return@awaitEachGesture
            }
            if (latestTrackLocked || latestClipLocked) return@awaitEachGesture

            val startCoords = clipCoords
            val startRootPos =
              dragCoordinator.pointerRootPositions[down.id]
                ?: if (startCoords != null && startCoords.isAttached) {
                  startCoords.localToRoot(down.position)
                } else {
                  down.position
                }
            val doubleTapSlop = (viewConfiguration.touchSlop * 2.5f).coerceAtLeast(36f)
            val isDoubleTapDown =
              lastTapUpTimeMs != Long.MIN_VALUE &&
                (down.uptimeMillis - lastTapUpTimeMs) in 0L..viewConfiguration.doubleTapTimeoutMillis &&
                (startRootPos - lastTapUpRootPos).getDistance() <= doubleTapSlop

            var moveUnlocked = isDoubleTapDown || latestIsMoveArmed
            var unlockedViaLongPress = false

            if (moveUnlocked) {
              latestOnGestureScrollLockChanged(true)
              latestOnMoveArmedChanged(true)
              if (isDoubleTapDown) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              }
            } else {
              var liftedTimeMs = down.uptimeMillis
              val gateOutcome =
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                  while (true) {
                    val event = awaitPointerEvent()
                    if (latestPinchActive || event.changes.count { it.pressed } > 1) {
                      return@withTimeoutOrNull MoveGateOutcome.ABORTED
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null) return@withTimeoutOrNull MoveGateOutcome.ABORTED
                    if (!change.pressed) {
                      liftedTimeMs = change.uptimeMillis
                      return@withTimeoutOrNull MoveGateOutcome.SINGLE_TAP_UP
                    }
                    if (change.isConsumed) return@withTimeoutOrNull MoveGateOutcome.ABORTED
                    val curCoords = clipCoords
                    val curRootPos =
                      dragCoordinator.pointerRootPositions[change.id]
                        ?: if (curCoords != null && curCoords.isAttached) {
                          curCoords.localToRoot(change.position)
                        } else {
                          change.position
                        }
                    if ((curRootPos - startRootPos).getDistance() > viewConfiguration.touchSlop) {
                      return@withTimeoutOrNull MoveGateOutcome.SINGLE_TOUCH_SCROLL
                    }
                  }
                  @Suppress("UNREACHABLE_CODE")
                  MoveGateOutcome.ABORTED
                } ?: MoveGateOutcome.UNLOCKED_LONG_PRESS

              when (gateOutcome) {
                MoveGateOutcome.UNLOCKED_LONG_PRESS -> {
                  moveUnlocked = true
                  unlockedViaLongPress = true
                  latestOnGestureScrollLockChanged(true)
                  latestOnMoveArmedChanged(true)
                  haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                MoveGateOutcome.SINGLE_TAP_UP -> {
                  lastTapUpTimeMs = liftedTimeMs
                  lastTapUpRootPos = startRootPos
                  return@awaitEachGesture
                }
                MoveGateOutcome.SINGLE_TOUCH_SCROLL,
                MoveGateOutcome.ABORTED,
                -> return@awaitEachGesture
              }
            }

            val startMs = latestClipStartMs
            val startTrackIdx = latestTrackIndex
            var activeTargetTrackId = latestTrackId
            var didActivateDrag = false
            var lastDispatchedStartMs = Long.MIN_VALUE
            var lastDispatchedTrackId: String? = null
            val dragSlop = (viewConfiguration.touchSlop * 0.35f).coerceAtLeast(3f)

            try {
              do {
                val event = awaitPointerEvent()
                if (latestPinchActive || event.changes.count { it.pressed } > 1) break
                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                if (change == null || !change.pressed) break
                if (change.isConsumed && !didActivateDrag) break

                val curCoords = clipCoords
                val curRootPos =
                  dragCoordinator.pointerRootPositions[change.id]
                    ?: if (curCoords != null && curCoords.isAttached) {
                      curCoords.localToRoot(change.position)
                    } else {
                      change.position
                    }
                val totalDelta = curRootPos - startRootPos
                if (!didActivateDrag && totalDelta.getDistance() > dragSlop) {
                  dragCoordinator.dragStartTrackIdx = startTrackIdx
                  dragCoordinator.visualTotalDeltaYPx = 0f
                  dragCoordinator.session =
                    ActiveClipDragSession(
                      clipId = clip.clipId,
                      pointerId = down.id,
                      expectedTrackType = expectedTrackType,
                      startClipMs = startMs,
                      startTrackIndex = startTrackIdx,
                      startRootPos = startRootPos,
                      startScrollX = getHorizontalScrollPx(),
                      startScrollY = getVerticalScrollPx(),
                      currentRootPos = curRootPos,
                      activeTargetTrackId = latestTrackId,
                    )
                  didActivateDrag = true
                  haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  latestOnBeginDragMove()
                }
                if (didActivateDrag) {
                  change.consume()
                  val session = dragCoordinator.session
                  val scrollDeltaX =
                    if (session != null) (getHorizontalScrollPx() - session.startScrollX).toFloat() else 0f
                  val scrollDeltaY =
                    if (session != null) (getVerticalScrollPx() - session.startScrollY).toFloat() else 0f
                  session?.currentRootPos = curRootPos

                  val resolved =
                    TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
                      dragStartClipMs = startMs,
                      dragStartTrackIndex = startTrackIdx,
                      currentFallbackTrackId = session?.activeTargetTrackId ?: activeTargetTrackId,
                      expectedTrackType = expectedTrackType,
                      sortedTracks = latestSortedTracks,
                      pointerDeltaX = totalDelta.x,
                      pointerDeltaY = totalDelta.y,
                      scrollDeltaX = scrollDeltaX,
                      scrollDeltaY = scrollDeltaY,
                      pxPerSecond = latestPxPerSecond,
                      trackStepPx = latestTrackStepPx,
                      inputMode = latestInputMode,
                      directDrag = true,
                    )
                  dragCoordinator.visualTotalDeltaYPx = resolved.totalCanvasDeltaYPx
                  val resolvedTrackId = resolved.targetTrackId ?: activeTargetTrackId
                  activeTargetTrackId = resolvedTrackId
                  session?.activeTargetTrackId = resolvedTrackId

                  val prevStartMs = session?.lastDispatchedStartMs ?: lastDispatchedStartMs
                  val prevTrackId = session?.lastDispatchedTrackId ?: lastDispatchedTrackId
                  if (resolved.rawTargetStartMs != prevStartMs || resolvedTrackId != prevTrackId) {
                    lastDispatchedStartMs = resolved.rawTargetStartMs
                    lastDispatchedTrackId = resolvedTrackId
                    session?.lastDispatchedStartMs = resolved.rawTargetStartMs
                    session?.lastDispatchedTrackId = resolvedTrackId
                    latestOnDragMove(resolved.rawTargetStartMs, resolvedTrackId)
                  }
                }
              } while (event.changes.any { it.pressed })
            } finally {
              dragCoordinator.session = null
              dragCoordinator.visualTotalDeltaYPx = 0f
              if (didActivateDrag) {
                latestOnEndDragMove()
                latestOnMoveArmedChanged(false)
                lastTapUpTimeMs = Long.MIN_VALUE
              } else if (isDoubleTapDown) {
                latestOnMoveArmedChanged(true)
                lastTapUpTimeMs = Long.MIN_VALUE
              } else if (unlockedViaLongPress || latestIsMoveArmed) {
                latestOnMoveArmedChanged(false)
              }
              latestOnGestureScrollLockChanged(false)
            }
          }
        }
        .testTag("clip_block_${clip.clipId}"),
  ) {
    val readyBitmaps =
      thumbSamples.mapNotNull { (it as? ThumbnailLoadResult.Ready)?.bitmap?.takeIf { bmp -> !bmp.isRecycled } }
    if (readyBitmaps.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxSize().padding(start = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
      ) {
        readyBitmaps.forEachIndexed { idx, bmp ->
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.weight(1f).fillMaxHeight().alpha(0.88f),
          )
          if (idx < readyBitmaps.lastIndex) {
            Box(
              modifier =
                Modifier
                  .width(1.dp)
                  .fillMaxHeight()
                  .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.65f)),
            )
          }
        }
      }
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                listOf(
                  MaterialTheme.colorScheme.background.copy(alpha = 0.50f),
                  Color.Transparent,
                  MaterialTheme.colorScheme.background.copy(alpha = 0.64f),
                ),
              ),
            ),
      )
    } else if (clip.kind == ClipKind.VIDEO) {
      val slotCount = (widthDp / 42.dp).toInt().coerceIn(2, 8)
      Row(
        modifier = Modifier.fillMaxSize().padding(start = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        repeat(slotCount - 1) {
          Box(
            modifier =
              Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(accentColor.copy(alpha = 0.14f)),
          )
        }
      }
    }

    if (supportsWaveform && hasLinkedAudio) {
      val clipBaseVol =
        when (clip.kind) {
          ClipKind.AUDIO -> clip.audioConfig?.volume ?: 1f
          ClipKind.VIDEO -> clip.videoConfig?.volume ?: 1f
          ClipKind.SUBTITLE, ClipKind.ADJUSTMENT -> 1f
        }
      val clipFadeInMs =
        when (clip.kind) {
          ClipKind.AUDIO -> clip.audioConfig?.fadeInMs ?: 0L
          ClipKind.VIDEO -> clip.videoConfig?.fadeInMs ?: 0L
          ClipKind.SUBTITLE, ClipKind.ADJUSTMENT -> 0L
        }
      val clipFadeOutMs =
        when (clip.kind) {
          ClipKind.AUDIO -> clip.audioConfig?.fadeOutMs ?: 0L
          ClipKind.VIDEO -> clip.videoConfig?.fadeOutMs ?: 0L
          ClipKind.SUBTITLE, ClipKind.ADJUSTMENT -> 0L
        }
      val effectiveTrackVol = if (isTrackAudible) trackVolume.coerceIn(0f, 2f) else 0f
      val peaks = waveformPeaks
      val hasWaveformOrAudioEnvelope =
        peaks != null ||
          clip.kind == ClipKind.AUDIO ||
          clipFadeInMs > 0L ||
          clipFadeOutMs > 0L ||
          clipBaseVol != 1f ||
          clip.keyframes().any { it.volume != null }

      if (hasWaveformOrAudioEnvelope) {
        val waveColor =
          if (clip.kind == ClipKind.AUDIO) {
            accentColor.copy(alpha = 0.90f)
          } else {
            accentColor.copy(alpha = 0.74f)
          }
        val envelopeStrokeColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
        Canvas(
          modifier =
            Modifier
              .fillMaxSize()
              .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
              .testTag("clip_audio_waveform_${clip.clipId}"),
        ) {
          val w = size.width
          val h = size.height
          if (w <= 2f || h <= 2f) return@Canvas

          val isAudioClip = clip.kind == ClipKind.AUDIO
          val centerY = if (isAudioClip) h * 0.62f else h * 0.84f
          val maxAmpHalf = if (isAudioClip) h * 0.34f else h * 0.15f

          if (isAudioClip) {
            drawLine(
              color = waveColor.copy(alpha = 0.25f),
              start = Offset(0f, centerY),
              end = Offset(w, centerY),
              strokeWidth = 1f,
            )
          }

          val activePeaks =
            if (peaks != null && peaks.isNotEmpty()) {
              peaks
            } else {
              val seed = clip.clipId.hashCode()
              FloatArray(32) { idx ->
                val harmonic = kotlin.math.sin(idx * 0.65 + (seed and 0xF)).toFloat()
                (0.42f + 0.38f * abs(harmonic)).coerceIn(0.18f, 0.90f)
              }
            }
          val desiredBars = (w / 4.5.dp.toPx()).roundToInt().coerceIn(10, activePeaks.size.coerceAtLeast(10))
          val stepX = w / desiredBars.toFloat()
          val barWidth = (stepX * 0.64f).coerceIn(1.5f, 4.2f)
          for (i in 0 until desiredBars) {
            val peakIdx = ((i * activePeaks.size) / desiredBars).coerceIn(0, activePeaks.lastIndex)
            val offsetMs = ((i + 0.5f) / desiredBars.toFloat() * clip.durationMs).toLong()
            val gain =
              AudioTrackMixer.computeClipEnvelopeGainAt(
                clipStartOnTimelineMs = clip.timelineStartMs,
                clipOffsetMs = offsetMs,
                clipDurationMs = clip.durationMs,
                baseVolume = clipBaseVol,
                fadeInMs = clipFadeInMs,
                fadeOutMs = clipFadeOutMs,
                duckingWindows = duckingWindows,
                volumeKeyframes = clip.keyframes(),
                trackVolume = effectiveTrackVol,
              ).coerceIn(0f, 2f)
            val normalizedAmp = (activePeaks[peakIdx] * gain).coerceIn(0.06f, 1.0f)
            val x = (i + 0.5f) * stepX
            val halfBar = (normalizedAmp * maxAmpHalf).coerceAtLeast(1.5f)
            val topY = (centerY - halfBar).coerceAtLeast(0f)
            val bottomY = if (isAudioClip) (centerY + halfBar).coerceAtMost(h) else h
            drawLine(
              color = waveColor,
              start = Offset(x, topY),
              end = Offset(x, bottomY),
              strokeWidth = barWidth,
              cap = StrokeCap.Round,
            )
          }

          // Visual Fade-In and Fade-Out wedges aligned to timeline duration
          val safeDuration = clip.durationMs.coerceAtLeast(1L).toFloat()
          if (clipFadeInMs > 0L) {
            val fadeInW = ((clipFadeInMs / safeDuration) * w).coerceIn(4f, w * 0.48f)
            val fadeInPath =
              Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * 0.20f)
                lineTo(fadeInW, h * 0.20f)
                close()
              }
            drawPath(
              path = fadeInPath,
              color = StudioElectricCyan.copy(alpha = 0.24f),
            )
          }
          if (clipFadeOutMs > 0L) {
            val fadeOutW = ((clipFadeOutMs / safeDuration) * w).coerceIn(4f, w * 0.48f)
            val fadeOutPath =
              Path().apply {
                moveTo(w, h)
                lineTo(w, h * 0.20f)
                lineTo(w - fadeOutW, h * 0.20f)
                close()
              }
            drawPath(
              path = fadeOutPath,
              color = StudioElectricCyan.copy(alpha = 0.24f),
            )
          }

          if (clipFadeInMs > 0L || clipFadeOutMs > 0L || clip.keyframes().any { it.volume != null } || clipBaseVol != 1f || effectiveTrackVol != 1f) {
            val envelopePoints = 24
            val path = Path()
            for (step in 0..envelopePoints) {
              val frac = step.toFloat() / envelopePoints.toFloat()
              val offsetMs = (frac * clip.durationMs).toLong()
              val gain =
                AudioTrackMixer.computeClipEnvelopeGainAt(
                  clipStartOnTimelineMs = clip.timelineStartMs,
                  clipOffsetMs = offsetMs,
                  clipDurationMs = clip.durationMs,
                  baseVolume = clipBaseVol,
                  fadeInMs = clipFadeInMs,
                  fadeOutMs = clipFadeOutMs,
                  duckingWindows = duckingWindows,
                  volumeKeyframes = clip.keyframes(),
                  trackVolume = effectiveTrackVol,
                )
              val normY = h - (gain.coerceIn(0f, 1.5f) / 1.5f) * (h * 0.72f) - 2f
              val x = frac * w
              if (step == 0) path.moveTo(x, normY) else path.lineTo(x, normY)
            }
            drawPath(
              path = path,
              color = envelopeStrokeColor,
              style = Stroke(width = 1.5f),
            )
          }

          // Beat/cut marker tick indicators aligned inside the clip waveform lane
          alignedMarkers.forEach { marker ->
            val frac = ((marker.positionMs - clip.timelineStartMs).toFloat() / safeDuration).coerceIn(0f, 1f)
            val mx = frac * w
            drawLine(
              color = StudioElectricCyan.copy(alpha = 0.85f),
              start = Offset(mx, 0f),
              end = Offset(mx, h),
              strokeWidth = 1.6f,
            )
          }
        }
      }
    }

    if (clip.kind == ClipKind.ADJUSTMENT) {
      val adj = clip.adjustmentConfig
      val lutPreset = adj?.lutPresetId?.let { BuiltInLutPresets.findById(it, customLutPresets) }
      val effectTint =
        lutPreset?.let { Color(it.midtoneColorArgb).copy(alpha = 0.28f) }
          ?: accentColor.copy(alpha = 0.24f)
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .background(
              Brush.horizontalGradient(
                listOf(
                  effectTint,
                  accentColor.copy(alpha = 0.14f),
                  effectTint.copy(alpha = 0.22f),
                ),
              ),
            ),
      )
    }

    // Track-type color sidebar rail on the left edge of the modular capsule
    Box(
      modifier =
        Modifier
          .align(Alignment.CenterStart)
          .width(if (isMoveHighlighted || isSelected) 3.5.dp else 3.dp)
          .fillMaxHeight()
          .background(if (isMoveHighlighted || isSelected) MaterialTheme.colorScheme.primary else accentColor),
    )

    // Clean top gradient scrim + crisp inline metadata prioritizing thumbnails/waveforms/subtitles below
    @OptIn(ExperimentalLayoutApi::class)
    Column(
      modifier =
        Modifier
          .align(Alignment.TopStart)
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              listOf(
                MaterialTheme.colorScheme.background.copy(alpha = 0.74f),
                MaterialTheme.colorScheme.background.copy(alpha = 0.24f),
                Color.Transparent,
              ),
            ),
          )
          .padding(
            start = if (isSelected || isMoveHighlighted) 10.dp else 7.dp,
            end = if (isSelected || isMoveHighlighted) 9.dp else 6.dp,
            top = 3.dp,
            bottom = 4.dp,
          ),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      val overlayTag =
        when (clip.videoConfig?.overlayKind) {
          OverlayContentKind.IMAGE -> "PNG"
          OverlayContentKind.STICKER -> "STK"
          OverlayContentKind.LOGO -> "LOGO"
          OverlayContentKind.VIDEO_PIP -> "PiP"
          else -> null
        }
      val fxBadges =
        remember(clip.adjustmentConfig, clip.videoConfig, customLutPresets) {
          buildList {
            val adj = clip.adjustmentConfig
            val vid = clip.videoConfig
            val lutId = adj?.lutPresetId ?: vid?.lutPresetId
            val lut = lutId?.takeIf { it != BuiltInLutPresets.ID_NONE }?.let { BuiltInLutPresets.findById(it, customLutPresets) }
            if (lut != null) add(lut.shortCode)
            if ((adj?.chromaticAberration ?: vid?.chromaticAberration ?: 0f) > 0.02f) add("RGB")
            if ((adj?.glitchIntensity ?: vid?.glitchIntensity ?: 0f) > 0.02f) add("Glitch")
            if ((adj?.depthBlur ?: vid?.depthBlur ?: 0f) > 0.02f) add("Bokeh")
            if ((adj?.vignette ?: vid?.vignette ?: 0f) > 0.02f) add("Viñeta")
            val hasColorTweak =
              if (adj != null) {
                !TimelineRenderPlanner.isNeutralAdjustment(adj, customLutPresets)
              } else if (vid != null) {
                abs(vid.brightness) > 0.01f ||
                  abs(vid.contrast - 1f) > 0.01f ||
                  abs(vid.saturation - 1f) > 0.01f ||
                  abs(vid.exposure) > 0.01f ||
                  abs(vid.vibrance) > 0.01f ||
                  abs(vid.temperature) > 0.01f ||
                  vid.sCurveContrast > 0.02f
              } else {
                false
              }
            val hasExtraShader =
              (adj?.sharpen ?: vid?.sharpen ?: 0f) > 0.02f ||
                (adj?.filmGrain ?: vid?.filmGrain ?: 0f) > 0.02f ||
                (adj?.highlightGlow ?: vid?.highlightGlow ?: 0f) > 0.02f ||
                (adj?.radialBlur ?: vid?.radialBlur ?: 0f) > 0.02f
            if (hasColorTweak) add("Color")
            if (hasExtraShader) add("FX")
          }
        }
      val hasSpeedBadge = clip.hasVariableSpeed || abs(clip.speed - 1f) > 0.02f
      val speedText =
        if (clip.hasVariableSpeed) {
          "Ramp"
        } else {
          val scaled = (clip.speed * 100f).roundToInt()
          if (scaled % 10 != 0) {
            String.format(Locale.US, "%.2fx", clip.speed)
          } else {
            String.format(Locale.US, "%.1fx", clip.speed)
          }
        }
      val pitchPreserved =
        hasSpeedBadge &&
          hasLinkedAudio &&
          (clip.videoConfig?.preserveAudioPitch == true || clip.audioConfig?.preserveAudioPitch == true)
      val showMutedBadge = clip.kind == ClipKind.VIDEO && !hasLinkedAudio

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f, fill = false),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (!clip.isEnabled) {
            Text(
              text = stringResource(R.string.label_disabled_badge),
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
              fontWeight = FontWeight.Bold,
              color = trackColors.trimAmber,
            )
          }
          if (clip.isLocked || isTrackLocked) {
            Icon(
              imageVector = Icons.Default.Lock,
              contentDescription = stringResource(R.string.label_track_locked_badge),
              tint = trackColors.markerAmber,
              modifier = Modifier.size(11.dp),
            )
          }
          Text(
            text = clip.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = if (isSelected || isMoveHighlighted) FontWeight.Bold else FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.padding(start = 4.dp),
        ) {
          if (overlayTag != null) {
            Surface(
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f),
              shape = RoundedCornerShape(4.dp),
            ) {
              Text(
                text = overlayTag,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (clip.kind == ClipKind.SUBTITLE && isAiModified) {
            Surface(
              color = StudioElectricCyan.copy(alpha = 0.22f),
              shape = RoundedCornerShape(4.dp),
              border = BorderStroke(0.6.dp, StudioElectricCyan.copy(alpha = 0.78f)),
              modifier =
                Modifier
                  .semantics(mergeDescendants = true) {}
                  .testTag("clip_ai_badge_${clip.clipId}"),
            ) {
              Text(
                text = stringResource(R.string.badge_ai_short),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                fontWeight = FontWeight.ExtraBold,
                color = StudioElectricCyan,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (isMoveHighlighted) {
            Surface(
              color = MaterialTheme.colorScheme.primary,
              shape = RoundedCornerShape(4.dp),
              modifier = Modifier.testTag("clip_move_active_badge_${clip.clipId}"),
            ) {
              Text(
                text = stringResource(R.string.badge_move_unlocked),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (widthDp >= 78.dp) {
            Text(
              text = formatClipDurationBadge(clip.durationMs),
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontFeatureSettings = "tnum"),
              color =
                if (isSelected || isMoveHighlighted) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
              maxLines = 1,
              softWrap = false,
            )
          }
        }
      }

      if (clip.kind != ClipKind.SUBTITLE &&
        (isAiModified || showMutedBadge || fxBadges.isNotEmpty() || hasSpeedBadge || pitchPreserved)
      ) {
        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(3.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          if (isAiModified) {
            Surface(
              color = StudioElectricCyan.copy(alpha = 0.22f),
              shape = RoundedCornerShape(4.dp),
              border = BorderStroke(0.6.dp, StudioElectricCyan.copy(alpha = 0.78f)),
              modifier =
                Modifier
                  .semantics(mergeDescendants = true) {}
                  .testTag("clip_ai_badge_${clip.clipId}"),
            ) {
              Text(
                text = stringResource(R.string.badge_ai_short),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                fontWeight = FontWeight.ExtraBold,
                color = StudioElectricCyan,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (showMutedBadge) {
            Surface(
              color = ObsidianVoid.copy(alpha = 0.52f),
              shape = RoundedCornerShape(4.dp),
              border = BorderStroke(0.5.dp, StudioTextSecondary.copy(alpha = 0.45f)),
              modifier =
                Modifier
                  .semantics(mergeDescendants = true) {}
                  .testTag("clip_no_audio_badge_${clip.clipId}"),
            ) {
              Text(
                text = stringResource(R.string.badge_muted_clip),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                fontWeight = FontWeight.SemiBold,
                color = StudioTextSecondary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (fxBadges.isNotEmpty()) {
            Surface(
              color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.86f),
              shape = RoundedCornerShape(4.dp),
              border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
              modifier =
                Modifier
                  .semantics(mergeDescendants = true) {}
                  .testTag("clip_fx_badge_${clip.clipId}"),
            ) {
              Text(
                text = fxBadges.take(2).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (hasSpeedBadge) {
            Surface(
              color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.86f),
              shape = RoundedCornerShape(4.dp),
              modifier =
                Modifier
                  .semantics(mergeDescendants = true) {}
                  .testTag("clip_speed_badge_${clip.clipId}"),
            ) {
              Text(
                text = speedText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
          if (pitchPreserved) {
            Surface(
              color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.82f),
              shape = RoundedCornerShape(4.dp),
              modifier =
                Modifier
                  .semantics(mergeDescendants = true) {}
                  .testTag("clip_pitch_badge_${clip.clipId}"),
            ) {
              Text(
                text = stringResource(R.string.badge_audio_pitch),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
              )
            }
          }
        }
      }
    }

    if (clip.kind == ClipKind.SUBTITLE) {
      val subtitleText = clip.subtitleConfig?.text?.trim().orEmpty()
      if (subtitleText.isNotEmpty()) {
        Surface(
          color = accentColor.copy(alpha = 0.16f),
          shape = RoundedCornerShape(5.dp),
          border = BorderStroke(0.5.dp, accentColor.copy(alpha = 0.36f)),
          modifier =
            Modifier
              .align(Alignment.BottomStart)
              .fillMaxWidth()
              .padding(start = 8.dp, end = if (isSelected && !isTrackLocked && !clip.isLocked && widthDp >= 96.dp) 58.dp else 6.dp, top = 21.dp, bottom = 5.dp)
              .clip(RoundedCornerShape(5.dp))
              .clickable(enabled = interactionEnabled) { onEditSubtitleClip() }
              .testTag("clip_subtitle_preview_${clip.clipId}"),
        ) {
          Text(
            text = subtitleText,
            style =
              MaterialTheme.typography.bodySmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
              ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (trackRowHeight >= 76.dp) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
              Modifier
                .padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }
    }

    val isFloatingDraggableBlock =
      clip.kind == ClipKind.SUBTITLE ||
        isOverlayTrack ||
        (clip.videoConfig?.isOverlayContent == true)
    if (isSelected && !isTrackLocked && !clip.isLocked && isFloatingDraggableBlock && widthDp >= 96.dp) {
      val gripCd = stringResource(R.string.cd_drag_block_grip)
      Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)),
        modifier =
          Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 28.dp, bottom = 5.dp)
            .size(26.dp)
            .zIndex(2.2f)
            .semantics(mergeDescendants = true) { contentDescription = gripCd }
            .pointerInput(clip.clipId) {
              awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (latestPinchActive || !latestInteractionEnabled || latestTrackLocked || latestClipLocked) {
                  return@awaitEachGesture
                }
                latestOnPointerInputDetected(InputDeviceMode.fromPointerType(down.type))
                latestOnGestureScrollLockChanged(true)
                val startCoords = clipCoords
                val startRootPos =
                  dragCoordinator.pointerRootPositions[down.id]
                    ?: if (startCoords != null && startCoords.isAttached) {
                      startCoords.localToRoot(down.position)
                    } else {
                      down.position
                    }
                val startMs = latestClipStartMs
                val startTrackIdx = latestTrackIndex
                var activeTargetTrackId = latestTrackId
                var didActivateDrag = false
                var lastDispatchedStartMs = Long.MIN_VALUE
                var lastDispatchedTrackId: String? = null
                val dragSlop = (viewConfiguration.touchSlop * 0.35f).coerceAtLeast(3f)

                try {
                  do {
                    val event = awaitPointerEvent()
                    if (latestPinchActive || event.changes.count { it.pressed } > 1) break
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null || !change.pressed) break
                    val curCoords = clipCoords
                    val curRootPos =
                      dragCoordinator.pointerRootPositions[change.id]
                        ?: if (curCoords != null && curCoords.isAttached) {
                          curCoords.localToRoot(change.position)
                        } else {
                          change.position
                        }
                    val totalDelta = curRootPos - startRootPos
                    if (!didActivateDrag && totalDelta.getDistance() > dragSlop) {
                      dragCoordinator.dragStartTrackIdx = startTrackIdx
                      dragCoordinator.visualTotalDeltaYPx = 0f
                      dragCoordinator.session =
                        ActiveClipDragSession(
                          clipId = clip.clipId,
                          pointerId = down.id,
                          expectedTrackType = expectedTrackType,
                          startClipMs = startMs,
                          startTrackIndex = startTrackIdx,
                          startRootPos = startRootPos,
                          startScrollX = getHorizontalScrollPx(),
                          startScrollY = getVerticalScrollPx(),
                          currentRootPos = curRootPos,
                          activeTargetTrackId = latestTrackId,
                        )
                      didActivateDrag = true
                      haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                      latestOnBeginDragMove()
                    }
                    if (didActivateDrag) {
                      change.consume()
                      val session = dragCoordinator.session
                      val scrollDeltaX =
                        if (session != null) (getHorizontalScrollPx() - session.startScrollX).toFloat() else 0f
                      val scrollDeltaY =
                        if (session != null) (getVerticalScrollPx() - session.startScrollY).toFloat() else 0f
                      session?.currentRootPos = curRootPos
                      val resolved =
                        TimelineErgonomicsHelper.resolveDragTargetDuringAutoScroll(
                          dragStartClipMs = startMs,
                          dragStartTrackIndex = startTrackIdx,
                          currentFallbackTrackId = session?.activeTargetTrackId ?: activeTargetTrackId,
                          expectedTrackType = expectedTrackType,
                          sortedTracks = latestSortedTracks,
                          pointerDeltaX = totalDelta.x,
                          pointerDeltaY = totalDelta.y,
                          scrollDeltaX = scrollDeltaX,
                          scrollDeltaY = scrollDeltaY,
                          pxPerSecond = latestPxPerSecond,
                          trackStepPx = latestTrackStepPx,
                          inputMode = latestInputMode,
                          directDrag = true,
                        )
                      dragCoordinator.visualTotalDeltaYPx = resolved.totalCanvasDeltaYPx
                      val resolvedTrackId = resolved.targetTrackId ?: activeTargetTrackId
                      activeTargetTrackId = resolvedTrackId
                      session?.activeTargetTrackId = resolvedTrackId
                      val prevStartMs = session?.lastDispatchedStartMs ?: lastDispatchedStartMs
                      val prevTrackId = session?.lastDispatchedTrackId ?: lastDispatchedTrackId
                      if (resolved.rawTargetStartMs != prevStartMs || resolvedTrackId != prevTrackId) {
                        lastDispatchedStartMs = resolved.rawTargetStartMs
                        lastDispatchedTrackId = resolvedTrackId
                        session?.lastDispatchedStartMs = resolved.rawTargetStartMs
                        session?.lastDispatchedTrackId = resolvedTrackId
                        latestOnDragMove(resolved.rawTargetStartMs, resolvedTrackId)
                      }
                    }
                  } while (event.changes.any { it.pressed })
                } finally {
                  dragCoordinator.session = null
                  dragCoordinator.visualTotalDeltaYPx = 0f
                  if (didActivateDrag) {
                    latestOnEndDragMove()
                  }
                  latestOnGestureScrollLockChanged(false)
                }
              }
            }
            .testTag("clip_drag_grip_${clip.clipId}"),
      ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Default.OpenWith,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(13.dp),
          )
        }
      }
    }

    val keyframes = clip.keyframes()
    if (keyframes.isNotEmpty()) {
      keyframes.forEach { kf ->
        val kfOffsetDp =
          msToDp(kf.offsetMs, pxPerSecondDp).coerceIn(6.dp, (widthDp - 12.dp).coerceAtLeast(6.dp))
        Box(
          modifier =
            Modifier
              .align(Alignment.BottomStart)
              .offset(x = kfOffsetDp, y = (-3).dp)
              .size(7.dp)
              .rotate(45f)
              .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(1.5.dp))
              .border(1.dp, MaterialTheme.colorScheme.background, RoundedCornerShape(1.5.dp)),
        )
      }
    }
  }
}

@Composable
private fun ClipTrimHandle(
  clipId: String,
  isStartEdge: Boolean,
  edgeAnchorMs: Long,
  edgeOffsetDp: Dp,
  trackYOffsetDp: Dp = 0.dp,
  trackRowHeight: Dp = DEFAULT_TRACK_ROW_HEIGHT,
  pxPerSecond: Float,
  inputMode: InputDeviceMode,
  isPinchActive: Boolean,
  onGestureScrollLockChanged: (Boolean) -> Unit = {},
  onBeginTrim: () -> Unit,
  onTrimEdge: (Long) -> Unit,
  onEndTrim: () -> Unit,
  onPointerInputDetected: (InputDeviceMode) -> Unit,
) {
  val haptic = LocalHapticFeedback.current
  val latestEdgeAnchorMs by rememberUpdatedState(edgeAnchorMs)
  val latestPxPerSecond by rememberUpdatedState(pxPerSecond)
  val latestInputMode by rememberUpdatedState(inputMode)
  val latestPinchActive by rememberUpdatedState(isPinchActive)
  val latestOnGestureScrollLockChanged by rememberUpdatedState(onGestureScrollLockChanged)
  val latestOnBeginTrim by rememberUpdatedState(onBeginTrim)
  val latestOnTrimEdge by rememberUpdatedState(onTrimEdge)
  val latestOnEndTrim by rememberUpdatedState(onEndTrim)
  val latestOnPointerInputDetected by rememberUpdatedState(onPointerInputDetected)
  var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var isDragging by remember { mutableStateOf(false) }

  val handleDesc =
    stringResource(
      if (isStartEdge) R.string.cd_trim_start_handle else R.string.cd_trim_end_handle,
    )
  val trackColors = LocalTrackColors.current
  val capColor =
    if (isDragging) trackColors.trimAmber else MaterialTheme.colorScheme.primary
  val capBorderColor =
    if (isDragging) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.background
  val gripColor =
    if (isDragging) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary
  val bracketShape =
    if (isStartEdge) {
      RoundedCornerShape(topStart = 7.dp, bottomStart = 7.dp, topEnd = 2.dp, bottomEnd = 2.dp)
    } else {
      RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 7.dp, bottomEnd = 7.dp)
    }

  Box(
    modifier =
      Modifier
        .offset(x = (edgeOffsetDp - 24.dp).coerceAtLeast(0.dp), y = trackYOffsetDp + 2.dp)
        .width(48.dp)
        .height((trackRowHeight - 4.dp).coerceAtLeast(48.dp))
        .zIndex(if (isDragging) 3.8f else 3.0f)
        .pointerHoverIcon(PointerIcon.Hand)
        .onGloballyPositioned { handleCoords = it }
        .semantics { contentDescription = handleDesc }
        .pointerInput(clipId, isStartEdge) {
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (latestPinchActive) return@awaitEachGesture
            latestOnPointerInputDetected(InputDeviceMode.fromPointerType(down.type))
            latestOnGestureScrollLockChanged(true)
            val coordsAtStart = handleCoords
            val startRootX =
              if (coordsAtStart != null && coordsAtStart.isAttached) {
                coordsAtStart.positionInRoot().x + down.position.x
              } else {
                down.position.x
              }
            val initialEdgeMs = latestEdgeAnchorMs
            var didActivate = false
            var lastDispatchedMs = Long.MIN_VALUE

            try {
              val afterSlop =
                awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                  if (!latestPinchActive && !change.isConsumed && currentEvent.changes.count { it.pressed } <= 1) {
                    didActivate = true
                    isDragging = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnBeginTrim()
                    change.consume()
                  }
                }

              if (afterSlop != null && didActivate && !latestPinchActive) {
                horizontalDrag(afterSlop.id) { change ->
                  if (latestPinchActive || change.isConsumed || currentEvent.changes.count { it.pressed } > 1) {
                    return@horizontalDrag
                  }
                  latestOnPointerInputDetected(InputDeviceMode.fromPointerType(change.type))
                  change.consume()
                  val currentCoords = handleCoords
                  val currentRootX =
                    if (currentCoords != null && currentCoords.isAttached) {
                      currentCoords.positionInRoot().x + change.position.x
                    } else {
                      change.position.x
                    }
                  val deltaPx = currentRootX - startRootX
                  val deltaMs =
                    TimelineErgonomicsHelper.pointerDeltaPxToTimelineMs(
                      deltaPx = deltaPx,
                      pxPerSecond = latestPxPerSecond,
                      inputMode = latestInputMode,
                      directDrag = true,
                    )
                  val targetMs = (initialEdgeMs + deltaMs).coerceAtLeast(0L)
                  if (targetMs != lastDispatchedMs) {
                    lastDispatchedMs = targetMs
                    latestOnTrimEdge(targetMs)
                  }
                }
              }
            } finally {
              isDragging = false
              if (didActivate) {
                latestOnEndTrim()
              }
              latestOnGestureScrollLockChanged(false)
            }
          }
        }
        .testTag(if (isStartEdge) "trim_handle_start_$clipId" else "trim_handle_end_$clipId"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      color = capColor,
      shape = bracketShape,
      border = BorderStroke(if (isDragging) 1.5.dp else 1.dp, capBorderColor),
      shadowElevation = if (isDragging) 6.dp else 2.dp,
      modifier =
        Modifier
          .width(if (isDragging) 16.dp else 13.dp)
          .height((trackRowHeight - 10.dp).coerceAtLeast(42.dp)),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          repeat(2) {
            Box(
              modifier =
                Modifier
                  .width(2.dp)
                  .height(16.dp)
                  .clip(RoundedCornerShape(1.dp))
                  .background(gripColor),
            )
          }
        }
      }
    }
  }
}

private fun formatRulerTimeLabel(ms: Long, includeTenths: Boolean): String {
  val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
  val minutes = totalSeconds / 60L
  val seconds = totalSeconds % 60L
  return if (includeTenths) {
    val tenths = (ms % 1000L) / 100L
    String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
  } else {
    String.format(Locale.US, "%02d:%02d", minutes, seconds)
  }
}

private fun formatClipDurationBadge(durationMs: Long): String {
  val safeSeconds = durationMs.coerceAtLeast(0L) / 1000.0
  return String.format(Locale.US, "%.1fs", safeSeconds)
}

@Composable
private fun trackAccentColor(track: Track): Color {
  val colors = LocalTrackColors.current
  return when {
    track.type == TrackType.VIDEO && track.isOverlay -> MaterialTheme.colorScheme.primary
    track.type == TrackType.VIDEO -> colors.videoTrack
    track.type == TrackType.AUDIO -> colors.audioTrack
    track.type == TrackType.SUBTITLE -> colors.subtitleTrack
    else -> colors.adjustmentTrack
  }
}

@Composable
private fun clipAccentColor(kind: ClipKind): Color {
  val colors = LocalTrackColors.current
  return when (kind) {
    ClipKind.VIDEO -> colors.videoTrack
    ClipKind.AUDIO -> colors.audioTrack
    ClipKind.SUBTITLE -> colors.subtitleTrack
    ClipKind.ADJUSTMENT -> colors.adjustmentTrack
  }
}

@Composable
internal fun markerColorFor(markerColor: MarkerColor): Color {
  val colors = LocalTrackColors.current
  return when (markerColor) {
    MarkerColor.AMBER -> colors.markerAmber
    MarkerColor.CYAN -> colors.markerCyan
    MarkerColor.CORAL -> colors.markerCoral
    MarkerColor.EMERALD -> colors.markerEmerald
    MarkerColor.VIOLET -> colors.markerViolet
  }
}

private fun msToDp(ms: Long, pxPerSecondDp: Dp): Dp = pxPerSecondDp * (ms / 1000f)
