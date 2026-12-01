package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.ClipKind
import com.example.core.model.MarkerColor
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineClip
import com.example.ui.theme.LiquidGlassElevated
import com.example.ui.theme.LocalGlassSurfaceConfig
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.rememberSpecularBorderBrush
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun ContextualQuickInspectorBar(
  uiState: TimelineSkeletonUiState,
  isClipAudioAvailable: (TimelineClip) -> Boolean,
  onNudgeSelectedMarker: (Long) -> Unit,
  onUpdateSelectedMarker: (label: String?, color: MarkerColor?) -> Unit,
  onSnapSelectedMarkerToPlayhead: () -> Unit,
  onDeleteSelectedMarker: () -> Unit,
  onClearMarkerSelection: () -> Unit,
  onClearClipSelection: () -> Unit,
  onNudgeClipMove: (Long) -> Unit,
  onNudgeClipEnd: (Long) -> Unit,
  onQuickSpeedChange: (Float) -> Unit,
  onQuickLutStrengthChange: (Float, Boolean) -> Unit,
  onQuickOpacityChange: (Float, Boolean) -> Unit,
  onQuickCenterOverlay: () -> Unit,
  onQuickAudioVolumeChange: (Float) -> Unit,
  onQuickAudioFadeChange: (Long, Long) -> Unit,
  onToggleClipMute: () -> Unit,
  onEditSubtitleInline: (String) -> Unit,
  onOpenFullInspector: () -> Unit,
  onRevertSingleAiAdjustment: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val selectedMarker = uiState.selectedMarker
  val selectedClip = uiState.selectedClip
  if (selectedMarker == null && selectedClip == null && uiState.appliedAiAdjustments.isEmpty()) return

  val glass = LocalGlassSurfaceConfig.current
  val barAlpha = glass.elevatedAlpha.coerceIn(0.38f, 0.55f)
  val borderBrush = rememberSpecularBorderBrush(accentStrength = 0.45f)

  Surface(
    color = LiquidGlassElevated.copy(alpha = barAlpha),
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(glass.borderWidth, borderBrush),
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = 6.dp, vertical = 3.dp)
        .testTag("contextual_quick_inspector_bar"),
  ) {
    if (selectedMarker != null) {
      MarkerQuickInspectorContent(
        marker = selectedMarker,
        appliedAiAdjustments = uiState.appliedAiAdjustments,
        onNudgeMarker = onNudgeSelectedMarker,
        onUpdateMarker = onUpdateSelectedMarker,
        onSnapToPlayhead = onSnapSelectedMarkerToPlayhead,
        onDeleteMarker = onDeleteSelectedMarker,
        onRevertSingleAiAdjustment = onRevertSingleAiAdjustment,
        onClose = onClearMarkerSelection,
      )
    } else if (selectedClip != null) {
      val trackLocked = uiState.timeline.tracks.find { it.trackId == selectedClip.trackId }?.isLocked == true
      val isOverlayTrack = uiState.timeline.tracks.find { it.trackId == selectedClip.trackId }?.isOverlay == true
      ClipQuickInspectorContent(
        clip = selectedClip,
        isLocked = selectedClip.isLocked || trackLocked,
        isOverlay = isOverlayTrack || selectedClip.videoConfig?.isOverlayContent == true,
        hasClipAudio = isClipAudioAvailable(selectedClip),
        appliedAiAdjustments = uiState.appliedAiAdjustments,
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
        onClose = onClearClipSelection,
      )
    } else if (uiState.appliedAiAdjustments.isNotEmpty()) {
      AiAdjustmentsSummaryBarContent(
        appliedAiAdjustments = uiState.appliedAiAdjustments,
        onRevertSingleAiAdjustment = onRevertSingleAiAdjustment,
      )
    }
  }
}

@Composable
private fun AiAdjustmentsSummaryBarContent(
  appliedAiAdjustments: List<AppliedAiAdjustment>,
  onRevertSingleAiAdjustment: (String) -> Unit,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 6.dp, vertical = 2.dp)
        .testTag("quick_inspector_ai_summary_mode"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    appliedAiAdjustments.forEach { adj ->
      AiAdjustmentQuickPill(
        adjustment = adj,
        onRevert = { onRevertSingleAiAdjustment(adj.adjustmentId) },
      )
    }
  }
}

@Composable
private fun ClipQuickInspectorContent(
  clip: TimelineClip,
  isLocked: Boolean,
  isOverlay: Boolean,
  hasClipAudio: Boolean,
  appliedAiAdjustments: List<AppliedAiAdjustment>,
  onNudgeClipMove: (Long) -> Unit,
  onNudgeClipEnd: (Long) -> Unit,
  onQuickSpeedChange: (Float) -> Unit,
  onQuickLutStrengthChange: (Float, Boolean) -> Unit,
  onQuickOpacityChange: (Float, Boolean) -> Unit,
  onQuickCenterOverlay: () -> Unit,
  onQuickAudioVolumeChange: (Float) -> Unit,
  onQuickAudioFadeChange: (Long, Long) -> Unit,
  onToggleClipMute: () -> Unit,
  onEditSubtitleInline: (String) -> Unit,
  onOpenFullInspector: () -> Unit,
  onRevertSingleAiAdjustment: (String) -> Unit,
  onClose: () -> Unit,
) {
  var showSubtitleDialog by remember(clip.clipId) { mutableStateOf(false) }
  var draftSubtitle by remember(clip.clipId, clip.subtitleConfig?.text) {
    mutableStateOf(clip.subtitleConfig?.text.orEmpty())
  }
  val isGraphicOverlay =
    clip.kind == ClipKind.VIDEO &&
      (clip.videoConfig?.overlayKind == OverlayContentKind.IMAGE ||
        clip.videoConfig?.overlayKind == OverlayContentKind.STICKER ||
        clip.videoConfig?.overlayKind == OverlayContentKind.LOGO ||
        !clip.videoConfig?.stickerId.isNullOrBlank())
  val canAdjustSpeed = clip.kind == ClipKind.AUDIO || (clip.kind == ClipKind.VIDEO && !isGraphicOverlay)
  val relevantAi =
    remember(appliedAiAdjustments, clip.clipId) {
      appliedAiAdjustments.filter { it.targetClipId == null || it.targetClipId == clip.clipId }
    }

  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 6.dp, vertical = 2.dp)
        .testTag("quick_inspector_clip_mode"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Surface(
      color = ObsidianVoid.copy(alpha = 0.52f),
      shape = RoundedCornerShape(999.dp),
      border = BorderStroke(1.dp, StudioElectricCyan.copy(alpha = 0.45f)),
    ) {
      Text(
        text = "${clip.label.take(14)} · ${formatTimecode(clip.durationMs)}",
        style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.sp),
        color = StudioTextPrimary,
        maxLines = 1,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      )
    }

    if (!isLocked) {
      QuickInspectorIconPill(
        icon = Icons.Default.ChevronLeft,
        label = "-0.1s",
        contentDescription = stringResource(R.string.quick_inspector_cd_nudge_left),
        onClick = { onNudgeClipMove(-100L) },
        testTag = "quick_clip_nudge_left_button",
      )
      QuickInspectorIconPill(
        icon = Icons.Default.ChevronRight,
        label = "+0.1s",
        contentDescription = stringResource(R.string.quick_inspector_cd_nudge_right),
        onClick = { onNudgeClipMove(100L) },
        testTag = "quick_clip_nudge_right_button",
      )
    }

    if (canAdjustSpeed) {
      val speedText = String.format(Locale.US, "%.2fx", clip.speed)
      QuickInspectorIconPill(
        icon = Icons.Default.Speed,
        label = speedText,
        contentDescription = stringResource(R.string.label_clip_speed),
        accentColor = MaterialTheme.colorScheme.tertiary,
        onClick = {
          val presets = listOf(1.0f, 1.15f, 1.5f, 0.75f)
          val curIdx = presets.indexOfFirst { abs(it - clip.speed) < 0.04f }
          val nextSpeed = presets[(curIdx + 1) % presets.size]
          onQuickSpeedChange(nextSpeed)
        },
        testTag = "quick_clip_speed_button",
      )
    }

    when (clip.kind) {
      ClipKind.VIDEO -> {
        val cfg = clip.videoConfig
        if (isOverlay) {
          val opacity = cfg?.opacity ?: 1f
          QuickInspectorPill(
            onClick = {
              val steps = listOf(1.0f, 0.85f, 0.65f, 0.40f)
              val idx = steps.indexOfFirst { abs(it - opacity) < 0.06f }
              onQuickOpacityChange(steps[(idx + 1) % steps.size], false)
            },
            contentDescription = stringResource(R.string.label_opacity),
            accentColor = MaterialTheme.colorScheme.primary,
            testTag = "quick_clip_opacity_button",
          ) {
            Text(
              text = stringResource(R.string.quick_inspector_label_opacity, (opacity * 100f).roundToInt()),
              style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.sp),
              color = StudioTextPrimary,
            )
          }
          QuickInspectorIconPill(
            icon = Icons.Default.CenterFocusStrong,
            label = "0,0",
            contentDescription = stringResource(R.string.label_position_x),
            onClick = onQuickCenterOverlay,
            testTag = "quick_clip_center_button",
          )
        } else if (cfg != null) {
          val hasLut = !cfg.lutPresetId.isNullOrBlank()
          val lutPct = (cfg.lutStrength * 100f).roundToInt()
          if (hasLut) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = stringResource(R.string.quick_inspector_label_lut_strength, lutPct),
                style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.sp),
                color = StudioTextPrimary,
              )
              Slider(
                value = cfg.lutStrength.coerceIn(0f, 1f),
                onValueChange = { onQuickLutStrengthChange(it, true) },
                onValueChangeFinished = { onQuickLutStrengthChange(cfg.lutStrength.coerceIn(0f, 1f), false) },
                modifier = Modifier.width(86.dp).height(24.dp).testTag("quick_clip_lut_slider"),
              )
            }
          }
        }
      }
      ClipKind.ADJUSTMENT -> {
        val adj = clip.adjustmentConfig
        if (adj != null) {
          val opPct = (adj.blendOpacity * 100f).roundToInt()
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = stringResource(R.string.quick_inspector_label_opacity, opPct),
              style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.sp),
              color = StudioTextPrimary,
            )
            Slider(
              value = adj.blendOpacity.coerceIn(0f, 1f),
              onValueChange = { onQuickOpacityChange(it, true) },
              onValueChangeFinished = { onQuickOpacityChange(adj.blendOpacity.coerceIn(0f, 1f), false) },
              modifier = Modifier.width(86.dp).height(24.dp).testTag("quick_clip_opacity_slider"),
            )
          }
        }
      }
      ClipKind.SUBTITLE -> {
        QuickInspectorIconPill(
          icon = Icons.Default.Subtitles,
          label = clip.subtitleConfig?.text?.take(14)?.ifBlank { stringResource(R.string.quick_inspector_action_edit) }
            ?: stringResource(R.string.quick_inspector_action_edit),
          contentDescription = stringResource(R.string.label_subtitle_text),
          accentColor = MaterialTheme.colorScheme.secondary,
          onClick = {
            draftSubtitle = clip.subtitleConfig?.text.orEmpty()
            showSubtitleDialog = true
          },
          testTag = "quick_clip_edit_subtitle_button",
        )
        if (!isLocked) {
          QuickInspectorPill(
            onClick = { onNudgeClipEnd(-100L) },
            contentDescription = stringResource(R.string.quick_inspector_cd_trim_end_shorter),
            testTag = "quick_clip_trim_end_left_button",
          ) {
            Text(
              text = "Fin -0.1s",
              style = StudioTabularTypography.badgeNumeric.copy(fontSize = 9.5.sp),
              color = StudioTextPrimary,
            )
          }
          QuickInspectorPill(
            onClick = { onNudgeClipEnd(100L) },
            contentDescription = stringResource(R.string.quick_inspector_cd_trim_end_longer),
            testTag = "quick_clip_trim_end_right_button",
          ) {
            Text(
              text = "Fin +0.1s",
              style = StudioTabularTypography.badgeNumeric.copy(fontSize = 9.5.sp),
              color = StudioTextPrimary,
            )
          }
        }
      }
      ClipKind.AUDIO -> Unit
    }

    if (hasClipAudio) {
      val vol =
        when (clip.kind) {
          ClipKind.AUDIO -> clip.audioConfig?.volume ?: 1f
          ClipKind.VIDEO -> clip.videoConfig?.volume ?: 1f
          else -> 1f
        }
      val fadeIn =
        when (clip.kind) {
          ClipKind.AUDIO -> clip.audioConfig?.fadeInMs ?: 0L
          ClipKind.VIDEO -> clip.videoConfig?.fadeInMs ?: 0L
          else -> 0L
        }
      val isMuted = vol <= 0.001f
      QuickInspectorIconPill(
        icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
        label = stringResource(R.string.quick_inspector_label_volume, (vol * 100f).roundToInt()),
        contentDescription = stringResource(R.string.quick_inspector_cd_toggle_mute),
        accentColor = if (isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        onClick = onToggleClipMute,
        testTag = "quick_clip_audio_mute_button",
      )
      QuickInspectorPill(
        onClick = {
          val steps = listOf(1.0f, 0.75f, 0.50f, 1.25f)
          val idx = steps.indexOfFirst { abs(it - vol) < 0.06f }
          onQuickAudioVolumeChange(steps[(idx + 1) % steps.size])
        },
        contentDescription = stringResource(R.string.label_audio_volume),
        testTag = "quick_clip_audio_volume_button",
      ) {
        Icon(
          imageVector = Icons.Default.GraphicEq,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.size(13.dp),
        )
        Text(
          text = "Gain",
          style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
          color = StudioTextPrimary,
        )
      }
      QuickInspectorPill(
        onClick = {
          val nextFade =
            when {
              fadeIn <= 0L -> 300L
              fadeIn < 550L -> 600L
              else -> 0L
            }
          onQuickAudioFadeChange(nextFade, nextFade)
        },
        contentDescription = stringResource(R.string.label_audio_fade_in),
        testTag = "quick_clip_audio_fade_button",
      ) {
        Text(
          text = stringResource(R.string.quick_inspector_label_fade_short, fadeIn.toInt()),
          style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.sp),
          color = StudioTextPrimary,
        )
      }
    }

    relevantAi.forEach { adj ->
      AiAdjustmentQuickPill(
        adjustment = adj,
        onRevert = { onRevertSingleAiAdjustment(adj.adjustmentId) },
      )
    }

    QuickInspectorIconPill(
      icon = Icons.Default.Tune,
      label = stringResource(R.string.quick_inspector_action_open_detail),
      contentDescription = stringResource(R.string.quick_inspector_cd_open_detail),
      accentColor = MaterialTheme.colorScheme.primary,
      onClick = onOpenFullInspector,
      testTag = "quick_inspector_open_full_button",
    )
    QuickInspectorClosePill(
      contentDescription = stringResource(R.string.quick_inspector_cd_close),
      onClick = onClose,
    )
  }

  if (showSubtitleDialog) {
    AlertDialog(
      onDismissRequest = { showSubtitleDialog = false },
      title = { Text(stringResource(R.string.quick_inspector_subtitle_dialog_title)) },
      text = {
        OutlinedTextField(
          value = draftSubtitle,
          onValueChange = { draftSubtitle = it },
          label = { Text(stringResource(R.string.quick_inspector_subtitle_field)) },
          modifier = Modifier.fillMaxWidth().testTag("quick_subtitle_text_input"),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            onEditSubtitleInline(draftSubtitle)
            showSubtitleDialog = false
          },
          modifier = Modifier.testTag("quick_subtitle_text_save_button"),
        ) {
          Text(stringResource(R.string.quick_inspector_action_save))
        }
      },
      dismissButton = {
        TextButton(onClick = { showSubtitleDialog = false }) {
          Text(stringResource(R.string.quick_inspector_action_cancel))
        }
      },
    )
  }
}
