package com.example.core.ai.api

import com.example.core.model.AiPilotMemoryEntry
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.ClipKeyframe
import com.example.core.model.MediaAsset
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import java.io.File

/**
 * Hardware memory and thermal budget profile used to bound local AI analysis workloads.
 */
enum class DeviceMemoryTier(val label: String) {
  CONSERVATIVE("Conservador (RAM limitada)"),
  BALANCED("Balanceado (Gama media)"),
  PERFORMANCE("Alto rendimiento"),
}

data class DeviceProfile(
  val tier: DeviceMemoryTier = DeviceMemoryTier.BALANCED,
  val totalRamMb: Long = 4_096L,
  val availableRamMb: Long = 1_536L,
  val isLowRamDevice: Boolean = false,
  val thermalTier: ThermalTier = ThermalTier.NORMAL,
  val maxSampledFrames: Int = 5,
  val maxAnalysisWidthPx: Int = 360,
  val maxSuggestedFixes: Int = 4,
  val allowFrameSampling: Boolean = true,
  val summaryLabel: String = "Balanceado · 5 frames @ 360px",
)

enum class EditFixCategory(val label: String) {
  COLOR_LIGHT("Luz y Color"),
  CUT_MARKERS("Marcas de corte"),
  KEYFRAME_MOTION("Keyframes de escala/pos"),
  AUDIO_FADE("Suavizado de audio"),
}

enum class EditFixStatus {
  PENDING,
  APPLIED,
  DISMISSED,
}

sealed interface EditFixPayload {
  data class ColorLightFix(
    val targetClipId: String,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val spanStartMs: Long,
    val spanEndMs: Long,
  ) : EditFixPayload

  data class CutMarkersFix(
    val positionsMs: List<Long>,
    val labels: List<String>,
  ) : EditFixPayload

  data class InitialKeyframesFix(
    val targetClipId: String,
    val keyframes: List<ClipKeyframe>,
  ) : EditFixPayload

  data class AudioFadeFix(
    val targetClipId: String,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val volume: Float,
  ) : EditFixPayload
}

data class LocalEditSuggestion(
  val suggestionId: String,
  val category: EditFixCategory,
  val title: String,
  val rationale: String,
  val metricsEvidence: String,
  val targetClipId: String?,
  val status: EditFixStatus = EditFixStatus.PENDING,
  val payload: EditFixPayload,
)

data class ClipLumaMetrics(
  val sampledFrames: Int,
  val averageLuma: Float,
  val contrastSpread: Float,
  val darkFrameRatio: Float,
  val highlightsClippedRatio: Float,
)

data class ProjectEditMetrics(
  val totalClips: Int,
  val videoClipCount: Int,
  val timelineDurationMs: Long,
  val markerCount: Int,
  val hasAdjustmentLayer: Boolean,
  val selectedClipLabel: String,
  val selectedClipDurationMs: Long,
  val selectedClipKeyframeCount: Int,
  val selectedClipHasFades: Boolean,
  val selectedClipHasAudio: Boolean,
  val trackCount: Int = 5,
  val addedTrackCount: Int = 0,
  val activeOverlayCount: Int = 0,
  val pipClipCount: Int = 0,
  val subtitleCount: Int = 0,
  val speedRampCount: Int = 0,
  val hasAudioDucking: Boolean = false,
  val activeEffectsSummary: String = "Sin FX activos",
)

enum class LocalAiOperationsStatus {
  EMPTY,
  ACTIVE,
  REVERTED,
}

data class LocalAiOperationEntry(
  val label: String,
  val detail: String,
  val stateLabel: String,
)

data class LocalAiOperationsSummary(
  val status: LocalAiOperationsStatus = LocalAiOperationsStatus.EMPTY,
  val headline: String =
    "Aún no hay operaciones registradas; aplica ajustes o ejecuta el Piloto IA para auditar su impacto.",
  val totalOperationsCount: Int = 0,
  val appliedCount: Int = 0,
  val rejectedOrDeniedCount: Int = 0,
  val revertedCount: Int = 0,
  val undoDepth: Int = 0,
  val redoDepth: Int = 0,
  val activeEffectTags: List<String> = emptyList(),
  val entries: List<LocalAiOperationEntry> = emptyList(),
)

data class LocalAiOperationsContext(
  val appliedAiAdjustments: List<AppliedAiAdjustment> = emptyList(),
  val aiPilotSession: AiPilotSessionReport? = null,
  val aiPilotMemory: List<AiPilotMemoryEntry> = emptyList(),
  val undoStepsCount: Int = 0,
  val redoStepsCount: Int = 0,
)

data class LocalEditAnalysisReport(
  val deviceProfile: DeviceProfile,
  val clipMetrics: ClipLumaMetrics?,
  val projectMetrics: ProjectEditMetrics,
  val suggestions: List<LocalEditSuggestion>,
  val memoryGuardNote: String,
  val operationsSummary: LocalAiOperationsSummary = LocalAiOperationsSummary(),
)

interface LocalEditAssistEngine {
  suspend fun analyzeForEdits(
    timeline: TimelineState,
    selectedClip: TimelineClip?,
    asset: MediaAsset?,
    projectRootDir: File,
    settings: LocalAiSettings,
    operationsContext: LocalAiOperationsContext = LocalAiOperationsContext(),
  ): Result<LocalEditAnalysisReport>
}

enum class AiPilotFocusMode(val label: String) {
  FREE("Libre (Criterio propio)"),
  SHORT_30S("Short ≤ 30 s"),
  LONG_VIDEO("Video largo"),
}

enum class AiPilotAutonomyLevel(val label: String) {
  AUTONOMOUS("Piloto libre"),
  SUPERVISED("Supervisado"),
}

enum class AiInstructionStance(val label: String) {
  AUTONOMOUS_INITIATIVE("Decisión propia"),
  ACCEPTED_WITH_CRITERION("Aceptado con criterio"),
  MATIZED("Matizado por datos"),
  REJECTED_BY_PILOT("Cuestionado"),
}

enum class AiPilotDecisionVerdict(val label: String) {
  EXECUTED("Ejecutado"),
  PROPOSED("Por aprobar"),
  ALLOWED("Permitido"),
  DENIED("Denegado"),
  NOTED("Criterio"),
}

enum class AiPilotActionType(val label: String, val memoryTopic: String) {
  COLOR_GRADE("Luz, Color y LUT", "COLOR_GRADE"),
  CUT_MARKERS("Marcas de ritmo/corte", "CUT_MARKERS"),
  KEYFRAME_MOTION("Movimiento / Zoom", "KEYFRAME_MOTION"),
  AUDIO_MIX_AND_FADES("Audio, Fades y Ducking", "AUDIO_MIX"),
  RHYTHM_SPEED_SHORT("Ritmo y Velocidad", "SPEED_PACE"),
  HOOK_SUBTITLE("Subtítulo de gancho", "HOOK_SUBTITLE"),
  CHALLENGE_NOTICE("Objeción de criterio", "PILOT_CRITIQUE"),
}

sealed interface AiPilotActionPayload {
  data class ColorGradeAction(
    val targetClipId: String,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val vibrance: Float,
    val temperature: Float,
    val lutPresetId: String?,
    val lutStrength: Float,
    val spanStartMs: Long,
    val spanEndMs: Long,
  ) : AiPilotActionPayload

  data class CutMarkersAction(
    val positionsMs: List<Long>,
    val labels: List<String>,
  ) : AiPilotActionPayload

  data class KeyframeMotionAction(
    val targetClipId: String,
    val keyframes: List<ClipKeyframe>,
  ) : AiPilotActionPayload

  data class AudioMixAction(
    val targetClipId: String,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val volume: Float,
    val enableDucking: Boolean,
  ) : AiPilotActionPayload

  data class RhythmSpeedAction(
    val targetClipId: String,
    val targetSpeed: Float,
    val preservePitch: Boolean,
  ) : AiPilotActionPayload

  data class HookSubtitleAction(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val styleId: String,
  ) : AiPilotActionPayload

  data class CritiqueOnlyAction(
    val rejectedDirective: String,
    val alternativeTaken: String,
  ) : AiPilotActionPayload
}

data class AiPilotDecisionRecord(
  val decisionId: String,
  val actionType: AiPilotActionType,
  val title: String,
  val reasonWhy: String,
  val evidence: String,
  val stance: AiInstructionStance,
  val verdict: AiPilotDecisionVerdict,
  val targetClipId: String?,
  val parametersSummary: String,
  val payload: AiPilotActionPayload,
  val executedAtIso: String,
)

data class AiPilotSessionReport(
  val sessionId: String,
  val focusMode: AiPilotFocusMode,
  val resolvedStrategy: String,
  val autonomyLevel: AiPilotAutonomyLevel,
  val userInstruction: String,
  val pilotCritiqueHeadline: String,
  val instructionStance: AiInstructionStance,
  val materialDigest: String,
  val stepsLog: List<String>,
  val decisions: List<AiPilotDecisionRecord>,
  val isRunning: Boolean = false,
  val rolledBack: Boolean = false,
  val completedAtIso: String? = null,
)

