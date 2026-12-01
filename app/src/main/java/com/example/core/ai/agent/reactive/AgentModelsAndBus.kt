package com.example.core.ai.agent.reactive

import com.example.core.ai.agent.AgentExecutionReport
import com.example.core.ai.agent.AgentOrchestrationOutcome
import com.example.core.ai.agent.AgentPlanResponse
import com.example.core.ai.agent.AgentStepProgressUpdate
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AgentWorkingState
import com.example.core.ai.agent.LocalLlmEndpointConfig
import com.example.core.ai.agent.ToolCallInvocation
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.model.CanvasSpec
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.SilenceSegment
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.squareup.moshi.JsonClass
import java.io.File

/**
 * Strictly typed events routed through [AgentTriggerBus].
 * Agents MUST NOT run background polling loops; each agent checks [ReactiveAiAgent.shouldRun]
 * and immediately returns `false` (0% work) for unrelated events (such as [Idle] or [PlaybackTick]).
 */
sealed interface AgentTriggerEvent {
  data object Idle : AgentTriggerEvent

  data class PlaybackTick(
    val playheadMs: Long,
  ) : AgentTriggerEvent

  data class ClipImported(
    val clipId: String,
    val clip: TimelineClip,
    val asset: MediaAsset?,
    val projectRootDir: File = File("."),
  ) : AgentTriggerEvent

  data class SourceClipReplaced(
    val clipId: String,
    val clip: TimelineClip,
    val asset: MediaAsset?,
    val projectRootDir: File = File("."),
  ) : AgentTriggerEvent

  data class AiEditRequested(
    val prompt: String,
    val focusMode: AiPilotFocusMode = AiPilotFocusMode.FREE,
    val timeline: TimelineState,
    val targetClip: TimelineClip? = null,
    val assets: List<MediaAsset> = emptyList(),
    val targetAsset: MediaAsset? = null,
    val canvasSpec: CanvasSpec = CanvasSpec(),
    val targetWidth: Int? = null,
    val targetHeight: Int? = null,
    val targetAspectLabel: String? = null,
    val projectRootDir: File = File("."),
    val endpointConfig: LocalLlmEndpointConfig = LocalLlmEndpointConfig(),
    val triggerExportOnFinish: Boolean = false,
  ) : AgentTriggerEvent

  data class TargetAspectChanged(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val targetWidth: Int,
    val targetHeight: Int,
    val targetClipId: String? = null,
    val targetAspectLabel: String? = null,
  ) : AgentTriggerEvent

  data class AiProposalReady(
    val proposal: AiEditProposal,
    val timeline: TimelineState,
    val assets: List<MediaAsset>,
    val canvasSpec: CanvasSpec,
    val abBypassHeld: Boolean = false,
    val undoAvailable: Boolean = true,
  ) : AgentTriggerEvent

  data class ValidatedPlanReady(
    val validatedPlan: ValidatedEditPlan,
    val workingState: AgentWorkingState,
    val triggerExportOnFinish: Boolean = false,
    val onStepProgress: (AgentStepProgressUpdate) -> Unit = {},
  ) : AgentTriggerEvent

  data class SingleAiAdjustmentReverted(
    val adjustmentId: String,
    val reason: String = "manual_revert",
    val revertAction: (() -> Unit)? = null,
    val alreadySyncedToStore: Boolean = false,
  ) : AgentTriggerEvent

  data class AiAdjustmentReverted(
    val category: String,
    val adjustmentId: String,
    val targetAspectLabel: String? = null,
  ) : AgentTriggerEvent

  data class ManualOverrideCommitted(
    val clipId: String,
    val trimmedDeltaMs: Long = 0L,
    val originalDurationMs: Long = 0L,
    val resultingDurationMs: Long = 0L,
    val targetAspectLabel: String? = null,
    val targetWidth: Int? = null,
    val targetHeight: Int? = null,
    val summary: String = "",
  ) : AgentTriggerEvent

  data class ProjectExported(
    val presetName: String,
    val width: Int,
    val height: Int,
    val aspectLabel: String? = null,
    val keptHookTexts: List<String> = emptyList(),
  ) : AgentTriggerEvent

  data class PreExportValidation(
    val timeline: TimelineState,
    val assets: List<MediaAsset>,
    val canvasSpec: CanvasSpec,
    val abBypassHeld: Boolean = false,
    val undoAvailable: Boolean = true,
  ) : AgentTriggerEvent
}

interface ReactiveAiAgent {
  val agentName: String
  val runCount: Int

  fun shouldRun(event: AgentTriggerEvent): Boolean

  suspend fun onEvent(event: AgentTriggerEvent): Boolean
}

data class ClipTelemetryReport(
  val sourceHash: String,
  val clipId: String,
  val sampledWidthPx: Int,
  val sampledHeightPx: Int,
  val sampledFps: Float,
  val sampledFrameCount: Int,
  val deadAirSegmentsMs: List<LongRange>,
  val usefulDurationMs: Long,
  val motionEnergyScore: Float,
  val peakHookTimestampMs: Long,
  val loadedRawBytesIntoMemory: Boolean = false,
  val fromCache: Boolean = false,
)

data class AudioCadenceReport(
  val clipId: String,
  val silences: List<SilenceSegment>,
  val beatPositionsMs: List<Long>,
  val peakDb: Float,
  val suggestedFadeInMs: Long,
  val suggestedFadeOutMs: Long,
  val recommendedDucking: Boolean,
  val loadedRawBytesIntoMemory: Boolean = false,
)

data class ReframeTrackPlan(
  val targetClipId: String?,
  val sourceWidth: Int,
  val sourceHeight: Int,
  val targetWidth: Int,
  val targetHeight: Int,
  val aspectLabel: String,
  val cropLeft: Float,
  val cropTop: Float,
  val cropRight: Float,
  val cropBottom: Float,
  val safeFocusX: Float,
  val safeFocusY: Float,
)

@JsonClass(generateAdapter = true)
data class EditorStyleProfile(
  val typicalTrimRatio: Float = 0.85f,
  val preferredTargetWidth: Int = 1080,
  val preferredTargetHeight: Int = 1920,
  val preferredAspectLabel: String = "9:16",
  val keptHooks: List<String> = emptyList(),
  val revertedEffectCategories: Map<String, Int> = emptyMap(),
  val revisionCount: Int = 0,
  val lastUpdatedIso: String = "",
)

data class ProposedHookOption(
  val hookId: String,
  val title: String,
  val text: String,
  val angle: String,
  val justification: String,
  val startMs: Long = 0L,
  val endMs: Long = 2_400L,
)

data class ProposedCutSegment(
  val clipId: String,
  val trimStartMs: Long,
  val trimEndMs: Long,
  val reason: String,
)

data class AiEditProposal(
  val proposalId: String,
  val prompt: String,
  val proposedCuts: List<ProposedCutSegment>,
  val hookOptions: List<ProposedHookOption>,
  val reframePlan: ReframeTrackPlan? = null,
  val toolCalls: List<ToolCallInvocation>,
  val planResponse: AgentPlanResponse,
  val justificationSummary: String,
)

data class ValidatedEditPlan(
  val proposal: AiEditProposal,
  val sanitizedToolCalls: List<ToolCallInvocation>,
  val passed: Boolean,
  val violations: List<String>,
  val sanitizedAdjustmentsCount: Int,
  val undoRedoCoherent: Boolean,
  val abCompareCoherent: Boolean,
  val validatedTimeline: TimelineState,
)

/**
 * Helper to determine whether a [TimelineClip] has linked audio using timeline + asset metadata.
 */
fun resolveClipHasLinkedAudio(
  clip: TimelineClip?,
  asset: MediaAsset?,
): Boolean {
  if (clip == null) return false
  if (clip.kind == ClipKind.AUDIO) return true
  if (clip.kind != ClipKind.VIDEO) return false
  val vc = clip.videoConfig
  val isNonAudioOverlay =
    vc?.overlayKind == OverlayContentKind.IMAGE ||
      vc?.overlayKind == OverlayContentKind.STICKER ||
      vc?.overlayKind == OverlayContentKind.LOGO ||
      !vc?.stickerId.isNullOrBlank() ||
      asset?.type == MediaType.IMAGE
  if (isNonAudioOverlay) return false
  return asset?.fingerprint?.hasAudio ?: (clip.kind == ClipKind.VIDEO)
}

/**
 * Central event-driven dispatcher for the 7 reactive agents.
 * Guarantees zero background polling and only invokes agents whose [ReactiveAiAgent.shouldRun] returns true.
 */
class AgentTriggerBus(
  private val agents: List<ReactiveAiAgent>,
) {
  var lastDispatchedEvent: AgentTriggerEvent? = null
    private set

  private val _dispatchedLog = mutableListOf<Pair<String, AgentTriggerEvent>>()
  val dispatchedLog: List<Pair<String, AgentTriggerEvent>>
    get() = _dispatchedLog.toList()

  suspend fun publish(event: AgentTriggerEvent): List<String> {
    lastDispatchedEvent = event
    val executedAgents = mutableListOf<String>()
    for (agent in agents) {
      if (!agent.shouldRun(event)) {
        continue
      }
      val ran = agent.onEvent(event)
      if (ran) {
        executedAgents += agent.agentName
        _dispatchedLog += agent.agentName to event
      }
    }
    return executedAgents
  }

  fun lastReport(): AgentExecutionReport? = null
}
