package com.example.ui.ai

import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotDecisionRecord
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.ai.api.EditFixStatus
import com.example.core.ai.api.LocalAiOperationsContext
import com.example.core.ai.api.LocalAiOperationsSummary
import com.example.core.ai.api.LocalEditSuggestion
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.model.AiPilotMemoryEntry
import com.example.ui.editor.TimelineSkeletonUiState

enum class LocalAiViewStatus {
  DISABLED,
  LIMITED,
  PROCESSING,
  READY,
}

/**
 * Presentation model that distills the Local AI tab down to essential status,
 * active mode, actionable changes (what & why), approval/deny controls, and undo/rollback.
 */
data class LocalAiEssentialUiState(
  val status: LocalAiViewStatus,
  val statusLabel: String,
  val activeModeSummary: String,
  val appliedChangesCount: Int,
  val canUndo: Boolean,
  val canRedo: Boolean,
  val canRollbackSession: Boolean,
  val visiblePilotDecisions: List<AiPilotDecisionRecord>,
  val pendingPilotCount: Int,
  val appliedPilotCount: Int,
  val deniedPilotCount: Int,
  val essentialSteps: List<String>,
  val visibleSuggestions: List<LocalEditSuggestion>,
  val pendingSuggestionsCount: Int,
  val appliedSuggestionsCount: Int,
  val dismissedSuggestionsCount: Int,
  val visibleMemoryEntries: List<AiPilotMemoryEntry>,
  val operationsSummary: LocalAiOperationsSummary = LocalAiOperationsSummary(),
)

object LocalAiUiPresenter {

  private const val MAX_ESSENTIAL_STEPS = 3
  private const val MAX_MEMORY_ENTRIES = 4

  fun buildState(uiState: TimelineSkeletonUiState): LocalAiEssentialUiState {
    val settings = uiState.localAiSettings
    val resource = uiState.resourceSnapshot
    val isBusy =
      uiState.isOrchestrating ||
        uiState.isDictatingSubtitle

    val status =
      when {
        !settings.enabled -> LocalAiViewStatus.DISABLED
        isBusy -> LocalAiViewStatus.PROCESSING
        !resource.canRunInference -> LocalAiViewStatus.LIMITED
        else -> LocalAiViewStatus.READY
      }

    val statusLabel =
      when (status) {
        LocalAiViewStatus.DISABLED -> "Desactivada"
        LocalAiViewStatus.PROCESSING -> "Procesando"
        LocalAiViewStatus.LIMITED -> "Limitada"
        LocalAiViewStatus.READY -> "Lista"
      }

    val session = uiState.aiPilotSession
    val baseMode = "${uiState.aiPilotFocusMode.label} · ${uiState.aiPilotAutonomyLevel.label}"
    val activeModeSummary =
      if (session?.rolledBack == true) {
        "$baseMode · Revertida"
      } else {
        baseMode
      }

    val allDecisions = session?.decisions.orEmpty()
    val visibleDecisions = allDecisions.filter { it.verdict != AiPilotDecisionVerdict.DENIED }
    val pendingPilotCount =
      visibleDecisions.count {
        it.verdict == AiPilotDecisionVerdict.PROPOSED && it.actionType != AiPilotActionType.CHALLENGE_NOTICE
      }
    val appliedPilotCount =
      visibleDecisions.count {
        it.verdict == AiPilotDecisionVerdict.EXECUTED || it.verdict == AiPilotDecisionVerdict.ALLOWED
      }
    val deniedPilotCount = allDecisions.count { it.verdict == AiPilotDecisionVerdict.DENIED }

    val canRollbackSession =
      session != null &&
        !session.rolledBack &&
        !uiState.isOrchestrating &&
        allDecisions.any {
          it.verdict == AiPilotDecisionVerdict.EXECUTED || it.verdict == AiPilotDecisionVerdict.ALLOWED
        }

    val allSuggestions = uiState.editAnalysisReport?.suggestions.orEmpty()
    val visibleSuggestions = allSuggestions.filter { it.status != EditFixStatus.DISMISSED }
    val pendingSuggestionsCount = visibleSuggestions.count { it.status == EditFixStatus.PENDING }
    val appliedSuggestionsCount = visibleSuggestions.count { it.status == EditFixStatus.APPLIED }
    val dismissedSuggestionsCount = allSuggestions.count { it.status == EditFixStatus.DISMISSED }

    val visibleMemoryEntries =
      uiState.aiPilotMemory
        .distinctBy { it.topic }
        .take(MAX_MEMORY_ENTRIES)

    val liveOperationsSummary =
      LocalEditAssistant.buildOperationsSummary(
        timeline = uiState.timeline,
        targetClip = uiState.selectedClip,
        operationsContext =
          LocalAiOperationsContext(
            appliedAiAdjustments = uiState.appliedAiAdjustments,
            aiPilotSession = session,
            aiPilotMemory = uiState.aiPilotMemory,
            undoStepsCount = uiState.undoStepsCount,
            redoStepsCount = uiState.redoStepsCount,
          ),
        projectMetrics = uiState.editAnalysisReport?.projectMetrics,
        suggestions = allSuggestions,
      )

    return LocalAiEssentialUiState(
      status = status,
      statusLabel = statusLabel,
      activeModeSummary = activeModeSummary,
      appliedChangesCount = uiState.appliedAiAdjustments.size,
      canUndo = uiState.canUndo && !uiState.isOrchestrating,
      canRedo = uiState.canRedo && !uiState.isOrchestrating,
      canRollbackSession = canRollbackSession,
      visiblePilotDecisions = visibleDecisions,
      pendingPilotCount = pendingPilotCount,
      appliedPilotCount = appliedPilotCount,
      deniedPilotCount = deniedPilotCount,
      essentialSteps =
        extractEssentialSteps(
          session = session,
          appliedCount = appliedPilotCount,
          pendingCount = pendingPilotCount,
          deniedCount = deniedPilotCount,
        ),
      visibleSuggestions = visibleSuggestions,
      pendingSuggestionsCount = pendingSuggestionsCount,
      appliedSuggestionsCount = appliedSuggestionsCount,
      dismissedSuggestionsCount = dismissedSuggestionsCount,
      visibleMemoryEntries = visibleMemoryEntries,
      operationsSummary = liveOperationsSummary,
    )
  }

  private fun extractEssentialSteps(
    session: AiPilotSessionReport?,
    appliedCount: Int,
    pendingCount: Int,
    deniedCount: Int,
  ): List<String> {
    if (session == null) return emptyList()
    if (session.isRunning) {
      return listOf("Analizando clip y pistas activas…")
    }

    val filtered =
      session.stepsLog
        .asSequence()
        .map { it.trim() }
        .filter { line ->
          line.isNotEmpty() &&
            !line.startsWith("1/4 ") &&
            !line.startsWith("2/4 ") &&
            !line.startsWith("3/4 ") &&
            !line.startsWith("✓ Ejecutado:") &&
            !line.startsWith("✓ Permitido por usuario:") &&
            !line.startsWith("★ Confirmado:") &&
            !line.startsWith("✕ Denegado y aprendido:")
        }
        .map { line ->
          if (line.startsWith("4/4 ")) line.removePrefix("4/4 ").trim() else line
        }
        .distinct()
        .toList()
        .takeLast(MAX_ESSENTIAL_STEPS)

    if (filtered.isNotEmpty()) return filtered

    return listOf(
      buildString {
        append("$appliedCount aplicadas")
        if (pendingCount > 0) append(" · $pendingCount por aprobar")
        if (deniedCount > 0) append(" · $deniedCount denegadas")
      },
    )
  }
}
