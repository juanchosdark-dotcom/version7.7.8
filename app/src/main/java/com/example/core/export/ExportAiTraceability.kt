package com.example.core.export

import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.ClipKind
import com.example.core.model.TimelineState
import kotlin.math.abs

/**
 * Snapshot or live traceability summary of AI interventions entering a rendered export.
 */
data class ExportAiTraceabilitySummary(
  val aiUsed: Boolean,
  val statusLabel: String,
  val modeLabel: String? = null,
  val totalProjectAiCount: Int = 0,
  val activeInRenderCount: Int = 0,
  val outOfRangeOrRevertedCount: Int = 0,
  val categoryBadges: List<String> = emptyList(),
  val stepSummaries: List<String> = emptyList(),
  val compactSummary: String = "",
) {
  companion object {
    fun manualDefault(): ExportAiTraceabilitySummary =
      ExportAiTraceabilitySummary(
        aiUsed = false,
        statusLabel = "Sin uso de IA · Edición manual",
        modeLabel = null,
        totalProjectAiCount = 0,
        activeInRenderCount = 0,
        outOfRangeOrRevertedCount = 0,
        categoryBadges = emptyList(),
        stepSummaries = emptyList(),
        compactSummary = "Proyecto editado manualmente, sin ajustes de IA en este render.",
      )
  }
}

/**
 * Computes synchronized AI traceability summaries from real project state (`TimelineState`,
 * `AppliedAiAdjustment`, and active `AiPilotSessionReport`) and a target [ExportRange].
 */
object ExportAiTraceability {

  fun resolvePilotModeLabel(
    focusMode: AiPilotFocusMode,
    resolvedStrategy: String? = null,
  ): String {
    val strategy = resolvedStrategy.orEmpty()
    return when {
      focusMode == AiPilotFocusMode.SHORT_30S ||
        strategy.contains("Short", ignoreCase = true) -> "Modo Short ≤ 30 s"
      focusMode == AiPilotFocusMode.LONG_VIDEO ||
        strategy.contains("Video largo", ignoreCase = true) -> "Modo Video largo"
      else -> "Piloto IA · Criterio libre"
    }
  }

  fun buildSummaryForRange(
    timeline: TimelineState,
    range: ExportRange,
    appliedAiAdjustments: List<AppliedAiAdjustment>,
    aiPilotSession: AiPilotSessionReport? = null,
  ): ExportAiTraceabilitySummary {
    val renderedTimeline =
      when (range) {
        is ExportRange.FullTimeline -> timeline
        is ExportRange.TimeRange -> sliceSafely(timeline, range.startMs, range.endMs)
        is ExportRange.MarkerSpan -> sliceSafely(timeline, range.startMs, range.endMs)
      }
    return buildSummary(
      renderedTimeline = renderedTimeline,
      appliedAiAdjustments = appliedAiAdjustments,
      aiPilotSession = aiPilotSession,
    )
  }

  fun buildSummary(
    renderedTimeline: TimelineState,
    appliedAiAdjustments: List<AppliedAiAdjustment>,
    aiPilotSession: AiPilotSessionReport? = null,
  ): ExportAiTraceabilitySummary {
    if (appliedAiAdjustments.isEmpty()) {
      return ExportAiTraceabilitySummary.manualDefault()
    }

    val deduplicated = appliedAiAdjustments.distinctBy { it.adjustmentId }
    val activeAdjustments =
      deduplicated.filter { adj -> isAdjustmentActiveInTimeline(adj, renderedTimeline) }

    val totalCount = deduplicated.size
    val activeCount = activeAdjustments.size
    val outOfRangeCount = (totalCount - activeCount).coerceAtLeast(0)

    if (activeAdjustments.isEmpty()) {
      return ExportAiTraceabilitySummary(
        aiUsed = false,
        statusLabel = "Sin cambios de IA en este render",
        modeLabel = null,
        totalProjectAiCount = totalCount,
        activeInRenderCount = 0,
        outOfRangeOrRevertedCount = outOfRangeCount,
        categoryBadges = emptyList(),
        stepSummaries = emptyList(),
        compactSummary = "Los $totalCount ajuste(s) de IA del proyecto están fuera de este rango o fueron eliminados.",
      )
    }

    val resolvedModeLabel = resolveModeLabel(activeAdjustments, aiPilotSession)
    val badges = activeAdjustments.map { categoryDisplayName(it.category) }.distinct()
    val steps = activeAdjustments.map { formatStepLine(it) }.distinct()

    val modePrefix = resolvedModeLabel?.let { "$it · " }.orEmpty()
    val outOfRangeSuffix =
      if (outOfRangeCount > 0) " ($outOfRangeCount fuera de rango)" else ""
    val compact =
      "$modePrefix$activeCount cambio(s): ${badges.joinToString(" · ")}$outOfRangeSuffix"

    return ExportAiTraceabilitySummary(
      aiUsed = true,
      statusLabel = "IA aplicada ($activeCount)",
      modeLabel = resolvedModeLabel,
      totalProjectAiCount = totalCount,
      activeInRenderCount = activeCount,
      outOfRangeOrRevertedCount = outOfRangeCount,
      categoryBadges = badges,
      stepSummaries = steps,
      compactSummary = compact,
    )
  }

  private fun sliceSafely(
    timeline: TimelineState,
    startMs: Long,
    endMs: Long,
  ): TimelineState {
    val safeStart = startMs.coerceAtLeast(0L)
    val safeEnd = endMs.coerceAtLeast(safeStart)
    if (safeEnd <= safeStart || timeline.clips.isEmpty()) {
      return timeline.copy(clips = emptyList(), markers = emptyList())
    }
    return RangeSliceHelper.sliceTimelineForRange(timeline, safeStart, safeEnd)
  }

  private fun isAdjustmentActiveInTimeline(
    adj: AppliedAiAdjustment,
    timeline: TimelineState,
  ): Boolean {
    val targetClip =
      adj.targetClipId?.let { id -> timeline.clips.find { it.clipId == id && it.isEnabled } }
    if (adj.targetClipId != null && targetClip == null && adj.category != "CUT_MARKERS") {
      return false
    }

    return when (adj.category) {
      "CUT_MARKERS", AiPilotActionType.CUT_MARKERS.name ->
        timeline.markers.isNotEmpty()

      "HOOK_SUBTITLE", AiPilotActionType.HOOK_SUBTITLE.name -> {
        val quoted = extractQuotedText(adj.parametersSummary)
        timeline.clips.any { clip ->
          clip.isEnabled &&
            clip.kind == ClipKind.SUBTITLE &&
            (clip.clipId.startsWith("clip_ai_pilot_sub_") ||
              (quoted != null && clip.subtitleConfig?.text?.contains(quoted, ignoreCase = true) == true))
        } || timeline.clips.any { it.isEnabled && it.kind == ClipKind.SUBTITLE }
      }

      "COLOR_LIGHT", "COLOR_GRADE", AiPilotActionType.COLOR_GRADE.name ->
        timeline.clips.any { it.isEnabled && it.kind == ClipKind.ADJUSTMENT }

      "KEYFRAME_MOTION", AiPilotActionType.KEYFRAME_MOTION.name ->
        targetClip?.videoConfig?.keyframes?.isNotEmpty() == true

      "RHYTHM_SPEED_SHORT", AiPilotActionType.RHYTHM_SPEED_SHORT.name ->
        targetClip != null && (abs(targetClip.speed - 1.0f) > 0.005f || targetClip.hasVariableSpeed)

      "AUDIO_FADE", "AUDIO_MIX_AND_FADES", AiPilotActionType.AUDIO_MIX_AND_FADES.name -> {
        if (targetClip == null) {
          timeline.duckingConfig.enabled
        } else {
          val vCfg = targetClip.videoConfig
          val aCfg = targetClip.audioConfig
          (vCfg != null && (vCfg.fadeInMs > 0L || vCfg.fadeOutMs > 0L || abs(vCfg.volume - 1.0f) > 0.005f)) ||
            (aCfg != null && (aCfg.fadeInMs > 0L || aCfg.fadeOutMs > 0L || abs(aCfg.volume - 1.0f) > 0.005f)) ||
            timeline.duckingConfig.enabled
        }
      }

      else -> adj.targetClipId == null || targetClip != null
    }
  }

  private fun resolveModeLabel(
    activeAdjustments: List<AppliedAiAdjustment>,
    aiPilotSession: AiPilotSessionReport?,
  ): String? {
    if (aiPilotSession != null && !aiPilotSession.rolledBack) {
      val executedOrAllowedIds =
        aiPilotSession.decisions
          .filter {
            it.verdict == AiPilotDecisionVerdict.EXECUTED ||
              it.verdict == AiPilotDecisionVerdict.ALLOWED
          }
          .mapTo(mutableSetOf()) { it.decisionId }
      if (activeAdjustments.any { it.suggestionId in executedOrAllowedIds }) {
        return resolvePilotModeLabel(aiPilotSession.focusMode, aiPilotSession.resolvedStrategy)
      }
    }

    val explicitMode = activeAdjustments.mapNotNull { it.modeLabel?.takeIf { m -> m.isNotBlank() } }.lastOrNull()
    if (explicitMode != null) return explicitMode

    val hasShortClues =
      activeAdjustments.any {
        it.category == AiPilotActionType.RHYTHM_SPEED_SHORT.name ||
          it.category == AiPilotActionType.HOOK_SUBTITLE.name ||
          it.title.contains("Short", ignoreCase = true) ||
          it.parametersSummary.contains("Short", ignoreCase = true)
      }
    if (hasShortClues) return "Modo Short ≤ 30 s"

    val hasLongClues =
      activeAdjustments.any {
        it.title.contains("Video largo", ignoreCase = true) ||
          it.parametersSummary.contains("Capítulo IA", ignoreCase = true) ||
          it.rationale.contains("Video largo", ignoreCase = true)
      }
    if (hasLongClues) return "Modo Video largo"

    val isAssistant =
      activeAdjustments.any {
        it.category in setOf("COLOR_LIGHT", "KEYFRAME_MOTION", "AUDIO_FADE", "CUT_MARKERS") &&
          it.adjustmentId.startsWith("ai_adj_")
      }
    return if (isAssistant) "Asistente IA" else "Piloto IA"
  }

  private fun categoryDisplayName(category: String): String =
    when (category) {
      "COLOR_LIGHT", "COLOR_GRADE", AiPilotActionType.COLOR_GRADE.name -> "Color / LUT"
      "CUT_MARKERS", AiPilotActionType.CUT_MARKERS.name -> "Cortes / Marcas"
      "RHYTHM_SPEED_SHORT", AiPilotActionType.RHYTHM_SPEED_SHORT.name -> "Ritmo / Velocidad"
      "KEYFRAME_MOTION", AiPilotActionType.KEYFRAME_MOTION.name -> "Movimiento / Zoom"
      "AUDIO_FADE", "AUDIO_MIX_AND_FADES", AiPilotActionType.AUDIO_MIX_AND_FADES.name -> "Audio / Ducking"
      "HOOK_SUBTITLE", AiPilotActionType.HOOK_SUBTITLE.name -> "Subtítulos IA"
      else -> "Ajuste IA"
    }

  private fun formatStepLine(adj: AppliedAiAdjustment): String {
    val categoryLabel = categoryDisplayName(adj.category)
    val summary = adj.parametersSummary.trim()
    return when {
      summary.isNotBlank() && !adj.title.contains(summary, ignoreCase = true) ->
        "$categoryLabel: ${adj.title} ($summary)"
      summary.isNotBlank() ->
        "$categoryLabel: ${adj.title}"
      else ->
        "$categoryLabel: ${adj.title}"
    }
  }

  private fun extractQuotedText(text: String): String? {
    val firstQuote = text.indexOf('"')
    if (firstQuote < 0) return null
    val secondQuote = text.indexOf('"', startIndex = firstQuote + 1)
    if (secondQuote <= firstQuote + 1) return null
    return text.substring(firstQuote + 1, secondQuote).trim().takeIf { it.isNotEmpty() }
  }
}
