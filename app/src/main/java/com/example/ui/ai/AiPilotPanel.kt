package com.example.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ai.agent.reactive.ProposedHookOption
import com.example.core.ai.api.AiInstructionStance
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotDecisionRecord
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.ai.local.LocalAiPilotEngine
import com.example.core.model.AiPilotMemoryEntry
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.theme.GlassCard
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography

private val QuickEditorialPrompts =
  listOf(
    "Automático",
    "Color y contraste equilibrados",
    "Ritmo ágil para Short",
    "Voz clara y audio limpio",
  )

fun LazyListScope.aiPilotSectionItems(
  uiState: TimelineSkeletonUiState,
  essential: LocalAiEssentialUiState,
  canRunInference: Boolean,
  onSelectFocusMode: (AiPilotFocusMode) -> Unit,
  onSelectAutonomyLevel: (AiPilotAutonomyLevel) -> Unit,
  onUpdateInstruction: (String) -> Unit,
  onRunAiPilot: () -> Unit,
  onAllowDecision: (String) -> Unit,
  onDenyDecision: (String) -> Unit,
  onAllowAllProposed: () -> Unit,
  onRollbackSession: () -> Unit,
  onClearMemory: () -> Unit,
) {
  item(key = "ai_pilot_console") {
    AiPilotConsoleCard(
      uiState = uiState,
      essential = essential,
      canRunInference = canRunInference,
      onSelectFocusMode = onSelectFocusMode,
      onSelectAutonomyLevel = onSelectAutonomyLevel,
      onUpdateInstruction = onUpdateInstruction,
      onRunAiPilot = onRunAiPilot,
      onRollbackSession = onRollbackSession,
    )
  }

  val session = uiState.aiPilotSession
  if (session != null) {
    item(key = "ai_pilot_report_${session.sessionId}") {
      AiPilotLiveReportCard(
        session = session,
        essential = essential,
        isOrchestrating = uiState.isOrchestrating,
        onAllowAllProposed = onAllowAllProposed,
      )
    }

    items(
      items = essential.visiblePilotDecisions,
      key = { "pilot_dec_${it.decisionId}" },
    ) { decision ->
      AiPilotDecisionCard(
        decision = decision,
        isOrchestrating = uiState.isOrchestrating,
        onAllow = { onAllowDecision(decision.decisionId) },
        onDeny = { onDenyDecision(decision.decisionId) },
      )
    }
  }

  if (uiState.proposedHookOptions.isNotEmpty()) {
    item(key = "ai_pilot_proposed_hooks") {
      AiPilotProposedHooksCard(hooks = uiState.proposedHookOptions)
    }
  }

  if (essential.visibleMemoryEntries.isNotEmpty()) {
    item(key = "ai_pilot_memory") {
      AiPilotMemoryCard(
        memory = essential.visibleMemoryEntries,
        onClearMemory = onClearMemory,
      )
    }
  }
}

@Composable
private fun AiPilotProposedHooksCard(hooks: List<ProposedHookOption>) {
  GlassCard(
    elevated = true,
    accentColor = StudioElectricCyan,
    accentBorderStrength = 0.48f,
    modifier = Modifier.fillMaxWidth().testTag("ai_pilot_hooks_card"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Default.AutoAwesome,
          contentDescription = null,
          tint = StudioElectricCyan,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = "Ganchos propuestos (${hooks.size})",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      hooks.forEach { hook ->
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
          shape = RoundedCornerShape(8.dp),
          border = BorderStroke(1.dp, StudioElectricCyan.copy(alpha = 0.32f)),
          modifier = Modifier.fillMaxWidth().testTag("ai_hook_option_${hook.hookId}"),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = hook.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
              Spacer(modifier = Modifier.width(6.dp))
              PilotPillBadge(
                label = hook.angle,
                color = StudioElectricCyan,
              )
            }
            Text(
              text = "\"${hook.text}\"",
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.Medium,
              color = StudioElectricCyan,
            )
            Text(
              text = hook.justification,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiPilotConsoleCard(
  uiState: TimelineSkeletonUiState,
  essential: LocalAiEssentialUiState,
  canRunInference: Boolean,
  onSelectFocusMode: (AiPilotFocusMode) -> Unit,
  onSelectAutonomyLevel: (AiPilotAutonomyLevel) -> Unit,
  onUpdateInstruction: (String) -> Unit,
  onRunAiPilot: () -> Unit,
  onRollbackSession: () -> Unit,
) {
  val trackColors = LocalTrackColors.current
  val hasClips = uiState.timeline.clips.isNotEmpty()
  val session = uiState.aiPilotSession

  GlassCard(
    elevated = true,
    accentColor = StudioElectricCyan,
    accentBorderStrength = 0.55f,
    modifier = Modifier.fillMaxWidth().testTag("ai_pilot_console_card"),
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
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Psychology,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = stringResource(R.string.title_ai_pilot),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        PilotPillBadge(
          label =
            when {
              uiState.isRunningAiPilot -> "Evaluando"
              uiState.aiPilotAutonomyLevel == AiPilotAutonomyLevel.AUTONOMOUS -> "Autónomo"
              else -> "Supervisado"
            },
          color =
            when {
              uiState.isRunningAiPilot -> MaterialTheme.colorScheme.secondary
              uiState.aiPilotAutonomyLevel == AiPilotAutonomyLevel.AUTONOMOUS -> trackColors.audioTrack
              else -> trackColors.markerAmber
            },
        )
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = stringResource(R.string.label_ai_pilot_focus),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          AiPilotFocusMode.entries.forEach { mode ->
            FilterChip(
              selected = uiState.aiPilotFocusMode == mode,
              onClick = { onSelectFocusMode(mode) },
              label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                  selectedLabelColor = MaterialTheme.colorScheme.primary,
                ),
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("ai_pilot_focus_${mode.name}"),
            )
          }
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = stringResource(R.string.label_ai_pilot_autonomy),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          AiPilotAutonomyLevel.entries.forEach { level ->
            FilterChip(
              selected = uiState.aiPilotAutonomyLevel == level,
              onClick = { onSelectAutonomyLevel(level) },
              label = { Text(level.label, style = MaterialTheme.typography.labelSmall) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                  selectedLabelColor = MaterialTheme.colorScheme.tertiary,
                ),
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("ai_pilot_autonomy_${level.name}"),
            )
          }
        }
      }

      OutlinedTextField(
        value = uiState.aiPilotInstruction,
        onValueChange = onUpdateInstruction,
        label = { Text(stringResource(R.string.label_ai_pilot_instruction)) },
        placeholder = { Text(stringResource(R.string.hint_ai_pilot_instruction)) },
        singleLine = false,
        maxLines = 2,
        trailingIcon =
          if (uiState.aiPilotInstruction.isNotEmpty()) {
            {
              TextButton(
                onClick = { onUpdateInstruction("") },
                modifier = Modifier.minimumInteractiveComponentSize(),
              ) {
                Icon(
                  imageVector = Icons.Default.Close,
                  contentDescription = stringResource(R.string.media_clear_selection),
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          } else {
            null
          },
        modifier = Modifier.fillMaxWidth().testTag("ai_pilot_instruction_input"),
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        QuickEditorialPrompts.forEachIndexed { index, prompt ->
          val valueToSet = if (index == 0) "" else prompt
          FilterChip(
            selected = uiState.aiPilotInstruction == valueToSet,
            onClick = { onUpdateInstruction(valueToSet) },
            label = {
              Text(
                text = prompt,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            },
            modifier = Modifier.testTag("ai_pilot_quick_prompt_$index"),
          )
        }
      }

      if (uiState.isRunningAiPilot) {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onRunAiPilot,
          enabled = hasClips && canRunInference && !uiState.isOrchestrating,
          modifier =
            Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("run_ai_pilot_button"),
        ) {
          Icon(
            imageVector = Icons.Default.AutoAwesome,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (uiState.isRunningAiPilot) {
                stringResource(R.string.action_running_ai_pilot)
              } else {
                stringResource(R.string.action_run_ai_pilot)
              },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (session != null) {
          OutlinedButton(
            onClick = onRollbackSession,
            enabled = essential.canRollbackSession,
            modifier =
              Modifier
                .minimumInteractiveComponentSize()
                .testTag("rollback_ai_pilot_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.Undo,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_rollback_ai_pilot))
          }
        }
      }
    }
  }
}

@Composable
private fun AiPilotLiveReportCard(
  session: AiPilotSessionReport,
  essential: LocalAiEssentialUiState,
  isOrchestrating: Boolean,
  onAllowAllProposed: () -> Unit,
) {
  val trackColors = LocalTrackColors.current
  val stanceColor = stanceBadgeColor(session.instructionStance)

  GlassCard(
    elevated = true,
    accentColor = stanceColor,
    accentBorderStrength = 0.55f,
    modifier = Modifier.fillMaxWidth().testTag("ai_pilot_report_card"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = session.resolvedStrategy,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        PilotPillBadge(
          label = if (session.rolledBack) "Revertida" else session.instructionStance.label,
          color = if (session.rolledBack) MaterialTheme.colorScheme.onSurfaceVariant else stanceColor,
        )
      }

      Text(
        text = session.pilotCritiqueHeadline,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      if (essential.essentialSteps.isNotEmpty()) {
        Column(
          verticalArrangement = Arrangement.spacedBy(3.dp),
          modifier = Modifier.fillMaxWidth().testTag("ai_pilot_steps_log"),
        ) {
          essential.essentialSteps.forEach { step ->
            Text(
              text = "• $step",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (essential.deniedPilotCount > 0) {
        Text(
          text = "${essential.deniedPilotCount} acción(es) denegada(s) u omitida(s).",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (essential.pendingPilotCount > 0 && !session.rolledBack) {
        FilledTonalButton(
          onClick = onAllowAllProposed,
          enabled = !isOrchestrating,
          colors =
            ButtonDefaults.filledTonalButtonColors(
              containerColor = trackColors.audioTrack.copy(alpha = 0.2f),
              contentColor = MaterialTheme.colorScheme.onSurface,
            ),
          modifier =
            Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("allow_all_pilot_button"),
        ) {
          Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.action_allow_all_pilot))
        }
      }
    }
  }
}

@Composable
private fun AiPilotDecisionCard(
  decision: AiPilotDecisionRecord,
  isOrchestrating: Boolean,
  onAllow: () -> Unit,
  onDeny: () -> Unit,
) {
  val trackColors = LocalTrackColors.current
  val accent = actionAccentColor(decision.actionType)
  val verdictColor =
    when (decision.verdict) {
      AiPilotDecisionVerdict.EXECUTED, AiPilotDecisionVerdict.ALLOWED -> trackColors.audioTrack
      AiPilotDecisionVerdict.PROPOSED -> trackColors.markerAmber
      AiPilotDecisionVerdict.DENIED -> MaterialTheme.colorScheme.error
      AiPilotDecisionVerdict.NOTED -> MaterialTheme.colorScheme.tertiary
    }
  val isChallenge = decision.actionType == AiPilotActionType.CHALLENGE_NOTICE

  GlassCard(
    elevated = true,
    accentColor = verdictColor,
    accentBorderStrength = 0.52f,
    modifier = Modifier.fillMaxWidth().testTag("pilot_decision_card_${decision.decisionId}"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
          Icon(
            imageVector = actionIcon(decision.actionType),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = decision.actionType.label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        PilotPillBadge(
          label = decision.verdict.label,
          color = verdictColor,
        )
      }

      Text(
        text = decision.title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )

      if (decision.parametersSummary.isNotBlank()) {
        Text(
          text = decision.parametersSummary,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.secondary,
        )
      }

      Text(
        text = decision.reasonWhy,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (!isChallenge) {
        val allowEnabled = decision.verdict != AiPilotDecisionVerdict.ALLOWED && !isOrchestrating
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            onClick = onAllow,
            enabled = allowEnabled,
            modifier =
              Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("allow_pilot_${decision.decisionId}"),
          ) {
            Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text =
                if (decision.verdict == AiPilotDecisionVerdict.EXECUTED) {
                  "Confirmar"
                } else {
                  stringResource(R.string.action_allow_pilot)
                },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          OutlinedButton(
            onClick = onDeny,
            enabled = !isOrchestrating,
            modifier =
              Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("deny_pilot_${decision.decisionId}"),
          ) {
            Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text =
                if (decision.verdict == AiPilotDecisionVerdict.EXECUTED || decision.verdict == AiPilotDecisionVerdict.ALLOWED) {
                  "Denegar y revertir"
                } else {
                  stringResource(R.string.action_deny_pilot)
                },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AiPilotMemoryCard(
  memory: List<AiPilotMemoryEntry>,
  onClearMemory: () -> Unit,
) {
  val trackColors = LocalTrackColors.current
  GlassCard(
    elevated = true,
    modifier = Modifier.fillMaxWidth().testTag("ai_pilot_memory_card"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = stringResource(R.string.title_ai_pilot_memory),
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        OutlinedButton(
          onClick = onClearMemory,
          modifier =
            Modifier
              .minimumInteractiveComponentSize()
              .testTag("clear_ai_pilot_memory_button"),
        ) {
          Icon(
            imageVector = Icons.Default.DeleteSweep,
            contentDescription = stringResource(R.string.action_clear_ai_pilot_memory),
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(stringResource(R.string.action_clear_ai_pilot_memory))
        }
      }

      memory.forEach { entry ->
        val isPrefer = entry.outcome == LocalAiPilotEngine.OUTCOME_PREFER
        val badgeColor = if (isPrefer) trackColors.audioTrack else MaterialTheme.colorScheme.error
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = entry.preferenceBias,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Spacer(modifier = Modifier.width(8.dp))
          PilotPillBadge(
            label = if (isPrefer) "Prefiere" else "Evita",
            color = badgeColor,
          )
        }
      }
    }
  }
}

@Composable
private fun PilotPillBadge(
  label: String,
  color: Color,
) {
  Surface(
    color = color.copy(alpha = 0.14f),
    shape = RoundedCornerShape(6.dp),
    border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
  ) {
    Text(
      text = label,
      style = StudioTabularTypography.badgeNumeric,
      color = color,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
    )
  }
}

@Composable
private fun stanceBadgeColor(stance: AiInstructionStance): Color {
  val trackColors = LocalTrackColors.current
  return when (stance) {
    AiInstructionStance.AUTONOMOUS_INITIATIVE -> MaterialTheme.colorScheme.primary
    AiInstructionStance.ACCEPTED_WITH_CRITERION -> trackColors.audioTrack
    AiInstructionStance.MATIZED -> trackColors.markerAmber
    AiInstructionStance.REJECTED_BY_PILOT -> MaterialTheme.colorScheme.error
  }
}

@Composable
private fun actionAccentColor(type: AiPilotActionType): Color {
  val trackColors = LocalTrackColors.current
  return when (type) {
    AiPilotActionType.COLOR_GRADE -> trackColors.adjustmentTrack
    AiPilotActionType.CUT_MARKERS -> trackColors.playhead
    AiPilotActionType.KEYFRAME_MOTION -> trackColors.videoTrack
    AiPilotActionType.AUDIO_MIX_AND_FADES -> trackColors.audioTrack
    AiPilotActionType.RHYTHM_SPEED_SHORT -> MaterialTheme.colorScheme.secondary
    AiPilotActionType.HOOK_SUBTITLE -> trackColors.subtitleTrack
    AiPilotActionType.CHALLENGE_NOTICE -> MaterialTheme.colorScheme.error
  }
}

private fun actionIcon(type: AiPilotActionType): ImageVector =
  when (type) {
    AiPilotActionType.COLOR_GRADE -> Icons.Default.Palette
    AiPilotActionType.CUT_MARKERS -> Icons.Default.ContentCut
    AiPilotActionType.KEYFRAME_MOTION -> Icons.Default.Tune
    AiPilotActionType.AUDIO_MIX_AND_FADES -> Icons.AutoMirrored.Filled.VolumeUp
    AiPilotActionType.RHYTHM_SPEED_SHORT -> Icons.Default.Bolt
    AiPilotActionType.HOOK_SUBTITLE -> Icons.Default.Subtitles
    AiPilotActionType.CHALLENGE_NOTICE -> Icons.Default.Gavel
  }
