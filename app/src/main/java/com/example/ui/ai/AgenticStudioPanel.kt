package com.example.ui.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ai.agent.AgentChatMessage
import com.example.core.ai.agent.AgentMacroPreset
import com.example.core.ai.agent.AgentStepStatus
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.LocalLlmEndpointConfig
import com.example.core.export.SeoExportMetadata
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.media.probe.HardwareProfileReport
import com.example.core.media.probe.HardwareTierOverride
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.theme.GlassCard
import com.example.ui.theme.LiquidGlassElevated
import com.example.ui.theme.LocalGlassSurfaceConfig
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioWarmAmber
import com.example.ui.theme.rememberSpecularBorderBrush

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.hardwareProfilerSectionItem(
  hardwareProfile: HardwareProfileReport,
  onSelectOverride: (HardwareTierOverride) -> Unit,
  onRefreshHardwareProfile: () -> Unit,
) {
  item(key = "hardware_profiler_card") {
    val trackColors = LocalTrackColors.current
    val tierColor =
      when (hardwareProfile.effectiveTier) {
        HardwarePerformanceTier.ULTRA_FLAGSHIP -> MaterialTheme.colorScheme.primary
        HardwarePerformanceTier.BALANCED -> trackColors.audioTrack
        HardwarePerformanceTier.SAFE_BASIC -> trackColors.markerAmber
      }

    GlassCard(
      elevated = true,
      accentColor = tierColor,
      accentBorderStrength = 0.62f,
      shadowElevation = 6.dp,
      modifier = Modifier.fillMaxWidth().testTag("hardware_profiler_card"),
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
            Surface(
              color = tierColor.copy(alpha = 0.16f),
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, tierColor.copy(alpha = 0.45f)),
            ) {
              Icon(
                imageVector = Icons.Default.Memory,
                contentDescription = null,
                tint = tierColor,
                modifier = Modifier.padding(7.dp).size(18.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.title_hw_profiler),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = stringResource(
                  R.string.subtitle_hw_profiler_telemetry,
                  hardwareProfile.probeDurationMs,
                  hardwareProfile.glInfo.glRenderer,
                ),
                style = StudioTabularTypography.specValue,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Surface(
              color = tierColor.copy(alpha = 0.15f),
              shape = RoundedCornerShape(6.dp),
              border = BorderStroke(1.dp, tierColor.copy(alpha = 0.55f)),
              modifier = Modifier.testTag("hardware_tier_badge"),
            ) {
              Text(
                text = hardwareProfile.effectiveTier.label,
                style = StudioTabularTypography.badgeNumeric,
                color = tierColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
            IconButton(
              onClick = onRefreshHardwareProfile,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("refresh_hw_profile_button"),
            ) {
              Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = stringResource(R.string.cd_refresh_hw_profile),
                tint = MaterialTheme.colorScheme.secondary,
              )
            }
          }
        }

        Surface(
          color = ObsidianVoid.copy(alpha = 0.72f),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, rememberSpecularBorderBrush()),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              HardwareMetricItem(
                label = stringResource(R.string.label_hw_gpu_precision),
                value = if (hardwareProfile.useHighpShaders) "highp GLES3" else "mediump",
                modifier = Modifier.weight(1f),
              )
              HardwareMetricItem(
                label = stringResource(R.string.label_hw_codecs),
                value =
                  buildString {
                    append(if (hardwareProfile.codecInfo.supportsHwHevcEncode) "HEVC HW" else "H.264")
                    if (hardwareProfile.codecInfo.supports4k60Decode) append(" · 4K60")
                  },
                modifier = Modifier.weight(1f),
              )
              HardwareMetricItem(
                label = stringResource(R.string.label_hw_cache_budget),
                value = "${hardwareProfile.unlockedCacheBudgetMb} MB",
                modifier = Modifier.weight(1f),
              )
            }
            SpecularDivider()
            Text(
              text =
                "RAM ${hardwareProfile.totalRamMb} MB (${hardwareProfile.availableRamMb} MB libres) · " +
                  "Hasta ${hardwareProfile.maxRecommendedShortSidePx}p @ ${hardwareProfile.maxRecommendedFps} fps · " +
                  "${hardwareProfile.maxSimultaneousFx} FX simultáneos",
              style = StudioTabularTypography.rulerTick,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Text(
          text = stringResource(R.string.label_hw_manual_override),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          HardwareTierOverride.entries.forEach { override ->
            FilterChip(
              selected = hardwareProfile.overrideMode == override,
              onClick = { onSelectOverride(override) },
              label = { Text(override.label, style = MaterialTheme.typography.labelSmall) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = tierColor.copy(alpha = 0.2f),
                  selectedLabelColor = tierColor,
                ),
              modifier = Modifier.minimumInteractiveComponentSize().testTag("hw_override_${override.name}"),
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.agenticStudioSectionItems(
  uiState: TimelineSkeletonUiState,
  onRunAgentMacro: (AgentMacroPreset) -> Unit,
  onRunAgentCommand: (String) -> Unit,
  onRollbackLastAgentRun: () -> Unit,
  onUpdateLocalLlmConfig: (LocalLlmEndpointConfig) -> Unit,
  onClearAgentChat: () -> Unit,
) {
  item(key = "agentic_studio_orchestrator") {
    val trackColors = LocalTrackColors.current
    var promptDraft by remember { mutableStateOf("") }
    var showBridgeSettings by remember { mutableStateOf(false) }
    val hasClips = uiState.timeline.clips.isNotEmpty()
    val llmConfig = uiState.localLlmConfig

    val glass = LocalGlassSurfaceConfig.current
    GlassCard(
      elevated = true,
      accentColor = StudioElectricCyan,
      accentBorderStrength = 0.62f,
      shadowElevation = 6.dp,
      modifier = Modifier.fillMaxWidth().testTag("agentic_studio_card"),
    ) {
      Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Header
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
            Surface(
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            ) {
              Icon(
                imageVector = Icons.Default.SmartToy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(7.dp).size(18.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.title_agentic_studio),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = stringResource(R.string.subtitle_agentic_studio),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          IconButton(
            onClick = { showBridgeSettings = !showBridgeSettings },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("toggle_llm_bridge_settings"),
          ) {
            Icon(
              imageVector = Icons.Default.SettingsEthernet,
              contentDescription = stringResource(R.string.cd_toggle_llm_bridge),
              tint = if (showBridgeSettings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        // Collapsible LLM Bridge Settings (On-device heuristic / Ollama / llama.cpp JSON Tool Calling)
        AnimatedVisibility(visible = showBridgeSettings) {
          Surface(
            color = ObsidianVoid.copy(alpha = 0.74f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioElectricCyan, accentStrength = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("llm_bridge_config_panel"),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = stringResource(R.string.title_llm_bridge_config),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                LocalLlmBackendKind.entries.forEach { kind ->
                  FilterChip(
                    selected = llmConfig.backendKind == kind,
                    onClick = { onUpdateLocalLlmConfig(llmConfig.copy(backendKind = kind)) },
                    label = { Text(kind.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("llm_backend_${kind.name}"),
                  )
                }
              }
              if (llmConfig.backendKind != LocalLlmBackendKind.EMBEDDED_HEURISTIC) {
                OutlinedTextField(
                  value = llmConfig.baseUrl,
                  onValueChange = { onUpdateLocalLlmConfig(llmConfig.copy(baseUrl = it)) },
                  label = { Text(stringResource(R.string.label_llm_endpoint_url)) },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("llm_base_url_input"),
                )
                OutlinedTextField(
                  value = llmConfig.modelName,
                  onValueChange = { onUpdateLocalLlmConfig(llmConfig.copy(modelName = it)) },
                  label = { Text(stringResource(R.string.label_llm_model_name)) },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("llm_model_name_input"),
                )
              }
            }
          }
        }

        // 1-Tap Agentic Macros
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Bolt,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = stringResource(R.string.label_agentic_macros),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }

          AgentMacroPreset.entries.forEach { macro ->
            val macroEnabled = hasClips && !uiState.isOrchestrating
            val macroAccent =
              if (macro.name.contains("SHORT", ignoreCase = true) || macro.name.contains("VIRAL", ignoreCase = true)) {
                StudioWarmAmber
              } else {
                StudioElectricCyan
              }
            FilledTonalButton(
              onClick = { onRunAgentMacro(macro) },
              enabled = macroEnabled,
              shape = RoundedCornerShape(12.dp),
              colors =
                ButtonDefaults.filledTonalButtonColors(
                  containerColor = LiquidGlassElevated.copy(alpha = glass.elevatedAlpha),
                  contentColor = StudioTextPrimary,
                  disabledContainerColor = LiquidGlassElevated.copy(alpha = 0.42f),
                ),
              border =
                BorderStroke(
                  width = 1.dp,
                  brush =
                    rememberSpecularBorderBrush(
                      accentColor = if (macroEnabled) macroAccent else null,
                      accentStrength = if (macroEnabled) 0.52f else 0.25f,
                    ),
                ),
              modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag(macro.macroId),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = macro.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = macro.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                  imageVector = Icons.Default.PlayArrow,
                  contentDescription = macro.title,
                  tint = if (macroEnabled) macroAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }

        SpecularDivider()

        // Agentic Chat Prompt
        OutlinedTextField(
          value = promptDraft,
          onValueChange = { promptDraft = it },
          label = { Text(stringResource(R.string.label_agentic_prompt)) },
          placeholder = { Text(stringResource(R.string.hint_agentic_prompt)) },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth().testTag("agentic_prompt_input"),
        )

        val quickSample = stringResource(R.string.sample_agentic_short_prompt)
        Button(
          onClick = {
            val directive = promptDraft.trim().ifEmpty { quickSample }
            onRunAgentCommand(directive)
            promptDraft = ""
          },
          enabled = hasClips && !uiState.isOrchestrating,
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
          modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("run_agentic_command_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.Send,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (uiState.isOrchestrating) {
                stringResource(R.string.action_running_agentic)
              } else {
                stringResource(R.string.action_run_agentic)
              },
          )
        }

        if (!hasClips) {
          Surface(
            color = ObsidianVoid.copy(alpha = 0.72f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, trackColors.markerAmber.copy(alpha = 0.58f)),
            modifier = Modifier.fillMaxWidth().testTag("agentic_empty_timeline_notice"),
          ) {
            Text(
              text = "Añade al menos un clip al timeline para activar las macros y comandos del orquestador.",
              style = MaterialTheme.typography.labelSmall,
              color = trackColors.markerAmber,
              modifier = Modifier.padding(10.dp),
            )
          }
        }

        if (uiState.isRunningAgent) {
          Surface(
            color = ObsidianVoid.copy(alpha = 0.78f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioElectricCyan, accentStrength = 0.65f)),
            modifier = Modifier.fillMaxWidth().testTag("agentic_live_progress_panel"),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = uiState.agentProgressText ?: "Planificando pasos en EditorToolRegistry…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("agentic_live_progress_text"),
              )
              LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
              )
              if (uiState.agentLiveSteps.isNotEmpty()) {
                uiState.agentLiveSteps.takeLast(4).forEach { liveStep ->
                  val prefix = if (liveStep.status == AgentStepStatus.SKIPPED) "↷" else "✓"
                  val color =
                    if (liveStep.status == AgentStepStatus.SKIPPED) {
                      trackColors.markerAmber
                    } else {
                      trackColors.audioTrack
                    }
                  Text(
                    text = "$prefix ${liveStep.toolName.displayName}: ${liveStep.summary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }
        }

        if (uiState.canRollbackLastAgentRun || uiState.agentChatMessages.isNotEmpty()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (uiState.canRollbackLastAgentRun) {
              OutlinedButton(
                onClick = onRollbackLastAgentRun,
                enabled = !uiState.isOrchestrating,
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("rollback_agentic_run_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.Undo,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_rollback_agentic), maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
            if (uiState.agentChatMessages.isNotEmpty()) {
              TextButton(
                onClick = onClearAgentChat,
                enabled = !uiState.isOrchestrating,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("clear_agentic_chat_button"),
              ) {
                Icon(
                  imageVector = Icons.Default.DeleteSweep,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.action_clear_agentic_chat))
              }
            }
          }
        }

        // Chat Messages + Tool Call Execution Preview
        if (uiState.agentChatMessages.isNotEmpty()) {
          Column(
            modifier = Modifier.fillMaxWidth().testTag("agentic_chat_history"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            uiState.agentChatMessages.takeLast(6).forEach { msg ->
              AgentChatMessageBubble(message = msg)
            }
          }
        }

        // English SEO JSON Preview if produced
        uiState.lastSeoMetadata?.let { seo ->
          AgentSeoPreviewCard(seo = seo)
        }
      }
    }
  }
}

@Composable
private fun HardwareMetricItem(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(end = 6.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = value,
      style = StudioTabularTypography.specValue,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun AgentChatMessageBubble(message: AgentChatMessage) {
  val trackColors = LocalTrackColors.current
  val containerColor =
    when {
      message.isFromUser -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
      message.rolledBack -> MaterialTheme.colorScheme.error.copy(alpha = 0.10f)
      else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
  val borderBrush =
    rememberSpecularBorderBrush(
      accentColor =
        when {
          message.isFromUser -> StudioElectricCyan
          message.rolledBack -> MaterialTheme.colorScheme.error
          else -> null
        },
      accentStrength =
        when {
          message.isFromUser -> 0.52f
          message.rolledBack -> 0.58f
          else -> 0.32f
        },
    )

  Surface(
    color = containerColor,
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, borderBrush),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = if (message.isFromUser) "Tú: ${message.text}" else message.text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = if (message.isFromUser) FontWeight.Medium else FontWeight.Normal,
      )

      if (message.steps.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          message.steps.forEach { step ->
            val stepColor =
              when (step.status) {
                AgentStepStatus.EXECUTED -> trackColors.audioTrack
                AgentStepStatus.SKIPPED -> trackColors.markerAmber
                AgentStepStatus.ROLLED_BACK -> trackColors.markerAmber
                AgentStepStatus.FAILED -> MaterialTheme.colorScheme.error
              }
            Row(
              verticalAlignment = Alignment.Top,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(
                imageVector =
                  if (step.status == AgentStepStatus.FAILED) Icons.Default.ErrorOutline
                  else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = stepColor,
                modifier = Modifier.padding(top = 2.dp).size(13.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${step.toolName.toolId} (${step.durationMs} ms) · ${step.status.name}",
                  style = StudioTabularTypography.badgeNumeric,
                  color = stepColor,
                )
                Text(
                  text = step.summary,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun AgentSeoPreviewCard(seo: SeoExportMetadata) {
  Surface(
    color = ObsidianVoid.copy(alpha = 0.74f),
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioWarmAmber, accentStrength = 0.55f)),
    modifier = Modifier.fillMaxWidth().testTag("agent_seo_preview_card"),
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(R.string.title_seo_json_preview),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
        Text(
          text = seo.targetPlatform,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
      Text(
        text = seo.title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = seo.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = seo.formattedHashtags(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }
  }
}
