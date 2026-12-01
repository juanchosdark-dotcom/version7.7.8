package com.example.ui.export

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.export.ExportAiTraceability
import com.example.core.export.ExportAiTraceabilitySummary
import com.example.core.export.ExportEstimator
import com.example.core.export.ExportJobStatus
import com.example.core.export.ExportQueueItem
import com.example.core.export.ExportRange
import com.example.core.export.RangeSliceHelper
import com.example.core.media.model.EnginePerformanceTelemetry
import com.example.core.media.model.ExportBitrateCalculator
import com.example.core.media.model.ExportPreset
import com.example.core.model.ClipKind
import com.example.core.model.ExportQualityTier
import com.example.core.model.ExportResolutionOption
import com.example.core.model.TimelineMarker
import com.example.core.model.VideoCodec
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.editor.formatTimecode
import com.example.ui.theme.GlassCard
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.ObsidianMatte
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioWarmAmber
import com.example.ui.theme.rememberSpecularBorderBrush
import kotlin.math.roundToInt

private enum class ExportRangeSelectionMode {
  FULL,
  BETWEEN_MARKERS,
  CHAPTERS,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(
  uiState: TimelineSkeletonUiState,
  exportQueue: List<ExportQueueItem>,
  onSelectPreset: (ExportPreset) -> Unit,
  onEnqueueRange: (ExportRange) -> Unit,
  onEnqueueChapters: () -> Unit,
  onGenerateProxies: () -> Unit,
  onCancelJob: (String) -> Unit,
  onRetryJob: (String) -> Unit,
  onClearFinished: () -> Unit,
  onRefreshStorageStats: () -> Unit,
  onClearTemporaryCache: () -> Unit,
  modifier: Modifier = Modifier,
  engineTelemetry: EnginePerformanceTelemetry = EnginePerformanceTelemetry(),
  onSelectResolution: (ExportResolutionOption) -> Unit = {},
  onSelectFps: (Int) -> Unit = {},
  onSelectQualityTier: (ExportQualityTier) -> Unit = {},
  onSelectVideoCodec: (VideoCodec) -> Unit = {},
  onTogglePreferHardware: (Boolean) -> Unit = {},
  onToggleLowLatency: (Boolean) -> Unit = {},
) {
  val trackColors = LocalTrackColors.current
  val sortedMarkers =
    remember(uiState.timeline.markers) { uiState.timeline.markers.sortedBy { it.positionMs } }
  val totalDurationMs = uiState.timeline.totalDurationMs
  var rangeMode by remember { mutableStateOf(ExportRangeSelectionMode.FULL) }
  var startBoundaryIdx by remember(sortedMarkers) { mutableIntStateOf(-1) }
  var endBoundaryIdx by remember(sortedMarkers) {
    mutableIntStateOf(if (sortedMarkers.isNotEmpty()) 0 else 1)
  }

  LaunchedEffect(Unit) {
    onRefreshStorageStats()
  }

  val activeJob =
    remember(exportQueue) {
      exportQueue.firstOrNull { it.status == ExportJobStatus.RUNNING }
        ?: exportQueue.firstOrNull { it.status == ExportJobStatus.QUEUED }
    }

  val selectedRangeDurationMs =
    remember(rangeMode, sortedMarkers, startBoundaryIdx, endBoundaryIdx, totalDurationMs) {
      when (rangeMode) {
        ExportRangeSelectionMode.FULL, ExportRangeSelectionMode.CHAPTERS ->
          RangeSliceHelper.calculateExportDurationMs(ExportRange.FullTimeline, totalDurationMs)
        ExportRangeSelectionMode.BETWEEN_MARKERS ->
          RangeSliceHelper.resolveMarkerSelectionBounds(
            sortedMarkers = sortedMarkers,
            startBoundaryIndex = startBoundaryIdx,
            endBoundaryIndex = endBoundaryIdx,
            totalDurationMs = totalDurationMs,
          ).durationMs
      }
    }

  val realClipsCount =
    remember(uiState.timeline.clips) {
      uiState.timeline.clips.count { it.assetId != null && it.isEnabled }
    }
  val activeAdjustmentsCount =
    remember(uiState.timeline.clips) {
      uiState.timeline.clips.count { clip ->
        clip.isEnabled &&
          (clip.kind == ClipKind.ADJUSTMENT ||
            (clip.videoConfig != null &&
              (clip.videoConfig.brightness != 0f ||
                clip.videoConfig.contrast != 1f ||
                clip.videoConfig.saturation != 1f ||
                clip.videoConfig.exposure != 0f ||
                clip.videoConfig.temperature != 0f ||
                clip.videoConfig.tint != 0f ||
                clip.videoConfig.shadows != 0f ||
                clip.videoConfig.midtones != 0f ||
                clip.videoConfig.highlights != 0f ||
                clip.videoConfig.vignette != 0f ||
                clip.videoConfig.lutPresetId != null ||
                clip.videoConfig.rotationDegrees != 0f ||
                clip.videoConfig.scale != 1f ||
                clip.videoConfig.keyframes.isNotEmpty())))
      }
    }

  val exportEstimate =
    remember(uiState.customExportConfig, selectedRangeDurationMs, uiState.deviceProfile, activeAdjustmentsCount) {
      ExportEstimator.estimate(
        config = uiState.customExportConfig,
        rangeDurationMs = selectedRangeDurationMs,
        deviceProfile = uiState.deviceProfile,
        activeEffectsCount = activeAdjustmentsCount,
      )
    }

  val selectedExportRange =
    remember(rangeMode, sortedMarkers, startBoundaryIdx, endBoundaryIdx, totalDurationMs) {
      when (rangeMode) {
        ExportRangeSelectionMode.FULL, ExportRangeSelectionMode.CHAPTERS -> ExportRange.FullTimeline
        ExportRangeSelectionMode.BETWEEN_MARKERS -> {
          val bounds =
            RangeSliceHelper.resolveMarkerSelectionBounds(
              sortedMarkers = sortedMarkers,
              startBoundaryIndex = startBoundaryIdx,
              endBoundaryIndex = endBoundaryIdx,
              totalDurationMs = totalDurationMs,
            )
          if (bounds.durationMs > 0L) {
            val startLabel =
              if (startBoundaryIdx < 0) "Inicio" else sortedMarkers[startBoundaryIdx].label
            val endLabel =
              if (endBoundaryIdx >= sortedMarkers.size) "Final" else sortedMarkers[endBoundaryIdx].label
            ExportRange.MarkerSpan(
              startMarkerId = sortedMarkers.getOrNull(startBoundaryIdx)?.markerId,
              endMarkerId = sortedMarkers.getOrNull(endBoundaryIdx)?.markerId,
              startMs = bounds.startMs,
              endMs = bounds.endMs,
              label = "$startLabel→$endLabel",
            )
          } else {
            ExportRange.FullTimeline
          }
        }
      }
    }

  val liveAiTraceability =
    remember(uiState.timeline, uiState.appliedAiAdjustments, uiState.aiPilotSession, selectedExportRange) {
      ExportAiTraceability.buildSummaryForRange(
        timeline = uiState.timeline,
        range = selectedExportRange,
        appliedAiAdjustments = uiState.appliedAiAdjustments,
        aiPilotSession = uiState.aiPilotSession,
      )
    }

  BoxWithConstraints(
    modifier = modifier.fillMaxSize().background(ObsidianMatte),
  ) {
    val horizontalPad = ((maxWidth - 1040.dp) / 2f).coerceAtLeast(16.dp)
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Studio Export Header
    item {
      GlassCard(
        accentColor = StudioElectricCyan,
        accentBorderStrength = 0.45f,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = stringResource(R.string.title_export_studio),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.subtitle_export_independent),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = uiState.hardwareProfile.summaryLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("export_hardware_profile_summary"),
          )
        }
      }
    }

    if (uiState.assets.isEmpty()) {
      item {
        GlassCard(
          elevated = true,
          accentColor = StudioWarmAmber,
          accentBorderStrength = 0.65f,
          modifier = Modifier.fillMaxWidth().testTag("export_missing_assets_banner"),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Info,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = stringResource(R.string.export_missing_assets_hint),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }

    if (activeJob != null) {
      item {
        GlassCard(
          elevated = true,
          accentColor = StudioWarmAmber,
          accentBorderStrength = 0.80f,
          shadowElevation = 6.dp,
          modifier = Modifier.fillMaxWidth().testTag("active_export_banner"),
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
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = activeJob.title,
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text =
                    if (activeJob.status == ExportJobStatus.RUNNING) {
                      stringResource(R.string.export_status_running, activeJob.progressPercent)
                    } else {
                      stringResource(R.string.export_status_queued)
                    },
                  style = StudioTabularTypography.specValue,
                  color = MaterialTheme.colorScheme.tertiary,
                  modifier = Modifier.testTag("active_export_percent_text"),
                )
              }
              OutlinedButton(
                onClick = { onCancelJob(activeJob.jobId) },
                modifier =
                  Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cancel_active_export_button"),
              ) {
                Icon(
                  imageVector = Icons.Default.Close,
                  contentDescription = stringResource(R.string.cd_cancel_export),
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.export_action_cancel))
              }
            }
            LinearProgressIndicator(
              progress = { (activeJob.progressPercent / 100f).coerceIn(0f, 1f) },
              color = MaterialTheme.colorScheme.tertiary,
              trackColor = MaterialTheme.colorScheme.surfaceContainerLowest,
              modifier =
                Modifier
                  .fillMaxWidth()
                  .height(6.dp)
                  .clip(RoundedCornerShape(3.dp))
                  .testTag("active_export_progress_bar"),
            )
          }
        }
      }
    }

    // Export Preset, Range, Technical Output Summary & Actions
    item {
      val cfg = uiState.customExportConfig
      val selectedRes = ExportBitrateCalculator.resolutionOptionFor(cfg.width, cfg.height)
      GlassCard(
        elevated = true,
        accentColor = StudioElectricCyan,
        accentBorderStrength = 0.42f,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = stringResource(R.string.label_export_preset),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            ExportPreset.entries.forEach { preset ->
              val isMatchedPreset =
                preset == uiState.selectedExportPreset &&
                  cfg.width == preset.config.width &&
                  cfg.fps == preset.config.fps &&
                  cfg.videoCodec == preset.config.videoCodec
              FilterChip(
                selected = isMatchedPreset,
                onClick = { onSelectPreset(preset) },
                label = { Text(preset.displayName, style = MaterialTheme.typography.labelSmall) },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                  ),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("export_preset_${preset.name}"),
              )
            }
          }

          // Modo Turbo Fine-Grained Export Controls (Resolution / FPS / Quality / Codec / HW Acceleration)
          Surface(
            color = ObsidianVoid.copy(alpha = 0.72f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioElectricCyan, accentStrength = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("export_turbo_controls_card"),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = stringResource(R.string.label_export_turbo_controls),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.label_export_resolution_row),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.width(74.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                  ExportResolutionOption.entries.forEach { resOption ->
                    FilterChip(
                      selected = selectedRes == resOption,
                      onClick = { onSelectResolution(resOption) },
                      label = { Text(resOption.label, style = MaterialTheme.typography.labelSmall) },
                      modifier = Modifier.minimumInteractiveComponentSize().testTag("export_resolution_${resOption.name}"),
                    )
                  }
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.label_export_fps_row),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.width(74.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                  ExportBitrateCalculator.SUPPORTED_FPS.forEach { fpsVal ->
                    FilterChip(
                      selected = cfg.fps == fpsVal,
                      onClick = { onSelectFps(fpsVal) },
                      label = { Text("$fpsVal fps", style = MaterialTheme.typography.labelSmall) },
                      modifier = Modifier.minimumInteractiveComponentSize().testTag("export_fps_$fpsVal"),
                    )
                  }
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.label_export_quality_row),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.width(74.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                  ExportQualityTier.entries.forEach { tier ->
                    FilterChip(
                      selected = cfg.qualityTier == tier,
                      onClick = { onSelectQualityTier(tier) },
                      label = { Text(tier.label, style = MaterialTheme.typography.labelSmall) },
                      modifier = Modifier.minimumInteractiveComponentSize().testTag("export_quality_${tier.name}"),
                    )
                  }
                }
              }
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                VideoCodec.entries.forEach { codec ->
                  FilterChip(
                    selected = cfg.videoCodec == codec,
                    onClick = { onSelectVideoCodec(codec) },
                    label = {
                      Text(
                        if (codec == VideoCodec.HEVC) "HEVC (H.265)" else "H.264",
                        style = MaterialTheme.typography.labelSmall,
                      )
                    },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("export_codec_${codec.name}"),
                  )
                }
                FilterChip(
                  selected = cfg.preferHardwareEncoder,
                  onClick = { onTogglePreferHardware(!cfg.preferHardwareEncoder) },
                  label = { Text(stringResource(R.string.label_export_hw_encoder), style = MaterialTheme.typography.labelSmall) },
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("export_hw_codec_toggle"),
                )
                FilterChip(
                  selected = cfg.lowLatencyMode,
                  onClick = { onToggleLowLatency(!cfg.lowLatencyMode) },
                  label = { Text(stringResource(R.string.label_export_low_latency), style = MaterialTheme.typography.labelSmall) },
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("export_low_latency_toggle"),
                )
              }
            }
          }

          // Technical Output Summary Console Grid
          Surface(
            color = ObsidianVoid.copy(alpha = 0.78f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush(accentColor = StudioElectricCyan, accentStrength = 0.42f)),
            modifier = Modifier.fillMaxWidth().testTag("export_summary_grid"),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.export_summary_title),
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                  text =
                    String.format(
                      java.util.Locale.US,
                      "%.1f Mbps · %d kbps",
                      cfg.videoBitrateKbps / 1000f,
                      cfg.audioBitrateKbps,
                    ),
                  style = StudioTabularTypography.specValue,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.testTag("export_bitrate_text"),
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                ExportSpecCell(
                  label = stringResource(R.string.export_spec_resolution),
                  value = "${cfg.width}×${cfg.height}",
                  modifier = Modifier.weight(1f),
                )
                ExportSpecCell(
                  label = stringResource(R.string.export_spec_fps),
                  value = "${cfg.fps} fps",
                  modifier = Modifier.weight(1f),
                )
                ExportSpecCell(
                  label = stringResource(R.string.export_spec_format),
                  value = "MP4 · ${cfg.videoCodec.name}",
                  modifier = Modifier.weight(1f),
                )
              }

              SpecularDivider()

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                ExportSpecCell(
                  label = stringResource(R.string.export_spec_duration),
                  value = formatTimecode(selectedRangeDurationMs),
                  modifier = Modifier.weight(1f),
                )
                ExportSpecCell(
                  label = stringResource(R.string.export_spec_size),
                  value =
                    if (exportEstimate.estimatedSizeBytes > 0L) {
                      "~${TempCacheStorageManager.formatBytes(exportEstimate.estimatedSizeBytes)}"
                    } else {
                      "—"
                    },
                  valueColor = MaterialTheme.colorScheme.primary,
                  valueTag = "export_estimated_size_text",
                  modifier = Modifier.weight(1f),
                )
                ExportSpecCell(
                  label = stringResource(R.string.export_spec_eta),
                  value = ExportEstimator.formatEtaSeconds(exportEstimate.estimatedRenderTimeSec),
                  valueColor = trackColors.audioTrack,
                  valueTag = "export_estimated_time_text",
                  modifier = Modifier.weight(1f),
                )
              }

              Text(
                text = "Media3 Transformer: $realClipsCount clip(s) con recorte · $activeAdjustmentsCount ajuste(s) activos",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              val hwTier = uiState.hardwareProfile.effectiveTier.label
              val shaderPrecision = if (uiState.hardwareProfile.useHighpShaders) "highp" else "mediump"
              Text(
                text = "Tier activo: $hwTier · Shaders $shaderPrecision · Preset: ${uiState.selectedExportPreset.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("export_active_tier_summary"),
              )

              SpecularDivider()

              ExportSummaryAiTraceabilitySection(summary = liveAiTraceability)

              uiState.lastSeoMetadata?.let { seo ->
                SpecularDivider()
                Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  shape = RoundedCornerShape(8.dp),
                  border = BorderStroke(1.dp, StudioWarmAmber.copy(alpha = 0.45f)),
                  modifier = Modifier.fillMaxWidth().testTag("export_summary_seo_card"),
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Text(
                      text = stringResource(R.string.export_seo_sidecar_title),
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.SemiBold,
                      color = MaterialTheme.colorScheme.tertiary,
                    )
                    Text(
                      text = seo.title,
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = seo.formattedHashtags(),
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
              }
            }
          }

          Text(
            text = stringResource(R.string.label_export_range),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            FilterChip(
              selected = rangeMode == ExportRangeSelectionMode.FULL,
              onClick = { rangeMode = ExportRangeSelectionMode.FULL },
              label = { Text(stringResource(R.string.range_full_timeline), style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("range_mode_full"),
            )
            FilterChip(
              selected = rangeMode == ExportRangeSelectionMode.BETWEEN_MARKERS,
              onClick = { rangeMode = ExportRangeSelectionMode.BETWEEN_MARKERS },
              enabled = sortedMarkers.isNotEmpty(),
              label = { Text(stringResource(R.string.range_between_markers), style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("range_mode_between_markers"),
            )
            FilterChip(
              selected = rangeMode == ExportRangeSelectionMode.CHAPTERS,
              onClick = { rangeMode = ExportRangeSelectionMode.CHAPTERS },
              enabled = sortedMarkers.isNotEmpty(),
              label = { Text(stringResource(R.string.range_marker_chapters), style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("range_mode_chapters"),
            )
          }

          if (rangeMode == ExportRangeSelectionMode.BETWEEN_MARKERS && totalDurationMs > 0L) {
            MarkerSpanSelectorRow(
              markers = sortedMarkers,
              totalDurationMs = totalDurationMs,
              startIdx = startBoundaryIdx,
              endIdx = endBoundaryIdx,
              onCycleStart = {
                val maxStart = (sortedMarkers.size - 1).coerceAtLeast(-1)
                startBoundaryIdx = if (startBoundaryIdx >= maxStart) -1 else startBoundaryIdx + 1
                if (endBoundaryIdx <= startBoundaryIdx) {
                  endBoundaryIdx = (startBoundaryIdx + 1).coerceAtMost(sortedMarkers.size)
                }
              },
              onCycleEnd = {
                val minEnd = (startBoundaryIdx + 1).coerceAtLeast(0)
                endBoundaryIdx =
                  if (endBoundaryIdx >= sortedMarkers.size) minEnd else endBoundaryIdx + 1
              },
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                when (rangeMode) {
                  ExportRangeSelectionMode.FULL -> onEnqueueRange(ExportRange.FullTimeline)
                  ExportRangeSelectionMode.CHAPTERS -> onEnqueueChapters()
                  ExportRangeSelectionMode.BETWEEN_MARKERS -> {
                    val bounds =
                      RangeSliceHelper.resolveMarkerSelectionBounds(
                        sortedMarkers = sortedMarkers,
                        startBoundaryIndex = startBoundaryIdx,
                        endBoundaryIndex = endBoundaryIdx,
                        totalDurationMs = totalDurationMs,
                      )
                    if (bounds.durationMs > 0L) {
                      val startLabel =
                        if (startBoundaryIdx < 0) "Inicio" else sortedMarkers[startBoundaryIdx].label
                      val endLabel =
                        if (endBoundaryIdx >= sortedMarkers.size) {
                          "Final"
                        } else {
                          sortedMarkers[endBoundaryIdx].label
                        }
                      onEnqueueRange(
                        ExportRange.MarkerSpan(
                          startMarkerId = sortedMarkers.getOrNull(startBoundaryIdx)?.markerId,
                          endMarkerId = sortedMarkers.getOrNull(endBoundaryIdx)?.markerId,
                          startMs = bounds.startMs,
                          endMs = bounds.endMs,
                          label = "$startLabel→$endLabel",
                        ),
                      )
                    }
                  }
                }
              },
              enabled = totalDurationMs > 0L && uiState.assets.isNotEmpty(),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.tertiary,
                  contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
              modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("enqueue_export_button"),
            ) {
              Icon(imageVector = Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (rangeMode == ExportRangeSelectionMode.CHAPTERS) {
                    stringResource(R.string.action_enqueue_chapters)
                  } else {
                    stringResource(R.string.action_enqueue_export)
                  },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            FilledTonalButton(
              onClick = onGenerateProxies,
              enabled = uiState.proxyProgress == null && uiState.assets.isNotEmpty(),
              modifier = Modifier.minimumInteractiveComponentSize().testTag("generate_proxies_button"),
            ) {
              Icon(imageVector = Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(R.string.action_generate_proxies), maxLines = 1)
            }
          }

          uiState.proxyProgress?.let { proxy ->
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainerLowest,
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                  Text(
                    text = "Generando proxy: ${proxy.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Text(
                    text = "${proxy.percent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                  )
                }
                LinearProgressIndicator(
                  progress = { (proxy.percent / 100f).coerceIn(0f, 1f) },
                  trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                  modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
              }
            }
          }

          if (uiState.lastStatusMessage != null) {
            Text(
              text = uiState.lastStatusMessage,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }
      }
    }

    // Engine GPU / MediaCodec Performance Telemetry Card
    item {
      EngineTelemetryCard(telemetry = engineTelemetry)
    }

    // Cache & Storage Console Card
    item {
      val stats = uiState.cacheStorageStats
      GlassCard(
        elevated = true,
        modifier = Modifier.fillMaxWidth().testTag("cache_storage_card"),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Default.Storage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.title_cache_storage),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Text(
              text = TempCacheStorageManager.formatBytes(stats.totalCacheBytes),
              style = StudioTabularTypography.specValue,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.testTag("cache_total_size_text"),
            )
          }

          Surface(
            color = ObsidianVoid.copy(alpha = 0.72f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, rememberSpecularBorderBrush()),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                ExportSpecCell(
                  label = "Proxies",
                  value = TempCacheStorageManager.formatBytes(stats.proxiesBytes),
                  modifier = Modifier.weight(1f),
                )
                ExportSpecCell(
                  label = "Medios temp",
                  value = TempCacheStorageManager.formatBytes(stats.tempMediaBytes),
                  modifier = Modifier.weight(1f),
                )
                ExportSpecCell(
                  label = "Staging",
                  value = TempCacheStorageManager.formatBytes(stats.exportScratchBytes),
                  modifier = Modifier.weight(1f),
                )
              }
              if (uiState.isClearingCache) {
                LinearProgressIndicator(
                  trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                  modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text =
                "${stats.savedProjectCount} proyectos guardados (" +
                  "${TempCacheStorageManager.formatBytes(stats.savedProjectsBytes)})",
              style = MaterialTheme.typography.labelSmall,
              color = trackColors.audioTrack,
            )
          }
          Text(
            text = stringResource(R.string.subtitle_cache_safe),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onRefreshStorageStats,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("refresh_cache_stats_button"),
            ) {
              Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Calcular")
            }
            FilledTonalButton(
              onClick = onClearTemporaryCache,
              enabled = !uiState.isClearingCache,
              modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("clear_temp_cache_button"),
            ) {
              Icon(imageVector = Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (uiState.isClearingCache) {
                    "Limpiando…"
                  } else {
                    stringResource(R.string.action_clear_temp_cache)
                  },
              )
            }
          }
        }
      }
    }

    // Export Queue Header
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(R.string.label_export_queue, exportQueue.size),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
        )
        if (exportQueue.any {
            it.status == ExportJobStatus.COMPLETED ||
              it.status == ExportJobStatus.CANCELLED ||
              it.status == ExportJobStatus.FAILED
          }
        ) {
          TextButton(
            onClick = onClearFinished,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("clear_finished_exports_button"),
          ) {
            Text(stringResource(R.string.action_clear_finished))
          }
        }
      }
    }

    if (exportQueue.isEmpty()) {
      item {
        GlassCard(
          elevated = true,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = stringResource(R.string.label_queue_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
          )
        }
      }
    } else {
      items(exportQueue, key = { it.jobId }) { item ->
        ExportQueueJobCard(
          item = item,
          onCancel = { onCancelJob(item.jobId) },
          onRetry = { onRetryJob(item.jobId) },
        )
      }
    }
  }
  }
}

@Composable
private fun ExportSpecCell(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
  valueColor: Color = MaterialTheme.colorScheme.onSurface,
  valueTag: String? = null,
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
      color = valueColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier,
    )
  }
}

@Composable
private fun MarkerSpanSelectorRow(
  markers: List<TimelineMarker>,
  totalDurationMs: Long,
  startIdx: Int,
  endIdx: Int,
  onCycleStart: () -> Unit,
  onCycleEnd: () -> Unit,
) {
  val startText =
    if (startIdx < 0) {
      stringResource(R.string.label_marker_origin)
    } else {
      markers.getOrNull(startIdx)?.label ?: stringResource(R.string.label_marker_origin)
    }
  val endText =
    if (endIdx >= markers.size) {
      "${stringResource(R.string.label_marker_finish)} (${totalDurationMs / 1000}s)"
    } else {
      markers.getOrNull(endIdx)?.label ?: stringResource(R.string.label_marker_finish)
    }

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    FilledTonalButton(
      onClick = onCycleStart,
      modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("cycle_marker_start_button"),
    ) {
      Text(
        text = "${stringResource(R.string.label_marker_start)}: $startText",
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    FilledTonalButton(
      onClick = onCycleEnd,
      modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("cycle_marker_end_button"),
    ) {
      Text(
        text = "${stringResource(R.string.label_marker_end)}: $endText",
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun ExportQueueJobCard(
  item: ExportQueueItem,
  onCancel: () -> Unit,
  onRetry: () -> Unit,
) {
  val trackColors = LocalTrackColors.current
  val statusLabel =
    when (item.status) {
      ExportJobStatus.QUEUED -> stringResource(R.string.export_status_queued)
      ExportJobStatus.RUNNING -> stringResource(R.string.export_status_running, item.progressPercent)
      ExportJobStatus.COMPLETED ->
        stringResource(
          R.string.export_status_completed,
          TempCacheStorageManager.formatBytes(item.outputSizeBytes ?: 0L),
        )
      ExportJobStatus.CANCELLED -> stringResource(R.string.export_status_cancelled)
      ExportJobStatus.FAILED -> stringResource(R.string.export_status_failed)
    }

  val statusColor =
    when (item.status) {
      ExportJobStatus.QUEUED -> MaterialTheme.colorScheme.onSurfaceVariant
      ExportJobStatus.RUNNING -> MaterialTheme.colorScheme.tertiary
      ExportJobStatus.COMPLETED -> trackColors.audioTrack
      ExportJobStatus.CANCELLED -> trackColors.markerAmber
      ExportJobStatus.FAILED -> MaterialTheme.colorScheme.error
    }

  GlassCard(
    elevated = true,
    accentColor = if (item.status == ExportJobStatus.RUNNING) StudioWarmAmber else null,
    accentBorderStrength = if (item.status == ExportJobStatus.RUNNING) 0.72f else 0.36f,
    shape = RoundedCornerShape(12.dp),
    modifier = Modifier.fillMaxWidth().testTag("export_job_${item.jobId}"),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${item.exportConfig.width}×${item.exportConfig.height} · ${item.exportConfig.fps}fps · ${item.range.label}",
            style = StudioTabularTypography.rulerTick,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(
              modifier =
                Modifier
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(statusColor),
            )
            Text(
              text = statusLabel,
              style = StudioTabularTypography.specValue,
              color = statusColor,
              modifier = Modifier.testTag("export_status_${item.jobId}"),
            )
          }
        }

        when (item.status) {
          ExportJobStatus.QUEUED, ExportJobStatus.RUNNING -> {
            OutlinedButton(
              onClick = onCancel,
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("cancel_export_${item.jobId}"),
            ) {
              Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.cd_cancel_export),
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(stringResource(R.string.export_action_cancel))
            }
          }
          ExportJobStatus.FAILED, ExportJobStatus.CANCELLED -> {
            TextButton(
              onClick = onRetry,
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("retry_export_${item.jobId}"),
            ) {
              Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = stringResource(R.string.cd_retry_export),
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(stringResource(R.string.export_action_retry))
            }
          }
          ExportJobStatus.COMPLETED -> {
            Icon(
              imageVector = Icons.Default.CheckCircle,
              contentDescription = statusLabel,
              tint = trackColors.audioTrack,
              modifier = Modifier.padding(8.dp),
            )
          }
        }
      }

      if (item.status == ExportJobStatus.RUNNING) {
        LinearProgressIndicator(
          progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
          color = MaterialTheme.colorScheme.tertiary,
          trackColor = MaterialTheme.colorScheme.surfaceContainerLowest,
          modifier =
            Modifier
              .fillMaxWidth()
              .height(5.dp)
              .clip(RoundedCornerShape(3.dp))
              .testTag("export_progress_${item.jobId}"),
        )
      }

      ExportQueueJobAiTraceabilitySection(
        jobId = item.jobId,
        summary = item.aiTraceability,
      )

      item.seoMetadata?.let { seo ->
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          shape = RoundedCornerShape(8.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth().testTag("export_seo_badge_${item.jobId}"),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = "SEO JSON (${seo.language.uppercase()}) · ${seo.targetPlatform}",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.tertiary,
            )
            Text(
              text = "${seo.title} · ${seo.formattedHashtags()}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            if (!item.seoSidecarFilePath.isNullOrBlank()) {
              Text(
                text = "Adjunto: ${java.io.File(item.seoSidecarFilePath).name}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }

      val hasDestination = !item.galleryUri.isNullOrBlank() || !item.outputFilePath.isNullOrBlank()
      if (item.status == ExportJobStatus.COMPLETED && hasDestination) {
        val displayDestination =
          if (!item.galleryUri.isNullOrBlank()) {
            "Galería (Movies/FrameLine Studio)"
          } else {
            "Exportación MP4 lista"
          }
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          shape = RoundedCornerShape(6.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Default.VideoLibrary,
              contentDescription = null,
              tint = trackColors.audioTrack,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = stringResource(R.string.export_gallery_path_label, displayDestination),
              style = MaterialTheme.typography.labelSmall,
              color = trackColors.audioTrack,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("export_result_uri_${item.jobId}"),
            )
          }
        }
      }

      if (item.fallbackAppliedMessage != null) {
        Surface(
          color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
          shape = RoundedCornerShape(6.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
          modifier = Modifier.fillMaxWidth().testTag("export_fallback_notice_${item.jobId}"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Info,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = item.fallbackAppliedMessage,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      if (item.errorMessage != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(14.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = item.errorMessage,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("export_error_${item.jobId}"),
          )
        }
      }
    }
  }
}

@Composable
private fun EngineTelemetryCard(telemetry: EnginePerformanceTelemetry) {
  GlassCard(
    elevated = true,
    accentColor = StudioElectricCyan,
    accentBorderStrength = 0.45f,
    modifier = Modifier.fillMaxWidth().testTag("engine_telemetry_card"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Icon(
            imageVector = Icons.Default.Speed,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = stringResource(R.string.title_engine_telemetry),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        val encoderBadge =
          telemetry.lastSelectedEncoderName?.let { name ->
            if (telemetry.lastEncoderIsHardware) "HW · $name" else "SW · $name"
          } ?: if (telemetry.lastEncoderIsHardware) "MediaCodec HW" else "Software"
        Text(
          text = encoderBadge,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.secondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val fpsValue =
          if (telemetry.measuredPreviewFps > 0f) {
            "${telemetry.measuredPreviewFps.roundToInt()} / ${telemetry.previewTargetFps} fps"
          } else {
            "${telemetry.previewTargetFps} fps objetivo"
          }
        ExportSpecCell(
          label = stringResource(R.string.label_telemetry_preview_fps),
          value = fpsValue,
          valueTag = "telemetry_preview_fps_text",
          modifier = Modifier.weight(1f),
        )
        ExportSpecCell(
          label = stringResource(R.string.label_telemetry_compile_ms),
          value = "${telemetry.lastCompileDurationMs} ms (${telemetry.activeShaderPassCount} FX)",
          valueTag = "telemetry_compile_ms_text",
          modifier = Modifier.weight(1f),
        )
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        ExportSpecCell(
          label = stringResource(R.string.label_telemetry_cache_hit),
          value = "${telemetry.cacheHitRatePercent.roundToInt()}% · Pool ${telemetry.bufferPoolReuseCount}",
          valueTag = "telemetry_cache_hit_text",
          modifier = Modifier.weight(1f),
        )
        ExportSpecCell(
          label = stringResource(R.string.label_telemetry_memory_budget),
          value =
            "${TempCacheStorageManager.formatBytes(telemetry.totalCacheBytes)} / " +
              TempCacheStorageManager.formatBytes(telemetry.totalCacheBudgetBytes),
          valueTag = "telemetry_memory_budget_text",
          modifier = Modifier.weight(1f),
        )
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val exportFpsText =
          if (telemetry.measuredExportFps > 0f && telemetry.lastExportDurationMs > 0L) {
            "${telemetry.measuredExportFps.roundToInt()} fps (${telemetry.lastExportDurationMs} ms)"
          } else {
            "En espera (${telemetry.lastExportTargetFps} fps)"
          }
        ExportSpecCell(
          label = stringResource(R.string.label_telemetry_export_fps),
          value = exportFpsText,
          valueTag = "telemetry_export_fps_text",
          modifier = Modifier.weight(1f),
        )
        ExportSpecCell(
          label = stringResource(R.string.label_telemetry_peak_memory),
          value =
            "${TempCacheStorageManager.formatBytes(telemetry.peakCacheBytes)} pico",
          valueTag = "telemetry_peak_memory_text",
          modifier = Modifier.weight(1f),
        )
      }
      if (telemetry.hardwareFallbackCount > 0 && telemetry.lastHardwareFallbackReason != null) {
        Text(
          text = "Fallback (${telemetry.hardwareFallbackCount}): ${telemetry.lastHardwareFallbackReason}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportSummaryAiTraceabilitySection(
  summary: ExportAiTraceabilitySummary,
) {
  val accentColor =
    if (summary.aiUsed) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    }
  val badgeContainer =
    if (summary.aiUsed) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    } else {
      MaterialTheme.colorScheme.surfaceContainerHigh
    }
  val badgeBorder =
    if (summary.aiUsed) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)
    } else {
      MaterialTheme.colorScheme.outlineVariant
    }

  Column(
    modifier = Modifier.fillMaxWidth().testTag("export_summary_ai_section"),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = stringResource(R.string.export_ai_trace_title),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Surface(
        color = badgeContainer,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, badgeBorder),
        modifier = Modifier.testTag("export_summary_ai_badge"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Icon(
            imageVector = if (summary.aiUsed) Icons.Default.AutoAwesome else Icons.Default.Tune,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = summary.statusLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    if (summary.aiUsed) {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        summary.modeLabel?.let { mode ->
          Surface(
            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.42f)),
          ) {
            Text(
              text = mode,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
          }
        }
        summary.categoryBadges.forEach { category ->
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Text(
              text = category,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
          }
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth().testTag("export_summary_ai_details"),
        verticalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        val maxSteps = 4
        summary.stepSummaries.take(maxSteps).forEach { step ->
          Text(
            text = "• $step",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (summary.stepSummaries.size > maxSteps) {
          Text(
            text = stringResource(R.string.export_ai_more_steps, summary.stepSummaries.size - maxSteps),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        if (summary.outOfRangeOrRevertedCount > 0) {
          Text(
            text = "${summary.outOfRangeOrRevertedCount} ajuste(s) de IA del proyecto quedan fuera de este rango.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      Text(
        text = summary.compactSummary,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("export_summary_ai_details"),
      )
    }
  }
}

@Composable
private fun ExportQueueJobAiTraceabilitySection(
  jobId: String,
  summary: ExportAiTraceabilitySummary,
) {
  val accentColor =
    if (summary.aiUsed) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    }
  val containerColor =
    if (summary.aiUsed) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    } else {
      MaterialTheme.colorScheme.surfaceContainerLowest
    }
  val borderColor =
    if (summary.aiUsed) {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
    } else {
      MaterialTheme.colorScheme.outlineVariant
    }

  Surface(
    color = containerColor,
    shape = RoundedCornerShape(8.dp),
    border = BorderStroke(1.dp, borderColor),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.testTag("export_job_ai_badge_$jobId"),
      ) {
        Icon(
          imageVector = if (summary.aiUsed) Icons.Default.AutoAwesome else Icons.Default.Tune,
          contentDescription = null,
          tint = accentColor,
          modifier = Modifier.size(14.dp),
        )
        Text(
          text =
            if (summary.aiUsed && summary.modeLabel != null) {
              "${summary.statusLabel} · ${summary.modeLabel}"
            } else {
              summary.statusLabel
            },
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.SemiBold,
          color = accentColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Text(
        text =
          if (summary.aiUsed && summary.stepSummaries.isNotEmpty()) {
            val previewSteps = summary.stepSummaries.take(3).joinToString(" · ")
            if (summary.stepSummaries.size > 3) {
              "$previewSteps · +${summary.stepSummaries.size - 3} más"
            } else {
              previewSteps
            }
          } else {
            summary.compactSummary
          },
        style = MaterialTheme.typography.labelSmall,
        color =
          if (summary.aiUsed) {
            MaterialTheme.colorScheme.onSurface
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("export_job_ai_details_$jobId"),
      )
    }
  }
}
