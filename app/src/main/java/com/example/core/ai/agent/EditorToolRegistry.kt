package com.example.core.ai.agent

import com.example.core.export.ExportRange
import com.example.core.export.SeoExportMetadata
import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.media.model.ExportBitrateCalculator
import com.example.core.media.model.ExportPreset
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.media.probe.HardwareProfileReport
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.AudioClipConfig
import com.example.core.model.AudioDuckingConfig
import com.example.core.model.BuiltInEffectCatalog
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.BuiltInSubtitleStyles
import com.example.core.model.CanvasSpec
import com.example.core.model.CinemaLookLibrary
import com.example.core.model.ClipKind
import com.example.core.model.ClipTransition
import com.example.core.model.ColorGradeBounds
import com.example.core.model.ExportConfig
import com.example.core.model.GraphicOverlayLibrary
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.KeyframeValidator
import com.example.core.model.LutPreset
import com.example.core.model.MarkerColor
import com.example.core.model.MediaAsset
import com.example.core.model.MediaType
import com.example.core.model.MotionPresetLibrary
import com.example.core.model.OverlayContentKind
import com.example.core.model.SilenceSegment
import com.example.core.model.SubtitleAlignment
import com.example.core.model.SubtitleAnimation
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.SubtitleStylePreset
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.TransitionType
import com.example.core.model.VideoClipConfig
import com.example.core.timeline.TimelineEngine
import com.example.core.timeline.TimelineOperationResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

data class AgentExportDispatchRequest(
  val title: String,
  val range: ExportRange,
  val preset: ExportPreset,
  val exportConfig: ExportConfig,
  val seoMetadata: SeoExportMetadata?,
  val triggerImmediately: Boolean,
)

data class AgentWorkingState(
  val projectName: String,
  val timeline: TimelineState,
  val assets: List<MediaAsset>,
  val selectedClipId: String?,
  val selectedExportPreset: ExportPreset,
  val customExportConfig: ExportConfig,
  val savedSubtitleStyles: List<SubtitleStylePreset> = BuiltInSubtitleStyles.ALL,
  val savedLutPresets: List<LutPreset> = emptyList(),
  val detectedSilences: List<SilenceSegment> = emptyList(),
  val hardwareProfile: HardwareProfileReport = HardwareProfileReport(),
  val projectRootDir: File = File("."),
  val transcriptHint: String? = null,
  val seoMetadata: SeoExportMetadata? = null,
  val pendingExportDispatch: AgentExportDispatchRequest? = null,
  val analysisSnapshot: TimelineInspectionReport? = null,
  val canvasSpec: CanvasSpec = CanvasSpec(),
  val executedStepMarks: List<AiExecutedStepMark> = emptyList(),
  val currentStateRevision: Long = 0L,
)

data class TimelineInspectionReport(
  val totalDurationMs: Long,
  val videoClipCount: Int,
  val audioClipCount: Int,
  val subtitleClipCount: Int,
  val adjustmentClipCount: Int,
  val detectedSilenceCount: Int,
  val activeLutIds: List<String>,
  val activeShaderCount: Int,
  val maxSourceWidthPx: Int,
  val maxSourceHeightPx: Int,
  val dominantLanguage: String,
  val hasAudioTrack: Boolean = true,
  val silentVideoClipCount: Int = 0,
  val overlayClipCount: Int = 0,
  val markerCount: Int = 0,
)

data class ToolExecutionResult(
  val updatedState: AgentWorkingState,
  val summary: String,
  val category: String,
  val parametersSummary: String,
  val affectedClipIds: List<String> = emptyList(),
  val skipped: Boolean = false,
)

sealed interface AgentToolEvent {
  val toolName: AgentToolName
  val callId: String

  data class Started(
    override val toolName: AgentToolName,
    override val callId: String,
  ) : AgentToolEvent

  data class Completed(
    override val toolName: AgentToolName,
    override val callId: String,
    val summary: String,
    val affectedClipIds: List<String>,
  ) : AgentToolEvent

  data class Skipped(
    override val toolName: AgentToolName,
    override val callId: String,
    val reason: String,
  ) : AgentToolEvent

  data class Failed(
    override val toolName: AgentToolName,
    override val callId: String,
    val errorMessage: String,
  ) : AgentToolEvent
}

/**
 * Consolidated, deterministic tool registry exposing the 4 bounded domain tools of FrameLine Studio:
 *  1. [AgentToolName.RHYTHM_AND_CUTS]
 *  2. [AgentToolName.FRAMING_AND_MOTION]
 *  3. [AgentToolName.VISUAL_FX_AND_COLOR]
 *  4. [AgentToolName.SUBTITLES_AND_AUDIO]
 *
 * Supports off-main execution ([executeOffMain]), [Dispatchers.IO] silence detection,
 * state-revision idempotency via [AiExecutedStepMark], and offline visual FX libraries.
 */
class EditorToolRegistry(
  private val engine: TimelineEngine = TimelineEngine(),
  private val silenceDetector: SilenceDetectorEngine = SilenceDetectorEngine(),
  val stateStore: TimelineEditorStateStore? = null,
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

  val editorState: StateFlow<TimelineEditorState>?
    get() = stateStore?.state

  private val _toolEvents = MutableSharedFlow<AgentToolEvent>(extraBufferCapacity = 64)
  val toolEvents: SharedFlow<AgentToolEvent> = _toolEvents.asSharedFlow()

  /**
   * Executes an AI tool strictly off the main thread ([workDispatcher] + [ioDispatcher] for audio scanning).
   */
  suspend fun executeOffMain(
    invocation: ToolCallInvocation,
    state: AgentWorkingState,
    syncToStore: Boolean = true,
  ): Result<ToolExecutionResult> =
    withContext(workDispatcher) {
      val preparedState =
        if (invocation.toolName == AgentToolName.RHYTHM_AND_CUTS &&
          invocation.arguments.boolArg("removeSilences", default = true) &&
          state.detectedSilences.isEmpty()
        ) {
          val scanned =
            withContext(ioDispatcher) {
              scanSilenceSegmentsSuspend(state.timeline, state.assets, state.projectRootDir)
            }
          if (scanned.isEmpty()) state else state.copy(detectedSilences = scanned)
        } else {
          state
        }
      executeInternal(invocation, preparedState, syncToStore)
    }

  fun execute(
    invocation: ToolCallInvocation,
    state: AgentWorkingState,
    syncToStore: Boolean = true,
  ): Result<ToolExecutionResult> = executeInternal(invocation, state, syncToStore)

  private fun executeInternal(
    invocation: ToolCallInvocation,
    state: AgentWorkingState,
    syncToStore: Boolean,
  ): Result<ToolExecutionResult> {
    _toolEvents.tryEmit(AgentToolEvent.Started(invocation.toolName, invocation.callId))
    val expectedTargets = resolveExpectedTargetClipIds(invocation.toolName, state.timeline, state.selectedClipId)
    val stepSignature = TimelineEditorStateStore.buildStepSignature(invocation.toolName, invocation.arguments, expectedTargets)

    // State-revision idempotency: skip if already executed on intact target clips and not invalidated
    val existingMark =
      state.executedStepMarks.firstOrNull { mark ->
        mark.stepSignature == stepSignature &&
          mark.affectedClipIds.all { id -> state.timeline.clips.any { it.clipId == id } }
      }
    if (existingMark != null) {
      val skippedOutcome =
        ToolExecutionResult(
          updatedState = state,
          summary = "Omitido por idempotencia (rev=${existingMark.revision}): ${existingMark.summary}",
          category = existingMark.category.ifBlank { invocation.toolName.name },
          parametersSummary = existingMark.parametersSummary,
          affectedClipIds = existingMark.affectedClipIds.toList(),
          skipped = true,
        )
      _toolEvents.tryEmit(AgentToolEvent.Skipped(invocation.toolName, invocation.callId, skippedOutcome.summary))
      return Result.success(skippedOutcome)
    }

    val result =
      runCatching {
        val rawOutcome =
          when (invocation.toolName) {
            AgentToolName.RHYTHM_AND_CUTS -> executeRhythmAndCuts(invocation.arguments, state)
            AgentToolName.FRAMING_AND_MOTION -> executeFramingAndMotion(invocation.arguments, state)
            AgentToolName.VISUAL_FX_AND_COLOR -> executeVisualFxAndColor(invocation.arguments, state)
            AgentToolName.SUBTITLES_AND_AUDIO -> executeSubtitlesAndAudio(invocation.arguments, state)
          }
        val stamped = stampTraceability(rawOutcome, state.timeline, invocation)
        if (!stamped.skipped) {
          val snapshot = buildTimelineInspectionReport(stamped.updatedState.timeline, stamped.updatedState)
          val recordedAffected =
            (stamped.affectedClipIds + expectedTargets).filter { it.isNotBlank() }.toSet()
          val mark =
            AiExecutedStepMark(
              stepSignature = stepSignature,
              toolName = invocation.toolName,
              revision = state.currentStateRevision + 1L,
              affectedClipIds = recordedAffected,
              summary = stamped.summary,
              category = stamped.category,
              parametersSummary = stamped.parametersSummary,
            )
          val nextMarks =
            stamped.updatedState.executedStepMarks.filterNot { it.stepSignature == stepSignature } + mark
          stamped.copy(
            updatedState =
              stamped.updatedState.copy(
                analysisSnapshot = snapshot,
                executedStepMarks = nextMarks,
              ),
          )
        } else {
          stamped
        }
      }

    result.onSuccess { outcome ->
      if (outcome.skipped) {
        _toolEvents.tryEmit(AgentToolEvent.Skipped(invocation.toolName, invocation.callId, outcome.summary))
      } else {
        if (syncToStore && stateStore != null) {
          val adjList =
            listOf(
              com.example.core.model.AppliedAiAdjustment(
                adjustmentId = "tool_adj_${UUID.randomUUID().toString().take(6)}",
                suggestionId = invocation.callId,
                category = outcome.category,
                title = invocation.toolName.displayName,
                rationale = outcome.summary,
                targetClipId = outcome.affectedClipIds.firstOrNull(),
                parametersSummary = outcome.parametersSummary,
                appliedAtIso = Instant.now().toString(),
                modeLabel = "EditorToolRegistry · Directo",
                appliedByAi = true,
                aiActionId = invocation.callId,
                summaryLabel = outcome.summary,
              ),
            )
          stateStore.applyWorkingState(
            working = outcome.updatedState,
            addedAdjustments = adjList,
            bumpRevision = true,
            recordUndoStep = true,
            rootDir = outcome.updatedState.projectRootDir,
          )
        }
        _toolEvents.tryEmit(
          AgentToolEvent.Completed(
            toolName = invocation.toolName,
            callId = invocation.callId,
            summary = outcome.summary,
            affectedClipIds = outcome.affectedClipIds,
          ),
        )
      }
    }.onFailure { err ->
      _toolEvents.tryEmit(
        AgentToolEvent.Failed(
          toolName = invocation.toolName,
          callId = invocation.callId,
          errorMessage = err.message ?: "Error al ejecutar ${invocation.toolName.toolId}",
        ),
      )
    }
    return result
  }

  private fun resolveExpectedTargetClipIds(
    toolName: AgentToolName,
    timeline: TimelineState,
    selectedClipId: String?,
  ): Set<String> {
    val activeVideos = timeline.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }.map { it.clipId }
    val activeAudios = timeline.clips.filter { it.kind == ClipKind.AUDIO && it.isEnabled }.map { it.clipId }
    val primary = resolvePrimaryVideoClip(timeline, selectedClipId)?.clipId
    return when (toolName) {
      AgentToolName.RHYTHM_AND_CUTS ->
        listOfNotNull(primary).ifEmpty { activeVideos.take(1) }.toSet()
      AgentToolName.FRAMING_AND_MOTION,
      AgentToolName.VISUAL_FX_AND_COLOR ->
        activeVideos.toSet()
      AgentToolName.SUBTITLES_AND_AUDIO ->
        (activeVideos + activeAudios).toSet()
    }
  }

  private fun stampTraceability(
    outcome: ToolExecutionResult,
    beforeTimeline: TimelineState,
    invocation: ToolCallInvocation,
  ): ToolExecutionResult {
    if (outcome.skipped) return outcome
    val beforeClipsById = beforeTimeline.clips.associateBy { it.clipId }
    val beforeMarkerIds = beforeTimeline.markers.mapTo(mutableSetOf()) { it.markerId }
    val affectedSet = outcome.affectedClipIds.toSet()
    val stampedClips =
      outcome.updatedState.timeline.clips.map { clip ->
        val prev = beforeClipsById[clip.clipId]
        val changedOrNew = prev == null || prev != clip || clip.clipId in affectedSet
        if (changedOrNew) {
          clip.copy(
            appliedByAi = true,
            aiActionId = invocation.callId,
            summaryLabel = outcome.summary,
          )
        } else {
          clip
        }
      }
    val stampedMarkers =
      outcome.updatedState.timeline.markers.map { marker ->
        if (marker.markerId !in beforeMarkerIds) {
          marker.copy(
            appliedByAi = true,
            aiActionId = invocation.callId,
            summaryLabel = outcome.summary,
          )
        } else {
          marker
        }
      }
    val stampedTimeline =
      outcome.updatedState.timeline.copy(
        clips = stampedClips,
        markers = stampedMarkers,
      )
    return outcome.copy(
      updatedState = outcome.updatedState.copy(timeline = stampedTimeline),
    )
  }

  // 1. RHYTHM AND CUTS (silences, split clip, speed, hook reorder, rhythm markers)
  private fun executeRhythmAndCuts(
    args: Map<String, Any?>,
    state: AgentWorkingState,
  ): ToolExecutionResult {
    var tl = state.timeline
    val affected = linkedSetOf<String>()
    val removeSilences = args.boolArg("removeSilences", default = true)
    val splitClip = args.boolArg("splitClip", default = false)
    val reorderHookFirst = args.boolArg("reorderHookFirst", default = false)
    val requestedSpeed = args.floatArg("speedMultiplier")
    val maxDurationMs = args.longArg("maxClipDurationMs")

    val videoClips = tl.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }
    if (requestedSpeed != null && videoClips.isEmpty()) {
      error("No hay clips de vídeo activos para ajustar velocidad o ritmo")
    }

    var cutsApplied = 0
    if (removeSilences) {
      val silences =
        if (state.detectedSilences.isNotEmpty()) {
          state.detectedSilences
        } else {
          deriveDeterministicSilenceSegments(tl, state.assets, state.projectRootDir)
        }
      val videoTrackIds =
        tl.tracks.filter { it.type == TrackType.VIDEO && !it.isLocked }.mapTo(mutableSetOf()) { it.trackId }

      val cutPositions = mutableListOf<Long>()
      for (seg in silences.sortedByDescending { it.startMs }) {
        val segDur = seg.endMs - seg.startMs
        if (segDur < 220L) continue
        val targetClip =
          tl.clips.firstOrNull { clip ->
            clip.kind == ClipKind.VIDEO &&
              clip.trackId in videoTrackIds &&
              !clip.isLocked &&
              seg.startMs >= clip.timelineStartMs &&
              seg.endMs <= clip.timelineEndMs &&
              clip.durationMs - segDur >= 450L
          } ?: continue

        when {
          seg.endMs >= targetClip.timelineEndMs - 120L && seg.startMs > targetClip.timelineStartMs + 350L -> {
            val res = engine.trimClip(tl, targetClip.clipId, targetClip.timelineStartMs, seg.startMs)
            if (res is TimelineOperationResult.Success) {
              tl = res.newState
              affected += res.affectedClipIds
              cutPositions += seg.startMs
              cutsApplied++
            }
          }
          seg.startMs <= targetClip.timelineStartMs + 120L && seg.endMs < targetClip.timelineEndMs - 350L -> {
            val res = engine.trimClip(tl, targetClip.clipId, seg.endMs, targetClip.timelineEndMs)
            if (res is TimelineOperationResult.Success) {
              tl = res.newState
              affected += res.affectedClipIds
              cutPositions += targetClip.timelineStartMs
              cutsApplied++
            }
          }
          seg.startMs > targetClip.timelineStartMs + 350L && seg.endMs < targetClip.timelineEndMs - 350L -> {
            val split1 = engine.splitAtPlayhead(tl.copy(playheadMs = seg.startMs), targetClipId = targetClip.clipId)
            if (split1 is TimelineOperationResult.Success) {
              val rightHalf = split1.newState.clips.find { it.timelineStartMs == seg.startMs && it.trackId == targetClip.trackId }
              if (rightHalf != null && rightHalf.durationMs > segDur + 300L) {
                val split2 = engine.splitAtPlayhead(split1.newState.copy(playheadMs = seg.endMs), targetClipId = rightHalf.clipId)
                if (split2 is TimelineOperationResult.Success) {
                  val silentMid =
                    split2.newState.clips.find {
                      it.trackId == targetClip.trackId &&
                        it.timelineStartMs == seg.startMs &&
                        it.timelineEndMs == seg.endMs
                    }
                  if (silentMid != null) {
                    val del = engine.deleteClip(split2.newState, silentMid.clipId)
                    if (del is TimelineOperationResult.Success) {
                      tl = del.newState
                      affected += del.affectedClipIds
                      cutPositions += seg.startMs
                      cutsApplied++
                    }
                  }
                }
              }
            }
          }
        }
      }
      cutPositions.forEachIndexed { idx, cutMs ->
        if (tl.markers.none { abs(it.positionMs - cutMs) < 350L }) {
          tl =
            engine.addMarker(
              state = tl,
              positionMs = cutMs,
              label = "Corte IA ${idx + 1}",
              color = MarkerColor.CYAN,
              notes = "Marca IA · Corte de pausa",
            )
        }
      }

      if (cutsApplied == 0) {
        val lastVideo = tl.clips.filter { it.kind == ClipKind.VIDEO && !it.isLocked }.maxByOrNull { it.timelineEndMs }
        if (lastVideo != null && lastVideo.durationMs >= 2_500L) {
          val trimAmount = min(500L, lastVideo.durationMs / 6L)
          val trimCutMs = (lastVideo.timelineEndMs - trimAmount).coerceAtLeast(lastVideo.timelineStartMs + 250L)
          val res = engine.trimClip(tl, lastVideo.clipId, lastVideo.timelineStartMs, lastVideo.timelineEndMs - trimAmount)
          if (res is TimelineOperationResult.Success) {
            tl = res.newState
            affected += res.affectedClipIds
            cutsApplied++
            if (tl.markers.none { abs(it.positionMs - trimCutMs) < 350L }) {
              tl =
                engine.addMarker(
                  state = tl,
                  positionMs = trimCutMs,
                  label = "Corte IA",
                  color = MarkerColor.CYAN,
                  notes = "Marca IA · Recorte final",
                )
            }
          }
        }
      }
    }

    if (splitClip) {
      val primary = resolvePrimaryVideoClip(tl, state.selectedClipId)
      if (primary != null && !primary.isLocked && primary.durationMs >= 1_200L) {
        val midMs = primary.timelineStartMs + primary.durationMs / 2L
        val splitRes = engine.splitAtPlayhead(tl.copy(playheadMs = midMs), targetClipId = primary.clipId)
        if (splitRes is TimelineOperationResult.Success) {
          tl = splitRes.newState
          affected += splitRes.affectedClipIds
          cutsApplied++
          if (tl.markers.none { abs(it.positionMs - midMs) < 350L }) {
            tl =
              engine.addMarker(
                state = tl,
                positionMs = midMs,
                label = "Split IA",
                color = MarkerColor.CYAN,
                notes = "Marca IA · División de clip",
              )
          }
        }
      }
    }

    if (requestedSpeed != null) {
      val clampedSpeed = requestedSpeed.coerceIn(0.25f, 4.0f)
      val firstVid = resolvePrimaryVideoClip(tl, state.selectedClipId)
      if (firstVid != null) {
        val speedRes = engine.updateClipSpeed(tl, firstVid.clipId, clampedSpeed)
        if (speedRes is TimelineOperationResult.Success) {
          tl = speedRes.newState
          affected += speedRes.affectedClipIds
          val updatedPrimary = tl.clips.find { it.clipId == firstVid.clipId } ?: firstVid
          val beatMarkerMs =
            (updatedPrimary.timelineStartMs + updatedPrimary.durationMs / 2L)
              .coerceAtLeast(updatedPrimary.timelineStartMs + 250L)
          if (tl.markers.none { it.color == MarkerColor.CYAN && abs(it.positionMs - beatMarkerMs) < 350L }) {
            tl =
              engine.addMarker(
                state = tl,
                positionMs = beatMarkerMs,
                label = "Ritmo IA",
                color = MarkerColor.CYAN,
                notes = "Marca IA · Velocidad ${clampedSpeed}x",
              )
          }
        }
      }
    }

    if (reorderHookFirst) {
      val mainTrack = tl.tracks.firstOrNull { it.type == TrackType.VIDEO }
      val vids = mainTrack?.let { tr -> tl.clips.filter { it.trackId == tr.trackId && it.kind == ClipKind.VIDEO }.sortedBy { it.timelineStartMs } }.orEmpty()
      if (vids.size >= 2) {
        val hookCandidate = vids.drop(1).minByOrNull { it.durationMs } ?: vids[1]
        val moveRes = engine.moveClip(tl, hookCandidate.clipId, vids.first().timelineStartMs)
        if (moveRes is TimelineOperationResult.Success) {
          tl = moveRes.newState
          affected += moveRes.affectedClipIds
        }
      }
    }

    if (maxDurationMs != null && tl.totalDurationMs > maxDurationMs.coerceAtLeast(1_500L)) {
      val targetTotal = maxDurationMs.coerceAtLeast(1_500L)
      val lastVid = tl.clips.filter { it.kind == ClipKind.VIDEO && !it.isLocked }.maxByOrNull { it.timelineEndMs }
      if (lastVid != null && lastVid.timelineEndMs > targetTotal && targetTotal - lastVid.timelineStartMs >= 400L) {
        val trimRes = engine.trimClip(tl, lastVid.clipId, lastVid.timelineStartMs, targetTotal)
        if (trimRes is TimelineOperationResult.Success) {
          tl = trimRes.newState
          affected += trimRes.affectedClipIds
          cutsApplied++
        }
      }
    }

    val mainVideoEnd = engine.resolveMainVideoEndMs(tl)
    if (mainVideoEnd > 0L) {
      val overlongAudios =
        tl.clips.filter { it.kind == ClipKind.AUDIO && !it.isLocked && it.timelineEndMs > mainVideoEnd }
      for (audClip in overlongAudios) {
        if (mainVideoEnd - audClip.timelineStartMs >= 300L) {
          val trimRes = engine.trimClip(tl, audClip.clipId, audClip.timelineStartMs, mainVideoEnd)
          if (trimRes is TimelineOperationResult.Success) {
            tl = trimRes.newState
          }
        }
      }
    }

    val paramsDesc =
      buildList {
        if (removeSilences) add("$cutsApplied corte(s) de pausa")
        if (splitClip) add("división rítmica")
        if (requestedSpeed != null) add("velocidad=${"%.2f".format(Locale.US, requestedSpeed)}x")
        if (reorderHookFirst) add("gancho al inicio")
      }.joinToString(" · ").ifBlank { "Ajuste de ritmo" }

    return ToolExecutionResult(
      updatedState = state.copy(timeline = tl, detectedSilences = emptyList()),
      summary = "Ritmo y cortes aplicados ($paramsDesc · duración=${tl.totalDurationMs} ms)",
      category = "RHYTHM_AND_CUTS",
      parametersSummary = paramsDesc,
      affectedClipIds = affected.toList(),
    )
  }

  // 2. FRAMING AND MOTION (dynamic zoom, CubicBezier curves from MotionPresetLibrary, vertical/custom reframe, transitions)
  private fun executeFramingAndMotion(
    args: Map<String, Any?>,
    state: AgentWorkingState,
  ): ToolExecutionResult {
    var tl = state.timeline
    val videoClips = tl.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }
    if (videoClips.isEmpty()) {
      error("No hay clips de vídeo activos para encuadre o movimiento")
    }

    val motionPreset = MotionPresetLibrary.findById(args.stringArg("motionPresetId").ifBlank { null })
    val addIntroZoom = args.boolArg("addIntroZoom", default = false)
    val addPanMotion = args.boolArg("addPanMotion", default = false)
    val rotationDelta = args.floatArg("rotationDegrees") ?: 0f

    val argTargetWidth = args.intArg("targetWidth")?.coerceAtLeast(120)
    val argTargetHeight = args.intArg("targetHeight")?.coerceAtLeast(120)
    val explicitAspectLabel = args.stringArg("reframeAspectLabel").ifBlank { null }
    val explicitCropLeft = args.floatArg("cropLeft")
    val explicitCropTop = args.floatArg("cropTop")
    val explicitCropRight = args.floatArg("cropRight")
    val explicitCropBottom = args.floatArg("cropBottom")
    val assetById = state.assets.associateBy { it.assetId }

    val affected = linkedSetOf<String>()

    // 2A. Reframe & normalized crop
    val updatedClips =
      tl.clips.map { clip ->
        if (clip.kind != ClipKind.VIDEO || !clip.isEnabled) {
          clip
        } else {
          val baseCfg = clip.videoConfig ?: VideoClipConfig()
          var nextCropLeft = explicitCropLeft ?: baseCfg.cropLeft
          var nextCropTop = explicitCropTop ?: baseCfg.cropTop
          var nextCropRight = explicitCropRight ?: baseCfg.cropRight
          var nextCropBottom = explicitCropBottom ?: baseCfg.cropBottom
          if (explicitCropLeft == null && argTargetWidth != null && argTargetHeight != null) {
            val asset = clip.assetId?.let { assetById[it] }
            val (srcWOpt, srcHOpt) = asset?.fingerprint?.orientedResolution() ?: (null to null)
            val srcW = (srcWOpt ?: state.canvasSpec.width).coerceAtLeast(1)
            val srcH = (srcHOpt ?: state.canvasSpec.height).coerceAtLeast(1)
            val srcAspect = srcW.toFloat() / srcH.toFloat()
            val dstAspect = argTargetWidth.toFloat() / argTargetHeight.toFloat()
            if (abs(srcAspect - dstAspect) > 0.005f) {
              if (srcAspect > dstAspect) {
                val keepW = (dstAspect / srcAspect).coerceIn(0.15f, 1.0f)
                val mx = ((1.0f - keepW) / 2.0f).coerceIn(0f, 0.42f)
                nextCropLeft = mx
                nextCropRight = 1.0f - mx
                nextCropTop = 0f
                nextCropBottom = 1f
              } else {
                val keepH = (srcAspect / dstAspect).coerceIn(0.15f, 1.0f)
                val my = ((1.0f - keepH) / 2.0f).coerceIn(0f, 0.42f)
                nextCropLeft = 0f
                nextCropRight = 1f
                nextCropTop = my
                nextCropBottom = 1.0f - my
              }
            }
          }
          val safeLeft = nextCropLeft.coerceIn(0f, 0.9f)
          val safeTop = nextCropTop.coerceIn(0f, 0.9f)
          val safeRight = nextCropRight.coerceIn(safeLeft + 0.05f, 1.0f)
          val safeBottom = nextCropBottom.coerceIn(safeTop + 0.05f, 1.0f)
          val cropChanged =
            abs(safeLeft - baseCfg.cropLeft) > 0.001f ||
              abs(safeTop - baseCfg.cropTop) > 0.001f ||
              abs(safeRight - baseCfg.cropRight) > 0.001f ||
              abs(safeBottom - baseCfg.cropBottom) > 0.001f
          if (cropChanged || explicitCropLeft != null || (argTargetWidth != null && argTargetHeight != null)) {
            affected += clip.clipId
            clip.copy(
              videoConfig =
                baseCfg.copy(
                  cropLeft = safeLeft,
                  cropTop = safeTop,
                  cropRight = safeRight,
                  cropBottom = safeBottom,
                ),
            )
          } else {
            clip
          }
        }
      }
    tl = tl.copy(clips = updatedClips)

    // 2B. CubicBezier camera motion (MotionPresetLibrary or explicit zoom/pan/rotation)
    val primaryClip = resolvePrimaryVideoClip(tl, state.selectedClipId)
    if (primaryClip != null) {
      if (motionPreset != null) {
        val presetKfs =
          motionPreset.generateKeyframes(
            clipDurationMs = primaryClip.durationMs,
            keyframePrefix = "ai_${motionPreset.id}_${UUID.randomUUID().toString().take(4)}",
          )
        val normalized = KeyframeValidator.normalizeKeyframes(presetKfs, primaryClip.durationMs)
        tl =
          tl.copy(
            clips =
              tl.clips.map { clip ->
                if (clip.clipId == primaryClip.clipId) {
                  val cfg = clip.videoConfig ?: VideoClipConfig()
                  clip.copy(videoConfig = cfg.copy(keyframes = normalized))
                } else {
                  clip
                }
              },
          )
        affected += primaryClip.clipId
      } else if (addIntroZoom || addPanMotion || abs(rotationDelta) > 0.1f) {
        val dur = primaryClip.durationMs.coerceAtLeast(300L)
        val midOffset = (dur / 2L).coerceIn(100L, (dur - 50L).coerceAtLeast(100L))
        val endScale = if (addIntroZoom) 1.14f else 1.0f
        val endPanX = if (addPanMotion) 0.045f else 0f

        val kf1 =
          engine.upsertKeyframe(
            state = tl,
            clipId = primaryClip.clipId,
            offsetMs = 0L,
            scale = 1.0f,
            offsetX = 0f,
            offsetY = 0f,
            rotationDegrees = 0f,
            opacity = 1.0f,
            interpolation = KeyframeInterpolation.EASE_IN_OUT,
          )
        if (kf1 is TimelineOperationResult.Success) tl = kf1.newState
        val kf2 =
          engine.upsertKeyframe(
            state = tl,
            clipId = primaryClip.clipId,
            offsetMs = midOffset,
            scale = endScale,
            offsetX = endPanX,
            offsetY = 0f,
            rotationDegrees = rotationDelta,
            opacity = 1.0f,
            interpolation = KeyframeInterpolation.CUBIC_BEZIER,
          )
        if (kf2 is TimelineOperationResult.Success) {
          tl = kf2.newState
          val kfId = tl.clips.find { it.clipId == primaryClip.clipId }?.videoConfig?.keyframes?.lastOrNull()?.keyframeId
          if (kfId != null) {
            val bezRes =
              engine.updateKeyframeBezierControlPoints(
                state = tl,
                clipId = primaryClip.clipId,
                keyframeId = kfId,
                x1 = 0.22f,
                y1 = 1.0f,
                x2 = 0.36f,
                y2 = 1.0f,
              )
            if (bezRes is TimelineOperationResult.Success) tl = bezRes.newState
          }
        }
        affected += primaryClip.clipId
      }
    }

    // 2C. Optional cut transitions (formerly standalone transition tool)
    val rawTransition = args.stringArg("transitionType").uppercase(Locale.ROOT)
    var transitionsInserted = 0
    if (rawTransition.isNotBlank()) {
      val transitionType = runCatching { TransitionType.valueOf(rawTransition) }.getOrElse { TransitionType.CROSS_DISSOLVE }
      val transitionDurationMs = (args.longArg("transitionDurationMs") ?: 450L).coerceIn(150L, 1_500L)
      val splitIfSingle = args.boolArg("splitIfSingleClip", default = true)
      val mainTrack = tl.tracks.firstOrNull { it.type == TrackType.VIDEO && !it.isLocked }
      if (mainTrack != null) {
        var trackVideos =
          tl.clips.filter { it.trackId == mainTrack.trackId && it.kind == ClipKind.VIDEO && it.isEnabled }
            .sortedBy { it.timelineStartMs }
        if (trackVideos.size == 1 && splitIfSingle && trackVideos.first().durationMs >= 1_600L) {
          val single = trackVideos.first()
          val splitAt = single.timelineStartMs + single.durationMs / 2L
          val splitRes = engine.splitAtPlayhead(tl.copy(playheadMs = splitAt), targetClipId = single.clipId)
          if (splitRes is TimelineOperationResult.Success) {
            tl = splitRes.newState
            trackVideos =
              tl.clips.filter { it.trackId == mainTrack.trackId && it.kind == ClipKind.VIDEO && it.isEnabled }
                .sortedBy { it.timelineStartMs }
          }
        }
        if (trackVideos.size >= 2) {
          for (i in 0 until trackVideos.size - 1) {
            val left = trackVideos[i]
            val right = trackVideos[i + 1]
            val res =
              engine.setTransitionAtCut(
                state = tl,
                outgoingClipId = left.clipId,
                incomingClipId = right.clipId,
                transition = ClipTransition(type = transitionType, durationMs = transitionDurationMs),
              )
            if (res is TimelineOperationResult.Success) {
              tl = res.newState
              affected += res.affectedClipIds
              transitionsInserted++
              if (tl.markers.none { abs(it.positionMs - left.timelineEndMs) < 350L }) {
                tl =
                  engine.addMarker(
                    state = tl,
                    positionMs = left.timelineEndMs,
                    label = "Beat IA $transitionsInserted",
                    color = MarkerColor.CYAN,
                    notes = "Marca IA · Transición ${transitionType.name}",
                  )
              }
            }
          }
        }
      }
    }

    val nextCanvas =
      if (argTargetWidth != null && argTargetHeight != null) {
        state.canvasSpec.copy(
          width = argTargetWidth,
          height = argTargetHeight,
          aspectRatioLabel = explicitAspectLabel ?: "${argTargetWidth}x${argTargetHeight}",
        )
      } else {
        state.canvasSpec
      }
    val nextExportConfig =
      if (argTargetWidth != null && argTargetHeight != null) {
        state.customExportConfig.copy(width = argTargetWidth, height = argTargetHeight)
      } else {
        state.customExportConfig
      }

    val desc =
      buildList {
        motionPreset?.let { add("Curva ${it.title}") }
        if (motionPreset == null && addIntroZoom) add("Zoom CubicBezier")
        if (motionPreset == null && addPanMotion) add("Pan suave")
        if (argTargetWidth != null && argTargetHeight != null) {
          add("Reencuadre ${nextCanvas.aspectRatioLabel} (${nextCanvas.width}x${nextCanvas.height})")
        }
        if (transitionsInserted > 0) add("$transitionsInserted transición(es)")
      }.joinToString(" · ").ifBlank { "Encuadre y movimiento" }

    return ToolExecutionResult(
      updatedState =
        state.copy(
          timeline = tl,
          canvasSpec = nextCanvas,
          customExportConfig = nextExportConfig,
        ),
      summary = "Encuadre y movimiento aplicados ($desc)",
      category = "FRAMING_AND_MOTION",
      parametersSummary = desc,
      affectedClipIds = affected.distinct(),
    )
  }

  // 3. VISUAL FX AND COLOR (.cube LUTs, CinemaLookLibrary, OpenGL ES shaders, GraphicOverlayLibrary vector overlays)
  private fun executeVisualFxAndColor(
    args: Map<String, Any?>,
    state: AgentWorkingState,
  ): ToolExecutionResult {
    var tl = state.timeline
    val overlayTrackIds = tl.tracks.filter { it.isOverlay }.mapTo(mutableSetOf()) { it.trackId }
    val videoClips =
      tl.clips.filter {
        it.kind == ClipKind.VIDEO &&
          it.isEnabled &&
          it.trackId !in overlayTrackIds &&
          it.videoConfig?.isOverlayContent != true
      }
    if (videoClips.isEmpty()) {
      error("No hay clips de vídeo activos para aplicar LUT, Look o FX")
    }

    val lookPresetId = args.stringArg("cinemaLookId").ifBlank { null }
    val legacyLookKey = args.stringArg("lookPreset").lowercase(Locale.ROOT)
    val cinemaLook =
      CinemaLookLibrary.findById(lookPresetId)
        ?: when (legacyLookKey) {
          "cinema", "cine", "kodak" -> CinemaLookLibrary.findById("look_teal_orange_cine")
          "portra" -> CinemaLookLibrary.findById("look_kodak_portra_warm")
          "vibrant", "shorts", "viral" -> CinemaLookLibrary.findById("look_fuji_velvia_vivid")
          "cyber", "glitch" -> CinemaLookLibrary.findById("look_cyberpunk_neon")
          "noir" -> CinemaLookLibrary.findById("look_noir_high_contrast")
          "studio", "master", "clean" -> CinemaLookLibrary.findById("look_clean_rec709")
          else -> null
        }

    val rawLut = args.stringArg("lutPresetId").ifBlank { null }
    val allLuts = BuiltInLutPresets.allWithCustom(state.savedLutPresets)
    val matchedCustomOrBuiltInLut =
      rawLut?.let { token ->
        val tokenBase = token.removeSuffix(".cube")
        allLuts.firstOrNull { preset ->
          preset.id.equals(token, ignoreCase = true) ||
            preset.name.equals(token, ignoreCase = true) ||
            preset.name.removeSuffix(".cube").equals(tokenBase, ignoreCase = true) ||
            preset.shortCode.equals(token, ignoreCase = true)
        }
      }
    val selectedChain =
      when {
        legacyLookKey == "cyber" || cinemaLook?.id == "look_cyberpunk_neon" ->
          BuiltInEffectCatalog.findChainById("chain_cyber_glitch")
        legacyLookKey in listOf("vibrant", "shorts", "viral") ->
          BuiltInEffectCatalog.findChainById("chain_night_halation")
        cinemaLook?.id == "look_clean_rec709" ->
          BuiltInEffectCatalog.findChainById("chain_crisp_studio")
        cinemaLook != null ->
          BuiltInEffectCatalog.findChainById("chain_cine_kodak")
        else -> null
      }

    val resolvedLutId = matchedCustomOrBuiltInLut?.id ?: cinemaLook?.baseLutId ?: selectedChain?.lutPresetId
    val resolvedLutStrength =
      (args.floatArg("lutStrength") ?: cinemaLook?.lutStrength ?: selectedChain?.let { 0.85f } ?: 0.85f).coerceIn(0f, 1f)

    val maxFxBudget = state.hardwareProfile.maxSimultaneousFx
    val vignetteVal = args.floatArg("enableVignette") ?: (cinemaLook?.vignette ?: selectedChain?.vignette ?: 0.16f)
    val grainVal = args.floatArg("enableFilmGrain") ?: (cinemaLook?.filmGrain ?: selectedChain?.filmGrain ?: 0f)
    val glowVal = args.floatArg("enableHighlightGlow") ?: (cinemaLook?.highlightGlow ?: selectedChain?.highlightGlow ?: 0f)
    val sharpenVal = args.floatArg("enableSharpen") ?: (cinemaLook?.sharpen ?: selectedChain?.sharpen ?: 0.22f)
    val chromaticVal = args.floatArg("enableChromatic") ?: (cinemaLook?.chromaticAberration ?: selectedChain?.chromaticAberration ?: 0f)
    val radialBlurVal = args.floatArg("enableRadialBlur") ?: (cinemaLook?.radialBlur ?: selectedChain?.radialBlur ?: 0f)
    val glitchVal = args.floatArg("enableGlitch") ?: (selectedChain?.glitchIntensity ?: 0f)
    val sCurveVal = args.floatArg("enableSCurve") ?: (cinemaLook?.sCurveContrast ?: selectedChain?.sCurveContrast ?: 0.22f)

    val affected = linkedSetOf<String>()
    val updatedClips =
      tl.clips.map { clip ->
        if (clip.kind != ClipKind.VIDEO || !clip.isEnabled || clip.trackId in overlayTrackIds || clip.videoConfig?.isOverlayContent == true) {
          clip
        } else {
          affected += clip.clipId
          val baseCfg = clip.videoConfig ?: VideoClipConfig()
          var nextCfg =
            when {
              cinemaLook != null -> cinemaLook.applyToVideoConfig(baseCfg)
              selectedChain != null -> selectedChain.applyToVideoConfig(baseCfg)
              else -> baseCfg
            }
          var fxBudgetUsed = 0
          fun allowFx(value: Float): Float =
            if (value > 0.005f && fxBudgetUsed < maxFxBudget) {
              fxBudgetUsed++
              value
            } else {
              0f
            }

          nextCfg =
            ColorGradeBounds.clampVideoColor(
              nextCfg.copy(
                lutPresetId = resolvedLutId ?: nextCfg.lutPresetId,
                lutStrength = if (resolvedLutId != null || nextCfg.lutPresetId != null) resolvedLutStrength else 0f,
                vignette = allowFx(vignetteVal),
                filmGrain = allowFx(grainVal),
                highlightGlow = allowFx(glowVal),
                sharpen = allowFx(sharpenVal),
                chromaticAberration = allowFx(chromaticVal),
                radialBlur = allowFx(radialBlurVal),
                glitchIntensity = allowFx(glitchVal),
                sCurveContrast = if (abs(sCurveVal) > 0.005f) sCurveVal else nextCfg.sCurveContrast,
              ),
            )
          clip.copy(videoConfig = nextCfg)
        }
      }
    tl = tl.copy(clips = updatedClips)

    // Optional offline vector overlay via GraphicOverlayLibrary
    val overlayPreset = GraphicOverlayLibrary.findById(args.stringArg("overlayPresetId").ifBlank { null })
    if (overlayPreset != null) {
      val primaryVideo = resolvePrimaryVideoClip(tl, state.selectedClipId) ?: videoClips.first()
      val overlayTrack =
        tl.tracks.firstOrNull { it.type == TrackType.VIDEO && it.isOverlay && !it.isLocked }
          ?: engine.addTrack(tl, TrackType.VIDEO, isOverlay = true, customName = "Overlays IA").let { (newTimelineState, createdTrack) ->
            tl = newTimelineState
            createdTrack
          }
      val startMs = primaryVideo.timelineStartMs
      val endMs = minOf(primaryVideo.timelineEndMs, startMs + overlayPreset.defaultDurationMs).coerceAtLeast(startMs + 400L)
      val existingOverlay =
        tl.clips.firstOrNull { clip ->
          clip.trackId == overlayTrack.trackId &&
            clip.videoConfig?.stickerId == overlayPreset.id &&
            clip.timelineStartMs < endMs &&
            clip.timelineEndMs > startMs
        }
      val overlayCfg =
        VideoClipConfig(
          overlayKind = if (overlayPreset.isLogo) OverlayContentKind.LOGO else OverlayContentKind.STICKER,
          stickerId = overlayPreset.id,
          scale = overlayPreset.defaultScale,
          opacity = 1.0f,
        )
      if (existingOverlay != null) {
        tl =
          tl.copy(
            clips =
              tl.clips.map { clip ->
                if (clip.clipId == existingOverlay.clipId) {
                  clip.copy(
                    label = overlayPreset.title,
                    timelineStartMs = startMs,
                    timelineEndMs = endMs,
                    sourceOutMs = endMs - startMs,
                    videoConfig = overlayCfg,
                  )
                } else {
                  clip
                }
              },
          )
        affected += existingOverlay.clipId
      } else {
        val overlayClipId = "ov_ai_${UUID.randomUUID().toString().take(6)}"
        val newOverlayClip =
          TimelineClip(
            clipId = overlayClipId,
            trackId = overlayTrack.trackId,
            kind = ClipKind.VIDEO,
            label = overlayPreset.title,
            timelineStartMs = startMs,
            timelineEndMs = endMs,
            sourceInMs = 0L,
            sourceOutMs = endMs - startMs,
            videoConfig = overlayCfg,
          )
        tl = tl.copy(clips = (tl.clips + newOverlayClip).sortedBy { it.timelineStartMs })
        affected += overlayClipId
      }
    }

    val precisionNote = if (state.hardwareProfile.useHighpShaders) "highp GL" else "mediump GL"
    val desc =
      buildList {
        cinemaLook?.let { add("Look=${it.name}") }
        resolvedLutId?.let { add("LUT=${matchedCustomOrBuiltInLut?.name ?: it}") }
        overlayPreset?.let { add("Overlay=${it.shortTag}") }
        if (sharpenVal > 0.01f) add("Sharpen=${(sharpenVal * 100).toInt()}%")
        if (grainVal > 0.01f) add("Grain=${(grainVal * 100).toInt()}%")
        if (glowVal > 0.01f) add("Glow=${(glowVal * 100).toInt()}%")
        if (glitchVal > 0.01f) add("Glitch=${(glitchVal * 100).toInt()}%")
        add(precisionNote)
      }.joinToString(" · ")

    return ToolExecutionResult(
      updatedState = state.copy(timeline = tl),
      summary = "Efectos visuales y color aplicados ($desc)",
      category = "COLOR_AND_FX",
      parametersSummary = desc,
      affectedClipIds = affected.toList(),
    )
  }

  // 4. SUBTITLES AND AUDIO (ES->EN Shorts subtitles, audio mixing/ducking, optional export preset + SEO)
  private fun executeSubtitlesAndAudio(
    args: Map<String, Any?>,
    state: AgentWorkingState,
  ): ToolExecutionResult {
    var workingState = state
    var tl = workingState.timeline
    val affected = linkedSetOf<String>()
    val summaryParts = mutableListOf<String>()
    val paramParts = mutableListOf<String>()

    val translateSubtitles = args.boolArg("translateSubtitles", default = false)
    val mixAudio = args.boolArg("mixAudio", default = false)
    val exportPresetRaw = args.stringArg("exportPreset").ifBlank { args.stringArg("preset") }.uppercase(Locale.ROOT)
    val wantsExport = exportPresetRaw.isNotBlank()

    // Check audio availability upfront
    val assetById = workingState.assets.associateBy { it.assetId }
    val enabledAudios = tl.clips.filter { it.kind == ClipKind.AUDIO && it.isEnabled }
    val audioBearingVideoIds =
      tl.clips
        .filter { clip ->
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
        .mapTo(mutableSetOf()) { it.clipId }
    val hasAudioTrack = enabledAudios.isNotEmpty() || audioBearingVideoIds.isNotEmpty()

    if (!translateSubtitles && !wantsExport && mixAudio && !hasAudioTrack) {
      return ToolExecutionResult(
        updatedState = state,
        summary = "Omitido: el clip de vídeo es mudo (sin pista de audio)",
        category = "SUBTITLES_AND_AUDIO",
        parametersSummary = "Sin pista de audio · sin cambios",
        affectedClipIds = emptyList(),
        skipped = true,
      )
    }

    // 4A. Subtitles translation & POP Shorts styling
    if (translateSubtitles) {
      val splitForShorts = args.boolArg("splitForShorts", default = true)
      val boldViralStyle = args.boolArg("boldViralStyle", default = true)
      val subTrack =
        tl.tracks.firstOrNull { it.type == TrackType.SUBTITLE }
          ?: Track(
            trackId = "t_sub_ai",
            type = TrackType.SUBTITLE,
            order = 1,
            name = "Subtítulos EN",
          ).also { newTrack ->
            tl = tl.copy(tracks = (listOf(newTrack) + tl.tracks))
          }

      val existingSubs = tl.clips.filter { it.kind == ClipKind.SUBTITLE }.sortedBy { it.timelineStartMs }
      val totalWindowMs = engine.resolveMainVideoEndMs(tl).coerceAtLeast(tl.totalDurationMs).coerceAtLeast(3_000L)
      val transcriptHintText = workingState.transcriptHint?.trim().orEmpty()
      val sourceSegments: List<Triple<Long, Long, String>> =
        when {
          existingSubs.isNotEmpty() ->
            existingSubs.map { clip ->
              Triple(
                clip.timelineStartMs,
                clip.timelineEndMs.coerceAtLeast(clip.timelineStartMs + 800L),
                clip.subtitleConfig?.text?.ifBlank { clip.label } ?: clip.label,
              )
            }
          transcriptHintText.isNotEmpty() ->
            listOf(Triple(300L, (totalWindowMs - 300L).coerceAtLeast(1_500L), transcriptHintText))
          else ->
            listOf(
              Triple(300L, min(totalWindowMs, 3_600L), "Hola ${workingState.projectName}, mira este cambio increíble"),
              Triple(min(totalWindowMs - 1_200L, 3_700L).coerceAtLeast(1_800L), totalWindowMs - 200L, "Edición cinematográfica en sesenta cuadros"),
            ).filter { it.second > it.first + 400L }
        }

      val translatedBlocks = mutableListOf<Triple<Long, Long, String>>()
      for ((startMs, endMs, rawEsText) in sourceSegments) {
        val englishText = SpanishToEnglishSubtitleTranslator.translate(rawEsText)
        if (splitForShorts) {
          val chunks = splitIntoRhythmicBlocks(englishText, maxWordsPerBlock = 3)
          val segSpan = (endMs - startMs).coerceAtLeast(600L)
          val perBlockMs = (segSpan / chunks.size.coerceAtLeast(1)).coerceAtLeast(380L)
          var cursor = startMs
          chunks.forEachIndexed { idx, chunk ->
            val blkEnd =
              if (idx == chunks.lastIndex) endMs.coerceAtLeast(cursor + 380L) else (cursor + perBlockMs).coerceAtMost(endMs)
            if (blkEnd > cursor + 150L) {
              translatedBlocks += Triple(cursor, blkEnd, chunk)
            }
            cursor = blkEnd
          }
        } else {
          translatedBlocks += Triple(startMs, endMs, englishText)
        }
      }

      val vibrantConfigTemplate =
        if (boldViralStyle) {
          SubtitleClipConfig(
            text = "",
            fontFamily = "sans-serif-black",
            fontSizeSp = 24f,
            textColorHex = "#FFE135",
            backgroundColorHex = "#CC10131C",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#FF000000",
            outlineWidthDp = 3.2f,
            verticalOffsetNormalized = -0.14f,
            animation = SubtitleAnimation.POP,
          )
        } else {
          SubtitleClipConfig(
            text = "",
            fontFamily = "sans-serif-medium",
            fontSizeSp = 20f,
            textColorHex = "#FFFFFF",
            backgroundColorHex = "#99000000",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#DD000000",
            outlineWidthDp = 2.0f,
            verticalOffsetNormalized = -0.08f,
            animation = SubtitleAnimation.FADE,
          )
        }

      val nonSubtitleClips = tl.clips.filterNot { it.kind == ClipKind.SUBTITLE }
      val newSubClips =
        translatedBlocks.mapIndexed { idx, (blkStart, blkEnd, enText) ->
          TimelineClip(
            clipId = "sub_en_${UUID.randomUUID().toString().take(6)}_$idx",
            trackId = subTrack.trackId,
            kind = ClipKind.SUBTITLE,
            label = enText,
            timelineStartMs = blkStart,
            timelineEndMs = blkEnd,
            subtitleConfig = vibrantConfigTemplate.copy(text = enText),
          )
        }
      tl = tl.copy(clips = (nonSubtitleClips + newSubClips).sortedBy { it.timelineStartMs })
      affected += newSubClips.map { it.clipId }
      summaryParts += "${newSubClips.size} subtítulos ES→EN (${vibrantConfigTemplate.animation.name})"
      paramParts += "es→en · ${newSubClips.size} bloques"
    }

    // 4B. Audio mixing, fades & auto-ducking
    if (mixAudio && hasAudioTrack) {
      val voiceVol = (args.floatArg("voiceVolume") ?: 1.08f).coerceIn(0f, 2f)
      val musicVol = (args.floatArg("musicVolume") ?: 0.58f).coerceIn(0f, 1.5f)
      val fadeInMs = (args.longArg("fadeInMs") ?: 250L).coerceIn(0L, 2_000L)
      val fadeOutMs = (args.longArg("fadeOutMs") ?: 450L).coerceIn(0L, 3_000L)
      val enableDucking = args.boolArg("enableAutoDucking", default = true) && enabledAudios.isNotEmpty()

      val updatedClips =
        tl.clips.map { clip ->
          when (clip.kind) {
            ClipKind.VIDEO -> {
              if (clip.clipId !in audioBearingVideoIds) {
                clip
              } else {
                val vc = clip.videoConfig ?: VideoClipConfig()
                val maxFade = (clip.durationMs / 3L).coerceAtLeast(100L)
                affected += clip.clipId
                clip.copy(
                  videoConfig =
                    vc.copy(
                      volume = voiceVol,
                      fadeInMs = fadeInMs.coerceAtMost(maxFade),
                      fadeOutMs = fadeOutMs.coerceAtMost(maxFade),
                    ),
                )
              }
            }
            ClipKind.AUDIO -> {
              val ac = clip.audioConfig ?: AudioClipConfig()
              val maxFade = (clip.durationMs / 3L).coerceAtLeast(100L)
              affected += clip.clipId
              clip.copy(
                audioConfig =
                  ac.copy(
                    volume = musicVol,
                    fadeInMs = fadeInMs.coerceAtMost(maxFade),
                    fadeOutMs = fadeOutMs.coerceAtMost(maxFade),
                  ),
              )
            }
            else -> clip
          }
        }
      val vidTrackId = tl.tracks.firstOrNull { it.type == TrackType.VIDEO }?.trackId ?: "t_vid"
      val audTrackId = tl.tracks.firstOrNull { it.type == TrackType.AUDIO }?.trackId ?: "t_aud"
      val nextDucking =
        if (enableDucking) {
          AudioDuckingConfig(
            enabled = true,
            triggerTrackId = vidTrackId,
            targetTrackId = audTrackId,
            attenuationFactor = 0.28f,
            rampMs = 200L,
          )
        } else {
          tl.duckingConfig.copy(enabled = false)
        }
      tl = tl.copy(clips = updatedClips, duckingConfig = nextDucking)
      summaryParts += "Audio nivelado (Voz ${(voiceVol * 100).toInt()}%, Música ${(musicVol * 100).toInt()}%${if (enableDucking) ", Ducking" else ""})"
      paramParts += "Voz=${(voiceVol * 100).toInt()}% · Duck=$enableDucking"
    } else if (mixAudio && !hasAudioTrack) {
      summaryParts += "Audio omitido (vídeo mudo)"
    }

    workingState = workingState.copy(timeline = tl)

    // 4C. Optional export preset & SEO prep
    if (wantsExport) {
      val requestedPreset =
        when (exportPresetRaw) {
          "YOUTUBE_MASTER_4K_HEVC" -> ExportPreset.YOUTUBE_MASTER_4K_HEVC
          "YOUTUBE_MASTER_1080P_HEVC" -> ExportPreset.YOUTUBE_MASTER_1080P_HEVC
          else -> ExportPreset.SOCIAL_OPTIMIZED_60FPS
        }
      val hardwareTier = workingState.hardwareProfile.effectiveTier
      val resolvedPreset =
        if (requestedPreset == ExportPreset.YOUTUBE_MASTER_4K_HEVC &&
          hardwareTier == HardwarePerformanceTier.SAFE_BASIC
        ) {
          ExportPreset.SOCIAL_OPTIMIZED_60FPS
        } else {
          requestedPreset
        }
      val requestedFps = ExportBitrateCalculator.normalizeFps(args.intArg("fps") ?: resolvedPreset.config.fps)
      val effectiveFps =
        if (hardwareTier == HardwarePerformanceTier.SAFE_BASIC) min(requestedFps, 30) else requestedFps
      val activeFxCount = countActiveVisualComplexity(workingState.timeline)
      val resolvedBitrate = ExportBitrateCalculator.resolveBitrateForPreset(resolvedPreset, activeFxCount)
      val resolvedConfig =
        resolvedPreset.config.copy(
          fps = effectiveFps,
          videoBitrateKbps = resolvedBitrate,
          preferHardwareEncoder = true,
          lowLatencyMode = true,
        )
      val generateSeo = args.boolArg("generateSeoJson", default = true)
      val triggerExport = args.boolArg("triggerExport", default = true)
      val targetPlatform = args.stringArg("targetPlatform").ifBlank {
        if (resolvedPreset == ExportPreset.SOCIAL_OPTIMIZED_60FPS) "YouTube Shorts / Reels / TikTok" else "YouTube"
      }
      val seoMetadata =
        if (generateSeo) buildEnglishSeoMetadata(workingState, targetPlatform, resolvedConfig) else workingState.seoMetadata
      val dispatch =
        AgentExportDispatchRequest(
          title = "${workingState.projectName}_${resolvedPreset.config.presetName}",
          range = ExportRange.FullTimeline,
          preset = resolvedPreset,
          exportConfig = resolvedConfig,
          seoMetadata = seoMetadata,
          triggerImmediately = triggerExport,
        )
      workingState =
        workingState.copy(
          selectedExportPreset = resolvedPreset,
          customExportConfig = resolvedConfig,
          seoMetadata = seoMetadata,
          pendingExportDispatch = dispatch,
        )
      summaryParts += "Export ${resolvedPreset.displayName} (${resolvedConfig.width}x${resolvedConfig.height}@${resolvedConfig.fps}fps)"
      paramParts += "${resolvedConfig.width}x${resolvedConfig.height} ${resolvedConfig.fps}fps"
    }

    return ToolExecutionResult(
      updatedState = workingState,
      summary = summaryParts.joinToString(" · ").ifBlank { "Subtítulos y audio actualizados" },
      category = "SUBTITLES_AND_AUDIO",
      parametersSummary = paramParts.joinToString(" · ").ifBlank { "Subtítulos/Audio" },
      affectedClipIds = affected.toList(),
    )
  }

  private suspend fun scanSilenceSegmentsSuspend(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    projectRootDir: File,
  ): List<SilenceSegment> {
    val assetById = assets.associateBy { it.assetId }
    val videoClips =
      timeline.clips.filter { clip ->
        clip.kind == ClipKind.VIDEO &&
          clip.isEnabled &&
          (clip.assetId?.let { id -> assetById[id]?.fingerprint?.hasAudio } != false)
      }
    if (videoClips.isEmpty()) return emptyList()

    val collected = mutableListOf<SilenceSegment>()
    for (clip in videoClips) {
      val asset = clip.assetId?.let { id -> assetById[id] }
      val file = asset?.let { File(projectRootDir, it.relativePath) }
      if (file != null && file.exists() && file.length() > 0L) {
        val detected = runCatching { silenceDetector.analyzeAudioFile(file).getOrNull() }.getOrNull().orEmpty()
        for (seg in detected) {
          val timelineStart = clip.timelineStartMs + (seg.startMs - clip.sourceInMs)
          val timelineEnd = clip.timelineStartMs + (seg.endMs - clip.sourceInMs)
          if (timelineEnd > timelineStart + 250L &&
            timelineStart >= clip.timelineStartMs &&
            timelineEnd <= clip.timelineEndMs
          ) {
            collected += seg.copy(startMs = timelineStart, endMs = timelineEnd)
          }
        }
      }
    }
    return collected
  }

  private fun deriveDeterministicSilenceSegments(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    projectRootDir: File,
  ): List<SilenceSegment> {
    val assetById = assets.associateBy { it.assetId }
    val videoClips =
      timeline.clips.filter { clip ->
        clip.kind == ClipKind.VIDEO &&
          clip.isEnabled &&
          (clip.assetId?.let { id -> assetById[id]?.fingerprint?.hasAudio } != false)
      }
    if (videoClips.isEmpty()) return emptyList()

    val collected = mutableListOf<SilenceSegment>()
    for (clip in videoClips) {
      val asset = clip.assetId?.let { id -> assetById[id] }
      val file = asset?.let { File(projectRootDir, it.relativePath) }
      if (file != null && file.exists() && file.length() > 0L) {
        val detected: List<SilenceSegment> =
          runCatching {
            runBlocking(ioDispatcher) { silenceDetector.analyzeAudioFile(file).getOrNull() }
          }.getOrNull().orEmpty()
        for (seg in detected) {
          val timelineStart = clip.timelineStartMs + (seg.startMs - clip.sourceInMs)
          val timelineEnd = clip.timelineStartMs + (seg.endMs - clip.sourceInMs)
          if (timelineEnd > timelineStart + 250L &&
            timelineStart >= clip.timelineStartMs &&
            timelineEnd <= clip.timelineEndMs
          ) {
            collected += seg.copy(startMs = timelineStart, endMs = timelineEnd)
          }
        }
      }
    }
    if (collected.isNotEmpty()) return collected

    val longest = videoClips.maxByOrNull { it.durationMs } ?: return emptyList()
    if (longest.durationMs < 2_200L) return emptyList()
    val tailSilenceMs = min(650L, longest.durationMs / 5L)
    return listOf(
      SilenceSegment(
        startMs = longest.timelineEndMs - tailSilenceMs,
        endMs = longest.timelineEndMs,
        averageDb = -46f,
      ),
    )
  }

  private fun buildTimelineInspectionReport(
    tl: TimelineState,
    state: AgentWorkingState,
  ): TimelineInspectionReport {
    val assetById = state.assets.associateBy { it.assetId }
    val videoClips = tl.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }
    val audioClips = tl.clips.filter { it.kind == ClipKind.AUDIO && it.isEnabled }
    val subtitleClips = tl.clips.filter { it.kind == ClipKind.SUBTITLE && it.isEnabled }
    val adjClips = tl.clips.filter { it.kind == ClipKind.ADJUSTMENT && it.isEnabled }
    val overlayTrackIds = tl.tracks.filter { it.isOverlay }.mapTo(mutableSetOf()) { it.trackId }
    val overlayClipCount =
      tl.clips.count { it.isEnabled && (it.trackId in overlayTrackIds || it.videoConfig?.isOverlayContent == true) }
    val isAudioCapableVideo: (TimelineClip) -> Boolean = { clip ->
      val vc = clip.videoConfig
      val isNonAudioOverlay =
        vc?.overlayKind == OverlayContentKind.IMAGE ||
          vc?.overlayKind == OverlayContentKind.STICKER ||
          vc?.overlayKind == OverlayContentKind.LOGO ||
          !vc?.stickerId.isNullOrBlank() ||
          clip.assetId?.let { id -> assetById[id]?.type == MediaType.IMAGE } == true
      !isNonAudioOverlay && (clip.assetId?.let { id -> assetById[id]?.fingerprint?.hasAudio } != false)
    }
    val silentVideoCount = videoClips.count { !isAudioCapableVideo(it) }
    val hasAudioTrack = audioClips.isNotEmpty() || videoClips.any { isAudioCapableVideo(it) }
    val maxW = state.assets.maxOfOrNull { it.fingerprint.width ?: 1080 } ?: 1080
    val maxH = state.assets.maxOfOrNull { it.fingerprint.height ?: 1920 } ?: 1920
    val activeLuts =
      tl.clips.mapNotNull { it.videoConfig?.lutPresetId ?: it.adjustmentConfig?.lutPresetId }
        .filter { it != BuiltInLutPresets.ID_NONE }
        .distinct()
    val activeShaders = countActiveVisualComplexity(tl)
    val subTexts = subtitleClips.mapNotNull { it.subtitleConfig?.text }.joinToString(" ")
    val dominantLang = if (looksSpanish(subTexts) || subTexts.isBlank()) "es" else "en"
    return TimelineInspectionReport(
      totalDurationMs = tl.totalDurationMs,
      videoClipCount = videoClips.size,
      audioClipCount = audioClips.size,
      subtitleClipCount = subtitleClips.size,
      adjustmentClipCount = adjClips.size,
      detectedSilenceCount = state.detectedSilences.size,
      activeLutIds = activeLuts,
      activeShaderCount = activeShaders,
      maxSourceWidthPx = maxW,
      maxSourceHeightPx = maxH,
      dominantLanguage = dominantLang,
      hasAudioTrack = hasAudioTrack,
      silentVideoClipCount = silentVideoCount,
      overlayClipCount = overlayClipCount,
      markerCount = tl.markers.size,
    )
  }

  private fun buildEnglishSeoMetadata(
    state: AgentWorkingState,
    targetPlatform: String,
    config: ExportConfig,
  ): SeoExportMetadata {
    val subtitleLines =
      state.timeline.clips
        .filter { it.kind == ClipKind.SUBTITLE && it.isEnabled }
        .sortedBy { it.timelineStartMs }
        .mapNotNull { it.subtitleConfig?.text?.trim() }
        .filter { it.isNotBlank() }

    val hookPhrase =
      subtitleLines.firstOrNull()?.take(48)
        ?: state.projectName.replace("_", " ").trim().ifBlank { "Cinematic Studio Edit" }
    val cleanTitle =
      if (targetPlatform.contains("Short", ignoreCase = true) || targetPlatform.contains("TikTok", ignoreCase = true) ||
        targetPlatform.contains("Reel", ignoreCase = true)
      ) {
        "$hookPhrase | 60fps Cinematic Short"
      } else {
        "$hookPhrase | ${config.height}p ${config.fps}fps Master"
      }.take(96)

    val topicSummary =
      if (subtitleLines.isNotEmpty()) {
        subtitleLines.take(4).joinToString(" • ")
      } else {
        "Crisp pacing, color graded finish, and balanced studio audio mix."
      }

    val description =
      "$topicSummary — Edited and mastered in ${config.fps}fps (${config.width}x${config.height} ${config.videoCodec.name}) " +
        "for $targetPlatform."

    val hashtags =
      buildList {
        if (targetPlatform.contains("Short", ignoreCase = true)) add("#Shorts")
        if (targetPlatform.contains("Reel", ignoreCase = true)) add("#Reels")
        if (targetPlatform.contains("TikTok", ignoreCase = true)) add("#TikTok")
        add("#VideoEditing")
        add("#ColorGrading")
        add("#60fps")
        add("#CinematicEdit")
        add("#Filmmaking")
      }.distinct().take(7)

    return SeoExportMetadata(
      title = cleanTitle,
      description = description,
      hashtags = hashtags,
      targetPlatform = targetPlatform,
      language = "en",
      generatedAtIso = Instant.now().toString(),
    )
  }

  private fun resolvePrimaryVideoClip(
    tl: TimelineState,
    selectedClipId: String?,
  ): TimelineClip? {
    val selected = selectedClipId?.let { id -> tl.clips.find { it.clipId == id } }
    if (selected != null && selected.kind == ClipKind.VIDEO) return selected
    return tl.clips.filter { it.kind == ClipKind.VIDEO && it.isEnabled }.minByOrNull { it.timelineStartMs }
  }

  private fun countActiveVisualComplexity(timeline: TimelineState): Int =
    timeline.clips.count { clip ->
      clip.isEnabled &&
        (clip.kind == ClipKind.ADJUSTMENT ||
          clip.kind == ClipKind.SUBTITLE ||
          clip.videoConfig?.let {
            it.lutPresetId != null ||
              it.filmGrain > 0.01f ||
              it.highlightGlow > 0.01f ||
              it.chromaticAberration > 0.01f ||
              it.sharpen > 0.01f ||
              it.radialBlur > 0.01f ||
              it.vignette > 0.01f ||
              it.glitchIntensity > 0.01f ||
              abs(it.sCurveContrast) > 0.01f ||
              it.keyframes.isNotEmpty()
          } == true)
    }

  private fun splitIntoRhythmicBlocks(text: String, maxWordsPerBlock: Int = 3): List<String> {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return listOf("Watch this!")
    return words.chunked(maxWordsPerBlock).map { it.joinToString(" ") }
  }

  private fun looksSpanish(text: String): Boolean {
    val lower = text.lowercase(Locale.ROOT)
    return listOf("hola", "mira", "cambio", "edición", "vídeo", "video", "como", "para", "con", "el", "la", "los")
      .any { lower.contains(it) }
  }

  private fun Map<String, Any?>.boolArg(key: String, default: Boolean): Boolean =
    when (val v = this[key]) {
      is Boolean -> v
      is String -> v.equals("true", ignoreCase = true)
      is Number -> v.toInt() != 0
      else -> default
    }

  private fun Map<String, Any?>.floatArg(key: String): Float? =
    when (val v = this[key]) {
      is Number -> v.toFloat()
      is String -> v.toFloatOrNull()
      else -> null
    }

  private fun Map<String, Any?>.longArg(key: String): Long? =
    when (val v = this[key]) {
      is Number -> v.toLong()
      is String -> v.toLongOrNull()
      else -> null
    }

  private fun Map<String, Any?>.intArg(key: String): Int? =
    when (val v = this[key]) {
      is Number -> v.toInt()
      is String -> v.toIntOrNull()
      else -> null
    }

  private fun Map<String, Any?>.stringArg(key: String): String =
    (this[key] as? String)?.trim().orEmpty()
}

/**
 * Deterministic offline Spanish -> English phrase & vocabulary translator for bilingual
 * Shorts/Reels subtitle generation without requiring network access.
 */
object SpanishToEnglishSubtitleTranslator {
  private val phraseReplacements =
    listOf(
      "hola frameline" to "Hello FrameLine",
      "mira este cambio increíble" to "Watch this incredible edit",
      "mira este cambio" to "Watch this transformation",
      "edición cinematográfica en sesenta cuadros" to "Cinematic editing at sixty frames",
      "cortamos las pausas" to "Cutting every dead pause",
      "paso a paso" to "Step by step",
      "antes y después" to "Before and after",
      "no te pierdas" to "Don't miss",
      "en segundos" to "In seconds",
      "al instante" to "Instantly",
      "modo turbo" to "Turbo mode",
      "calidad máxima" to "Maximum quality",
    )

  private val wordDictionary =
    mapOf(
      "hola" to "Hello",
      "mira" to "Watch",
      "este" to "this",
      "esta" to "this",
      "cambio" to "transformation",
      "increíble" to "incredible",
      "increible" to "incredible",
      "edición" to "editing",
      "edicion" to "editing",
      "cinematográfica" to "cinematic",
      "cinematografica" to "cinematic",
      "cine" to "cinema",
      "sesenta" to "sixty",
      "cuadros" to "frames",
      "video" to "video",
      "vídeo" to "video",
      "mejor" to "best",
      "rápido" to "fast",
      "rapido" to "fast",
      "nuevo" to "new",
      "nueva" to "new",
      "truco" to "pro tip",
      "para" to "for",
      "con" to "with",
      "sin" to "without",
      "en" to "in",
      "el" to "the",
      "la" to "the",
      "los" to "the",
      "las" to "the",
      "un" to "a",
      "una" to "a",
      "y" to "and",
      "de" to "of",
      "del" to "of the",
      "tu" to "your",
      "tus" to "your",
      "mi" to "my",
      "mis" to "my",
      "hoy" to "today",
      "ahora" to "now",
      "aquí" to "here",
      "aqui" to "here",
      "muy" to "super",
      "todo" to "everything",
      "todos" to "everyone",
      "fácil" to "easy",
      "facil" to "easy",
      "profesional" to "pro",
      "resultado" to "result",
      "final" to "final",
      "calidad" to "quality",
      "sonido" to "sound",
      "música" to "music",
      "musica" to "music",
      "color" to "color",
      "luces" to "lights",
      "sombras" to "shadows",
    )

  fun translate(spanishText: String): String {
    val trimmed = spanishText.trim()
    if (trimmed.isEmpty()) return "Watch this edit!"
    var working = trimmed.lowercase(Locale.ROOT)
    for ((es, en) in phraseReplacements) {
      if (working.contains(es)) {
        working = working.replace(es, en)
      }
    }

    val tokens = working.split(Regex("\\s+"))
    val out =
      tokens.map { token ->
        val prefixPunct = token.takeWhile { !it.isLetterOrDigit() }
        val suffixPunct = token.takeLastWhile { !it.isLetterOrDigit() }
        val core = token.removePrefix(prefixPunct).removeSuffix(suffixPunct)
        val mapped = wordDictionary[core] ?: core
        prefixPunct + mapped + suffixPunct
      }
    val joined = out.joinToString(" ").trim()
    return joined.replaceFirstChar { ch ->
      if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
    }
  }
}
