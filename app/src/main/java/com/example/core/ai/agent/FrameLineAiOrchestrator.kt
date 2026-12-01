package com.example.core.ai.agent

import com.example.core.ai.agent.reactive.AgentTriggerEvent
import com.example.core.ai.agent.reactive.ReactiveAiAgent
import com.example.core.export.SeoExportMetadata
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.CanvasSpec
import com.example.core.model.ClipKind
import com.example.core.model.ExportConfig
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class AgentStepStatus {
  EXECUTED,
  SKIPPED,
  FAILED,
  ROLLED_BACK,
}

data class AgentStepProgressUpdate(
  val stepIndex: Int,
  val totalSteps: Int,
  val toolName: AgentToolName,
  val status: AgentStepStatus?,
  val statusLabel: String,
  val completedStepsSnapshot: List<AgentExecutionStep>,
  val updatedWorkingState: AgentWorkingState? = null,
)

data class AgentExecutionStep(
  val callId: String,
  val toolName: AgentToolName,
  val parametersSummary: String,
  val status: AgentStepStatus,
  val summary: String,
  val durationMs: Long,
  val affectedClipIds: List<String> = emptyList(),
)

data class AgentChatMessage(
  val messageId: String = "msg_${UUID.randomUUID().toString().take(8)}",
  val isFromUser: Boolean,
  val text: String,
  val timestampIso: String = Instant.now().toString(),
  val steps: List<AgentExecutionStep> = emptyList(),
  val rolledBack: Boolean = false,
)

data class AgentExecutionReport(
  val runId: String,
  val userPrompt: String,
  val planReasoning: String,
  val backendUsed: LocalLlmBackendKind,
  val usedFallback: Boolean,
  val providerNote: String?,
  val steps: List<AgentExecutionStep>,
  val seoMetadata: SeoExportMetadata?,
  val exportTriggered: Boolean,
  val succeeded: Boolean,
  val rolledBackOnError: Boolean,
  val errorMessage: String? = null,
  val totalDurationMs: Long = 0L,
)

data class AgentStepTimelineDelta(
  val adjustmentId: String,
  val callId: String,
  val toolName: AgentToolName,
  val beforeTimeline: TimelineState,
  val afterTimeline: TimelineState,
  val affectedClipIds: List<String>,
  val beforeCanvasSpec: CanvasSpec? = null,
  val beforeExportConfig: ExportConfig? = null,
)

data class AgentOrchestrationOutcome(
  val finalState: AgentWorkingState,
  val report: AgentExecutionReport,
  val generatedAdjustments: List<AppliedAiAdjustment>,
  val stepDeltas: List<AgentStepTimelineDelta> = emptyList(),
)

/**
 * Atomic multi-step agentic orchestrator for FrameLine Studio.
 *
 * Plans and executes the 4 consolidated tools strictly off-main on [workDispatcher],
 * guarded by [orchestrationMutex] + [orchestratingFlag] to prevent reentrancy races,
 * and commits ALL mutations atomically with idempotency marks into [stateStore].
 */
class FrameLineAiOrchestrator(
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
  val modelBridge: AiModelBridge = LocalHttpLlmBridge(workDispatcher = workDispatcher),
  private val toolRegistry: EditorToolRegistry = EditorToolRegistry(workDispatcher = workDispatcher),
  val stateStore: TimelineEditorStateStore = toolRegistry.stateStore ?: TimelineEditorStateStore(),
) : ReactiveAiAgent {

  override val agentName: String = "FrameLineAiOrchestrator"

  override var runCount: Int = 0
    private set

  private val orchestrationMutex = Mutex()
  private val orchestratingFlag = AtomicBoolean(false)
  private val _isOrchestrating = MutableStateFlow(false)
  val isOrchestrating: StateFlow<Boolean> = _isOrchestrating.asStateFlow()

  val editorState: StateFlow<TimelineEditorState> = stateStore.state

  var lastOutcome: AgentOrchestrationOutcome? = null
    private set

  override fun shouldRun(event: AgentTriggerEvent): Boolean =
    event is AgentTriggerEvent.ValidatedPlanReady || event is AgentTriggerEvent.SingleAiAdjustmentReverted

  override suspend fun onEvent(event: AgentTriggerEvent): Boolean {
    if (!shouldRun(event)) return false
    when (event) {
      is AgentTriggerEvent.ValidatedPlanReady -> {
        if (!orchestratingFlag.compareAndSet(false, true)) return false
        _isOrchestrating.value = true
        return try {
          orchestrationMutex.withLock {
            withContext(workDispatcher) {
              runCount++
              val validated = event.validatedPlan
              val plan =
                validated.proposal.planResponse.copy(
                  toolCalls = validated.sanitizedToolCalls,
                )
              val willApplyReframeTool =
                plan.toolCalls.any { it.toolName == AgentToolName.FRAMING_AND_MOTION }
              val seedWorking =
                event.workingState.copy(
                  timeline = validated.validatedTimeline,
                  canvasSpec =
                    if (!willApplyReframeTool && validated.proposal.reframePlan != null) {
                      val ref = validated.proposal.reframePlan
                      event.workingState.canvasSpec.copy(
                        width = ref.targetWidth,
                        height = ref.targetHeight,
                        aspectRatioLabel = ref.aspectLabel,
                      )
                    } else {
                      event.workingState.canvasSpec
                    },
                )
              val digest =
                ValidatedEditPlanDigest(
                  planId = validated.proposal.proposalId,
                  passed = validated.passed,
                  violations = validated.violations,
                  undoRedoCoherent = validated.undoRedoCoherent,
                  abCompareCoherent = validated.abCompareCoherent,
                )
              val outcome =
                if (plan.toolCalls.isEmpty()) {
                  stateStore.commit(bumpRevision = true, rebuildRenderPlan = true, recordUndoStep = true) { prev ->
                    prev.copy(
                      timeline = seedWorking.timeline,
                      canvasSpec = seedWorking.canvasSpec,
                      validatedEditPlan = digest,
                    )
                  }
                  AgentOrchestrationOutcome(
                    finalState = seedWorking,
                    report =
                      AgentExecutionReport(
                        runId = "agent_${UUID.randomUUID().toString().take(8)}",
                        userPrompt = validated.proposal.prompt,
                        planReasoning = validated.proposal.justificationSummary,
                        backendUsed = plan.backendUsed,
                        usedFallback = plan.usedFallback,
                        providerNote = plan.providerNote,
                        steps = emptyList(),
                        seoMetadata = seedWorking.seoMetadata,
                        exportTriggered = false,
                        succeeded = true,
                        rolledBackOnError = false,
                      ),
                    generatedAdjustments = emptyList(),
                  )
                } else {
                  executePlanAtomicallyOffMain(
                    userPrompt = validated.proposal.prompt,
                    plan = plan,
                    initialState = seedWorking,
                    validatedDigest = digest,
                    onStepProgress = event.onStepProgress,
                  )
                }
              lastOutcome = outcome
              true
            }
          }
        } finally {
          orchestratingFlag.set(false)
          _isOrchestrating.value = false
        }
      }
      is AgentTriggerEvent.SingleAiAdjustmentReverted -> {
        runCount++
        when {
          event.revertAction != null -> {
            event.revertAction.invoke()
          }
          event.alreadySyncedToStore -> {
            // Already committed atomically by caller into shared TimelineEditorStateStore
          }
          else -> {
            stateStore.commit(bumpRevision = true, rebuildRenderPlan = true, recordUndoStep = true) { prev ->
              val removedIds =
                prev.appliedAiAdjustments
                  .filter { it.adjustmentId == event.adjustmentId }
                  .mapTo(mutableSetOf()) { it.suggestionId }
              val revertedClipIds =
                prev.appliedAiAdjustments
                  .filter { it.adjustmentId == event.adjustmentId }
                  .mapNotNull { it.targetClipId }
                  .toSet()
              prev.copy(
                appliedAiAdjustments = prev.appliedAiAdjustments.filterNot { it.adjustmentId == event.adjustmentId },
                executedStepMarks =
                  if (revertedClipIds.isEmpty()) {
                    emptyList()
                  } else {
                    TimelineEditorStateStore.filterMarksInvalidatedByClips(prev.executedStepMarks, revertedClipIds)
                  },
                timeline =
                  prev.timeline.copy(
                    clips =
                      prev.timeline.clips.map { clip ->
                        if (clip.aiActionId != null && clip.aiActionId in removedIds) {
                          clip.copy(appliedByAi = false, aiActionId = null, summaryLabel = null)
                        } else {
                          clip
                        }
                      },
                  ),
              )
            }
          }
        }
        return true
      }
      else -> return false
    }
  }

  suspend fun runInstruction(
    userPrompt: String,
    initialState: AgentWorkingState,
    endpointConfig: LocalLlmEndpointConfig = LocalLlmEndpointConfig(),
    triggerExportOnFinish: Boolean = true,
    onStepProgress: (AgentStepProgressUpdate) -> Unit = {},
  ): AgentOrchestrationOutcome {
    val startNs = System.nanoTime()
    val runId = "agent_${UUID.randomUUID().toString().take(8)}"

    val hasEditableClip =
      initialState.timeline.clips.any {
        it.isEnabled && (it.kind == ClipKind.VIDEO || it.kind == ClipKind.AUDIO || it.kind == ClipKind.SUBTITLE)
      }
    if (initialState.timeline.clips.isEmpty() || !hasEditableClip) {
      val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
      return AgentOrchestrationOutcome(
        finalState = initialState,
        report =
          AgentExecutionReport(
            runId = runId,
            userPrompt = userPrompt,
            planReasoning = "El timeline no contiene clips multimedia activos para editar.",
            backendUsed = endpointConfig.backendKind,
            usedFallback = false,
            providerNote = null,
            steps = emptyList(),
            seoMetadata = null,
            exportTriggered = false,
            succeeded = false,
            rolledBackOnError = false,
            errorMessage = "Timeline vacío: añade al menos un clip antes de ejecutar el orquestador.",
            totalDurationMs = totalMs,
          ),
        generatedAdjustments = emptyList(),
      )
    }

    if (!orchestratingFlag.compareAndSet(false, true)) {
      val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
      return AgentOrchestrationOutcome(
        finalState = initialState,
        report =
          AgentExecutionReport(
            runId = runId,
            userPrompt = userPrompt,
            planReasoning = "Orquestación ya en progreso",
            backendUsed = endpointConfig.backendKind,
            usedFallback = false,
            providerNote = null,
            steps = emptyList(),
            seoMetadata = null,
            exportTriggered = false,
            succeeded = false,
            rolledBackOnError = false,
            errorMessage = "Ya hay una orden de IA ejecutándose.",
            totalDurationMs = totalMs,
          ),
        generatedAdjustments = emptyList(),
      )
    }

    _isOrchestrating.value = true
    return try {
      orchestrationMutex.withLock {
        withContext(workDispatcher) {
          val assetById = initialState.assets.associateBy { it.assetId }
          val hasAudioTrack =
            initialState.timeline.clips.any { it.kind == ClipKind.AUDIO && it.isEnabled } ||
              initialState.timeline.clips.any { clip ->
                val vc = clip.videoConfig
                val isNonAudioOverlay =
                  vc?.overlayKind == OverlayContentKind.IMAGE ||
                    vc?.overlayKind == OverlayContentKind.STICKER ||
                    vc?.overlayKind == OverlayContentKind.LOGO ||
                    !vc?.stickerId.isNullOrBlank() ||
                    clip.assetId?.let { id -> assetById[id]?.type == MediaType.IMAGE } == true
                clip.kind == ClipKind.VIDEO &&
                  clip.isEnabled &&
                  !isNonAudioOverlay &&
                  (clip.assetId?.let { id -> assetById[id]?.fingerprint?.hasAudio } != false)
              }

          val planningRequest =
            AgentPlanningRequest(
              userPrompt = userPrompt,
              projectName = initialState.projectName,
              totalDurationMs = initialState.timeline.totalDurationMs,
              videoClipCount = initialState.timeline.clips.count { it.kind == ClipKind.VIDEO && it.isEnabled },
              audioClipCount = initialState.timeline.clips.count { it.kind == ClipKind.AUDIO && it.isEnabled },
              subtitleClipCount = initialState.timeline.clips.count { it.kind == ClipKind.SUBTITLE && it.isEnabled },
              hasExistingSubtitles = initialState.timeline.clips.any { it.kind == ClipKind.SUBTITLE },
              hardwareTierLabel = initialState.hardwareProfile.effectiveTier.label,
              triggerExportOnFinish = triggerExportOnFinish,
              hasAudioTrack = hasAudioTrack,
            )

          val planResult = modelBridge.planToolCalls(planningRequest, endpointConfig)
          val plan =
            planResult.getOrElse { err ->
              val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
              return@withContext AgentOrchestrationOutcome(
                finalState = initialState,
                report =
                  AgentExecutionReport(
                    runId = runId,
                    userPrompt = userPrompt,
                    planReasoning = "No se pudo planificar la orden",
                    backendUsed = endpointConfig.backendKind,
                    usedFallback = false,
                    providerNote = null,
                    steps = emptyList(),
                    seoMetadata = null,
                    exportTriggered = false,
                    succeeded = false,
                    rolledBackOnError = true,
                    errorMessage = err.message ?: "Error al planificar herramientas",
                    totalDurationMs = totalMs,
                  ),
                generatedAdjustments = emptyList(),
              )
            }

          executePlanAtomicallyOffMain(
            runId = runId,
            userPrompt = userPrompt,
            plan = plan,
            initialState = initialState,
            startNs = startNs,
            onStepProgress = onStepProgress,
          )
        }
      }
    } finally {
      orchestratingFlag.set(false)
      _isOrchestrating.value = false
    }
  }

  /**
   * Off-Main suspend entry point executing every tool in [workDispatcher]/[ioDispatcher].
   */
  suspend fun executePlanAtomicallyOffMain(
    runId: String = "agent_${UUID.randomUUID().toString().take(8)}",
    userPrompt: String,
    plan: AgentPlanResponse,
    initialState: AgentWorkingState,
    startNs: Long = System.nanoTime(),
    validatedDigest: ValidatedEditPlanDigest? = null,
    onStepProgress: (AgentStepProgressUpdate) -> Unit = {},
  ): AgentOrchestrationOutcome =
    withContext(workDispatcher) {
      executePlanInternal(
        runId = runId,
        userPrompt = userPrompt,
        plan = plan,
        initialState = initialState,
        startNs = startNs,
        validatedDigest = validatedDigest,
        onStepProgress = onStepProgress,
        stepExecutor = { call, ws -> toolRegistry.executeOffMain(call, ws, syncToStore = false) },
      )
    }

  /**
   * Executes a pre-built or strict-JSON-parsed list of [ToolCallInvocation]s atomically.
   * Preserved synchronously for unit tests; coroutine callers should prefer [executePlanAtomicallyOffMain].
   */
  fun executePlanAtomically(
    runId: String = "agent_${UUID.randomUUID().toString().take(8)}",
    userPrompt: String,
    plan: AgentPlanResponse,
    initialState: AgentWorkingState,
    startNs: Long = System.nanoTime(),
    validatedDigest: ValidatedEditPlanDigest? = null,
    onStepProgress: (AgentStepProgressUpdate) -> Unit = {},
  ): AgentOrchestrationOutcome {
    var workingState = initialState
    val completedSteps = mutableListOf<AgentExecutionStep>()
    val adjustments = mutableListOf<AppliedAiAdjustment>()
    val stepDeltas = mutableListOf<AgentStepTimelineDelta>()
    val nowIso = Instant.now().toString()
    val totalSteps = plan.toolCalls.size.coerceAtLeast(1)

    for ((index, call) in plan.toolCalls.withIndex()) {
      onStepProgress(
        AgentStepProgressUpdate(
          stepIndex = index + 1,
          totalSteps = totalSteps,
          toolName = call.toolName,
          status = null,
          statusLabel = "Paso ${index + 1}/$totalSteps · Ejecutando ${call.toolName.displayName}…",
          completedStepsSnapshot = completedSteps.toList(),
        ),
      )
      val stepStartNs = System.nanoTime()
      val beforeStepTimeline = workingState.timeline
      val beforeStepCanvas = workingState.canvasSpec
      val beforeStepExportConfig = workingState.customExportConfig
      val res = toolRegistry.execute(call, workingState, syncToStore = false)
      val stepMs = ((System.nanoTime() - stepStartNs) / 1_000_000L).coerceAtLeast(1L)

      val outcome = res.getOrNull()
      if (outcome == null) {
        return handleStepFailure(
          runId = runId,
          userPrompt = userPrompt,
          plan = plan,
          initialState = initialState,
          startNs = startNs,
          completedSteps = completedSteps,
          call = call,
          index = index,
          totalSteps = totalSteps,
          stepMs = stepMs,
          err = res.exceptionOrNull(),
          onStepProgress = onStepProgress,
        )
      }

      workingState = outcome.updatedState
      val stepStatus = if (outcome.skipped) AgentStepStatus.SKIPPED else AgentStepStatus.EXECUTED
      val stepEntry =
        AgentExecutionStep(
          callId = call.callId,
          toolName = call.toolName,
          parametersSummary = outcome.parametersSummary,
          status = stepStatus,
          summary = outcome.summary,
          durationMs = stepMs,
          affectedClipIds = outcome.affectedClipIds,
        )
      completedSteps += stepEntry
      onStepProgress(
        AgentStepProgressUpdate(
          stepIndex = index + 1,
          totalSteps = totalSteps,
          toolName = call.toolName,
          status = stepStatus,
          statusLabel = "Paso ${index + 1}/$totalSteps · ${call.toolName.displayName}: ${outcome.summary}",
          completedStepsSnapshot = completedSteps.toList(),
          updatedWorkingState = workingState,
        ),
      )

      if (!outcome.skipped) {
        val adjId = "agent_adj_${UUID.randomUUID().toString().take(6)}"
        adjustments +=
          AppliedAiAdjustment(
            adjustmentId = adjId,
            suggestionId = call.callId,
            category = outcome.category,
            title = call.toolName.displayName,
            rationale = outcome.summary,
            targetClipId = outcome.affectedClipIds.firstOrNull(),
            parametersSummary = outcome.parametersSummary,
            appliedAtIso = nowIso,
            modeLabel = "Orquestador Agéntico · ${plan.backendUsed.name}",
            appliedByAi = true,
            aiActionId = call.callId,
            summaryLabel = outcome.summary,
          )
        stepDeltas +=
          AgentStepTimelineDelta(
            adjustmentId = adjId,
            callId = call.callId,
            toolName = call.toolName,
            beforeTimeline = beforeStepTimeline,
            afterTimeline = outcome.updatedState.timeline,
            affectedClipIds = outcome.affectedClipIds,
            beforeCanvasSpec = beforeStepCanvas,
            beforeExportConfig = beforeStepExportConfig,
          )
      }
    }

    return commitAndBuildSuccessOutcome(
      runId = runId,
      userPrompt = userPrompt,
      plan = plan,
      initialState = initialState,
      workingState = workingState,
      startNs = startNs,
      validatedDigest = validatedDigest,
      completedSteps = completedSteps,
      adjustments = adjustments,
      stepDeltas = stepDeltas,
    )
  }

  private suspend inline fun executePlanInternal(
    runId: String,
    userPrompt: String,
    plan: AgentPlanResponse,
    initialState: AgentWorkingState,
    startNs: Long,
    validatedDigest: ValidatedEditPlanDigest?,
    crossinline onStepProgress: (AgentStepProgressUpdate) -> Unit,
    crossinline stepExecutor: suspend (ToolCallInvocation, AgentWorkingState) -> Result<ToolExecutionResult>,
  ): AgentOrchestrationOutcome {
    var workingState = initialState
    val completedSteps = mutableListOf<AgentExecutionStep>()
    val adjustments = mutableListOf<AppliedAiAdjustment>()
    val stepDeltas = mutableListOf<AgentStepTimelineDelta>()
    val nowIso = Instant.now().toString()
    val totalSteps = plan.toolCalls.size.coerceAtLeast(1)

    for ((index, call) in plan.toolCalls.withIndex()) {
      onStepProgress(
        AgentStepProgressUpdate(
          stepIndex = index + 1,
          totalSteps = totalSteps,
          toolName = call.toolName,
          status = null,
          statusLabel = "Paso ${index + 1}/$totalSteps · Ejecutando ${call.toolName.displayName}…",
          completedStepsSnapshot = completedSteps.toList(),
        ),
      )
      val stepStartNs = System.nanoTime()
      val beforeStepTimeline = workingState.timeline
      val beforeStepCanvas = workingState.canvasSpec
      val beforeStepExportConfig = workingState.customExportConfig
      val res = stepExecutor(call, workingState)
      val stepMs = ((System.nanoTime() - stepStartNs) / 1_000_000L).coerceAtLeast(1L)

      val outcome = res.getOrNull()
      if (outcome == null) {
        return handleStepFailure(
          runId = runId,
          userPrompt = userPrompt,
          plan = plan,
          initialState = initialState,
          startNs = startNs,
          completedSteps = completedSteps,
          call = call,
          index = index,
          totalSteps = totalSteps,
          stepMs = stepMs,
          err = res.exceptionOrNull(),
          onStepProgress = onStepProgress,
        )
      }

      workingState = outcome.updatedState
      val stepStatus = if (outcome.skipped) AgentStepStatus.SKIPPED else AgentStepStatus.EXECUTED
      val stepEntry =
        AgentExecutionStep(
          callId = call.callId,
          toolName = call.toolName,
          parametersSummary = outcome.parametersSummary,
          status = stepStatus,
          summary = outcome.summary,
          durationMs = stepMs,
          affectedClipIds = outcome.affectedClipIds,
        )
      completedSteps += stepEntry
      onStepProgress(
        AgentStepProgressUpdate(
          stepIndex = index + 1,
          totalSteps = totalSteps,
          toolName = call.toolName,
          status = stepStatus,
          statusLabel = "Paso ${index + 1}/$totalSteps · ${call.toolName.displayName}: ${outcome.summary}",
          completedStepsSnapshot = completedSteps.toList(),
          updatedWorkingState = workingState,
        ),
      )

      if (!outcome.skipped) {
        val adjId = "agent_adj_${UUID.randomUUID().toString().take(6)}"
        adjustments +=
          AppliedAiAdjustment(
            adjustmentId = adjId,
            suggestionId = call.callId,
            category = outcome.category,
            title = call.toolName.displayName,
            rationale = outcome.summary,
            targetClipId = outcome.affectedClipIds.firstOrNull(),
            parametersSummary = outcome.parametersSummary,
            appliedAtIso = nowIso,
            modeLabel = "Orquestador Agéntico · ${plan.backendUsed.name}",
            appliedByAi = true,
            aiActionId = call.callId,
            summaryLabel = outcome.summary,
          )
        stepDeltas +=
          AgentStepTimelineDelta(
            adjustmentId = adjId,
            callId = call.callId,
            toolName = call.toolName,
            beforeTimeline = beforeStepTimeline,
            afterTimeline = outcome.updatedState.timeline,
            affectedClipIds = outcome.affectedClipIds,
            beforeCanvasSpec = beforeStepCanvas,
            beforeExportConfig = beforeStepExportConfig,
          )
      }
    }

    return commitAndBuildSuccessOutcome(
      runId = runId,
      userPrompt = userPrompt,
      plan = plan,
      initialState = initialState,
      workingState = workingState,
      startNs = startNs,
      validatedDigest = validatedDigest,
      completedSteps = completedSteps,
      adjustments = adjustments,
      stepDeltas = stepDeltas,
    )
  }

  private inline fun handleStepFailure(
    runId: String,
    userPrompt: String,
    plan: AgentPlanResponse,
    initialState: AgentWorkingState,
    startNs: Long,
    completedSteps: List<AgentExecutionStep>,
    call: ToolCallInvocation,
    index: Int,
    totalSteps: Int,
    stepMs: Long,
    err: Throwable?,
    onStepProgress: (AgentStepProgressUpdate) -> Unit,
  ): AgentOrchestrationOutcome {
    val rolledBackSteps =
      completedSteps.map { it.copy(status = AgentStepStatus.ROLLED_BACK) } +
        AgentExecutionStep(
          callId = call.callId,
          toolName = call.toolName,
          parametersSummary = call.arguments.entries.joinToString(", ") { "${it.key}=${it.value}" },
          status = AgentStepStatus.FAILED,
          summary = err?.message ?: "Fallo al ejecutar ${call.toolName.toolId}",
          durationMs = stepMs,
        )
    onStepProgress(
      AgentStepProgressUpdate(
        stepIndex = index + 1,
        totalSteps = totalSteps,
        toolName = call.toolName,
        status = AgentStepStatus.FAILED,
        statusLabel = "Paso ${index + 1}/$totalSteps falló · Rollback atómico ejecutado",
        completedStepsSnapshot = rolledBackSteps,
        updatedWorkingState = initialState,
      ),
    )
    val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    val failedOutcome =
      AgentOrchestrationOutcome(
        finalState = initialState,
        report =
          AgentExecutionReport(
            runId = runId,
            userPrompt = userPrompt,
            planReasoning = plan.reasoningSummary,
            backendUsed = plan.backendUsed,
            usedFallback = plan.usedFallback,
            providerNote = plan.providerNote,
            steps = rolledBackSteps,
            seoMetadata = null,
            exportTriggered = false,
            succeeded = false,
            rolledBackOnError = true,
            errorMessage = "Rollback atómico activado en ${call.toolName.toolId}: ${err?.message ?: "error"}",
            totalDurationMs = totalMs,
          ),
        generatedAdjustments = emptyList(),
      )
    lastOutcome = failedOutcome
    return failedOutcome
  }

  private fun commitAndBuildSuccessOutcome(
    runId: String,
    userPrompt: String,
    plan: AgentPlanResponse,
    initialState: AgentWorkingState,
    workingState: AgentWorkingState,
    startNs: Long,
    validatedDigest: ValidatedEditPlanDigest?,
    completedSteps: List<AgentExecutionStep>,
    adjustments: List<AppliedAiAdjustment>,
    stepDeltas: List<AgentStepTimelineDelta>,
  ): AgentOrchestrationOutcome {
    val didMutate = adjustments.isNotEmpty() || workingState.timeline != initialState.timeline
    if (didMutate) {
      stateStore.applyWorkingState(
        working = workingState,
        addedAdjustments = adjustments,
        replaceAdjustments = false,
        bumpRevision = true,
        recordUndoStep = true,
        rootDir = workingState.projectRootDir,
        validatedPlanDigest = validatedDigest,
        updatedExecutedStepMarks = workingState.executedStepMarks,
      )
    }

    val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    val outcome =
      AgentOrchestrationOutcome(
        finalState = workingState,
        report =
          AgentExecutionReport(
            runId = runId,
            userPrompt = userPrompt,
            planReasoning = plan.reasoningSummary,
            backendUsed = plan.backendUsed,
            usedFallback = plan.usedFallback,
            providerNote = plan.providerNote,
            steps = completedSteps,
            seoMetadata = workingState.seoMetadata,
            exportTriggered = workingState.pendingExportDispatch?.triggerImmediately == true,
            succeeded = true,
            rolledBackOnError = false,
            totalDurationMs = totalMs,
          ),
        generatedAdjustments = adjustments,
        stepDeltas = stepDeltas,
      )
    lastOutcome = outcome
    return outcome
  }
}
