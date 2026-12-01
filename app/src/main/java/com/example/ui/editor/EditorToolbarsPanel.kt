package com.example.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddToPhotos
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.core.ergonomics.InputDeviceMode
import com.example.core.media.model.PreviewQualityProfile
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerState
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKind
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.RippleScope
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.theme.GlassCard
import com.example.ui.theme.GlassTopBar
import com.example.ui.theme.LiquidGlassElevated
import com.example.ui.theme.LiquidGlassSurface
import com.example.ui.theme.LocalGlassSurfaceConfig
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioElectricCyanSoft
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioWarmAmber
import com.example.ui.theme.rememberSpecularBorderBrush
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun StudioHeaderBar(
  projectName: String,
  playheadMs: Long,
  totalDurationMs: Long,
  inputMode: InputDeviceMode,
  renderSettings: RenderSettings,
  canUndo: Boolean,
  canRedo: Boolean,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onSetPreviewQuality: (PreviewQualityProfile) -> Unit,
  onToggleProxies: () -> Unit,
  onOpenShortcuts: () -> Unit,
  compactSingleRow: Boolean = false,
  hardwareTier: HardwarePerformanceTier = HardwarePerformanceTier.BALANCED,
  onNavigateBack: (() -> Unit)? = null,
) {
  var showPlaybackSettings by remember { mutableStateOf(false) }
  val tierLabel =
    when (hardwareTier) {
      HardwarePerformanceTier.ULTRA_FLAGSHIP -> stringResource(R.string.hardware_tier_turbo_short)
      HardwarePerformanceTier.BALANCED -> stringResource(R.string.hardware_tier_balanced_short)
      HardwarePerformanceTier.SAFE_BASIC -> stringResource(R.string.hardware_tier_safe_short)
    }
  val tierAccent =
    when (hardwareTier) {
      HardwarePerformanceTier.ULTRA_FLAGSHIP -> StudioElectricCyan
      HardwarePerformanceTier.BALANCED -> StudioElectricCyanSoft
      HardwarePerformanceTier.SAFE_BASIC -> StudioWarmAmber
    }
  val tierCd = stringResource(R.string.cd_hardware_tier_badge, tierLabel)

  GlassTopBar(
    accentColor = if (hardwareTier == HardwarePerformanceTier.ULTRA_FLAGSHIP) StudioElectricCyan else null,
  ) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(
              horizontal = if (compactSingleRow) 10.dp else 12.dp,
              vertical = if (compactSingleRow) 2.dp else 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        if (onNavigateBack != null) {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("editor_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_navigate_back),
              tint = StudioTextPrimary,
            )
          }
        }
        Row(
          modifier = Modifier.weight(1f).padding(end = 6.dp).horizontalScroll(rememberScrollState()),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = projectName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = StudioTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Surface(
            color = ObsidianVoid.copy(alpha = 0.88f),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioElectricCyan, accentStrength = 0.45f)),
            modifier = Modifier.testTag("header_timecode_readout"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = formatTimecode(playheadMs),
                style = StudioTabularTypography.timecodeHero.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = StudioElectricCyan,
              )
              Text(
                text = " / ${formatTimecode(totalDurationMs)}",
                style = StudioTabularTypography.specValue.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = StudioTextSecondary,
              )
            }
          }
          Surface(
            color = tierAccent.copy(alpha = 0.14f),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = tierAccent, accentStrength = 0.65f)),
            modifier =
              Modifier
                .semantics { contentDescription = tierCd }
                .testTag("editor_hardware_tier_badge"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Box(
                modifier =
                  Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tierAccent),
              )
              Text(
                text = tierLabel,
                style = StudioTabularTypography.badgeNumeric,
                color = tierAccent,
                maxLines = 1,
              )
            }
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onUndo,
            enabled = canUndo,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("undo_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.Undo,
              contentDescription = stringResource(R.string.cd_undo),
            )
          }
          IconButton(
            onClick = onRedo,
            enabled = canRedo,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("redo_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.Redo,
              contentDescription = stringResource(R.string.cd_redo),
            )
          }
          Box {
            IconButton(
              onClick = { showPlaybackSettings = true },
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("quick_playback_settings_button"),
            ) {
              Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = stringResource(R.string.cd_quick_playback_settings),
                tint =
                  if (showPlaybackSettings) {
                    MaterialTheme.colorScheme.secondary
                  } else {
                    MaterialTheme.colorScheme.onSurface
                  },
              )
            }

            DropdownMenu(
              expanded = showPlaybackSettings,
              onDismissRequest = { showPlaybackSettings = false },
            ) {
              Text(
                text = stringResource(R.string.menu_preview_resolution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
              )
              PreviewQualityProfile.entries.forEach { profile ->
                val isSelected = renderSettings.previewQuality == profile
                DropdownMenuItem(
                  text = { Text(profile.label) },
                  leadingIcon = {
                    if (isSelected) {
                      Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                      )
                    } else {
                      Spacer(modifier = Modifier.size(20.dp))
                    }
                  },
                  onClick = {
                    onSetPreviewQuality(profile)
                    showPlaybackSettings = false
                  },
                  modifier = Modifier.testTag("menu_quality_${profile.name}"),
                )
              }
              HorizontalDivider()
              DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_use_proxies)) },
                trailingIcon = {
                  Text(
                    text = if (renderSettings.useProxiesForPreview) "ON" else "OFF",
                    style = MaterialTheme.typography.labelSmall,
                    color =
                      if (renderSettings.useProxiesForPreview) {
                        MaterialTheme.colorScheme.secondary
                      } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                      },
                  )
                },
                onClick = {
                  onToggleProxies()
                  showPlaybackSettings = false
                },
                modifier = Modifier.testTag("menu_toggle_proxies"),
              )
              HorizontalDivider()
              DropdownMenuItem(
                text = { Text(stringResource(R.string.title_keyboard_shortcuts)) },
                leadingIcon = {
                  Icon(imageVector = Icons.Default.Keyboard, contentDescription = null)
                },
                onClick = {
                  showPlaybackSettings = false
                  onOpenShortcuts()
                },
                modifier = Modifier.testTag("menu_open_shortcuts"),
              )
            }
          }
        }
      }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActivePreviewSummaryCard(
  uiState: TimelineSkeletonUiState,
  previewState: PreviewPlayerState,
  onBeginScrub: () -> Unit,
  onPlayheadScrub: (Long) -> Unit,
  onEndScrub: () -> Unit,
  onSeekToStart: () -> Unit,
  onStepBackFrame: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onStepForwardFrame: () -> Unit,
  onToggleLoop: () -> Unit,
  onToggleSnap: () -> Unit,
  onOpenCacheProxyTools: () -> Unit = {},
  modifier: Modifier = Modifier,
  compact: Boolean = false,
  fillAvailableHeight: Boolean = false,
  outerHorizontalPadding: Dp = 12.dp,
  outerVerticalPadding: Dp = 2.dp,
) {
  val totalMs = uiState.timeline.totalDurationMs.coerceAtLeast(1_000L)
  val selectedClip = uiState.selectedClip
  val isLoopEnabled = uiState.isPreviewLoopEnabled || previewState.isLoopEnabled
  val trackColors = LocalTrackColors.current

  val videoCfg = selectedClip?.takeIf { it.kind == ClipKind.VIDEO }?.videoConfig
  val adjCfg = selectedClip?.takeIf { it.kind == ClipKind.ADJUSTMENT }?.adjustmentConfig
  val resolvedColor =
    when {
      videoCfg != null -> BuiltInLutPresets.resolveEffectiveColor(videoCfg, uiState.savedLutPresets)
      adjCfg != null -> BuiltInLutPresets.resolveEffectiveColor(adjCfg, uiState.savedLutPresets)
      else -> null
    }
  val hasFx =
    (resolvedColor?.hasColorModifications == true) ||
      (videoCfg != null && (abs(videoCfg.rotationDegrees) > 0.5f || abs(videoCfg.scale - 1f) > 0.01f))
  val videoTelemetry =
    buildString {
      if (previewState.videoWidth > 0 && previewState.videoHeight > 0) {
        append(" · ${previewState.videoWidth}x${previewState.videoHeight}")
      }
      if (previewState.videoRotationDegrees != 0) {
        append(" · ${previewState.videoRotationDegrees}°")
      }
      val activeLut = resolvedColor?.activeLut
      if (activeLut != null) {
        append(" · ${activeLut.shortCode}")
      } else if (hasFx) {
        append(" · FX")
      }
      if (previewState.isScrubbing) append(" · SYNC")
    }

  val cacheLedColor =
    when {
      previewState.activeProxyCount > 0 ||
        (uiState.renderSettings.useProxiesForPreview && uiState.cacheStorageStats.proxiesBytes > 0L) ->
        trackColors.audioTrack
      previewState.diagnosticNotice != null ||
        uiState.cacheStorageStats.totalCacheBytes > 150L * 1024L * 1024L ->
        trackColors.markerAmber
      else -> MaterialTheme.colorScheme.secondary
    }
  val cacheStatusLabel =
    if (uiState.cacheStorageStats.totalCacheBytes > 0L) {
      stringResource(
        R.string.label_cache_status,
        TempCacheStorageManager.formatBytes(uiState.cacheStorageStats.totalCacheBytes),
      )
    } else {
      stringResource(R.string.label_cache_clean)
    }

  GlassCard(
    shape = RoundedCornerShape(14.dp),
    shadowElevation = 6.dp,
    modifier =
      modifier
        .fillMaxWidth()
        .let { if (fillAvailableHeight) it.fillMaxHeight() else it }
        .padding(horizontal = outerHorizontalPadding, vertical = outerVerticalPadding),
  ) {
    if (!fillAvailableHeight) {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(
              horizontal = if (compact) 8.dp else 10.dp,
              vertical = if (compact) 3.dp else 4.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Slider(
          value = uiState.timeline.playheadMs.toFloat().coerceIn(0f, totalMs.toFloat()),
          onValueChange = {
            onBeginScrub()
            onPlayheadScrub(it.toLong())
          },
          onValueChangeFinished = onEndScrub,
          valueRange = 0f..totalMs.toFloat(),
          colors =
            SliderDefaults.colors(
              thumbColor = MaterialTheme.colorScheme.primary,
              activeTrackColor = MaterialTheme.colorScheme.primary,
              inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
            ),
          modifier = Modifier.fillMaxWidth().height(20.dp).testTag("playhead_slider"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          TransportControlsTray(
            hasPlayableMedia = previewState.hasPlayableMedia,
            isPlaying = previewState.isPlaying,
            isLoopEnabled = isLoopEnabled,
            onSeekToStart = onSeekToStart,
            onStepBackFrame = onStepBackFrame,
            onTogglePlayPause = onTogglePlayPause,
            onStepForwardFrame = onStepForwardFrame,
            onToggleLoop = onToggleLoop,
          )

          Row(
            modifier =
              Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            FilterChip(
              selected = uiState.ergonomics.snapEnabled,
              onClick = onToggleSnap,
              leadingIcon = {
                Icon(
                  imageVector = Icons.Default.GridOn,
                  contentDescription = null,
                  modifier = Modifier.size(14.dp),
                )
              },
              label = { Text(stringResource(R.string.label_snap_short)) },
              modifier = Modifier.testTag("snap_toggle_chip"),
            )
          }
        }

        Box(
          modifier = Modifier.fillMaxWidth().height(16.dp),
          contentAlignment = Alignment.CenterStart,
        ) {
          if (uiState.lastStatusMessage != null) {
            Text(
              text = uiState.lastStatusMessage,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("status_feedback_text"),
            )
          }
        }
      }
    } else {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(
              horizontal = if (compact) 8.dp else 10.dp,
              vertical = if (compact) 4.dp else 6.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          val layerDotColor =
            when (selectedClip?.kind) {
              ClipKind.VIDEO ->
                if (selectedClip.videoConfig?.isOverlayContent == true) MaterialTheme.colorScheme.primary else trackColors.videoTrack
              ClipKind.AUDIO -> trackColors.audioTrack
              ClipKind.SUBTITLE -> trackColors.subtitleTrack
              ClipKind.ADJUSTMENT -> trackColors.adjustmentTrack
              null -> MaterialTheme.colorScheme.outlineVariant
            }
          val summaryText =
            selectedClip?.let {
              "${it.label} (${formatTimecode(it.durationMs)})$videoTelemetry"
            } ?: "${
              stringResource(
                R.string.label_timeline_idle_summary,
                uiState.timeline.tracks.size,
                uiState.timeline.clips.size,
              )
            }$videoTelemetry"
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(
              modifier =
                Modifier
                  .size(7.dp)
                  .clip(CircleShape)
                  .background(layerDotColor),
            )
            Text(
              text = summaryText,
              style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
          }

          val openCacheProxyCd = stringResource(R.string.cd_open_cache_proxy_tools)
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier =
              Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(8.dp))
                .semantics { contentDescription = openCacheProxyCd }
                .clickable(onClick = onOpenCacheProxyTools)
                .testTag("cache_proxy_status_indicator"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Box(
                modifier =
                  Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(cacheLedColor),
              )
              Text(
                text =
                  if (previewState.activeProxyCount > 0) {
                    "$cacheStatusLabel · ${previewState.activeProxyCount}p"
                  } else {
                    cacheStatusLabel
                  },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
              )
            }
          }
        }

        val controlsContent: @Composable () -> Unit = {
          FilterChip(
            selected = uiState.ergonomics.snapEnabled,
            onClick = onToggleSnap,
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.GridOn,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
            },
            label = {
              Text(
                if (uiState.ergonomics.snapEnabled) {
                  stringResource(R.string.label_snap_on)
                } else {
                  stringResource(R.string.label_snap_off)
                },
              )
            },
            modifier = Modifier.testTag("snap_toggle_chip"),
          )
        }

        if (compact) {
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            controlsContent()
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            controlsContent()
          }
        }

        if (uiState.lastStatusMessage != null) {
          Text(
            text = uiState.lastStatusMessage,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("status_feedback_text"),
          )
        }

        Slider(
          value = uiState.timeline.playheadMs.toFloat().coerceIn(0f, totalMs.toFloat()),
          onValueChange = {
            onBeginScrub()
            onPlayheadScrub(it.toLong())
          },
          onValueChangeFinished = onEndScrub,
          valueRange = 0f..totalMs.toFloat(),
          colors =
            SliderDefaults.colors(
              thumbColor = MaterialTheme.colorScheme.primary,
              activeTrackColor = MaterialTheme.colorScheme.primary,
              inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
            ),
          modifier = Modifier.fillMaxWidth().height(24.dp).testTag("playhead_slider"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          TransportControlsTray(
            hasPlayableMedia = previewState.hasPlayableMedia,
            isPlaying = previewState.isPlaying,
            isLoopEnabled = isLoopEnabled,
            onSeekToStart = onSeekToStart,
            onStepBackFrame = onStepBackFrame,
            onTogglePlayPause = onTogglePlayPause,
            onStepForwardFrame = onStepForwardFrame,
            onToggleLoop = onToggleLoop,
          )
        }
      }
    }
  }
}

@Composable
internal fun CompactLandscapeTransportStrip(
  uiState: TimelineSkeletonUiState,
  previewState: PreviewPlayerState,
  onBeginScrub: () -> Unit,
  onPlayheadScrub: (Long) -> Unit,
  onEndScrub: () -> Unit,
  onSeekToStart: () -> Unit,
  onStepBackFrame: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onStepForwardFrame: () -> Unit,
  onToggleLoop: () -> Unit,
  onToggleSnap: () -> Unit,
  modifier: Modifier = Modifier,
  outerHorizontalPadding: Dp = 8.dp,
) {
  val totalMs = uiState.timeline.totalDurationMs.coerceAtLeast(1_000L)
  val isLoopEnabled = uiState.isPreviewLoopEnabled || previewState.isLoopEnabled

  GlassCard(
    shape = RoundedCornerShape(14.dp),
    shadowElevation = 4.dp,
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = outerHorizontalPadding, vertical = 2.dp)
        .testTag("compact_landscape_transport_strip"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Slider(
        value = uiState.timeline.playheadMs.toFloat().coerceIn(0f, totalMs.toFloat()),
        onValueChange = {
          onBeginScrub()
          onPlayheadScrub(it.toLong())
        },
        onValueChangeFinished = onEndScrub,
        valueRange = 0f..totalMs.toFloat(),
        colors =
          SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
          ),
        modifier = Modifier.fillMaxWidth().height(20.dp).testTag("playhead_slider"),
      )

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        FilledIconButton(
          onClick = onTogglePlayPause,
          enabled = previewState.hasPlayableMedia,
          colors =
            IconButtonDefaults.filledIconButtonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
              disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
          modifier = Modifier.minimumInteractiveComponentSize().testTag("preview_play_pause_button"),
        ) {
          Icon(
            imageVector = if (previewState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = stringResource(R.string.action_play_pause_preview),
          )
        }

        FilterChip(
          selected = uiState.ergonomics.snapEnabled,
          onClick = onToggleSnap,
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.GridOn,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
            )
          },
          label = {
            Text(
              if (uiState.ergonomics.snapEnabled) {
                stringResource(R.string.label_snap_on)
              } else {
                stringResource(R.string.label_snap_off)
              },
            )
          },
          modifier = Modifier.testTag("snap_toggle_chip"),
        )

        IconButton(
          onClick = onStepBackFrame,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_step_back_button"),
        ) {
          Icon(
            imageVector = Icons.Default.ChevronLeft,
            contentDescription = stringResource(R.string.cd_transport_step_back),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        IconButton(
          onClick = onStepForwardFrame,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_step_forward_button"),
        ) {
          Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = stringResource(R.string.cd_transport_step_forward),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        IconButton(
          onClick = onSeekToStart,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_start_button"),
        ) {
          Icon(
            imageVector = Icons.Default.SkipPrevious,
            contentDescription = stringResource(R.string.cd_transport_start),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        IconButton(
          onClick = onToggleLoop,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_loop_button"),
        ) {
          Icon(
            imageVector = Icons.Default.Repeat,
            contentDescription = stringResource(R.string.cd_transport_loop),
            tint =
              if (isLoopEnabled) {
                MaterialTheme.colorScheme.secondary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
          )
        }
      }
    }
  }
}

@Composable
private fun TransportControlsTray(
  hasPlayableMedia: Boolean,
  isPlaying: Boolean,
  isLoopEnabled: Boolean,
  onSeekToStart: () -> Unit,
  onStepBackFrame: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onStepForwardFrame: () -> Unit,
  onToggleLoop: () -> Unit,
) {
  GlassCard(
    shape = RoundedCornerShape(14.dp),
    elevated = true,
    accentColor = if (isPlaying) StudioElectricCyan else null,
    accentBorderStrength = if (isPlaying) 0.55f else 0.35f,
    modifier = Modifier.testTag("transport_controls_tray"),
  ) {
    Row(
      modifier =
        Modifier
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 4.dp, vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      IconButton(
        onClick = onSeekToStart,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_start_button"),
      ) {
        Icon(
          imageVector = Icons.Default.SkipPrevious,
          contentDescription = stringResource(R.string.cd_transport_start),
          tint = MaterialTheme.colorScheme.onSurface,
        )
      }

      IconButton(
        onClick = onStepBackFrame,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_step_back_button"),
      ) {
        Icon(
          imageVector = Icons.Default.ChevronLeft,
          contentDescription = stringResource(R.string.cd_transport_step_back),
          tint = MaterialTheme.colorScheme.onSurface,
        )
      }

      FilledIconButton(
        onClick = onTogglePlayPause,
        enabled = hasPlayableMedia,
        colors =
          IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
        modifier = Modifier.minimumInteractiveComponentSize().testTag("preview_play_pause_button"),
      ) {
        Icon(
          imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
          contentDescription = stringResource(R.string.action_play_pause_preview),
        )
      }

      IconButton(
        onClick = onStepForwardFrame,
        modifier =
          Modifier
            .minimumInteractiveComponentSize()
            .testTag("transport_step_forward_button"),
      ) {
        Icon(
          imageVector = Icons.Default.ChevronRight,
          contentDescription = stringResource(R.string.cd_transport_step_forward),
          tint = MaterialTheme.colorScheme.onSurface,
        )
      }

      IconButton(
        onClick = onToggleLoop,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("transport_loop_button"),
      ) {
        Icon(
          imageVector = Icons.Default.Repeat,
          contentDescription = stringResource(R.string.cd_transport_loop),
          tint =
            if (isLoopEnabled) {
              MaterialTheme.colorScheme.secondary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
      }
    }
  }
}

private data class RailActionSpec(
  val icon: ImageVector,
  val label: String,
  val contentDescription: String,
  val isSelected: Boolean = false,
  val enabled: Boolean = true,
  val isCutOrTrim: Boolean = false,
  val isDanger: Boolean = false,
  val collapseOnInvoke: Boolean = true,
  val onClick: () -> Unit,
  val tag: String,
)

@Composable
internal fun RightEditActionRail(
  uiState: TimelineSkeletonUiState,
  onSplitAtPlayhead: () -> Unit,
  onToggleTrimPanel: () -> Unit,
  onToggleAdjustmentsPanel: () -> Unit,
  onQuickColorLut: () -> Unit,
  onToggleKeyframesPanel: () -> Unit,
  onDuplicateClip: () -> Unit,
  onToggleRipple: () -> Unit,
  onCycleRippleScope: () -> Unit,
  onToggleClipEnabled: () -> Unit,
  onToggleClipMuted: () -> Unit = {},
  onUpdateSelectedClipVolume: (Float, Boolean) -> Unit = { _, _ -> },
  onBeginClipAudioEdit: () -> Unit = {},
  onEndClipAudioEdit: () -> Unit = {},
  onDeleteClip: () -> Unit,
  onAddMarker: () -> Unit,
  onOpenAudioTools: () -> Unit,
  onOpenSubtitlesBatch: () -> Unit,
  onOpenAttributesSnapshots: () -> Unit,
  onClearSelection: () -> Unit = {},
  onQuickAddAudio: () -> Unit = {},
  onQuickAddOverlay: () -> Unit = {},
  onQuickAddEffects: () -> Unit = {},
  onQuickAddText: () -> Unit = {},
  onOpenStudioLibraries: () -> Unit = {},
  onFitAudioToVideo: () -> Unit = {},
  onSplitAudioAtPlayhead: () -> Unit = {},
  onRepeatAudioToVideo: () -> Unit = {},
  onSpeedFitAudioToVideo: () -> Unit = {},
  isExpanded: Boolean = true,
  onExpandedChange: (Boolean) -> Unit = {},
  onDragDelta: (Offset) -> Unit = {},
  onBubbleBoundsChanged: (Rect) -> Unit = {},
  onListBoundsChanged: (Rect) -> Unit = {},
  onOpenMenuStateChanged: (Boolean) -> Unit = {},
  bubbleSize: Dp = 52.dp,
  bubbleOffsetPx: Offset = Offset.Zero,
  listOffsetPx: Offset = Offset.Zero,
  listWidth: Dp = 220.dp,
  maxListHeight: Dp = 320.dp,
  expandUpward: Boolean = false,
  alignListToStart: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val glass = LocalGlassSurfaceConfig.current
  val selectedClip = uiState.selectedClip
  val selectedTrack = selectedClip?.let { clip -> uiState.timeline.tracks.find { it.trackId == clip.trackId } }
  val isSelectedLocked = selectedClip?.isLocked == true || selectedTrack?.isLocked == true
  val rippleEnabled = uiState.timeline.editOptions.rippleEnabled
  val rippleScope = uiState.timeline.editOptions.rippleScope
  val trackColors = LocalTrackColors.current

  val isOverlayVideo =
    selectedClip?.kind == ClipKind.VIDEO &&
      (selectedTrack?.isOverlay == true || selectedClip.videoConfig?.isOverlayContent == true)
  val isVideo = selectedClip?.kind == ClipKind.VIDEO
  val isAudio = selectedClip?.kind == ClipKind.AUDIO
  val isSubtitle = selectedClip?.kind == ClipKind.SUBTITLE
  val isAdjustment = selectedClip?.kind == ClipKind.ADJUSTMENT
  val isNonAudioOverlay =
    isVideo &&
      (
        selectedClip.videoConfig?.let {
          it.overlayKind == OverlayContentKind.IMAGE ||
            it.overlayKind == OverlayContentKind.STICKER ||
            it.overlayKind == OverlayContentKind.LOGO
        } == true ||
          selectedClip.assetId?.let { id ->
            uiState.assets.find { it.assetId == id }?.type == MediaType.IMAGE
          } == true
      )
  val hasClipAudio = (isVideo && !isNonAudioOverlay) || isAudio
  val clipAudioVolume =
    when (selectedClip?.kind) {
      ClipKind.VIDEO -> selectedClip.videoConfig?.volume ?: 1f
      ClipKind.AUDIO -> selectedClip.audioConfig?.volume ?: 1f
      else -> 1f
    }
  val isClipMuted = hasClipAudio && clipAudioVolume <= 0.001f
  val canColorLutSelected = isVideo || isAdjustment
  val canKeyframeSelected = isVideo || isAudio
  var showQuickVolumeMenu by remember { mutableStateOf(false) }
  var showRepeatFitMenu by remember { mutableStateOf(false) }

  LaunchedEffect(selectedClip?.clipId, isExpanded) {
    if (!isExpanded) {
      showQuickVolumeMenu = false
      showRepeatFitMenu = false
    }
  }

  LaunchedEffect(showQuickVolumeMenu, showRepeatFitMenu) {
    onOpenMenuStateChanged(showQuickVolumeMenu || showRepeatFitMenu)
  }

  val contextLabel =
    when {
      isOverlayVideo -> stringResource(R.string.context_mode_overlay)
      isVideo -> stringResource(R.string.context_mode_video)
      isAudio -> stringResource(R.string.context_mode_audio)
      isSubtitle -> stringResource(R.string.context_mode_subtitle)
      isAdjustment -> stringResource(R.string.context_mode_adjustment)
      else -> stringResource(R.string.context_mode_timeline)
    }
  val contextAccent =
    when {
      isOverlayVideo -> MaterialTheme.colorScheme.primary
      isVideo -> trackColors.videoTrack
      isAudio -> trackColors.audioTrack
      isSubtitle -> trackColors.subtitleTrack
      isAdjustment -> trackColors.adjustmentTrack
      else -> MaterialTheme.colorScheme.secondary
    }

  val actions = mutableListOf<RailActionSpec>()
  if (selectedClip != null) {
    actions +=
      RailActionSpec(
        icon = Icons.Default.ContentCut,
        label = stringResource(R.string.action_split_playhead),
        contentDescription = stringResource(R.string.cd_split_clip),
        isCutOrTrim = true,
        onClick = onSplitAtPlayhead,
        tag = "split_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.Straighten,
        label = stringResource(R.string.action_trim_range),
        contentDescription = stringResource(R.string.title_trim_panel),
        isSelected = uiState.activeSubPanel == EditorToolSubPanel.TRIM,
        isCutOrTrim = true,
        enabled = !isSelectedLocked,
        onClick = onToggleTrimPanel,
        tag = "open_trim_panel_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.Tune,
        label = stringResource(R.string.title_inspector_console),
        contentDescription = stringResource(R.string.title_adjustments_panel),
        isSelected = uiState.activeSubPanel == EditorToolSubPanel.ADJUSTMENTS,
        onClick = onToggleAdjustmentsPanel,
        tag = "open_adjustments_panel_button",
      )
    if (canColorLutSelected) {
      actions +=
        RailActionSpec(
          icon = Icons.Default.Palette,
          label = stringResource(R.string.action_quick_lut),
          contentDescription = stringResource(R.string.cd_quick_inspector_lut),
          isSelected =
            uiState.activeSubPanel == EditorToolSubPanel.ADJUSTMENTS &&
              uiState.activeInspectorTab == InspectorTab.COLOR_LUT,
          onClick = onQuickColorLut,
          tag = "open_lut_quick_button",
        )
    }
    if (canKeyframeSelected) {
      actions +=
        RailActionSpec(
          icon = Icons.Default.Diamond,
          label = stringResource(R.string.action_keyframes),
          contentDescription = stringResource(R.string.editor_keyframes_title),
          isSelected = uiState.activeSubPanel == EditorToolSubPanel.KEYFRAMES,
          onClick = onToggleKeyframesPanel,
          tag = "open_keyframes_panel_button",
        )
    }
    if (hasClipAudio) {
      actions +=
        RailActionSpec(
          icon = Icons.Default.GraphicEq,
          label = stringResource(R.string.action_audio_tools),
          contentDescription = stringResource(R.string.action_audio_tools),
          isSelected = uiState.activeSheet == EditorToolSheet.AUDIO,
          onClick = onOpenAudioTools,
          tag = "open_audio_tools_chip",
        )
      actions +=
        RailActionSpec(
          icon =
            if (isClipMuted) {
              Icons.AutoMirrored.Filled.VolumeUp
            } else {
              Icons.AutoMirrored.Filled.VolumeOff
            },
          label =
            if (isClipMuted) {
              stringResource(R.string.dock_label_unmute)
            } else {
              stringResource(R.string.action_mute_clip)
            },
          contentDescription = stringResource(R.string.cd_mute_selected_clip),
          isSelected = isClipMuted,
          isCutOrTrim = isClipMuted,
          enabled = !isSelectedLocked,
          onClick = onToggleClipMuted,
          tag = "toggle_mute_selected_clip_button",
        )
    }
    if (isAudio) {
      actions +=
        RailActionSpec(
          icon = Icons.Default.FitScreen,
          label = stringResource(R.string.action_audio_fit_video),
          contentDescription = stringResource(R.string.cd_audio_fit_video),
          enabled = !isSelectedLocked,
          onClick = onFitAudioToVideo,
          tag = "audio_fit_to_video_button",
        )
      actions +=
        RailActionSpec(
          icon = Icons.Default.ContentCut,
          label = stringResource(R.string.action_audio_split_playhead),
          contentDescription = stringResource(R.string.cd_audio_split_playhead),
          isCutOrTrim = true,
          enabled = !isSelectedLocked,
          onClick = onSplitAudioAtPlayhead,
          tag = "audio_split_playhead_button",
        )
      actions +=
        RailActionSpec(
          icon = Icons.Default.Repeat,
          label = stringResource(R.string.action_audio_repeat_fit),
          contentDescription = stringResource(R.string.cd_audio_repeat_fit),
          isSelected = showRepeatFitMenu,
          enabled = !isSelectedLocked,
          collapseOnInvoke = false,
          onClick = { showRepeatFitMenu = true },
          tag = "audio_repeat_fit_button",
        )
    }
    if (isSubtitle) {
      actions +=
        RailActionSpec(
          icon = Icons.Default.Subtitles,
          label = stringResource(R.string.action_subtitles_batch),
          contentDescription = stringResource(R.string.action_subtitles_batch),
          isSelected = uiState.activeSheet == EditorToolSheet.SUBTITLES,
          onClick = onOpenSubtitlesBatch,
          tag = "open_subtitles_chip",
        )
    }
    actions +=
      RailActionSpec(
        icon = Icons.Default.FileCopy,
        label = stringResource(R.string.action_duplicate_clip),
        contentDescription = stringResource(R.string.cd_duplicate_clip),
        enabled = selectedTrack?.isLocked != true,
        onClick = onDuplicateClip,
        tag = "duplicate_clip_button",
      )
    val isClipEnabled = selectedClip.isEnabled
    actions +=
      RailActionSpec(
        icon = if (isClipEnabled) Icons.Default.VisibilityOff else Icons.Default.Visibility,
        label =
          if (isClipEnabled) {
            stringResource(R.string.dock_label_disable)
          } else {
            stringResource(R.string.dock_label_enable)
          },
        contentDescription = stringResource(R.string.cd_toggle_clip_enabled),
        isSelected = !isClipEnabled,
        isCutOrTrim = !isClipEnabled,
        enabled = selectedTrack?.isLocked != true,
        onClick = onToggleClipEnabled,
        tag = "toggle_enable_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.DeleteOutline,
        label = stringResource(R.string.dock_label_delete),
        contentDescription = stringResource(R.string.cd_delete_clip),
        isDanger = true,
        enabled = !isSelectedLocked,
        onClick = onDeleteClip,
        tag = "delete_clip_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.LibraryMusic,
        label = stringResource(R.string.quick_dock_add_audio),
        contentDescription = stringResource(R.string.cd_quick_dock_add_audio),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.AUDIO,
        onClick = onQuickAddAudio,
        tag = "quick_add_audio_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.AddToPhotos,
        label = stringResource(R.string.quick_dock_add_overlay),
        contentDescription = stringResource(R.string.cd_quick_dock_add_overlay),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.OVERLAY,
        onClick = onQuickAddOverlay,
        tag = "quick_add_overlay_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.AutoFixHigh,
        label = stringResource(R.string.quick_dock_add_effects),
        contentDescription = stringResource(R.string.cd_quick_dock_add_effects),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.EFFECTS,
        isCutOrTrim = true,
        onClick = onQuickAddEffects,
        tag = "quick_add_effects_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.TextFields,
        label = stringResource(R.string.quick_dock_add_text),
        contentDescription = stringResource(R.string.cd_quick_dock_add_text),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.TEXT,
        onClick = onQuickAddText,
        tag = "quick_add_text_button",
      )
  } else {
    if (uiState.timeline.clips.isNotEmpty()) {
      actions +=
        RailActionSpec(
          icon = Icons.Default.ContentCut,
          label = stringResource(R.string.action_split_playhead),
          contentDescription = stringResource(R.string.cd_split_clip),
          isCutOrTrim = true,
          onClick = onSplitAtPlayhead,
          tag = "split_button",
        )
    }
    actions +=
      RailActionSpec(
        icon = Icons.Default.LibraryMusic,
        label = stringResource(R.string.quick_dock_add_audio),
        contentDescription = stringResource(R.string.cd_quick_dock_add_audio),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.AUDIO,
        onClick = onQuickAddAudio,
        tag = "quick_add_audio_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.AddToPhotos,
        label = stringResource(R.string.quick_dock_add_overlay),
        contentDescription = stringResource(R.string.cd_quick_dock_add_overlay),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.OVERLAY,
        onClick = onQuickAddOverlay,
        tag = "quick_add_overlay_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.AutoFixHigh,
        label = stringResource(R.string.quick_dock_add_effects),
        contentDescription = stringResource(R.string.cd_quick_dock_add_effects),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.EFFECTS,
        isCutOrTrim = true,
        onClick = onQuickAddEffects,
        tag = "quick_add_effects_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.TextFields,
        label = stringResource(R.string.quick_dock_add_text),
        contentDescription = stringResource(R.string.cd_quick_dock_add_text),
        isSelected = uiState.activeInsertRequest?.kind == TimelineInsertKind.TEXT,
        onClick = onQuickAddText,
        tag = "quick_add_text_button",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.GraphicEq,
        label = stringResource(R.string.action_audio_tools),
        contentDescription = stringResource(R.string.action_audio_tools),
        isSelected = uiState.activeSheet == EditorToolSheet.AUDIO,
        onClick = onOpenAudioTools,
        tag = "open_audio_tools_chip",
      )
    actions +=
      RailActionSpec(
        icon = Icons.Default.Subtitles,
        label = stringResource(R.string.action_subtitles_batch),
        contentDescription = stringResource(R.string.action_subtitles_batch),
        isSelected = uiState.activeSheet == EditorToolSheet.SUBTITLES,
        onClick = onOpenSubtitlesBatch,
        tag = "open_subtitles_chip",
      )
  }
  actions +=
    RailActionSpec(
      icon = Icons.Default.BookmarkAdd,
      label = stringResource(R.string.action_add_marker),
      contentDescription = stringResource(R.string.cd_add_marker),
      onClick = onAddMarker,
      tag = "add_marker_button",
    )
  actions +=
    RailActionSpec(
      icon = Icons.Default.Layers,
      label = if (rippleEnabled) stringResource(R.string.action_ripple_on) else stringResource(R.string.action_ripple_off),
      contentDescription = stringResource(R.string.cd_toggle_ripple),
      isSelected = rippleEnabled,
      onClick = onToggleRipple,
      tag = "ripple_toggle_button",
    )
  if (rippleEnabled) {
    actions +=
      RailActionSpec(
        icon = Icons.Default.Speed,
        label =
          when (rippleScope) {
            RippleScope.SAME_TRACK -> stringResource(R.string.dock_label_ripple_track)
            RippleScope.ALL_TRACKS -> stringResource(R.string.dock_label_ripple_all)
          },
        contentDescription = stringResource(R.string.action_ripple_scope_all),
        isSelected = rippleScope == RippleScope.ALL_TRACKS,
        onClick = onCycleRippleScope,
        tag = "ripple_scope_chip",
      )
  }
  actions +=
    RailActionSpec(
      icon = Icons.Default.AutoAwesome,
      label = stringResource(R.string.action_open_studio_libraries),
      contentDescription = stringResource(R.string.cd_open_studio_libraries),
      isSelected = uiState.activeSheet == EditorToolSheet.STUDIO_LIBRARY,
      onClick = onOpenStudioLibraries,
      tag = "open_studio_libraries_button",
    )
  actions +=
    RailActionSpec(
      icon = Icons.Default.ContentCopy,
      label = stringResource(R.string.dock_label_attributes),
      contentDescription = stringResource(R.string.action_attributes_snapshots),
      isSelected = uiState.activeSheet == EditorToolSheet.ATTRIBUTES_SNAPSHOTS,
      onClick = onOpenAttributesSnapshots,
      tag = "open_attrs_snapshots_chip",
    )

  val expandCd = stringResource(R.string.cd_capsule_expand)
  val collapseCd = stringResource(R.string.cd_capsule_collapse)
  val bubbleActionCd = if (isExpanded) collapseCd else expandCd
  val latestExpanded by rememberUpdatedState(isExpanded)
  val latestOnExpandedChange by rememberUpdatedState(onExpandedChange)
  val latestOnDragDelta by rememberUpdatedState(onDragDelta)
  var bubbleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var isBubblePressed by remember { mutableStateOf(false) }
  var isBubbleDragging by remember { mutableStateOf(false) }
  val bubbleScale by animateFloatAsState(
    targetValue =
      when {
        isBubbleDragging -> 1.07f
        isBubblePressed -> 0.92f
        else -> 1f
      },
    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
    label = "scissors_bubble_scale",
  )

  // 1) Compact circular draggable floating scissors bubble (the sole UI visible when collapsed)
  Box(
    modifier =
      modifier
        .offset { IntOffset(bubbleOffsetPx.x.roundToInt(), bubbleOffsetPx.y.roundToInt()) }
        .zIndex(9f)
        .onGloballyPositioned { coords ->
          bubbleCoords = coords
          if (coords.isAttached) {
            onBubbleBoundsChanged(coords.boundsInRoot())
          }
        }
        .testTag("right_edit_action_rail"),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        if (!isExpanded) {
          Modifier.testTag("floating_contextual_dock")
        } else {
          Modifier
        },
      contentAlignment = Alignment.Center,
    ) {
    val bubbleBorderBrush =
      rememberSpecularBorderBrush(
        accentColor = if (isExpanded || isBubbleDragging) StudioElectricCyan else contextAccent,
        accentStrength = if (isExpanded || isBubbleDragging) 0.85f else 0.65f,
      )
    Surface(
      color =
        if (isExpanded) {
          StudioElectricCyan
        } else {
          LiquidGlassElevated.copy(alpha = (glass.elevatedAlpha + 0.08f).coerceAtMost(0.96f))
        },
      shape = CircleShape,
      border = BorderStroke(if (isExpanded || isBubbleDragging) 1.5.dp else 1.dp, bubbleBorderBrush),
      shadowElevation = if (glass.enableBlurAndGlow) { if (isBubbleDragging) 14.dp else 10.dp } else 0.dp,
      modifier =
        Modifier
          .size(bubbleSize)
          .minimumInteractiveComponentSize()
          .graphicsLayer {
            scaleX = bubbleScale
            scaleY = bubbleScale
          }
          .pointerHoverIcon(PointerIcon.Hand)
          .clip(CircleShape)
          .semantics {
            contentDescription = bubbleActionCd
            onClick {
              latestOnExpandedChange(!latestExpanded)
              true
            }
          }
          .pointerInput(Unit) {
            awaitEachGesture {
              val down = awaitFirstDown(requireUnconsumed = false)
              isBubblePressed = true
              val startCoords = bubbleCoords
              val startRootPos =
                if (startCoords != null && startCoords.isAttached) {
                  startCoords.localToRoot(down.position)
                } else {
                  down.position
                }
              var lastRootPos = startRootPos
              var didDrag = false
              var cancelledByMultiTouch = false
              val dragThresholdPx = viewConfiguration.touchSlop

              try {
                while (true) {
                  val event = awaitPointerEvent()
                  if (event.changes.count { it.pressed } > 1) {
                    cancelledByMultiTouch = true
                    break
                  }
                  val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                  if (!change.pressed) {
                    if (!didDrag && !cancelledByMultiTouch && !change.isConsumed) {
                      change.consume()
                      latestOnExpandedChange(!latestExpanded)
                    }
                    break
                  }
                  val curCoords = bubbleCoords
                  val curRootPos =
                    if (curCoords != null && curCoords.isAttached) {
                      curCoords.localToRoot(change.position)
                    } else {
                      change.position
                    }
                  if (!didDrag && (curRootPos - startRootPos).getDistance() > dragThresholdPx) {
                    didDrag = true
                    isBubbleDragging = true
                  }
                  if (didDrag) {
                    val delta = curRootPos - lastRootPos
                    change.consume()
                    if (delta != Offset.Zero) {
                      latestOnDragDelta(delta)
                    }
                  }
                  lastRootPos = curRootPos
                }
              } finally {
                isBubblePressed = false
                isBubbleDragging = false
              }
            }
          }
          .testTag("tools_capsule_toggle_button"),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .background(
              if (isExpanded) {
                Brush.linearGradient(
                  listOf(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                  ),
                )
              } else {
                Brush.linearGradient(
                  listOf(
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f),
                  ),
                )
              },
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Default.ContentCut,
          contentDescription = null,
          tint =
            if (isExpanded) {
              MaterialTheme.colorScheme.onPrimary
            } else {
              MaterialTheme.colorScheme.primary
            },
          modifier = Modifier.size(22.dp),
        )
      }
    }
    }
  }

  // 2) Vertical top-to-bottom contextual list (flips upward automatically near bottom edge)
  val listContainerAlignment =
    when {
      expandUpward && alignListToStart -> Alignment.BottomStart
      expandUpward -> Alignment.BottomEnd
      alignListToStart -> Alignment.TopStart
      else -> Alignment.TopEnd
    }

  Box(
    modifier =
      modifier
        .offset { IntOffset(listOffsetPx.x.roundToInt(), listOffsetPx.y.roundToInt()) }
        .width(listWidth)
        .heightIn(max = maxListHeight)
        .let { base ->
          if (expandUpward) base.height(maxListHeight) else base
        }
        .zIndex(8.5f),
    contentAlignment = listContainerAlignment,
  ) {
    AnimatedVisibility(
      visible = isExpanded,
      enter =
        expandVertically(
          animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
          expandFrom = if (expandUpward) Alignment.Bottom else Alignment.Top,
        ) + fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMedium)),
      exit =
        shrinkVertically(
          animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
          shrinkTowards = if (expandUpward) Alignment.Bottom else Alignment.Top,
        ) + fadeOut(animationSpec = spring(stiffness = Spring.StiffnessHigh)),
      label = "floating_scissors_list_visibility",
    ) {
      GlassCard(
        elevated = true,
        accentColor = contextAccent,
        accentBorderStrength = 0.55f,
        containerAlphaOverride = (glass.elevatedAlpha + 0.04f).coerceIn(0.38f, 0.55f),
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 12.dp,
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(max = maxListHeight)
            .onGloballyPositioned { coords ->
              if (coords.isAttached) {
                onListBoundsChanged(coords.boundsInRoot())
              }
            }
            .testTag("floating_contextual_dock"),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .background(ObsidianVoid.copy(alpha = 0.46f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(
              modifier =
                Modifier
                  .size(7.dp)
                  .clip(CircleShape)
                  .background(contextAccent),
            )
            Text(
              text = contextLabel,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = contextAccent,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f).testTag("contextual_dock_mode_label"),
            )

            if (selectedClip != null && hasClipAudio) {
              Box {
                val volPct = (clipAudioVolume * 100f).roundToInt()
                val quickVolCd = stringResource(R.string.cd_quick_volume_clip)
                Surface(
                  color =
                    if (isClipMuted) {
                      MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                    } else {
                      MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f)
                    },
                  shape = RoundedCornerShape(999.dp),
                  border =
                    BorderStroke(
                      1.dp,
                      if (isClipMuted) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                      } else {
                        MaterialTheme.colorScheme.outlineVariant
                      },
                    ),
                  modifier =
                    Modifier
                      .pointerHoverIcon(PointerIcon.Hand)
                      .clip(RoundedCornerShape(999.dp))
                      .semantics { contentDescription = quickVolCd }
                      .clickable(enabled = !isSelectedLocked) {
                        showQuickVolumeMenu = true
                      }
                      .testTag("selected_clip_volume_pill"),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Icon(
                      imageVector =
                        if (isClipMuted) {
                          Icons.AutoMirrored.Filled.VolumeOff
                        } else {
                          Icons.AutoMirrored.Filled.VolumeUp
                        },
                      contentDescription = null,
                      tint =
                        if (isClipMuted) {
                          MaterialTheme.colorScheme.error
                        } else {
                          MaterialTheme.colorScheme.primary
                        },
                      modifier = Modifier.size(12.dp),
                    )
                    Text(
                      text =
                        if (isClipMuted) {
                          stringResource(R.string.label_clip_muted_short)
                        } else {
                          stringResource(R.string.label_clip_volume_short, volPct)
                        },
                      style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontFeatureSettings = "tnum"),
                      fontWeight = FontWeight.SemiBold,
                      color =
                        if (isClipMuted) {
                          MaterialTheme.colorScheme.error
                        } else {
                          MaterialTheme.colorScheme.onSurface
                        },
                      maxLines = 1,
                    )
                  }
                }

                DropdownMenu(
                  expanded = showQuickVolumeMenu,
                  onDismissRequest = { showQuickVolumeMenu = false },
                  modifier = Modifier.testTag("quick_volume_popover"),
                ) {
                  Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text =
                        if (isClipMuted) {
                          stringResource(R.string.label_clip_muted_short)
                        } else {
                          stringResource(R.string.label_volume_pct, volPct)
                        },
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.SemiBold,
                    )
                    Slider(
                      value = clipAudioVolume.coerceIn(0f, 2f),
                      onValueChange = { nextVol ->
                        onBeginClipAudioEdit()
                        onUpdateSelectedClipVolume(nextVol, true)
                      },
                      onValueChangeFinished = {
                        onEndClipAudioEdit()
                      },
                      valueRange = 0f..2f,
                      modifier = Modifier.defaultMinSize(minWidth = 180.dp).testTag("quick_volume_slider"),
                    )
                    Row(
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      listOf(0f to "0%", 0.5f to "50%", 1f to "100%", 1.5f to "150%").forEach { (presetVol, presetLabel) ->
                        FilterChip(
                          selected = abs(clipAudioVolume - presetVol) < 0.03f,
                          onClick = {
                            onUpdateSelectedClipVolume(presetVol, false)
                            showQuickVolumeMenu = false
                          },
                          label = { Text(presetLabel, style = MaterialTheme.typography.labelSmall) },
                          modifier = Modifier.testTag("quick_volume_preset_${(presetVol * 100f).roundToInt()}"),
                        )
                      }
                    }
                  }
                }
              }
            }

            if (selectedClip != null) {
              Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f),
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier =
                  Modifier
                    .size(26.dp)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clip(CircleShape)
                    .clickable(onClick = onClearSelection)
                    .testTag("clear_clip_selection_button"),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.cd_clear_selection),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                  )
                }
              }
            }
          }

          SpecularDivider(accentColor = contextAccent.copy(alpha = 0.45f))

          Column(
            modifier =
              Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
          ) {
            actions.forEachIndexed { idx, spec ->
              val isSectionDividerBeforeInsert =
                selectedClip != null && spec.tag == "quick_add_audio_button"
              if (isSectionDividerBeforeInsert && idx > 0) {
                HorizontalDivider(
                  thickness = 0.5.dp,
                  color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
              }

              if (spec.tag == "audio_repeat_fit_button") {
                Box(modifier = Modifier.fillMaxWidth()) {
                  FloatingToolListRow(
                    spec = spec,
                    onInvoke = spec.onClick,
                  )
                  DropdownMenu(
                    expanded = showRepeatFitMenu,
                    onDismissRequest = { showRepeatFitMenu = false },
                    modifier = Modifier.testTag("audio_repeat_fit_menu"),
                  ) {
                    DropdownMenuItem(
                      text = { Text(stringResource(R.string.audio_repeat_loop_option)) },
                      leadingIcon = { Icon(Icons.Default.Repeat, contentDescription = null) },
                      onClick = {
                        showRepeatFitMenu = false
                        onRepeatAudioToVideo()
                        onExpandedChange(false)
                      },
                      modifier = Modifier.testTag("audio_repeat_loop_option"),
                    )
                    DropdownMenuItem(
                      text = { Text(stringResource(R.string.audio_speed_fit_option)) },
                      leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null) },
                      onClick = {
                        showRepeatFitMenu = false
                        onSpeedFitAudioToVideo()
                        onExpandedChange(false)
                      },
                      modifier = Modifier.testTag("audio_speed_fit_option"),
                    )
                  }
                }
              } else {
                FloatingToolListRow(
                  spec = spec,
                  onInvoke = {
                    spec.onClick()
                    if (spec.collapseOnInvoke) {
                      onExpandedChange(false)
                    }
                  },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FloatingToolListRow(
  spec: RailActionSpec,
  onInvoke: () -> Unit,
) {
  val haptic = LocalHapticFeedback.current
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()

  val accentColor =
    when {
      spec.isDanger -> MaterialTheme.colorScheme.error
      spec.isCutOrTrim -> MaterialTheme.colorScheme.tertiary
      else -> MaterialTheme.colorScheme.primary
    }

  val targetRowBg =
    when {
      isPressed && spec.enabled -> accentColor.copy(alpha = 0.20f)
      spec.isSelected -> accentColor.copy(alpha = 0.14f)
      else -> Color.Transparent
    }
  val targetContent =
    when {
      spec.isDanger -> MaterialTheme.colorScheme.error
      spec.isSelected -> accentColor
      spec.isCutOrTrim -> MaterialTheme.colorScheme.tertiary
      isPressed && spec.enabled -> accentColor
      else -> MaterialTheme.colorScheme.onSurface
    }
  val rowBg by animateColorAsState(targetValue = targetRowBg, label = "tool_row_bg")
  val contentColor by animateColorAsState(targetValue = targetContent, label = "tool_row_fg")

  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .defaultMinSize(minWidth = 48.dp, minHeight = 42.dp)
        .minimumInteractiveComponentSize()
        .padding(horizontal = 6.dp, vertical = 1.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(rowBg)
        .alpha(if (spec.enabled) 1f else 0.38f)
        .pointerHoverIcon(if (spec.enabled) PointerIcon.Hand else PointerIcon.Default)
        .clickable(
          enabled = spec.enabled,
          interactionSource = interactionSource,
          indication = ripple(bounded = true, color = accentColor),
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onInvoke()
          },
        )
        .padding(horizontal = 8.dp, vertical = 7.dp)
        .testTag(spec.tag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Icon(
      imageVector = spec.icon,
      contentDescription = spec.contentDescription,
      tint = contentColor,
      modifier = Modifier.size(18.dp),
    )
    Text(
      text = spec.label,
      style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 16.sp),
      fontWeight = if (spec.isSelected || spec.isCutOrTrim) FontWeight.SemiBold else FontWeight.Medium,
      color = contentColor,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
    if (spec.isSelected) {
      Box(
        modifier =
          Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(accentColor),
      )
    } else if (spec.tag == "audio_repeat_fit_button") {
      Icon(
        imageVector = Icons.Default.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(16.dp),
      )
    }
  }
}

internal fun formatTimecode(ms: Long): String {
  val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
  val minutes = totalSeconds / 60L
  val seconds = totalSeconds % 60L
  val tenths = (ms % 1000L) / 100L
  return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
}
