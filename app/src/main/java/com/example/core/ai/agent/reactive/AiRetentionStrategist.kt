package com.example.core.ai.agent.reactive

import com.example.core.ai.agent.AgentPlanResponse
import com.example.core.ai.agent.AgentPlanningRequest
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AiModelBridge
import com.example.core.ai.agent.LocalHttpLlmBridge
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.ToolCallInvocation
import com.example.core.model.ClipKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

/**
 * Agent #5: Combines telemetry + audio cadence + reframe plan + style memory to propose cuts
 * and 2-3 varied hooks with short editorial justification.
 * Trigger: ONLY explicit `Event.AiEditRequested` from `piloto ia` / AI command.
 */
class AiRetentionStrategist(
  private val clipTelemetryAnalyzer: ClipTelemetryAnalyzer,
  private val audioCadenceAgent: AudioCadenceAgent,
  private val smartReframeAgent: SmartReframeAgent,
  private val styleMemoryStore: EditorStyleMemoryStore,
  private val modelBridge: AiModelBridge = LocalHttpLlmBridge(),
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ReactiveAiAgent {

  override val agentName: String = "AiRetentionStrategist"

  var latestProposal: AiEditProposal? = null
    private set

  override var runCount: Int = 0
    private set

  override fun shouldRun(event: AgentTriggerEvent): Boolean =
    event is AgentTriggerEvent.AiEditRequested

  override suspend fun onEvent(event: AgentTriggerEvent): Boolean {
    if (event !is AgentTriggerEvent.AiEditRequested) return false
    propose(event)
    return true
  }

  suspend fun propose(event: AgentTriggerEvent.AiEditRequested): AiEditProposal =
    withContext(workDispatcher) {
      runCount++
      val timeline = event.timeline
      val primaryVideo =
        event.targetClip?.takeIf { it.kind == ClipKind.VIDEO }
          ?: timeline.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }.minByOrNull { it.timelineStartMs }

      val telemetry =
        primaryVideo?.let { clipTelemetryAnalyzer.getReportForClip(it.clipId) }
          ?: clipTelemetryAnalyzer.latestReport()
      val audio =
        primaryVideo?.let { audioCadenceAgent.getReportForClip(it.clipId) }
          ?: audioCadenceAgent.latestReport()
      val reframe =
        smartReframeAgent.latestPlan?.takeIf { plan ->
          smartReframeAgent.shouldRun(event) &&
            (event.targetWidth == null || plan.targetWidth == event.targetWidth) &&
            (event.targetHeight == null || plan.targetHeight == event.targetHeight)
        }
      val style = styleMemoryStore.latestProfile

      val targetW = event.targetWidth ?: reframe?.targetWidth ?: style.preferredTargetWidth
      val targetH = event.targetHeight ?: reframe?.targetHeight ?: style.preferredTargetHeight
      val aspectLabel = event.targetAspectLabel ?: reframe?.aspectLabel ?: style.preferredAspectLabel

      val proposedCuts =
        buildList {
          if (primaryVideo != null) {
            val deadSeg = telemetry?.deadAirSegmentsMs?.firstOrNull()
            val silenceSeg = audio?.silences?.firstOrNull()
            val trimEnd =
              when {
                deadSeg != null && (primaryVideo.timelineStartMs + deadSeg.first) > primaryVideo.timelineStartMs + 600L ->
                  (primaryVideo.timelineStartMs + deadSeg.first).coerceAtMost(primaryVideo.timelineEndMs)
                silenceSeg != null && silenceSeg.startMs > primaryVideo.timelineStartMs + 600L ->
                  silenceSeg.startMs.coerceAtMost(primaryVideo.timelineEndMs)
                else ->
                  (primaryVideo.timelineStartMs + (primaryVideo.durationMs * style.typicalTrimRatio).toLong())
                    .coerceIn(primaryVideo.timelineStartMs + 600L, primaryVideo.timelineEndMs)
              }
            add(
              ProposedCutSegment(
                clipId = primaryVideo.clipId,
                trimStartMs = primaryVideo.timelineStartMs,
                trimEndMs = trimEnd,
                reason = "Recorte por telemetría (${telemetry?.usefulDurationMs ?: primaryVideo.durationMs} ms útiles) y estilo (${(style.typicalTrimRatio * 100).toInt()}%).",
              ),
            )
          }
        }

      val hookBaseMs = (telemetry?.peakHookTimestampMs ?: 0L).coerceAtLeast(0L)
      val topicHint = event.prompt.trim().take(36).ifBlank { primaryVideo?.label ?: "tu escena clave" }
      val hooks =
        listOf(
          ProposedHookOption(
            hookId = "hook_curiosity",
            title = "Gancho Curiosidad",
            text = "Nadie nota este detalle en $topicHint…",
            angle = "CURIOSIDAD",
            justification = "Abre brecha de atención en los primeros 1.8 s sobre el pico de energía (${hookBaseMs} ms).",
            startMs = 0L,
            endMs = 2_200L,
          ),
          ProposedHookOption(
            hookId = "hook_direct_result",
            title = "Gancho Resultado Directo",
            text = "Mira el cambio exacto en 3 segundos",
            angle = "IMPACTO_VISUAL",
            justification = "Muestra el clímax visual antes del contexto para maximizar retención temprana.",
            startMs = 0L,
            endMs = 2_400L,
          ),
          ProposedHookOption(
            hookId = "hook_contrarian",
            title = "Gancho Contraste / Regla",
            text = "El error que arruina tu encuadre $aspectLabel",
            angle = "CONTRASTE",
            justification = "Aprovecha historial previo (${style.keptHooks.firstOrNull() ?: "formato dinámico"}) con promesa clara.",
            startMs = 0L,
            endMs = 2_500L,
          ),
        )

      val hasAudio =
        timeline.clips.any { clip ->
          resolveClipHasLinkedAudio(clip, event.assets.find { it.assetId == clip.assetId })
        }
      val planningRequest =
        AgentPlanningRequest(
          userPrompt = event.prompt,
          projectName = "FrameLine",
          totalDurationMs = timeline.totalDurationMs,
          videoClipCount = timeline.clips.count { it.kind == ClipKind.VIDEO && it.isEnabled },
          audioClipCount = timeline.clips.count { it.kind == ClipKind.AUDIO && it.isEnabled },
          subtitleClipCount = timeline.clips.count { it.kind == ClipKind.SUBTITLE && it.isEnabled },
          hasExistingSubtitles = timeline.clips.any { it.kind == ClipKind.SUBTITLE },
          hardwareTierLabel = "Auto",
          triggerExportOnFinish = event.triggerExportOnFinish,
          hasAudioTrack = hasAudio,
        )
      val basePlan =
        modelBridge.planToolCalls(planningRequest, event.endpointConfig).getOrElse {
          AgentPlanResponse(
            planId = "ret_${UUID.randomUUID().toString().take(8)}",
            reasoningSummary = "Propuesta estratégica de retención",
            toolCalls = emptyList(),
            backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
          )
        }

      // Filter out repeatedly reverted effect categories when user prompt didn't explicitly ask for them
      val revertedGlitchCount = style.revertedEffectCategories["GLITCH"] ?: 0
      val lowerPrompt = event.prompt.lowercase(Locale.ROOT)
      val calls =
        basePlan.toolCalls.map { call ->
          when (call.toolName) {
            AgentToolName.FRAMING_AND_MOTION -> {
              val mutableArgs = call.arguments.toMutableMap()
              if (reframe != null) {
                mutableArgs["cropLeft"] = reframe.cropLeft
                mutableArgs["cropTop"] = reframe.cropTop
                mutableArgs["cropRight"] = reframe.cropRight
                mutableArgs["cropBottom"] = reframe.cropBottom
                mutableArgs["targetWidth"] = reframe.targetWidth
                mutableArgs["targetHeight"] = reframe.targetHeight
                mutableArgs["reframeAspectLabel"] = reframe.aspectLabel
              } else if (event.targetWidth != null && event.targetHeight != null) {
                mutableArgs["targetWidth"] = targetW
                mutableArgs["targetHeight"] = targetH
                mutableArgs["reframeAspectLabel"] = aspectLabel
              }
              call.copy(arguments = mutableArgs)
            }
            AgentToolName.VISUAL_FX_AND_COLOR -> {
              val mutableArgs = call.arguments.toMutableMap()
              if (revertedGlitchCount >= 2 && !lowerPrompt.contains("glitch")) {
                mutableArgs["enableGlitch"] = 0f
              }
              call.copy(arguments = mutableArgs)
            }
            AgentToolName.SUBTITLES_AND_AUDIO -> {
              if (audio != null) {
                val mutableArgs = call.arguments.toMutableMap()
                mutableArgs.putIfAbsent("fadeInMs", audio.suggestedFadeInMs)
                mutableArgs.putIfAbsent("fadeOutMs", audio.suggestedFadeOutMs)
                call.copy(arguments = mutableArgs)
              } else {
                call
              }
            }
            else -> call
          }
        }.toMutableList()

      if (reframe != null && calls.none { it.toolName == AgentToolName.FRAMING_AND_MOTION }) {
        calls +=
          ToolCallInvocation(
            toolName = AgentToolName.FRAMING_AND_MOTION,
            arguments =
              mapOf(
                "cropLeft" to reframe.cropLeft,
                "cropTop" to reframe.cropTop,
                "cropRight" to reframe.cropRight,
                "cropBottom" to reframe.cropBottom,
                "targetWidth" to reframe.targetWidth,
                "targetHeight" to reframe.targetHeight,
                "reframeAspectLabel" to reframe.aspectLabel,
              ),
          )
      }

      val updatedResponse = basePlan.copy(toolCalls = calls)
      val proposal =
        AiEditProposal(
          proposalId = "prop_${UUID.randomUUID().toString().take(8)}",
          prompt = event.prompt,
          proposedCuts = proposedCuts,
          hookOptions = hooks,
          reframePlan = reframe,
          toolCalls = calls,
          planResponse = updatedResponse,
          justificationSummary =
            "Estrategia combinada: ${proposedCuts.size} corte(s), ${hooks.size} ganchos variados, " +
              "cadencia=${audio?.beatPositionsMs?.size ?: 0} beats, encuadre=${reframe?.aspectLabel ?: aspectLabel}.",
        )
      latestProposal = proposal
      proposal
    }
}
