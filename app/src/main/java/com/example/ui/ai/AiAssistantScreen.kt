package com.example.ui.ai

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.ai.agent.AgentMacroPreset
import com.example.core.ai.agent.LocalLlmEndpointConfig
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.EditFixCategory
import com.example.core.ai.api.EditFixStatus
import com.example.core.ai.api.LocalAiOperationsStatus
import com.example.core.ai.api.LocalEditAnalysisReport
import com.example.core.ai.api.LocalEditSuggestion
import com.example.core.ai.api.LocalModelProfile
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.probe.HardwareTierOverride
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.theme.GlassCard
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.ObsidianMatte
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioWarmAmber
import com.example.ui.theme.rememberSpecularBorderBrush

private data class AiToolStatus(
  val label: String,
  val color: Color,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiAssistantScreen(
  uiState: TimelineSkeletonUiState,
  isOfflineSpeechSupported: Boolean,
  onRefreshResources: () -> Unit,
  onToggleEnabled: (Boolean) -> Unit,
  onSelectProfile: (LocalModelProfile) -> Unit,
  onToggleBatterySaverAllowed: (Boolean) -> Unit,
  onAnalyzeClipEdits: () -> Unit,
  onApplySuggestion: (String) -> Unit,
  onRevertSuggestion: (String) -> Unit = {},
  onDismissSuggestion: (String) -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onAnalyzeRhythmAndSilences: (String) -> Unit,
  onCreateBeatMarkers: () -> Unit,
  onRemoveSilences: (String) -> Unit,
  onStartOfflineDictation: () -> Unit,
  onSelectPilotFocus: (AiPilotFocusMode) -> Unit = {},
  onSelectPilotAutonomy: (AiPilotAutonomyLevel) -> Unit = {},
  onUpdatePilotInstruction: (String) -> Unit = {},
  onRunAiPilot: () -> Unit = {},
  onAllowPilotDecision: (String) -> Unit = {},
  onDenyPilotDecision: (String) -> Unit = {},
  onAllowAllPilotDecisions: () -> Unit = {},
  onRollbackAiPilotSession: () -> Unit = {},
  onClearAiPilotMemory: () -> Unit = {},
  onSelectHardwareOverride: (HardwareTierOverride) -> Unit = {},
  onRefreshHardwareProfile: () -> Unit = {},
  onRunAgentMacro: (AgentMacroPreset) -> Unit = {},
  onRunAgentCommand: (String) -> Unit = {},
  onRollbackLastAgentRun: () -> Unit = {},
  onUpdateLocalLlmConfig: (LocalLlmEndpointConfig) -> Unit = {},
  onClearAgentChat: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val trackColors = LocalTrackColors.current
  var permissionDeniedNotice by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    onRefreshResources()
  }

  val micPermissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
      if (granted) {
        permissionDeniedNotice = false
        onStartOfflineDictation()
      } else {
        permissionDeniedNotice = true
      }
    }

  val settings = uiState.localAiSettings
  val resourceSnapshot = uiState.resourceSnapshot
  val deviceProfile = uiState.deviceProfile
  val selectedClip = uiState.selectedClip
  val editReport = uiState.editAnalysisReport
  val essential = remember(uiState) { LocalAiUiPresenter.buildState(uiState) }

  val statusAvailable = AiToolStatus(stringResource(R.string.ai_status_available), trackColors.audioTrack)
  val statusProcessing = AiToolStatus(stringResource(R.string.ai_status_processing), MaterialTheme.colorScheme.secondary)
  val statusLimited = AiToolStatus(stringResource(R.string.ai_status_limited), MaterialTheme.colorScheme.error)
  val statusNeedsClip = AiToolStatus(stringResource(R.string.ai_status_needs_clip), trackColors.markerAmber)
  val masterBadgeStatus =
    AiToolStatus(
      label = essential.statusLabel,
      color =
        when (essential.status) {
          LocalAiViewStatus.READY -> trackColors.audioTrack
          LocalAiViewStatus.PROCESSING -> MaterialTheme.colorScheme.secondary
          LocalAiViewStatus.LIMITED -> MaterialTheme.colorScheme.error
          LocalAiViewStatus.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )

  BoxWithConstraints(
    modifier = modifier.fillMaxSize().background(ObsidianMatte),
  ) {
    val horizontalPad = ((maxWidth - 1040.dp) / 2f).coerceAtLeast(16.dp)
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Essential status, master switch, active mode, and history controls
      item {
        GlassCard(
          accentColor = StudioWarmAmber,
          accentBorderStrength = 0.48f,
          shadowElevation = 4.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
              ) {
                Icon(
                  imageVector = Icons.Default.AutoAwesome,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.tertiary,
                  modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = stringResource(R.string.title_local_ai),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text =
                      if (settings.enabled) {
                        essential.activeModeSummary
                      } else {
                        "Módulo desactivado"
                      },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              Spacer(modifier = Modifier.width(8.dp))
              AiStatusBadge(status = masterBadgeStatus)
              Spacer(modifier = Modifier.width(8.dp))
              Switch(
                checked = settings.enabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("local_ai_master_switch"),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text =
                  if (essential.appliedChangesCount > 0) {
                    "${essential.appliedChangesCount} cambios aplicados en proyecto"
                  } else {
                    "Sin cambios aplicados en proyecto"
                  },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
              )
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = onUndo,
                  enabled = essential.canUndo,
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("ai_undo_button"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = stringResource(R.string.cd_undo),
                    modifier = Modifier.size(16.dp),
                  )
                }
                OutlinedButton(
                  onClick = onRedo,
                  enabled = essential.canRedo,
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("ai_redo_button"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Filled.Redo,
                    contentDescription = stringResource(R.string.cd_redo),
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
            }
          }
        }
      }

      // Automatic Hardware Capability Profiler (GPU / MediaCodec / RAM) + Manual Tier Override
      hardwareProfilerSectionItem(
        hardwareProfile = uiState.hardwareProfile,
        onSelectOverride = onSelectHardwareOverride,
        onRefreshHardwareProfile = onRefreshHardwareProfile,
      )

      if (settings.enabled) {
        // Essential AI mode & resource guard controls
        item {
          GlassCard(
            elevated = true,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = deviceProfile.summaryLabel,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.weight(1f).testTag("device_profile_summary"),
                )
              }

              if (!resourceSnapshot.canRunInference && resourceSnapshot.blockReason != null) {
                Text(
                  text = resourceSnapshot.blockReason,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.error,
                )
              }

              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                LocalModelProfile.entries.forEach { profile ->
                  FilterChip(
                    selected = settings.profile == profile,
                    onClick = { onSelectProfile(profile) },
                    label = { Text(profile.label, style = MaterialTheme.typography.labelSmall) },
                    colors =
                      FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                        selectedLabelColor = MaterialTheme.colorScheme.tertiary,
                      ),
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("ai_profile_${profile.name}"),
                  )
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = stringResource(R.string.label_allow_battery_saver),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.weight(1f),
                )
                Switch(
                  checked = settings.allowOnBatterySaver,
                  onCheckedChange = onToggleBatterySaverAllowed,
                  modifier = Modifier.testTag("ai_battery_saver_switch"),
                )
              }
            }
          }
        }

        // Agentic Total Control Orchestrator (1-Tap Macros, Tool Calling Chat & Atomic Rollback)
        agenticStudioSectionItems(
          uiState = uiState,
          onRunAgentMacro = onRunAgentMacro,
          onRunAgentCommand = onRunAgentCommand,
          onRollbackLastAgentRun = onRollbackLastAgentRun,
          onUpdateLocalLlmConfig = onUpdateLocalLlmConfig,
          onClearAgentChat = onClearAgentChat,
        )

        // Focused AI Pilot controls, actionable decisions, and rollback
        aiPilotSectionItems(
          uiState = uiState,
          essential = essential,
          canRunInference = resourceSnapshot.canRunInference,
          onSelectFocusMode = onSelectPilotFocus,
          onSelectAutonomyLevel = onSelectPilotAutonomy,
          onUpdateInstruction = onUpdatePilotInstruction,
          onRunAiPilot = onRunAiPilot,
          onAllowDecision = onAllowPilotDecision,
          onDenyDecision = onDenyPilotDecision,
          onAllowAllProposed = onAllowAllPilotDecisions,
          onRollbackSession = onRollbackAiPilotSession,
          onClearMemory = onClearAiPilotMemory,
        )

        // Focused Edit Assistant
        item {
          val editToolStatus =
            when {
              uiState.isAnalyzingEdits -> statusProcessing
              !resourceSnapshot.canRunInference -> statusLimited
              uiState.timeline.clips.isEmpty() -> statusNeedsClip
              else -> statusAvailable
            }
          LocalEditAssistantCard(
            selectedClipLabel = selectedClip?.label?.let { LocalEditAssistant.sanitizeClipDisplayLabel(it) },
            hasAnyClip = uiState.timeline.clips.isNotEmpty(),
            canRunInference = resourceSnapshot.canRunInference,
            isAnalyzing = uiState.isAnalyzingEdits,
            isOrchestrating = uiState.isOrchestrating,
            toolStatus = editToolStatus,
            report = editReport,
            essential = essential,
            onAnalyze = onAnalyzeClipEdits,
          )
        }

        if (essential.visibleSuggestions.isNotEmpty()) {
          items(essential.visibleSuggestions, key = { it.suggestionId }) { suggestion ->
            EditSuggestionCard(
              suggestion = suggestion,
              onApply = { onApplySuggestion(suggestion.suggestionId) },
              onRevert = { onRevertSuggestion(suggestion.suggestionId) },
              onDismiss = { onDismissSuggestion(suggestion.suggestionId) },
            )
          }
        }

        // Offline Subtitle Dictation
        item {
          val dictationStatus =
            when {
              uiState.isDictatingSubtitle -> statusProcessing
              !resourceSnapshot.canRunInference -> statusLimited
              isOfflineSpeechSupported -> statusAvailable
              else -> AiToolStatus("Estándar", trackColors.markerAmber)
            }
          GlassCard(
            elevated = true,
            accentColor = trackColors.subtitleTrack,
            accentBorderStrength = 0.42f,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              AiToolCardHeader(
                icon = Icons.Default.Mic,
                accent = trackColors.subtitleTrack,
                title = stringResource(R.string.ai_tool_dictation_title),
                subtitle = stringResource(R.string.ai_tool_dictation_desc),
                status = dictationStatus,
              )

              if (uiState.isDictatingSubtitle) {
                AiToolProgressStrip(label = "Escuchando entrada de voz…")
              }

              FilledTonalButton(
                onClick = {
                  val hasMic =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                      PackageManager.PERMISSION_GRANTED
                  if (hasMic) {
                    permissionDeniedNotice = false
                    onStartOfflineDictation()
                  } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                },
                enabled = resourceSnapshot.canRunInference && !uiState.isDictatingSubtitle && !uiState.isOrchestrating,
                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("dictate_subtitle_button"),
              ) {
                Icon(imageVector = Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text =
                    if (uiState.isDictatingSubtitle) {
                      "Escuchando dictado…"
                    } else {
                      stringResource(R.string.action_dictate_subtitle)
                    },
                )
              }

              if (!uiState.partialTranscript.isNullOrBlank()) {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerLowest,
                  shape = RoundedCornerShape(8.dp),
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text(
                    text = uiState.partialTranscript,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(10.dp),
                  )
                }
              }
              if (permissionDeniedNotice) {
                Text(
                  text = stringResource(R.string.msg_mic_permission_needed),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.error,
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
private fun AiToolCardHeader(
  icon: ImageVector,
  accent: Color,
  title: String,
  subtitle: String,
  status: AiToolStatus,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.weight(1f),
    ) {
      Surface(
        color = accent.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = accent,
          modifier = Modifier.padding(7.dp).size(18.dp),
        )
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Spacer(modifier = Modifier.width(8.dp))
    AiStatusBadge(status = status)
  }
}

@Composable
private fun AiStatusBadge(status: AiToolStatus) {
  Surface(
    color = status.color.copy(alpha = 0.14f),
    shape = RoundedCornerShape(6.dp),
    border = BorderStroke(1.dp, status.color.copy(alpha = 0.45f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Box(
        modifier =
          Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(status.color),
      )
      Text(
        text = status.label,
        style = StudioTabularTypography.badgeNumeric,
        color = status.color,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun AiToolProgressStrip(label: String) {
  Surface(
    color = ObsidianVoid.copy(alpha = 0.72f),
    shape = RoundedCornerShape(8.dp),
    border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioElectricCyan, accentStrength = 0.4f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.secondary,
      )
      LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
      )
    }
  }
}

@Composable
private fun LocalEditAssistantCard(
  selectedClipLabel: String?,
  hasAnyClip: Boolean,
  canRunInference: Boolean,
  isAnalyzing: Boolean,
  isOrchestrating: Boolean,
  toolStatus: AiToolStatus,
  report: LocalEditAnalysisReport?,
  essential: LocalAiEssentialUiState,
  onAnalyze: () -> Unit,
) {
  GlassCard(
    elevated = true,
    accentColor = StudioWarmAmber,
    accentBorderStrength = 0.55f,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      AiToolCardHeader(
        icon = Icons.Default.AutoFixHigh,
        accent = MaterialTheme.colorScheme.tertiary,
        title = stringResource(R.string.title_local_edit_assistant),
        subtitle = selectedClipLabel ?: stringResource(R.string.ai_tool_edit_desc),
        status = toolStatus,
      )

      if (isAnalyzing) {
        AiToolProgressStrip(label = "Evaluando acciones para el clip…")
      }

      Button(
        onClick = onAnalyze,
        enabled = hasAnyClip && canRunInference && !isOrchestrating,
        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("analyze_clip_edits_button"),
      ) {
        Icon(imageVector = Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(stringResource(R.string.action_analyze_clip_edits))
      }

      val opsSummary =
        when {
          essential.operationsSummary.totalOperationsCount > 0 ||
            essential.operationsSummary.undoDepth > 0 ||
            essential.operationsSummary.redoDepth > 0 ||
            essential.operationsSummary.activeEffectTags.isNotEmpty() -> essential.operationsSummary
          report != null -> report.operationsSummary
          else -> null
        }

      if (report != null && essential.visibleSuggestions.isNotEmpty()) {
        val summaryLine =
          buildString {
            append("${essential.pendingSuggestionsCount} pendientes")
            if (essential.appliedSuggestionsCount > 0) append(" · ${essential.appliedSuggestionsCount} aplicadas")
            if (essential.dismissedSuggestionsCount > 0) append(" · ${essential.dismissedSuggestionsCount} descartadas")
          }
        Text(
          text = summaryLine,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (opsSummary != null) {
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val statusColor =
              when (opsSummary.status) {
                LocalAiOperationsStatus.EMPTY -> MaterialTheme.colorScheme.onSurfaceVariant
                LocalAiOperationsStatus.ACTIVE -> MaterialTheme.colorScheme.tertiary
                LocalAiOperationsStatus.REVERTED -> MaterialTheme.colorScheme.secondary
              }
            Text(
              text = opsSummary.headline,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Medium,
              color = statusColor,
            )
            opsSummary.entries.take(4).forEach { entry ->
              Text(
                text = "[${entry.stateLabel}] ${entry.label} · ${entry.detail}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun EditSuggestionCard(
  suggestion: LocalEditSuggestion,
  onApply: () -> Unit,
  onRevert: () -> Unit,
  onDismiss: () -> Unit,
) {
  val trackColors = LocalTrackColors.current
  val accent: Color =
    when (suggestion.category) {
      EditFixCategory.COLOR_LIGHT -> trackColors.adjustmentTrack
      EditFixCategory.CUT_MARKERS -> trackColors.playhead
      EditFixCategory.KEYFRAME_MOTION -> trackColors.videoTrack
      EditFixCategory.AUDIO_FADE -> trackColors.audioTrack
    }
  val icon: ImageVector =
    when (suggestion.category) {
      EditFixCategory.COLOR_LIGHT -> Icons.Default.Palette
      EditFixCategory.CUT_MARKERS -> Icons.Default.ContentCut
      EditFixCategory.KEYFRAME_MOTION -> Icons.Default.Tune
      EditFixCategory.AUDIO_FADE -> Icons.AutoMirrored.Filled.VolumeUp
    }

  GlassCard(
    elevated = true,
    accentColor = if (suggestion.status == EditFixStatus.APPLIED) trackColors.audioTrack else accent,
    accentBorderStrength = if (suggestion.status == EditFixStatus.APPLIED) 0.7f else 0.55f,
    modifier = Modifier.fillMaxWidth().testTag("suggestion_card_${suggestion.suggestionId}"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
          Text(
            text = suggestion.category.label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
          )
        }
        if (suggestion.status == EditFixStatus.APPLIED) {
          AiStatusBadge(
            AiToolStatus(stringResource(R.string.status_fix_applied), trackColors.audioTrack),
          )
        }
      }

      Text(
        text = suggestion.title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = suggestion.rationale,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (suggestion.status == EditFixStatus.PENDING) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            onClick = onApply,
            modifier =
              Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("apply_fix_${suggestion.suggestionId}"),
          ) {
            Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_apply_fix))
          }
          OutlinedButton(
            onClick = onDismiss,
            modifier =
              Modifier
                .minimumInteractiveComponentSize()
                .testTag("dismiss_fix_${suggestion.suggestionId}"),
          ) {
            Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_dismiss_fix))
          }
        }
      } else if (suggestion.status == EditFixStatus.APPLIED) {
        OutlinedButton(
          onClick = onRevert,
          modifier =
            Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("revert_fix_${suggestion.suggestionId}"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.Undo,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(stringResource(R.string.action_revert_fix))
        }
      }
    }
  }
}
