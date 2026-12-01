package com.example.core.timeline

import com.example.core.ai.agent.AiExecutedStepMark
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.ai.api.LocalEditAnalysisReport
import com.example.core.export.SeoExportMetadata
import com.example.core.media.model.RenderSettings
import com.example.core.model.AiPilotMemoryEntry
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.CanvasSpec
import com.example.core.model.ExportConfig
import com.example.core.media.model.ExportPreset
import com.example.core.model.SilenceSegment
import com.example.core.model.TimelineSequence
import com.example.core.model.TimelineSnapshot
import com.example.core.model.TimelineState

/**
 * Immutable project snapshot captured on every manual edit or AI Assistant fix
 * so Undo and Redo restore timeline, selection, sequences, export preset/SEO, and AI state atomically.
 */
data class EditorHistorySnapshot(
  val timeline: TimelineState,
  val selectedClipId: String?,
  val appliedAiAdjustments: List<AppliedAiAdjustment>,
  val editAnalysisReport: LocalEditAnalysisReport?,
  val snapshots: List<TimelineSnapshot>,
  val sequences: List<TimelineSequence>,
  val activeSequenceId: String,
  val aiPilotSession: AiPilotSessionReport? = null,
  val aiPilotMemory: List<AiPilotMemoryEntry> = emptyList(),
  val selectedExportPreset: ExportPreset? = null,
  val customExportConfig: ExportConfig? = null,
  val lastSeoMetadata: SeoExportMetadata? = null,
  val detectedSilences: List<SilenceSegment> = emptyList(),
  val renderSettings: RenderSettings? = null,
  val canRollbackLastAgentRun: Boolean = false,
  val canvasSpec: CanvasSpec? = null,
  val stateRevision: Long = 0L,
  val selectedMarkerId: String? = null,
  val executedStepMarks: List<AiExecutedStepMark> = emptyList(),
)

/**
 * Bounded Undo / Redo history manager holding immutable [EditorHistorySnapshot] stacks
 * (default 20 steps) for both manual timeline edits and AiAssistant fixes.
 */
class EditorHistoryManager(
  val maxSteps: Int = DEFAULT_MAX_STEPS,
) {
  init {
    require(maxSteps >= 1) { "maxSteps must be >= 1" }
  }

  private val undoStack = ArrayDeque<EditorHistorySnapshot>()
  private val redoStack = ArrayDeque<EditorHistorySnapshot>()

  val canUndo: Boolean
    get() = undoStack.isNotEmpty()

  val canRedo: Boolean
    get() = redoStack.isNotEmpty()

  val undoCount: Int
    get() = undoStack.size

  val redoCount: Int
    get() = redoStack.size

  fun record(beforeState: EditorHistorySnapshot) {
    if (undoStack.size >= maxSteps) {
      undoStack.removeFirst()
    }
    undoStack.addLast(beforeState)
    redoStack.clear()
  }

  fun undo(currentState: EditorHistorySnapshot): EditorHistorySnapshot? {
    val previous = undoStack.removeLastOrNull() ?: return null
    if (redoStack.size >= maxSteps) {
      redoStack.removeFirst()
    }
    redoStack.addLast(currentState)
    return previous
  }

  fun redo(currentState: EditorHistorySnapshot): EditorHistorySnapshot? {
    val next = redoStack.removeLastOrNull() ?: return null
    if (undoStack.size >= maxSteps) {
      undoStack.removeFirst()
    }
    undoStack.addLast(currentState)
    return next
  }

  fun clear() {
    undoStack.clear()
    redoStack.clear()
  }

  companion object {
    const val DEFAULT_MAX_STEPS = 20
  }
}
