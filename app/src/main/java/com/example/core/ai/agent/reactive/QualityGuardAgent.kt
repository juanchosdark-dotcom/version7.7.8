package com.example.core.ai.agent.reactive

import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.ToolCallInvocation
import com.example.core.model.CanvasSpec
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.timeline.TimelineEngine
import kotlin.math.abs

/**
 * Agent #6: Audits durations > 0 ms, A/V sync alignment, fade/speed bounds, subtitle safe zones,
 * and coherence of Undo/Redo + "Comparar (Mantener)" (A/B bypass).
 * Trigger: ONLY `Event.AiProposalReady` and `Event.PreExportValidation`.
 */
class QualityGuardAgent : ReactiveAiAgent {

  override val agentName: String = "QualityGuardAgent"

  var latestValidatedPlan: ValidatedEditPlan? = null
    private set

  override var runCount: Int = 0
    private set

  override fun shouldRun(event: AgentTriggerEvent): Boolean =
    event is AgentTriggerEvent.AiProposalReady || event is AgentTriggerEvent.PreExportValidation

  override suspend fun onEvent(event: AgentTriggerEvent): Boolean {
    if (!shouldRun(event)) return false
    val validated =
      when (event) {
        is AgentTriggerEvent.AiProposalReady ->
          validateProposal(
            proposal = event.proposal,
            timeline = event.timeline,
            assets = event.assets,
            canvasSpec = event.canvasSpec,
            abBypassHeld = event.abBypassHeld,
            undoAvailable = event.undoAvailable,
          )
        is AgentTriggerEvent.PreExportValidation -> {
          val syntheticProposal =
            AiEditProposal(
              proposalId = "pre_export_${System.currentTimeMillis()}",
              prompt = "Pre-Export Validation",
              proposedCuts = emptyList(),
              hookOptions = emptyList(),
              reframePlan = null,
              toolCalls = emptyList(),
              planResponse =
                com.example.core.ai.agent.AgentPlanResponse(
                  planId = "pre_export",
                  reasoningSummary = "Validación previa a exportación",
                  toolCalls = emptyList(),
                  backendUsed = com.example.core.ai.agent.LocalLlmBackendKind.EMBEDDED_HEURISTIC,
                ),
              justificationSummary = "Pre-export audit",
            )
          validateProposal(
            proposal = syntheticProposal,
            timeline = event.timeline,
            assets = event.assets,
            canvasSpec = event.canvasSpec,
            abBypassHeld = event.abBypassHeld,
            undoAvailable = event.undoAvailable,
          )
        }
        else -> return false
      }
    latestValidatedPlan = validated
    return true
  }

  fun validateProposal(
    proposal: AiEditProposal,
    timeline: TimelineState,
    assets: List<MediaAsset> = emptyList(),
    canvasSpec: CanvasSpec = CanvasSpec(),
    abBypassHeld: Boolean = false,
    undoAvailable: Boolean = true,
  ): ValidatedEditPlan {
    runCount++
    val violations = mutableListOf<String>()
    var sanitizedCount = 0

    // 1. Audit and sanitize timeline clips
    val sanitizedClips =
      timeline.clips.map { clip ->
        var updated = clip
        // Duration > 0 ms
        if (updated.timelineEndMs <= updated.timelineStartMs) {
          violations += "Clip ${clip.clipId} tenía duración <= 0 ms"
          updated = updated.copy(timelineEndMs = updated.timelineStartMs + 400L)
          sanitizedCount++
        }
        // Speed bounds 0.25x..4.0x
        if (updated.speed !in 0.25f..4.0f) {
          violations += "Clip ${clip.clipId} con velocidad fuera de rango (${updated.speed}x)"
          updated = updated.copy(speed = updated.speed.coerceIn(0.25f, 4.0f))
          sanitizedCount++
        }
        // Fade bounds (fadeIn + fadeOut <= duration)
        updated.videoConfig?.let { vc ->
          val (safeIn, safeOut) = TimelineEngine.clampFades(vc.fadeInMs, vc.fadeOutMs, updated.durationMs)
          if (safeIn != vc.fadeInMs || safeOut != vc.fadeOutMs || vc.cropRight <= vc.cropLeft || vc.cropBottom <= vc.cropTop) {
            if (safeIn != vc.fadeInMs || safeOut != vc.fadeOutMs) {
              violations += "Fades excedían duración en vídeo ${clip.clipId}"
            }
            val safeLeft = vc.cropLeft.coerceIn(0f, 0.9f)
            val safeTop = vc.cropTop.coerceIn(0f, 0.9f)
            val safeRight = vc.cropRight.coerceIn(safeLeft + 0.05f, 1.0f)
            val safeBottom = vc.cropBottom.coerceIn(safeTop + 0.05f, 1.0f)
            updated =
              updated.copy(
                videoConfig =
                  vc.copy(
                    fadeInMs = safeIn,
                    fadeOutMs = safeOut,
                    cropLeft = safeLeft,
                    cropTop = safeTop,
                    cropRight = safeRight,
                    cropBottom = safeBottom,
                  ),
              )
            sanitizedCount++
          }
        }
        updated.audioConfig?.let { ac ->
          val (safeIn, safeOut) = TimelineEngine.clampFades(ac.fadeInMs, ac.fadeOutMs, updated.durationMs)
          if (safeIn != ac.fadeInMs || safeOut != ac.fadeOutMs) {
            violations += "Fades excedían duración en audio ${clip.clipId}"
            updated = updated.copy(audioConfig = ac.copy(fadeInMs = safeIn, fadeOutMs = safeOut))
            sanitizedCount++
          }
        }
        // Subtitle safe zone guard (-0.42f..0.42f)
        updated.subtitleConfig?.let { sc ->
          val safeV = sc.verticalOffsetNormalized.coerceIn(-0.42f, 0.42f)
          val safeH = sc.horizontalOffsetNormalized.coerceIn(-0.42f, 0.42f)
          if (abs(safeV - sc.verticalOffsetNormalized) > 0.001f || abs(safeH - sc.horizontalOffsetNormalized) > 0.001f) {
            violations += "Subtítulo ${clip.clipId} fuera de zona segura"
            updated =
              updated.copy(
                subtitleConfig =
                  sc.copy(
                    verticalOffsetNormalized = safeV,
                    horizontalOffsetNormalized = safeH,
                  ),
              )
            sanitizedCount++
          }
        }
        updated
      }

    // 2. A/V sync alignment audit: warn if audio clip overflows active video span by > 120 ms without video coverage
    val mainVideoEnd =
      sanitizedClips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }.maxOfOrNull { it.timelineEndMs } ?: 0L
    if (mainVideoEnd > 0L) {
      val driftingAudio =
        sanitizedClips.firstOrNull {
          it.kind == ClipKind.AUDIO && it.isEnabled && it.timelineEndMs > mainVideoEnd + 250L
        }
      if (driftingAudio != null) {
        violations += "Sincronía A/V: audio ${driftingAudio.clipId} excede fin de vídeo principal (${driftingAudio.timelineEndMs} > $mainVideoEnd)"
      }
    }

    // 3. Sanitize proposed tool calls before orchestrator commits them
    val sanitizedCalls =
      proposal.toolCalls.map { call ->
        sanitizeToolInvocation(call, sanitizedClips)
      }

    val undoCoherent = undoAvailable || sanitizedClips.all { it.durationMs > 0L }
    val abCoherent = !abBypassHeld || sanitizedClips.any { it.isEnabled }
    val validatedTimeline = timeline.copy(clips = sanitizedClips)

    val validated =
      ValidatedEditPlan(
        proposal = proposal,
        sanitizedToolCalls = sanitizedCalls,
        passed = violations.isEmpty(),
        violations = violations,
        sanitizedAdjustmentsCount = sanitizedCount,
        undoRedoCoherent = undoCoherent,
        abCompareCoherent = abCoherent,
        validatedTimeline = validatedTimeline,
      )
    latestValidatedPlan = validated
    return validated
  }

  private fun sanitizeToolInvocation(
    call: ToolCallInvocation,
    clips: List<TimelineClip>,
  ): ToolCallInvocation {
    val args = call.arguments.toMutableMap()
    val minDur = clips.filter { it.isEnabled }.minOfOrNull { it.durationMs } ?: 1_000L
    when (call.toolName) {
      AgentToolName.RHYTHM_AND_CUTS -> {
        (args["speedMultiplier"] as? Number)?.toFloat()?.let { spd ->
          args["speedMultiplier"] = spd.coerceIn(0.25f, 4.0f)
        }
        (args["maxClipDurationMs"] as? Number)?.toLong()?.let { maxDur ->
          args["maxClipDurationMs"] = maxDur.coerceAtLeast(400L)
        }
      }
      AgentToolName.SUBTITLES_AND_AUDIO -> {
        val rawIn = (args["fadeInMs"] as? Number)?.toLong() ?: 200L
        val rawOut = (args["fadeOutMs"] as? Number)?.toLong() ?: 400L
        val (safeIn, safeOut) = TimelineEngine.clampFades(rawIn, rawOut, minDur)
        args["fadeInMs"] = safeIn
        args["fadeOutMs"] = safeOut
      }
      AgentToolName.FRAMING_AND_MOTION -> {
        val left = ((args["cropLeft"] as? Number)?.toFloat() ?: 0f).coerceIn(0f, 0.9f)
        val top = ((args["cropTop"] as? Number)?.toFloat() ?: 0f).coerceIn(0f, 0.9f)
        val right = ((args["cropRight"] as? Number)?.toFloat() ?: 1f).coerceIn(left + 0.05f, 1f)
        val bottom = ((args["cropBottom"] as? Number)?.toFloat() ?: 1f).coerceIn(top + 0.05f, 1f)
        if (args.containsKey("cropLeft") || args.containsKey("cropRight")) {
          args["cropLeft"] = left
          args["cropTop"] = top
          args["cropRight"] = right
          args["cropBottom"] = bottom
        }
      }
      AgentToolName.VISUAL_FX_AND_COLOR -> Unit
    }
    return call.copy(arguments = args)
  }
}
