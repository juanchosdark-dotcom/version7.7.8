package com.example.ui.editor

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.ai.agent.AgentChatMessage
import com.example.core.ai.agent.AgentExecutionReport
import com.example.core.ai.agent.AgentExecutionStep
import com.example.core.ai.agent.AgentMacroPreset
import com.example.core.ai.agent.AgentStepTimelineDelta
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AgentWorkingState
import com.example.core.ai.agent.AiExecutedStepMark
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.LocalLlmEndpointConfig
import com.example.core.ai.agent.TimelineEditorState
import com.example.core.ai.agent.TimelineEditorStateStore
import com.example.core.ai.agent.ValidatedEditPlanDigest
import com.example.core.ai.agent.reactive.AgentTriggerBus
import com.example.core.ai.agent.reactive.AgentTriggerEvent
import com.example.core.ai.agent.reactive.AiRetentionStrategist
import com.example.core.ai.agent.reactive.AudioCadenceAgent
import com.example.core.ai.agent.reactive.ClipTelemetryAnalyzer
import com.example.core.ai.agent.reactive.EditorStyleMemoryStore
import com.example.core.ai.agent.reactive.ProposedHookOption
import com.example.core.ai.agent.reactive.QualityGuardAgent
import com.example.core.ai.agent.reactive.SmartReframeAgent
import com.example.core.ai.api.AiPilotActionPayload
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotDecisionRecord
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.ai.api.BeatMarkerCandidate
import com.example.core.ai.api.ClipLumaMetrics
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.EditFixPayload
import com.example.core.ai.api.EditFixStatus
import com.example.core.ai.api.LocalAiOperationsContext
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.LocalAudioAssistEngine
import com.example.core.ai.api.LocalEditAnalysisReport
import com.example.core.ai.api.LocalEditAssistEngine
import com.example.core.ai.api.LocalModelProfile
import com.example.core.ai.api.LocalTranscriptionBackend
import com.example.core.ai.api.LocalTranscriptionEvent
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.local.LocalAiPilotEngine
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.ergonomics.InputDeviceMode
import com.example.core.ergonomics.ShortcutAction
import com.example.core.ergonomics.TimelineErgonomicsHelper
import com.example.core.ergonomics.TimelineViewportErgonomics
import com.example.core.ergonomics.ViewerViewportState
import com.example.core.export.ExportAiTraceability
import com.example.core.export.ExportJobStatus
import com.example.core.export.ExportQueueItem
import com.example.core.export.ExportQueueManager
import com.example.core.export.ExportRange
import com.example.core.export.SeoExportMetadata
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.media.audio.StudioSoundGenerator
import com.example.core.media.audio.VideoAudioExtractor
import com.example.core.media.audio.WaveformPeaksResult
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.TimelineRenderPlan
import com.example.core.media.model.EnginePerformanceTelemetry
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.model.ExportBitrateCalculator
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.PreviewQualityProfile
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.media.playback.PreviewPlayerState
import com.example.core.media.playback.ThumbnailLoadResult
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.media.probe.HardwareProfileReport
import com.example.core.media.probe.HardwareTierOverride
import com.example.core.media.probe.MediaProbe
import com.example.core.media.proxy.ProxyBatchState
import com.example.core.media.proxy.ProxyManager
import com.example.core.model.CubeLutParser
import com.example.core.model.CubeLutRegistry
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.AiPilotMemoryEntry
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.AudioClipConfig
import com.example.core.model.AudioDuckingConfig
import com.example.core.model.BuiltInEffectCatalog
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.BuiltInSubtitleStyles
import com.example.core.model.CanvasSpec
import com.example.core.model.StudioSoundPreset
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.ClipTransition
import com.example.core.model.ColorGradeBounds
import com.example.core.model.ColorGradingEngine
import com.example.core.model.DepthBlurMaskMode
import com.example.core.model.EditModeOptions
import com.example.core.model.ExportConfig
import com.example.core.model.ExportQualityTier
import com.example.core.model.ExportResolutionOption
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.KeyframeValidator
import com.example.core.model.LutPreset
import com.example.core.model.MarkerColor
import com.example.core.model.MediaAsset
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.ProjectDocument
import com.example.core.model.RelinkState
import com.example.core.model.RelinkStatus
import com.example.core.model.RippleScope
import com.example.core.model.SilenceSegment
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SpeedCurvePoint
import com.example.core.model.SubtitleAlignment
import com.example.core.model.SubtitleAnimation
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.SubtitleStylePreset
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.TimelineSequence
import com.example.core.model.TimelineSnapshot
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.TransitionType
import com.example.core.model.VideoClipConfig
import com.example.core.model.VideoCodec
import com.example.core.project.ProjectRepository
import com.example.core.storage.CacheStorageStats
import com.example.core.storage.TempCacheStorageManager
import com.example.core.subtitles.SubtitleBatchEdit
import com.example.core.subtitles.SubtitleBatchEngine
import com.example.core.subtitles.SubtitleStyleRepository
import com.example.core.timeline.AttributeCategory
import com.example.core.timeline.AttributeTransferEngine
import com.example.core.timeline.CopiedClipAttributes
import com.example.core.timeline.EditorHistoryManager
import com.example.core.timeline.EditorHistorySnapshot
import com.example.core.timeline.RejectionReason
import com.example.core.timeline.TimelineEngine
import com.example.core.timeline.TimelineOperationResult
import com.example.core.timeline.TimelineSnapshotManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

enum class EditorToolSheet {
  NONE,
  AUDIO,
  SUBTITLES,
  ATTRIBUTES_SNAPSHOTS,
  CACHE_PROXY,
  STUDIO_LIBRARY,
}

enum class StudioLibraryTab {
  LOOKS,
  CAPTIONS,
  OVERLAYS,
  MOTION,
}

enum class EditorToolSubPanel {
  NONE,
  TRIM,
  ADJUSTMENTS,
  KEYFRAMES,
}

enum class InspectorTab {
  TRANSFORM,
  COLOR_LUT,
  AUDIO,
  SPEED_SUBTITLES,
}

enum class TimelineInsertKind {
  AUDIO,
  OVERLAY,
  EFFECTS,
  TEXT,
}

data class TimelineInsertRequest(
  val kind: TimelineInsertKind,
  val targetTrackId: String? = null,
  val anchorMs: Long = 0L,
)

data class RecentProjectSummary(
  val projectId: String,
  val name: String,
  val updatedAtIso: String,
  val clipCount: Int,
  val durationMs: Long,
  val isActive: Boolean,
  val aiAdjustmentCount: Int = 0,
  val isSavedLocally: Boolean = false,
)

data class MediaValidationReport(
  val isFilePresent: Boolean,
  val isPlayableDuration: Boolean,
  val hasAudioStream: Boolean,
  val resolutionLabel: String,
  val warnings: List<String>,
) {
  val isReadyForEditor: Boolean
    get() = isFilePresent && isPlayableDuration
}

data class SelectedTransitionCut(
  val leftClipId: String,
  val rightClipId: String,
  val currentTransition: ClipTransition?,
  val maxDurationMs: Long,
)

data class TimelineSkeletonUiState(
  val projectName: String = "FrameLine Demo",
  val recentProjects: List<RecentProjectSummary> = emptyList(),
  val timeline: TimelineState,
  val assets: List<MediaAsset> = emptyList(),
  val isImportingMedia: Boolean = false,
  val lastImportedAssetId: String? = null,
  val selectedClipId: String? = null,
  val selectedMarkerId: String? = null,
  val canUndo: Boolean = false,
  val canRedo: Boolean = false,
  val undoStepsCount: Int = 0,
  val redoStepsCount: Int = 0,
  val appliedAiAdjustments: List<AppliedAiAdjustment> = emptyList(),
  val cacheStorageStats: CacheStorageStats = CacheStorageStats(),
  val isClearingCache: Boolean = false,
  val lastStatusMessage: String? = null,
  val renderSettings: RenderSettings = RenderSettings(),
  val isPreviewLoopEnabled: Boolean = false,
  val selectedExportPreset: ExportPreset = ExportPreset.HD_1080P_H264,
  val customExportConfig: ExportConfig = ExportPreset.HD_1080P_H264.config,
  val proxyProgress: ProxyBatchState? = null,
  val activeSheet: EditorToolSheet = EditorToolSheet.NONE,
  val activeSubPanel: EditorToolSubPanel = EditorToolSubPanel.NONE,
  val activeInspectorTab: InspectorTab = InspectorTab.COLOR_LUT,
  val activeStudioLibraryTab: StudioLibraryTab = StudioLibraryTab.LOOKS,
  val detectedSilences: List<SilenceSegment> = emptyList(),
  val isAnalyzingSilence: Boolean = false,
  val savedSubtitleStyles: List<SubtitleStylePreset> = BuiltInSubtitleStyles.ALL,
  val attributeClipboard: CopiedClipAttributes? = null,
  val snapshots: List<TimelineSnapshot> = emptyList(),
  val sequences: List<TimelineSequence> = emptyList(),
  val activeSequenceId: String = "seq_main",
  val localAiSettings: LocalAiSettings = LocalAiSettings(),
  val resourceSnapshot: ResourceSnapshot = ResourceSnapshot(),
  val deviceProfile: DeviceProfile = DeviceProfile(),
  val editAnalysisReport: LocalEditAnalysisReport? = null,
  val isAnalyzingEdits: Boolean = false,
  val beatCandidates: List<BeatMarkerCandidate> = emptyList(),
  val isAnalyzingRhythm: Boolean = false,
  val isDictatingSubtitle: Boolean = false,
  val partialTranscript: String? = null,
  val ergonomics: TimelineViewportErgonomics = TimelineViewportErgonomics(),
  val viewerViewport: ViewerViewportState = ViewerViewportState(),
  val showShortcutsDialog: Boolean = false,
  val savedLutPresets: List<LutPreset> = emptyList(),
  val viewerAbBypassHeld: Boolean = false,
  val viewerAbSplitEnabled: Boolean = false,
  val viewerAbSplitFraction: Float = 0.5f,
  val viewerHistogramEnabled: Boolean = false,
  val selectedTransitionCut: SelectedTransitionCut? = null,
  val activeInsertRequest: TimelineInsertRequest? = null,
  val aiPilotFocusMode: AiPilotFocusMode = AiPilotFocusMode.FREE,
  val aiPilotAutonomyLevel: AiPilotAutonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
  val aiPilotInstruction: String = "",
  val aiPilotSession: AiPilotSessionReport? = null,
  val isRunningAiPilot: Boolean = false,
  val aiPilotMemory: List<AiPilotMemoryEntry> = emptyList(),
  val hardwareProfile: HardwareProfileReport = HardwareProfileReport(),
  val hardwareTierOverride: HardwareTierOverride = HardwareTierOverride.AUTO,
  val agentChatMessages: List<AgentChatMessage> = emptyList(),
  val lastAgentReport: AgentExecutionReport? = null,
  val isRunningAgent: Boolean = false,
  val agentProgressText: String? = null,
  val agentLiveSteps: List<AgentExecutionStep> = emptyList(),
  val localLlmConfig: LocalLlmEndpointConfig = LocalLlmEndpointConfig(),
  val lastSeoMetadata: SeoExportMetadata? = null,
  val canRollbackLastAgentRun: Boolean = false,
  val canvasSpec: CanvasSpec = CanvasSpec(),
  val stateRevision: Long = 0L,
  val latestRenderPlan: TimelineRenderPlan? = null,
  val proposedHookOptions: List<ProposedHookOption> = emptyList(),
  val executedStepMarks: List<AiExecutedStepMark> = emptyList(),
) {
  val isOrchestrating: Boolean
    get() = isRunningAgent || isRunningAiPilot || isAnalyzingEdits || isAnalyzingRhythm

  val selectedClip: TimelineClip?
    get() = timeline.clips.find { it.clipId == selectedClipId }

  val selectedMarker: TimelineMarker?
    get() = timeline.markers.find { it.markerId == selectedMarkerId }
}

class TimelineSkeletonViewModel(
  private val engine: TimelineEngine = TimelineEngine(),
  private val attributeEngine: AttributeTransferEngine = AttributeTransferEngine(),
  private val snapshotManager: TimelineSnapshotManager = TimelineSnapshotManager(),
  private val silenceDetector: SilenceDetectorEngine = SilenceDetectorEngine(),
  private val subtitleStyleRepo: SubtitleStyleRepository? = null,
  private val mediaProbe: MediaProbe? = null,
  private val proxyManager: ProxyManager? = null,
  private val exportQueueManager: ExportQueueManager? = null,
  val previewController: PreviewPlayerController? = null,
  val thumbnailCache: VideoThumbnailCache? = null,
  val waveformCache: AudioWaveformCache? = null,
  private val resourceGuard: ResourceGuard? = null,
  private val localAudioAssistEngine: LocalAudioAssistEngine? = null,
  private val localEditAssistant: LocalEditAssistEngine? = null,
  private val localTranscriptionBackend: LocalTranscriptionBackend? = null,
  private val projectRepository: ProjectRepository? = null,
  private val tempCacheStorageManager: TempCacheStorageManager? = null,
  private val historyManager: EditorHistoryManager = EditorHistoryManager(MAX_UNDO_HISTORY),
  val projectRootDir: File = File("."),
  private val deviceCapabilityProfiler: DeviceCapabilityProfiler? = null,
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val aiOrchestrator: FrameLineAiOrchestrator =
    FrameLineAiOrchestrator(workDispatcher = workDispatcher),
  val clipTelemetryAnalyzer: ClipTelemetryAnalyzer = ClipTelemetryAnalyzer(),
  val audioCadenceAgent: AudioCadenceAgent = AudioCadenceAgent(silenceDetector, ioDispatcher = workDispatcher),
  val smartReframeAgent: SmartReframeAgent = SmartReframeAgent(),
  val editorStyleMemoryStore: EditorStyleMemoryStore = EditorStyleMemoryStore(projectRootDir),
  val aiRetentionStrategist: AiRetentionStrategist =
    AiRetentionStrategist(
      clipTelemetryAnalyzer = clipTelemetryAnalyzer,
      audioCadenceAgent = audioCadenceAgent,
      smartReframeAgent = smartReframeAgent,
      styleMemoryStore = editorStyleMemoryStore,
      modelBridge = aiOrchestrator.modelBridge,
      workDispatcher = workDispatcher,
    ),
  val qualityGuardAgent: QualityGuardAgent = QualityGuardAgent(),
  val agentTriggerBus: AgentTriggerBus =
    AgentTriggerBus(
      listOf(
        clipTelemetryAnalyzer,
        audioCadenceAgent,
        smartReframeAgent,
        editorStyleMemoryStore,
        aiRetentionStrategist,
        qualityGuardAgent,
        aiOrchestrator,
      ),
    ),
) : ViewModel() {

  private data class AgentPreRunRestore(
    val historySnapshot: EditorHistorySnapshot,
    val selectedExportPreset: ExportPreset,
    val customExportConfig: ExportConfig,
    val seoMetadata: SeoExportMetadata?,
    val renderSettings: RenderSettings,
  )

  private var projectDoc: ProjectDocument = createInitialProjectDocument()
  private val projectStore = linkedMapOf(projectDoc.projectId to projectDoc)
  private var dictationJob: Job? = null
  private var analyzeEditsJob: Job? = null
  private var analyzeRhythmJob: Job? = null
  private var aiPilotJob: Job? = null
  private var agentJob: Job? = null
  private var playbackTickerJob: Job? = null
  private var pendingEditHistorySnapshot: EditorHistorySnapshot? = null
  private var activeDraggedClipId: String? = null
  private var activeDraggedTargetTrackId: String? = null
  private val lastNonZeroClipVolumes = mutableMapOf<String, Float>()
  private val aiSuggestionRollbackMap = mutableMapOf<String, AiSuggestionRollback>()
  private val pilotDecisionRollbackMap = mutableMapOf<String, PilotDecisionRollback>()
  private val aiAdjustmentRevertMap = mutableMapOf<String, AiAdjustmentRevertSpec>()
  private var lastPilotPreRunSnapshot: EditorHistorySnapshot? = null
  private var lastAgentPreRunRestore: AgentPreRunRestore? = null
  private var suppressExternalStoreHistoryCapture: Boolean = false
  @Volatile private var isSyncingToStore: Boolean = false
  private val orchestrationMutex = Mutex()
  private val orchestrationActive = AtomicBoolean(false)

  private sealed interface AiAdjustmentRevertSpec {
    data class SuggestionAdjustment(val suggestionId: String) : AiAdjustmentRevertSpec
    data class PilotDecisionAdjustment(
      val decisionId: String,
      val rollback: PilotDecisionRollback,
    ) : AiAdjustmentRevertSpec
    data class AgentStepAdjustment(
      val delta: AgentStepTimelineDelta,
    ) : AiAdjustmentRevertSpec
  }

  private sealed interface AiSuggestionRollback {
    data class CreatedClip(val clipId: String) : AiSuggestionRollback
    data class ModifiedAdjustment(
      val clipId: String,
      val previousConfig: AdjustmentClipConfig?,
    ) : AiSuggestionRollback
    data class AddedMarkers(val markerIds: List<String>) : AiSuggestionRollback
    data class AddedKeyframes(
      val targetClipId: String,
      val previousKeyframes: List<ClipKeyframe>,
    ) : AiSuggestionRollback
    data class ModifiedAudioMix(
      val targetClipId: String,
      val previousVideoConfig: VideoClipConfig?,
      val previousAudioConfig: AudioClipConfig?,
    ) : AiSuggestionRollback
  }

  private sealed interface PilotDecisionRollback {
    data class CreatedClip(val clipId: String) : PilotDecisionRollback
    data class ModifiedAdjustment(
      val clipId: String,
      val previousConfig: AdjustmentClipConfig?,
    ) : PilotDecisionRollback
    data class AddedMarkers(val markerIds: List<String>) : PilotDecisionRollback
    data class AddedKeyframes(
      val targetClipId: String,
      val previousKeyframes: List<ClipKeyframe>,
    ) : PilotDecisionRollback
    data class ModifiedAudioAndDucking(
      val targetClipId: String,
      val previousVideoConfig: VideoClipConfig?,
      val previousAudioConfig: AudioClipConfig?,
      val previousDuckingConfig: AudioDuckingConfig,
    ) : PilotDecisionRollback
    data class ModifiedClipSpeed(
      val targetClipId: String,
      val previousTimeline: TimelineState,
    ) : PilotDecisionRollback
  }

  private val _uiState =
    MutableStateFlow(
      TimelineSkeletonUiState(
        projectName = projectDoc.name,
        recentProjects = buildRecentSummaries(projectDoc.projectId),
        timeline = projectDoc.timeline,
        selectedClipId = null,
        snapshots = projectDoc.snapshots,
        sequences = projectDoc.sequences,
        activeSequenceId = projectDoc.activeSequenceId,
        appliedAiAdjustments = projectDoc.appliedAiAdjustments,
        aiPilotMemory = projectDoc.aiPilotMemory,
        savedLutPresets = projectDoc.savedLutPresets,
      ),
    )
  val uiState: StateFlow<TimelineSkeletonUiState> = _uiState.asStateFlow()
  val editorState: StateFlow<TimelineEditorState> = aiOrchestrator.editorState
  private val stateStore: TimelineEditorStateStore get() = aiOrchestrator.stateStore
  val engineTelemetry: StateFlow<EnginePerformanceTelemetry> = EngineTelemetryTracker.telemetryFlow

  init {
    BuiltInLutPresets.syncCustomPresets(projectDoc.savedLutPresets)
    syncUiToStateStore(bumpRevision = false, rebuildRenderPlan = true)
    viewModelScope.launch {
      aiOrchestrator.editorState.collect { shared ->
        if (isSyncingToStore) return@collect
        val current = _uiState.value
        if (shared.stateRevision > current.stateRevision ||
          (shared.latestRenderPlan != null && shared.latestRenderPlan != current.latestRenderPlan)
        ) {
          val isExternalMutation =
            !suppressExternalStoreHistoryCapture &&
              shared.stateRevision > current.stateRevision &&
              (
                shared.timeline != current.timeline ||
                  shared.appliedAiAdjustments != current.appliedAiAdjustments ||
                  shared.canvasSpec != current.canvasSpec ||
                  shared.customExportConfig != current.customExportConfig
                )
          if (isExternalMutation) {
            pushHistory(current)
          }
          _uiState.update { state ->
            val validSelected =
              shared.selectedClipId?.takeIf { id -> shared.timeline.clips.any { it.clipId == id } }
                ?: state.selectedClipId?.takeIf { id -> shared.timeline.clips.any { it.clipId == id } }
            state.copy(
              projectName = shared.projectName,
              timeline = shared.timeline,
              assets = shared.assets,
              selectedClipId = validSelected,
              selectedMarkerId = shared.selectedMarkerId ?: state.selectedMarkerId,
              appliedAiAdjustments = shared.appliedAiAdjustments,
              canvasSpec = shared.canvasSpec,
              selectedExportPreset = shared.selectedExportPreset,
              customExportConfig = shared.customExportConfig,
              detectedSilences = shared.detectedSilences,
              lastSeoMetadata = shared.lastSeoMetadata,
              canUndo = historyManager.canUndo || shared.canUndo,
              canRedo = historyManager.canRedo || shared.canRedo,
              undoStepsCount = historyManager.undoCount,
              redoStepsCount = historyManager.redoCount,
              stateRevision = shared.stateRevision,
              latestRenderPlan = shared.latestRenderPlan,
              executedStepMarks = shared.executedStepMarks,
            )
          }
        }
      }
    }
    deviceCapabilityProfiler?.let { profiler ->
      val initialReport = profiler.profile(overrideMode = HardwareTierOverride.AUTO)
      applyHardwareProfileReport(initialReport, adjustDefaultsOnStartup = true)
    }
    subtitleStyleRepo?.let { repo ->
      viewModelScope.launch {
        _uiState.update { it.copy(savedSubtitleStyles = repo.loadAllStyles()) }
      }
    }
    if (projectRepository != null) {
      viewModelScope.launch {
        initializePersistentProjects()
      }
    }
    if (tempCacheStorageManager != null) {
      viewModelScope.launch {
        refreshCacheStorageStatsInternal()
      }
    }
    resourceGuard?.let { guard ->
      viewModelScope.launch {
        guard.snapshot.collect { snap ->
          _uiState.update { it.copy(resourceSnapshot = snap) }
        }
      }
      viewModelScope.launch {
        guard.deviceProfile.collect { profile ->
          val currentState = _uiState.value
          val hasProfilerOverride =
            deviceCapabilityProfiler != null &&
              (currentState.hardwareTierOverride != HardwareTierOverride.AUTO ||
                currentState.hardwareProfile.effectiveTier == HardwarePerformanceTier.ULTRA_FLAGSHIP)
          if (!hasProfilerOverride) {
            thumbnailCache?.trimToProfile(profile)
            waveformCache?.trimToProfile(profile)
            _uiState.update { it.copy(deviceProfile = profile) }
          }
        }
      }
    }
    previewController?.let { controller ->
      viewModelScope.launch {
        controller.state.collect { playerState ->
          if (playerState.isPlaying) {
            if (playbackTickerJob == null || playbackTickerJob?.isActive != true) {
              playbackTickerJob =
                viewModelScope.launch {
                  while (true) {
                    val posMs = controller.currentPositionMs()
                    if (!controller.state.value.isScrubbing) {
                      _uiState.update { state ->
                        if (state.timeline.playheadMs != posMs) {
                          state.copy(timeline = engine.seekPlayhead(state.timeline, posMs))
                        } else {
                          state
                        }
                      }
                    }
                    kotlinx.coroutines.delay(60L)
                  }
                }
            }
          } else {
            playbackTickerJob?.cancel()
            playbackTickerJob = null
          }
        }
      }
    }
    exportQueueManager?.let { manager ->
      viewModelScope.launch {
        manager.storageUpdateVersion.collect { version ->
          if (version > 0L) {
            refreshCacheStorageStatsInternal()
          }
        }
      }
      viewModelScope.launch {
        var prevTerminalSnapshot: List<Pair<String, ExportJobStatus>> = emptyList()
        manager.queue.collect { list ->
          val terminalSnapshot =
            list
              .filter {
                it.status == ExportJobStatus.COMPLETED ||
                  it.status == ExportJobStatus.CANCELLED ||
                  it.status == ExportJobStatus.FAILED
              }
              .map { it.jobId to it.status }
          if (terminalSnapshot != prevTerminalSnapshot) {
            prevTerminalSnapshot = terminalSnapshot
            refreshCacheStorageStatsInternal()
          }
        }
      }
    }
  }

  val exportQueue: StateFlow<List<ExportQueueItem>> =
    exportQueueManager?.queue
      ?: MutableStateFlow<List<ExportQueueItem>>(emptyList()).asStateFlow()

  val previewState: StateFlow<PreviewPlayerState> =
    previewController?.state
      ?: MutableStateFlow(PreviewPlayerState()).asStateFlow()

  val activeExportCount: StateFlow<Int> =
    MutableStateFlow(0).also { flow ->
      viewModelScope.launch {
        exportQueue.collect { list ->
          flow.value =
            list.count {
              it.status == ExportJobStatus.QUEUED || it.status == ExportJobStatus.RUNNING
            }
        }
      }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

  fun refreshResourceSnapshot() {
    val settings = _uiState.value.localAiSettings
    val snap = resourceGuard?.refreshNow(settings) ?: return
    val profile = resourceGuard.resolveDeviceProfile(settings)
    thumbnailCache?.trimToProfile(profile)
    _uiState.update { it.copy(resourceSnapshot = snap, deviceProfile = profile) }
  }

  fun openSheet(sheet: EditorToolSheet) {
    _uiState.update { it.copy(activeSheet = sheet, lastStatusMessage = null) }
    if (sheet == EditorToolSheet.CACHE_PROXY) {
      refreshCacheStorageStats()
    }
  }

  fun openStudioLibraries(tab: StudioLibraryTab? = null) {
    _uiState.update { state ->
      state.copy(
        activeSheet = EditorToolSheet.STUDIO_LIBRARY,
        activeStudioLibraryTab = tab ?: state.activeStudioLibraryTab,
        lastStatusMessage = null,
      )
    }
  }

  fun selectStudioLibraryTab(tab: StudioLibraryTab) {
    _uiState.update { it.copy(activeStudioLibraryTab = tab) }
  }

  fun closeSheet() {
    _uiState.update { it.copy(activeSheet = EditorToolSheet.NONE) }
  }

  fun toggleSubPanel(panel: EditorToolSubPanel) {
    _uiState.update { state ->
      val clip = state.selectedClip
      if (clip == null) {
        return@update state.copy(
          activeSubPanel = EditorToolSubPanel.NONE,
          lastStatusMessage = null,
        )
      }
      if (panel == EditorToolSubPanel.KEYFRAMES && clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.AUDIO) {
        return@update state.copy(
          activeSubPanel = EditorToolSubPanel.NONE,
          lastStatusMessage = null,
        )
      }
      val next = if (state.activeSubPanel == panel) EditorToolSubPanel.NONE else panel
      val nextTab =
        if (next == EditorToolSubPanel.ADJUSTMENTS) {
          defaultInspectorTabFor(clip, state.activeInspectorTab)
        } else {
          state.activeInspectorTab
        }
      state.copy(
        activeSubPanel = next,
        activeInspectorTab = nextTab,
        lastStatusMessage = null,
      )
    }
  }

  fun selectInspectorTab(tab: InspectorTab) {
    _uiState.update { state ->
      val clip = state.selectedClip ?: return@update state.copy(activeSubPanel = EditorToolSubPanel.NONE)
      val safeTab = defaultInspectorTabFor(clip, tab)
      state.copy(
        activeSubPanel = EditorToolSubPanel.ADJUSTMENTS,
        activeInspectorTab = safeTab,
        lastStatusMessage = null,
      )
    }
  }

  fun openInspectorOrToggleTab(tab: InspectorTab) {
    _uiState.update { state ->
      val clip = state.selectedClip ?: return@update state.copy(activeSubPanel = EditorToolSubPanel.NONE)
      val safeTab = defaultInspectorTabFor(clip, tab)
      val shouldClose =
        state.activeSubPanel == EditorToolSubPanel.ADJUSTMENTS && state.activeInspectorTab == safeTab
      state.copy(
        activeSubPanel = if (shouldClose) EditorToolSubPanel.NONE else EditorToolSubPanel.ADJUSTMENTS,
        activeInspectorTab = safeTab,
        lastStatusMessage = null,
      )
    }
  }

  fun openSubtitleEditorForClip(clipId: String) {
    _uiState.update { state ->
      val target = state.timeline.clips.find { it.clipId == clipId && it.kind == ClipKind.SUBTITLE }
        ?: return@update state
      state.copy(
        selectedClipId = target.clipId,
        activeSubPanel = EditorToolSubPanel.ADJUSTMENTS,
        activeInspectorTab = InspectorTab.SPEED_SUBTITLES,
        detectedSilences = emptyList(),
        lastStatusMessage = null,
      )
    }
  }

  fun closeSubPanel() {
    _uiState.update { it.copy(activeSubPanel = EditorToolSubPanel.NONE) }
  }

  private fun defaultInspectorTabFor(
    clip: TimelineClip?,
    currentTab: InspectorTab,
  ): InspectorTab {
    if (clip == null) return currentTab
    return when (clip.kind) {
      ClipKind.VIDEO ->
        if (isFreeDurationOverlayClip(clip) &&
          (currentTab == InspectorTab.AUDIO || currentTab == InspectorTab.SPEED_SUBTITLES)
        ) {
          InspectorTab.TRANSFORM
        } else {
          currentTab
        }
      ClipKind.ADJUSTMENT -> InspectorTab.COLOR_LUT
      ClipKind.AUDIO ->
        if (currentTab == InspectorTab.AUDIO || currentTab == InspectorTab.SPEED_SUBTITLES) {
          currentTab
        } else {
          InspectorTab.AUDIO
        }
      ClipKind.SUBTITLE -> InspectorTab.SPEED_SUBTITLES
    }
  }

  fun seekPlayhead(positionMs: Long) {
    _uiState.update { state ->
      state.copy(
        timeline = engine.seekPlayhead(state.timeline, positionMs),
        lastStatusMessage = null,
      )
    }
    previewController?.seekTo(positionMs)
  }

  fun beginTimelineScrub() {
    previewController?.beginScrubbing()
  }

  fun endTimelineScrub() {
    val pos = _uiState.value.timeline.playheadMs
    previewController?.endScrubbing(pos)
  }

  fun retryPreviewPlayback() {
    previewController?.clearError()
    val current = _uiState.value
    if (current.assets.isEmpty()) {
      _uiState.update { it.copy(lastStatusMessage = null) }
      previewController?.retryLastPreview()
      return
    }
    val cleanedTimeline = stripUntouchedDemoPlaceholders(current.timeline)
    _uiState.update { state ->
      val nextSelected =
        if (cleanedTimeline != state.timeline) {
          state.selectedClipId?.takeIf { id -> cleanedTimeline.clips.any { it.clipId == id } }
            ?: cleanedTimeline.clips.firstOrNull { it.assetId != null }?.clipId
            ?: cleanedTimeline.clips.firstOrNull()?.clipId
        } else {
          state.selectedClipId
        }
      state.copy(
        timeline = cleanedTimeline,
        selectedClipId = nextSelected,
        lastStatusMessage = null,
      )
    }

    viewModelScope.launch {
      val latest = _uiState.value
      var changedAssets = false
      val refreshedAssets =
        latest.assets.map { asset ->
          val localFile = File(projectRootDir, asset.relativePath)
          val proxyExists =
            asset.proxyRelativePath
              ?.let { File(projectRootDir, it) }
              ?.let { it.exists() && it.length() > 0L } == true
          val sanitizedAsset =
            if (asset.proxyRelativePath != null && !proxyExists) {
              changedAssets = true
              asset.copy(proxyRelativePath = null)
            } else {
              asset
            }
          if ((localFile.exists() && localFile.length() > 0L) || proxyExists) {
            if (sanitizedAsset.relinkState.status != RelinkStatus.ONLINE) {
              changedAssets = true
              sanitizedAsset.copy(
                relinkState =
                  RelinkState(
                    status = RelinkStatus.ONLINE,
                    lastVerifiedAtIso = Instant.now().toString(),
                  ),
              )
            } else {
              sanitizedAsset
            }
          } else {
            val extUri = sanitizedAsset.externalSourceUri?.takeIf { it.isNotBlank() }
            val reimported =
              if (extUri != null && mediaProbe != null) {
                val parsed = Uri.parse(extUri)
                mediaProbe.tryPersistUriPermission(parsed)
                mediaProbe.importIntoPortableProject(
                  sourceUri = parsed,
                  projectRootDir = projectRootDir,
                  mediaDirName = resolveMediaDirName(),
                  preferredMediaType = sanitizedAsset.type,
                ).getOrNull()
              } else {
                null
              }
            if (reimported != null) {
              changedAssets = true
              sanitizedAsset.copy(
                relativePath = reimported.relativePath,
                fingerprint = reimported.fingerprint,
                relinkState =
                  RelinkState(
                    status = RelinkStatus.ONLINE,
                    lastVerifiedAtIso = Instant.now().toString(),
                  ),
              )
            } else if (sanitizedAsset.relinkState.status != RelinkStatus.MISSING) {
              changedAssets = true
              sanitizedAsset.copy(
                relinkState =
                  RelinkState(
                    status = RelinkStatus.MISSING,
                    lastVerifiedAtIso = Instant.now().toString(),
                  ),
              )
            } else {
              sanitizedAsset
            }
          }
        }

      val revalidatedTimeline = revalidateTimelineTracksAndClips(latest.timeline, refreshedAssets)
      if (changedAssets || revalidatedTimeline != latest.timeline) {
        _uiState.update { state ->
          val nextSelected =
            state.selectedClipId?.takeIf { id -> revalidatedTimeline.clips.any { it.clipId == id } }
              ?: revalidatedTimeline.clips.firstOrNull { it.assetId != null }?.clipId
              ?: revalidatedTimeline.clips.firstOrNull()?.clipId
          state.copy(
            assets = refreshedAssets,
            timeline = revalidatedTimeline,
            selectedClipId = nextSelected,
            lastStatusMessage = null,
          )
        }
      }
      previewController?.clearError()
      val postRefresh = _uiState.value
      previewController?.loadTimelinePreview(
        timeline = postRefresh.timeline,
        assets = postRefresh.assets,
        projectRootDir = projectRootDir,
        renderSettings = postRefresh.renderSettings,
        deviceProfile = postRefresh.deviceProfile,
        customLutPresets = postRefresh.savedLutPresets,
        resetEffectsFallback = true,
      )
    }
  }

  private fun revalidateTimelineTracksAndClips(
    timeline: TimelineState,
    assets: List<MediaAsset>,
  ): TimelineState {
    val normalizedTracks =
      timeline.tracksSorted().mapIndexed { index, track ->
        if (track.order != index) track.copy(order = index) else track
      }
    val trackById = normalizedTracks.associateBy { it.trackId }
    val assetById = assets.associateBy { it.assetId }
    val minDur = TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS

    val repairedClips =
      timeline.clips.map { clip ->
        val expectedTrackType =
          when (clip.kind) {
            ClipKind.VIDEO -> TrackType.VIDEO
            ClipKind.AUDIO -> TrackType.AUDIO
            ClipKind.SUBTITLE -> TrackType.SUBTITLE
            ClipKind.ADJUSTMENT -> TrackType.ADJUSTMENT
          }
        val currentTrack = trackById[clip.trackId]
        val resolvedTrackId =
          if (currentTrack != null && currentTrack.type == expectedTrackType) {
            clip.trackId
          } else {
            normalizedTracks.firstOrNull { it.type == expectedTrackType }?.trackId ?: clip.trackId
          }

        val asset = clip.assetId?.let { assetById[it] }
        val isBoundedMedia =
          (clip.kind == ClipKind.VIDEO || clip.kind == ClipKind.AUDIO) &&
            asset != null &&
            asset.type != MediaType.IMAGE &&
            !isFreeDurationOverlayClip(clip, assets) &&
            asset.fingerprint.durationMs > 0L

        if (!isBoundedMedia) {
          if (resolvedTrackId != clip.trackId) clip.copy(trackId = resolvedTrackId) else clip
        } else {
          val maxDur = asset.fingerprint.durationMs.coerceAtLeast(minDur)
          val clampedIn = clip.sourceInMs.coerceIn(0L, (maxDur - minDur).coerceAtLeast(0L))
          val clampedOut = clip.sourceOutMs.coerceIn((clampedIn + minDur).coerceAtMost(maxDur), maxDur)
          val safeSpeed = clip.speed.coerceAtLeast(0.1f)
          val maxTimelineSpan =
            if (!clip.hasVariableSpeed) {
              ((clampedOut - clampedIn) / safeSpeed.toDouble()).roundToLong().coerceAtLeast(minDur)
            } else {
              SpeedCurveEngine.renderedDurationMs(clampedOut - clampedIn, safeSpeed, clip.speedCurve)
                .coerceAtLeast(minDur)
            }
          val nextEnd =
            if (clip.sourceOutMs > maxDur || clip.sourceInMs != clampedIn) {
              clip.timelineStartMs + maxTimelineSpan
            } else {
              clip.timelineEndMs.coerceAtLeast(clip.timelineStartMs + minDur)
            }
          clip.copy(
            trackId = resolvedTrackId,
            sourceInMs = clampedIn,
            sourceOutMs = clampedOut,
            timelineEndMs = nextEnd,
          )
        }
      }

    return timeline.copy(
      tracks = normalizedTracks,
      clips = repairedClips,
    )
  }

  fun dismissPreviewError() {
    previewController?.clearError()
  }

  suspend fun loadClipThumbnail(assetId: String?, sourceTimeMs: Long): ThumbnailLoadResult? {
    if (assetId == null) return null
    val cache = thumbnailCache ?: return null
    val current = _uiState.value
    val asset = current.assets.find { it.assetId == assetId } ?: return null
    return cache.loadThumbnail(
      asset = asset,
      projectRootDir = projectRootDir,
      sourceTimeMs = sourceTimeMs,
      profile = current.deviceProfile,
    )
  }

  suspend fun loadClipWaveform(
    assetId: String?,
    sourceInMs: Long,
    sourceOutMs: Long,
    targetBuckets: Int = AudioWaveformCache.DEFAULT_RENDER_BUCKETS,
  ): FloatArray? {
    if (assetId == null) return null
    val cache = waveformCache ?: return null
    val asset = _uiState.value.assets.find { it.assetId == assetId } ?: return null
    return when (
      val res =
        cache.loadWaveformSlice(
          asset = asset,
          projectRootDir = projectRootDir,
          sourceInMs = sourceInMs,
          sourceOutMs = sourceOutMs,
          targetBuckets = targetBuckets,
        )
    ) {
      is WaveformPeaksResult.Ready -> res.peaks
      is WaveformPeaksResult.Unavailable -> null
    }
  }

  fun selectClip(clipId: String?) {
    _uiState.update { state ->
      val targetClip = clipId?.let { id -> state.timeline.clips.find { it.clipId == id } }
      val nextSubPanel =
        when {
          targetClip == null -> EditorToolSubPanel.NONE
          state.activeSubPanel == EditorToolSubPanel.KEYFRAMES &&
            targetClip.kind != ClipKind.VIDEO &&
            targetClip.kind != ClipKind.AUDIO -> EditorToolSubPanel.NONE
          else -> state.activeSubPanel
        }
      val nextTab =
        if (nextSubPanel == EditorToolSubPanel.ADJUSTMENTS) {
          defaultInspectorTabFor(targetClip, state.activeInspectorTab)
        } else {
          state.activeInspectorTab
        }
      state.copy(
        selectedClipId = targetClip?.clipId,
        selectedMarkerId = null,
        activeSubPanel = nextSubPanel,
        activeInspectorTab = nextTab,
        detectedSilences = emptyList(),
        lastStatusMessage = null,
      )
    }
  }

  fun isClipAudioAvailable(
    clip: TimelineClip,
    assets: List<MediaAsset> = _uiState.value.assets,
  ): Boolean =
    when (clip.kind) {
      ClipKind.AUDIO -> true
      ClipKind.VIDEO ->
        !isFreeDurationOverlayClip(clip, assets) &&
          (clip.assetId?.let { id -> assets.find { it.assetId == id }?.fingerprint?.hasAudio } != false)
      ClipKind.SUBTITLE, ClipKind.ADJUSTMENT -> false
    }

  fun selectMarker(
    markerId: String?,
    seekToMarker: Boolean = true,
  ) {
    val current = _uiState.value
    val marker = markerId?.let { id -> current.timeline.markers.find { it.markerId == id } }
    if (markerId != null && marker == null) return
    val nextTimeline =
      if (marker != null && seekToMarker) {
        engine.seekPlayhead(current.timeline, marker.positionMs)
      } else {
        current.timeline
      }
    _uiState.update { state ->
      state.copy(
        timeline = nextTimeline,
        selectedMarkerId = marker?.markerId,
        selectedClipId = if (marker != null) null else state.selectedClipId,
        activeSubPanel = if (marker != null) EditorToolSubPanel.NONE else state.activeSubPanel,
        lastStatusMessage = null,
      )
    }
    if (marker != null && seekToMarker) {
      previewController?.seekTo(nextTimeline.playheadMs)
    }
  }

  fun moveMarker(
    markerId: String,
    rawPositionMs: Long,
    fromDrag: Boolean = true,
  ) {
    val current = _uiState.value
    if (current.timeline.markers.none { it.markerId == markerId }) return
    val snappedMs =
      TimelineErgonomicsHelper.applySnapIfEnabled(
        rawPositionMs = rawPositionMs.coerceAtLeast(0L),
        state = current.timeline,
        thresholdMs = current.ergonomics.inputMode.snapThresholdMs,
        snapEnabled = current.ergonomics.snapEnabled,
        includePlayhead = true,
      )
    if (!fromDrag) {
      applyOperation { state ->
        engine.updateMarker(
          state = state.timeline,
          markerId = markerId,
          positionMs = snappedMs,
        )
      }
      return
    }
    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(current)
    }
    when (val res = engine.updateMarker(current.timeline, markerId = markerId, positionMs = snappedMs)) {
      is TimelineOperationResult.Success -> {
        _uiState.update {
          it.copy(
            timeline = res.newState,
            selectedMarkerId = markerId,
            selectedClipId = null,
            activeSubPanel = EditorToolSubPanel.NONE,
            lastStatusMessage = null,
          )
        }
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(res.reason)) }
      }
    }
  }

  fun updateSelectedMarker(
    label: String? = null,
    color: MarkerColor? = null,
    notes: String? = null,
    positionMs: Long? = null,
  ) {
    val current = _uiState.value
    val marker = current.selectedMarker ?: return
    val sanitizedLabel = label?.trim()?.takeIf { it.isNotEmpty() } ?: marker.label
    applyOperation { state ->
      engine.updateMarker(
        state = state.timeline,
        markerId = marker.markerId,
        label = sanitizedLabel,
        color = color,
        notes = notes,
        positionMs = positionMs,
      )
    }
    if (positionMs != null) {
      seekPlayhead(positionMs.coerceAtLeast(0L))
    }
  }

  fun nudgeSelectedMarker(deltaMs: Long) {
    val current = _uiState.value
    val marker = current.selectedMarker ?: return
    val targetMs = (marker.positionMs + deltaMs).coerceAtLeast(0L)
    applyOperation { state ->
      engine.updateMarker(
        state = state.timeline,
        markerId = marker.markerId,
        positionMs = targetMs,
      )
    }
    seekPlayhead(targetMs)
  }

  fun snapSelectedMarkerToPlayhead() {
    val current = _uiState.value
    val marker = current.selectedMarker ?: return
    val targetMs = current.timeline.playheadMs.coerceAtLeast(0L)
    applyOperation { state ->
      engine.updateMarker(
        state = state.timeline,
        markerId = marker.markerId,
        positionMs = targetMs,
      )
    }
  }

  fun deleteMarker(markerId: String) {
    val current = _uiState.value
    if (current.timeline.markers.none { it.markerId == markerId }) return
    pushHistory(current)
    when (val res = engine.removeMarker(current.timeline, markerId)) {
      is TimelineOperationResult.Success -> {
        _uiState.update { state ->
          state.copy(
            timeline = res.newState,
            selectedMarkerId = if (state.selectedMarkerId == markerId) null else state.selectedMarkerId,
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Marcador eliminado",
          )
        }
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = false)
        persistCurrentProjectAsync()
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(res.reason)) }
      }
    }
  }

  fun deleteSelectedMarker() {
    val markerId = _uiState.value.selectedMarkerId ?: return
    deleteMarker(markerId)
  }

  fun moveSelectedClipBy(deltaMs: Long) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val targetStartMs = (clip.timelineStartMs + deltaMs).coerceAtLeast(0L)
    applyOperation { state ->
      engine.moveClip(
        state = state.timeline,
        clipId = clip.clipId,
        targetStartMs = targetStartMs,
        targetTrackId = clip.trackId,
        ripple = false,
        resolveOverlaps = true,
      )
    }
  }

  fun nudgeSelectedClipEnd(deltaMs: Long) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    trimSelectedClipEdge(
      clipId = clip.clipId,
      isStartEdge = false,
      rawTargetMs = (clip.timelineEndMs + deltaMs).coerceAtLeast(clip.timelineStartMs + TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS),
      fromDrag = false,
    )
  }

  fun updateSelectedAdjustmentOpacity(
    blendOpacity: Float,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.ADJUSTMENT) return
    updateSelectedClipColorParams(
      blendOpacity = blendOpacity.coerceIn(0f, 1f),
      fromSliderDrag = fromSliderDrag,
    )
  }

  fun updateSelectedClipLutStrength(
    lutStrength: Float,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.ADJUSTMENT) return
    updateSelectedClipColorParams(
      lutStrength = lutStrength.coerceIn(0f, 1f),
      fromSliderDrag = fromSliderDrag,
    )
  }

  fun splitAtPlayhead() {
    applyOperation { current ->
      val playhead = current.timeline.playheadMs
      val selected = current.selectedClip
      val targetId =
        when {
          selected != null &&
            playhead > selected.timelineStartMs &&
            playhead < selected.timelineEndMs -> selected.clipId
          else ->
            current.timeline.clips
              .firstOrNull { clip ->
                clip.trackId == "t_vid" &&
                  !clip.isLocked &&
                  playhead > clip.timelineStartMs &&
                  playhead < clip.timelineEndMs
              }?.clipId
              ?: current.timeline.clips
                .firstOrNull { clip ->
                  !clip.isLocked &&
                    playhead > clip.timelineStartMs &&
                    playhead < clip.timelineEndMs
                }?.clipId
              ?: current.selectedClipId
        }
      engine.splitAtPlayhead(state = current.timeline, targetClipId = targetId)
    }
  }

  fun fitSelectedAudioToMainVideo() {
    val current = _uiState.value
    val clip = current.selectedClip?.takeIf { it.kind == ClipKind.AUDIO } ?: return
    val maxSource = maxSourceDurationForClip(clip)
    val mainVideoEndMs = engine.resolveMainVideoEndMs(current.timeline)
    if (mainVideoEndMs <= 0L) {
      _uiState.update { it.copy(lastStatusMessage = "Agrega un clip de video principal primero") }
      return
    }
    if (clip.timelineEndMs == mainVideoEndMs) {
      _uiState.update {
        it.copy(lastStatusMessage = "El audio ya está sincronizado con el final del video (${formatAnchorLabel(mainVideoEndMs)})")
      }
      return
    }
    applyOperation { state ->
      engine.fitAudioClipToVideoDuration(
        state = state.timeline,
        clipId = clip.clipId,
        maxSourceDurationMs = maxSource,
      )
    }
  }

  fun splitSelectedAudioAtPlayhead() {
    applyOperation { current ->
      val playhead = current.timeline.playheadMs
      val selectedAudio =
        current.selectedClip?.takeIf { it.kind == ClipKind.AUDIO }
      val targetAudioId =
        when {
          selectedAudio != null &&
            playhead > selectedAudio.timelineStartMs &&
            playhead < selectedAudio.timelineEndMs -> selectedAudio.clipId
          else ->
            current.timeline.clips
              .firstOrNull { clip ->
                clip.kind == ClipKind.AUDIO &&
                  !clip.isLocked &&
                  playhead > clip.timelineStartMs &&
                  playhead < clip.timelineEndMs
              }?.clipId
              ?: selectedAudio?.clipId
        }
      if (targetAudioId == null) {
        TimelineOperationResult.Rejected(RejectionReason.NO_CLIP_UNDER_PLAYHEAD)
      } else {
        engine.splitAtPlayhead(state = current.timeline, targetClipId = targetAudioId)
      }
    }
  }

  fun repeatSelectedAudioToMainVideo() {
    val current = _uiState.value
    val clip = current.selectedClip?.takeIf { it.kind == ClipKind.AUDIO } ?: return
    val maxSource = maxSourceDurationForClip(clip)
    val mainVideoEndMs = engine.resolveMainVideoEndMs(current.timeline)
    if (mainVideoEndMs <= 0L) {
      _uiState.update { it.copy(lastStatusMessage = "Agrega un clip de video principal primero") }
      return
    }
    if (clip.timelineEndMs >= mainVideoEndMs) {
      _uiState.update {
        it.copy(lastStatusMessage = "El audio ya alcanza el final del video principal")
      }
      return
    }
    applyOperation { state ->
      engine.repeatAudioClipToVideoDuration(
        state = state.timeline,
        clipId = clip.clipId,
        maxSourceDurationMs = maxSource,
      )
    }
  }

  fun speedFitSelectedAudioToMainVideo() {
    val current = _uiState.value
    val clip = current.selectedClip?.takeIf { it.kind == ClipKind.AUDIO } ?: return
    val mainVideoEndMs = engine.resolveMainVideoEndMs(current.timeline)
    if (mainVideoEndMs <= 0L) {
      _uiState.update { it.copy(lastStatusMessage = "Agrega un clip de video principal primero") }
      return
    }
    applyOperation { state ->
      engine.speedFitAudioClipToVideoDuration(
        state = state.timeline,
        clipId = clip.clipId,
      )
    }
  }

  fun beginClipEditTransaction() {
    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(_uiState.value)
    }
  }

  fun endClipEditTransaction() {
    val draggedId = activeDraggedClipId
    val draggedTrackId = activeDraggedTargetTrackId
    activeDraggedClipId = null
    activeDraggedTargetTrackId = null

    if (draggedId != null) {
      val currentState = _uiState.value
      val draggedClip = currentState.timeline.clips.find { it.clipId == draggedId }
      if (draggedClip != null) {
        val finalized =
          engine.moveClip(
            state = currentState.timeline,
            clipId = draggedId,
            targetStartMs = draggedClip.timelineStartMs,
            targetTrackId = draggedTrackId ?: draggedClip.trackId,
            ripple = false,
            resolveOverlaps = true,
          )
        if (finalized is TimelineOperationResult.Success) {
          _uiState.update {
            it.copy(
              timeline = finalized.newState,
              selectedClipId = draggedId,
              lastStatusMessage = null,
            )
          }
        }
      }
    }

    val pending = pendingEditHistorySnapshot
    pendingEditHistorySnapshot = null
    if (pending != null && pending.timeline != _uiState.value.timeline) {
      historyManager.record(pending)
      val currentAfter = _uiState.value
      val modifiedClip =
        currentAfter.selectedClip?.let { cur ->
          val prevClip = pending.timeline.clips.find { it.clipId == cur.clipId }
          if (prevClip != cur) prevClip to cur else null
        }
      val touchedIds = setOfNotNull(modifiedClip?.second?.clipId, draggedId)
      _uiState.update {
        it.copy(
          executedStepMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(it.executedStepMarks, touchedIds),
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
        )
      }
      syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
      syncPreviewComposition(alsoRebuildStore = false)
      persistCurrentProjectAsync()
      if (modifiedClip != null) {
        val (prevC, nextC) = modifiedClip
        viewModelScope.launch {
          agentTriggerBus.publish(
            AgentTriggerEvent.ManualOverrideCommitted(
              clipId = nextC.clipId,
              trimmedDeltaMs = nextC.durationMs - (prevC?.durationMs ?: nextC.durationMs),
              originalDurationMs = prevC?.durationMs ?: nextC.durationMs,
              resultingDurationMs = nextC.durationMs,
              targetAspectLabel = currentAfter.canvasSpec.aspectRatioLabel,
              targetWidth = currentAfter.canvasSpec.width,
              targetHeight = currentAfter.canvasSpec.height,
              summary = "Edición manual sobre ${nextC.label}",
            ),
          )
        }
      }
    }
  }

  private fun isFreeDurationOverlayClip(
    clip: TimelineClip,
    assets: List<MediaAsset> = _uiState.value.assets,
  ): Boolean {
    val cfg = clip.videoConfig
    val isNonVideoOverlay =
      cfg != null &&
        (cfg.overlayKind == OverlayContentKind.IMAGE ||
          cfg.overlayKind == OverlayContentKind.STICKER ||
          cfg.overlayKind == OverlayContentKind.LOGO)
    if (isNonVideoOverlay) return true
    val assetType = clip.assetId?.let { id -> assets.find { it.assetId == id }?.type }
    return assetType == MediaType.IMAGE
  }

  fun maxSourceDurationForClip(clip: TimelineClip): Long {
    val hasBoundedMedia =
      (clip.kind == ClipKind.VIDEO || clip.kind == ClipKind.AUDIO) && !isFreeDurationOverlayClip(clip)
    if (!hasBoundedMedia) {
      return maxOf(clip.timelineEndMs + 10_000L, _uiState.value.timeline.totalDurationMs + 10_000L, 15_000L)
    }
    val assetDuration =
      clip.assetId?.let { id -> _uiState.value.assets.find { it.assetId == id } }?.fingerprint?.durationMs
    if (assetDuration != null && assetDuration > 0L) {
      return assetDuration.coerceAtLeast(TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS)
    }
    return maxOf(clip.sourceOutMs, clip.durationMs, TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS)
  }

  fun trimSelectedStartToPlayhead() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val playhead = current.timeline.playheadMs
    val hasMedia =
      (clip.kind == ClipKind.VIDEO || clip.kind == ClipKind.AUDIO) && !isFreeDurationOverlayClip(clip)
    val maxSource = maxSourceDurationForClip(clip)
    val safeSpeed = clip.speed.coerceAtLeast(0.1f)
    val minEnd = clip.timelineEndMs - TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS
    var minMediaStart =
      if (hasMedia) {
        val backTimelineMs = floor(clip.sourceInMs.toDouble() / safeSpeed).toLong()
        (clip.timelineStartMs - backTimelineMs).coerceAtLeast(0L)
      } else {
        0L
      }
    if (hasMedia) {
      while (
        minMediaStart < minEnd &&
        clip.sourceInMs + ((minMediaStart - clip.timelineStartMs) * clip.speed).roundToLong() < 0L
      ) {
        minMediaStart++
      }
    }
    if (playhead !in minMediaStart..minEnd) {
      _uiState.update {
        it.copy(lastStatusMessage = "Coloca el cabezal dentro del rango real del clip para fijar el inicio")
      }
      return
    }
    applyOperation { state ->
      engine.trimClip(
        state = state.timeline,
        clipId = clip.clipId,
        newStartMs = playhead,
        maxSourceDurationMs = if (hasMedia) maxSource else null,
      )
    }
  }

  fun trimSelectedEndToPlayhead() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val playhead = current.timeline.playheadMs
    val hasMedia =
      (clip.kind == ClipKind.VIDEO || clip.kind == ClipKind.AUDIO) && !isFreeDurationOverlayClip(clip)
    val minStart = clip.timelineStartMs + TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS
    val maxSource = maxSourceDurationForClip(clip)
    val safeSpeed = clip.speed.coerceAtLeast(0.1f)
    var maxEnd =
      if (hasMedia) {
        val remainingSource = (maxSource - clip.sourceOutMs).coerceAtLeast(0L)
        val deltaTimelineMs = floor(remainingSource.toDouble() / safeSpeed).toLong()
        clip.timelineEndMs + deltaTimelineMs
      } else {
        Long.MAX_VALUE
      }
    if (hasMedia) {
      while (
        maxEnd > minStart &&
        clip.sourceOutMs + ((maxEnd - clip.timelineEndMs) * clip.speed).roundToLong() > maxSource
      ) {
        maxEnd--
      }
    }
    if (playhead !in minStart..maxEnd) {
      _uiState.update {
        it.copy(lastStatusMessage = "Coloca el cabezal dentro de la duración real del clip para fijar el fin")
      }
      return
    }
    applyOperation { state ->
      engine.trimClip(
        state = state.timeline,
        clipId = clip.clipId,
        newEndMs = playhead,
        maxSourceDurationMs = if (hasMedia) maxSource else null,
      )
    }
  }

  fun updateSelectedClipTrimRange(
    startMs: Long,
    endMs: Long,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val hasMedia =
      (clip.kind == ClipKind.VIDEO || clip.kind == ClipKind.AUDIO) && !isFreeDurationOverlayClip(clip)
    val maxBound = maxSourceDurationForClip(clip)
    val safeStart = startMs.coerceIn(0L, (maxBound - TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS).coerceAtLeast(0L))
    val safeEnd = endMs.coerceIn(safeStart + TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS, maxBound)

    val opBlock: (TimelineState) -> TimelineOperationResult = { timeline ->
      if (hasMedia) {
        engine.trimClipSourceRange(
          state = timeline,
          clipId = clip.clipId,
          newSourceInMs = safeStart,
          newSourceOutMs = safeEnd,
          maxSourceDurationMs = maxBound,
        )
      } else {
        engine.trimClip(
          state = timeline,
          clipId = clip.clipId,
          newStartMs = safeStart,
          newEndMs = safeEnd,
        )
      }
    }

    if (!fromSliderDrag) {
      applyOperation { state -> opBlock(state.timeline) }
      return
    }

    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(current)
    }
    when (val result = opBlock(current.timeline)) {
      is TimelineOperationResult.Success -> {
        _uiState.update {
          it.copy(timeline = result.newState, lastStatusMessage = null)
        }
        previewController?.updateLiveVisualConfigs(result.newState, current.savedLutPresets)
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
      }
    }
  }

  fun trimSelectedClipEdge(
    clipId: String,
    isStartEdge: Boolean,
    rawTargetMs: Long,
    fromDrag: Boolean = true,
  ) {
    val current = _uiState.value
    val clip = current.timeline.clips.find { it.clipId == clipId } ?: return
    val track = current.timeline.tracks.find { it.trackId == clip.trackId }
    if (track?.isLocked == true) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.TRACK_LOCKED)) }
      return
    }
    if (clip.isLocked) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.CLIP_LOCKED)) }
      return
    }

    val snappedTarget =
      TimelineErgonomicsHelper.applySnapIfEnabled(
        rawPositionMs = rawTargetMs.coerceAtLeast(0L),
        state = current.timeline,
        thresholdMs = current.ergonomics.inputMode.snapThresholdMs,
        snapEnabled = current.ergonomics.snapEnabled,
        includePlayhead = true,
        excludeClipId = clipId,
      )

    val hasMedia =
      (clip.kind == ClipKind.VIDEO || clip.kind == ClipKind.AUDIO) && !isFreeDurationOverlayClip(clip)
    val maxSource = maxSourceDurationForClip(clip)
    val safeSpeed = clip.speed.coerceAtLeast(0.1f)
    val minAllowedStart =
      if (hasMedia) {
        val backTimelineMs = floor(clip.sourceInMs.toDouble() / safeSpeed).toLong()
        (clip.timelineStartMs - backTimelineMs).coerceAtLeast(0L)
      } else {
        0L
      }
    val maxAllowedStart =
      (clip.timelineEndMs - TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS).coerceAtLeast(minAllowedStart)
    val minAllowedEnd = clip.timelineStartMs + TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS
    val maxAllowedEnd =
      if (hasMedia) {
        val remainingSource = (maxSource - clip.sourceOutMs).coerceAtLeast(0L)
        val forwardTimelineMs = floor(remainingSource.toDouble() / safeSpeed).toLong()
        var candidateMax = (clip.timelineEndMs + forwardTimelineMs).coerceAtLeast(minAllowedEnd)
        while (
          candidateMax > minAllowedEnd &&
          clip.sourceOutMs + ((candidateMax - clip.timelineEndMs) * clip.speed).roundToLong() > maxSource
        ) {
          candidateMax--
        }
        candidateMax
      } else {
        maxOf(clip.timelineEndMs + 30_000L, current.timeline.totalDurationMs + 30_000L)
      }

    val opBlock: (TimelineState) -> TimelineOperationResult = { timeline ->
      if (isStartEdge) {
        var clampedStart = snappedTarget.coerceIn(minAllowedStart, maxAllowedStart)
        if (hasMedia) {
          while (
            clampedStart < maxAllowedStart &&
            clip.sourceInMs + ((clampedStart - clip.timelineStartMs) * clip.speed).roundToLong() < 0L
          ) {
            clampedStart++
          }
        }
        if (!hasMedia && clip.kind == ClipKind.VIDEO) {
          val nextDur = (clip.timelineEndMs - clampedStart).coerceAtLeast(TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS)
          val updated =
            timeline.clips.map { c ->
              if (c.clipId == clip.clipId) c.copy(timelineStartMs = clampedStart, sourceInMs = 0L, sourceOutMs = nextDur) else c
            }
          TimelineOperationResult.Success(timeline.copy(clips = updated.sortedBy { it.timelineStartMs }), listOf(clip.clipId))
        } else {
          engine.trimClip(
            state = timeline,
            clipId = clip.clipId,
            newStartMs = clampedStart,
            maxSourceDurationMs = if (hasMedia) maxSource else null,
            ripple = false,
          )
        }
      } else {
        var clampedEnd = snappedTarget.coerceIn(minAllowedEnd, maxAllowedEnd.coerceAtLeast(minAllowedEnd))
        if (hasMedia) {
          while (
            clampedEnd > minAllowedEnd &&
            clip.sourceOutMs + ((clampedEnd - clip.timelineEndMs) * clip.speed).roundToLong() > maxSource
          ) {
            clampedEnd--
          }
        }
        if (!hasMedia && clip.kind == ClipKind.VIDEO) {
          val nextDur = (clampedEnd - clip.timelineStartMs).coerceAtLeast(TimelineEngine.DEFAULT_MIN_CLIP_DURATION_MS)
          val updated =
            timeline.clips.map { c ->
              if (c.clipId == clip.clipId) c.copy(timelineEndMs = clampedEnd, sourceInMs = 0L, sourceOutMs = nextDur) else c
            }
          TimelineOperationResult.Success(timeline.copy(clips = updated.sortedBy { it.timelineStartMs }), listOf(clip.clipId))
        } else {
          val shouldRipple = if (clip.kind == ClipKind.ADJUSTMENT || isFreeDurationOverlayClip(clip)) false else timeline.editOptions.rippleEnabled
          engine.trimClip(
            state = timeline,
            clipId = clip.clipId,
            newEndMs = clampedEnd,
            maxSourceDurationMs = if (hasMedia) maxSource else null,
            ripple = shouldRipple,
          )
        }
      }
    }

    if (!fromDrag) {
      applyOperation { state -> opBlock(state.timeline) }
      return
    }

    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(current)
    }
    when (val result = opBlock(current.timeline)) {
      is TimelineOperationResult.Success -> {
        _uiState.update {
          it.copy(timeline = result.newState, lastStatusMessage = null)
        }
        previewController?.updateLiveVisualConfigs(result.newState, current.savedLutPresets)
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
      }
    }
  }

  fun moveClip(
    clipId: String,
    rawTargetStartMs: Long,
    targetTrackId: String? = null,
    fromDrag: Boolean = true,
  ) {
    val current = _uiState.value
    val clip = current.timeline.clips.find { it.clipId == clipId } ?: return
    val sourceTrack = current.timeline.tracks.find { it.trackId == clip.trackId }
    if (sourceTrack?.isLocked == true) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.TRACK_LOCKED)) }
      return
    }
    if (clip.isLocked) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.CLIP_LOCKED)) }
      return
    }

    val snappedStartMs =
      TimelineErgonomicsHelper.applySnapForClipMove(
        rawStartMs = rawTargetStartMs.coerceAtLeast(0L),
        clipDurationMs = clip.durationMs,
        movingClipId = clipId,
        state = current.timeline,
        thresholdMs = current.ergonomics.inputMode.snapThresholdMs,
        snapEnabled = current.ergonomics.snapEnabled,
      )

    if (!fromDrag) {
      applyOperation { state ->
        engine.moveClip(
          state = state.timeline,
          clipId = clipId,
          targetStartMs = snappedStartMs,
          targetTrackId = targetTrackId,
          ripple = false,
          resolveOverlaps = true,
        )
      }
      return
    }

    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(current)
    }
    activeDraggedClipId = clipId
    activeDraggedTargetTrackId = targetTrackId ?: clip.trackId
    when (
      val result =
        engine.moveClip(
          state = current.timeline,
          clipId = clipId,
          targetStartMs = snappedStartMs,
          targetTrackId = targetTrackId,
          ripple = false,
          resolveOverlaps = false,
        )
    ) {
      is TimelineOperationResult.Success -> {
        _uiState.update {
          it.copy(
            timeline = result.newState,
            selectedClipId = clipId,
            lastStatusMessage = null,
          )
        }
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
      }
    }
  }

  fun beginTrackReorder() {
    beginClipEditTransaction()
  }

  fun moveTrack(
    trackId: String,
    toOrderIndex: Int,
    fromDrag: Boolean = false,
  ) {
    if (!fromDrag) {
      applyOperation { state ->
        engine.moveTrack(
          state = state.timeline,
          trackId = trackId,
          toOrderIndex = toOrderIndex,
        )
      }
      return
    }
    val current = _uiState.value
    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(current)
    }
    when (
      val result =
        engine.moveTrack(
          state = current.timeline,
          trackId = trackId,
          toOrderIndex = toOrderIndex,
        )
    ) {
      is TimelineOperationResult.Success -> {
        _uiState.update {
          it.copy(
            timeline = result.newState,
            lastStatusMessage = null,
          )
        }
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
      }
    }
  }

  fun endTrackReorder() {
    endClipEditTransaction()
  }

  fun updateSelectedClipAdjustments(
    brightness: Float,
    contrast: Float,
    saturation: Float,
    rotationDegrees: Float,
    scale: Float,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val clampedBrightness = brightness.coerceIn(-0.5f, 0.5f)
    val clampedContrast = contrast.coerceIn(0.5f, 1.8f)
    val clampedSaturation = saturation.coerceIn(0.0f, 2.0f)
    val clampedRotation = rotationDegrees.coerceIn(-180f, 180f)
    val clampedScale = scale.coerceIn(0.5f, 2.0f)

    val result =
      when (clip.kind) {
        ClipKind.VIDEO ->
          engine.updateVideoTransform(current.timeline, clip.clipId) { cfg ->
            cfg.copy(
              brightness = clampedBrightness,
              contrast = clampedContrast,
              saturation = clampedSaturation,
              rotationDegrees = clampedRotation,
              scale = clampedScale,
            )
          }
        ClipKind.ADJUSTMENT ->
          engine.updateAdjustmentConfig(current.timeline, clip.clipId) { cfg ->
            cfg.copy(
              brightness = clampedBrightness,
              contrast = clampedContrast,
              saturation = clampedSaturation,
            )
          }
        else -> return
      }

    if (result !is TimelineOperationResult.Success) return

    if (fromSliderDrag) {
      if (pendingEditHistorySnapshot == null) {
        pendingEditHistorySnapshot = captureHistorySnapshot(current)
      }
      _uiState.update { it.copy(timeline = result.newState, lastStatusMessage = null) }
    } else {
      pushHistory(current)
      _uiState.update {
        it.copy(
          timeline = result.newState,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = null,
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    }
  }

  fun rotateSelectedClipBy90() {
    val clip = _uiState.value.selectedClip ?: return
    val cfg = clip.videoConfig ?: return
    val rawNext = ((cfg.rotationDegrees + 90f) % 360f + 360f) % 360f
    val normalized = if (rawNext > 180f) rawNext - 360f else rawNext
    updateSelectedClipAdjustments(
      brightness = cfg.brightness,
      contrast = cfg.contrast,
      saturation = cfg.saturation,
      rotationDegrees = normalized,
      scale = cfg.scale,
      fromSliderDrag = false,
    )
  }

  fun resetSelectedClipAdjustments() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    when (clip.kind) {
      ClipKind.VIDEO ->
        applyOperation { state ->
          engine.updateVideoTransform(state.timeline, clip.clipId) { cfg ->
            cfg.copy(
              scale = 1.0f,
              offsetX = 0.0f,
              offsetY = 0.0f,
              rotationDegrees = 0.0f,
              opacity = 1.0f,
              brightness = 0.0f,
              contrast = 1.0f,
              saturation = 1.0f,
              exposure = 0.0f,
              temperature = 0.0f,
              vignette = 0.0f,
              lutPresetId = null,
              lutStrength = 1.0f,
              tint = 0.0f,
              shadows = 0.0f,
              midtones = 0.0f,
              highlights = 0.0f,
              whites = 0.0f,
              blacks = 0.0f,
              vibrance = 0.0f,
              liftX = 0.0f,
              liftY = 0.0f,
              gammaX = 0.0f,
              gammaY = 0.0f,
              gainX = 0.0f,
              gainY = 0.0f,
              depthBlur = 0.0f,
              depthBlurRadius = ColorGradeBounds.DEFAULT_DEPTH_BLUR_RADIUS,
              depthBlurFeather = ColorGradeBounds.DEFAULT_DEPTH_BLUR_FEATHER,
              depthBlurMode = DepthBlurMaskMode.RADIAL,
              depthFocusX = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
              depthFocusY = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
              depthFocusRange = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
              chromaticAberration = 0.0f,
              glitchIntensity = 0.0f,
              vignetteRadius = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
              filmGrain = 0.0f,
              highlightGlow = 0.0f,
              sharpen = 0.0f,
              radialBlur = 0.0f,
              sCurveContrast = 0.0f,
            )
          }
        }
      ClipKind.ADJUSTMENT ->
        applyOperation { state ->
          engine.updateAdjustmentConfig(state.timeline, clip.clipId) { cfg ->
            cfg.copy(
              brightness = 0.0f,
              contrast = 1.0f,
              saturation = 1.0f,
              exposure = 0.0f,
              temperature = 0.0f,
              vignette = 0.0f,
              lutPresetId = null,
              lutStrength = 1.0f,
              tint = 0.0f,
              shadows = 0.0f,
              midtones = 0.0f,
              highlights = 0.0f,
              blendOpacity = 1.0f,
              whites = 0.0f,
              blacks = 0.0f,
              vibrance = 0.0f,
              liftX = 0.0f,
              liftY = 0.0f,
              gammaX = 0.0f,
              gammaY = 0.0f,
              gainX = 0.0f,
              gainY = 0.0f,
              depthBlur = 0.0f,
              depthBlurRadius = ColorGradeBounds.DEFAULT_DEPTH_BLUR_RADIUS,
              depthBlurFeather = ColorGradeBounds.DEFAULT_DEPTH_BLUR_FEATHER,
              depthBlurMode = DepthBlurMaskMode.RADIAL,
              depthFocusX = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
              depthFocusY = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
              depthFocusRange = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
              chromaticAberration = 0.0f,
              glitchIntensity = 0.0f,
              vignetteRadius = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
              filmGrain = 0.0f,
              highlightGlow = 0.0f,
              sharpen = 0.0f,
              radialBlur = 0.0f,
              sCurveContrast = 0.0f,
            )
          }
        }
      else -> Unit
    }
  }

  fun updateSelectedClipTransformParams(
    scale: Float? = null,
    rotationDegrees: Float? = null,
    offsetX: Float? = null,
    offsetY: Float? = null,
    opacity: Float? = null,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO) return
    val isOverlayTrack = current.timeline.tracks.find { it.trackId == clip.trackId }?.isOverlay == true
    val isOverlayClip = isOverlayTrack || (clip.videoConfig?.isOverlayContent == true)
    val minScale = if (isOverlayClip) 0.15f else 0.5f
    val maxScale = if (isOverlayClip) 3.0f else 2.0f
    val maxOffset = if (isOverlayClip) 0.95f else 0.5f
    val result =
      engine.updateVideoTransform(current.timeline, clip.clipId) { cfg ->
        cfg.copy(
          scale = (scale ?: cfg.scale).coerceIn(minScale, maxScale),
          rotationDegrees = (rotationDegrees ?: cfg.rotationDegrees).coerceIn(-180f, 180f),
          offsetX = (offsetX ?: cfg.offsetX).coerceIn(-maxOffset, maxOffset),
          offsetY = (offsetY ?: cfg.offsetY).coerceIn(-maxOffset, maxOffset),
          opacity = (opacity ?: cfg.opacity).coerceIn(0.1f, 1.0f),
        )
      }
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun updateSelectedClipCropParams(
    cropLeft: Float? = null,
    cropTop: Float? = null,
    cropRight: Float? = null,
    cropBottom: Float? = null,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO) return
    val result =
      engine.updateVideoTransform(current.timeline, clip.clipId) { cfg ->
        val nextLeft = ColorGradeBounds.clampCropLeft(cropLeft ?: cfg.cropLeft)
        val nextTop = ColorGradeBounds.clampCropTop(cropTop ?: cfg.cropTop)
        val nextRight = ColorGradeBounds.clampCropRight(cropRight ?: cfg.cropRight, nextLeft)
        val nextBottom = ColorGradeBounds.clampCropBottom(cropBottom ?: cfg.cropBottom, nextTop)
        cfg.copy(
          cropLeft = nextLeft,
          cropTop = nextTop,
          cropRight = nextRight,
          cropBottom = nextBottom,
        )
      }
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun commitViewerOverlayTransform(
    clipId: String,
    offsetX: Float? = null,
    offsetY: Float? = null,
    scale: Float? = null,
    fromDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.timeline.clips.find { it.clipId == clipId } ?: return
    if (clip.kind != ClipKind.VIDEO) return
    if (current.selectedClipId != clipId) {
      _uiState.update { it.copy(selectedClipId = clipId) }
    }
    val updatedCurrent = _uiState.value
    val result =
      engine.updateVideoTransform(updatedCurrent.timeline, clipId) { cfg ->
        cfg.copy(
          scale = (scale ?: cfg.scale).coerceIn(0.15f, 3.0f),
          offsetX = (offsetX ?: cfg.offsetX).coerceIn(-0.95f, 0.95f),
          offsetY = (offsetY ?: cfg.offsetY).coerceIn(-0.95f, 0.95f),
        )
      }
    commitInspectorMutation(updatedCurrent, result, fromSliderDrag = fromDrag)
  }

  fun updateSelectedClipColorParams(
    brightness: Float? = null,
    contrast: Float? = null,
    saturation: Float? = null,
    exposure: Float? = null,
    temperature: Float? = null,
    vignette: Float? = null,
    lutPresetId: String? = null,
    clearLutPreset: Boolean = false,
    lutStrength: Float? = null,
    tint: Float? = null,
    shadows: Float? = null,
    midtones: Float? = null,
    highlights: Float? = null,
    blendOpacity: Float? = null,
    whites: Float? = null,
    blacks: Float? = null,
    vibrance: Float? = null,
    liftX: Float? = null,
    liftY: Float? = null,
    gammaX: Float? = null,
    gammaY: Float? = null,
    gainX: Float? = null,
    gainY: Float? = null,
    depthBlur: Float? = null,
    depthBlurRadius: Float? = null,
    depthBlurFeather: Float? = null,
    depthBlurMode: DepthBlurMaskMode? = null,
    depthFocusX: Float? = null,
    depthFocusY: Float? = null,
    depthFocusRange: Float? = null,
    chromaticAberration: Float? = null,
    glitchIntensity: Float? = null,
    vignetteRadius: Float? = null,
    filmGrain: Float? = null,
    highlightGlow: Float? = null,
    sharpen: Float? = null,
    radialBlur: Float? = null,
    sCurveContrast: Float? = null,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result =
      when (clip.kind) {
        ClipKind.VIDEO ->
          engine.updateVideoTransform(current.timeline, clip.clipId) { cfg ->
            val nextLutId =
              when {
                clearLutPreset -> null
                lutPresetId != null -> lutPresetId.takeUnless { it == BuiltInLutPresets.ID_NONE }
                else -> cfg.lutPresetId
              }
            ColorGradeBounds.clampVideoColor(
              cfg.copy(
                brightness = brightness ?: cfg.brightness,
                contrast = contrast ?: cfg.contrast,
                saturation = saturation ?: cfg.saturation,
                exposure = exposure ?: cfg.exposure,
                temperature = temperature ?: cfg.temperature,
                vignette = vignette ?: cfg.vignette,
                lutPresetId = nextLutId,
                lutStrength = lutStrength ?: cfg.lutStrength,
                tint = tint ?: cfg.tint,
                shadows = shadows ?: cfg.shadows,
                midtones = midtones ?: cfg.midtones,
                highlights = highlights ?: cfg.highlights,
                whites = whites ?: cfg.whites,
                blacks = blacks ?: cfg.blacks,
                vibrance = vibrance ?: cfg.vibrance,
                liftX = liftX ?: cfg.liftX,
                liftY = liftY ?: cfg.liftY,
                gammaX = gammaX ?: cfg.gammaX,
                gammaY = gammaY ?: cfg.gammaY,
                gainX = gainX ?: cfg.gainX,
                gainY = gainY ?: cfg.gainY,
                depthBlur = depthBlur ?: cfg.depthBlur,
                depthBlurRadius = depthBlurRadius ?: cfg.depthBlurRadius,
                depthBlurFeather = depthBlurFeather ?: cfg.depthBlurFeather,
                depthBlurMode = depthBlurMode ?: cfg.depthBlurMode,
                depthFocusX = depthFocusX ?: cfg.depthFocusX,
                depthFocusY = depthFocusY ?: cfg.depthFocusY,
                depthFocusRange = depthFocusRange ?: cfg.depthFocusRange,
                chromaticAberration = chromaticAberration ?: cfg.chromaticAberration,
                glitchIntensity = glitchIntensity ?: cfg.glitchIntensity,
                vignetteRadius = vignetteRadius ?: cfg.vignetteRadius,
                filmGrain = filmGrain ?: cfg.filmGrain,
                highlightGlow = highlightGlow ?: cfg.highlightGlow,
                sharpen = sharpen ?: cfg.sharpen,
                radialBlur = radialBlur ?: cfg.radialBlur,
                sCurveContrast = sCurveContrast ?: cfg.sCurveContrast,
              ),
            )
          }
        ClipKind.ADJUSTMENT ->
          engine.updateAdjustmentConfig(current.timeline, clip.clipId) { cfg ->
            val nextLutId =
              when {
                clearLutPreset -> null
                lutPresetId != null -> lutPresetId.takeUnless { it == BuiltInLutPresets.ID_NONE }
                else -> cfg.lutPresetId
              }
            ColorGradeBounds.clampAdjustmentColor(
              cfg.copy(
                brightness = brightness ?: cfg.brightness,
                contrast = contrast ?: cfg.contrast,
                saturation = saturation ?: cfg.saturation,
                exposure = exposure ?: cfg.exposure,
                temperature = temperature ?: cfg.temperature,
                vignette = vignette ?: cfg.vignette,
                lutPresetId = nextLutId,
                lutStrength = lutStrength ?: cfg.lutStrength,
                tint = tint ?: cfg.tint,
                shadows = shadows ?: cfg.shadows,
                midtones = midtones ?: cfg.midtones,
                highlights = highlights ?: cfg.highlights,
                blendOpacity = blendOpacity ?: cfg.blendOpacity,
                whites = whites ?: cfg.whites,
                blacks = blacks ?: cfg.blacks,
                vibrance = vibrance ?: cfg.vibrance,
                liftX = liftX ?: cfg.liftX,
                liftY = liftY ?: cfg.liftY,
                gammaX = gammaX ?: cfg.gammaX,
                gammaY = gammaY ?: cfg.gammaY,
                gainX = gainX ?: cfg.gainX,
                gainY = gainY ?: cfg.gainY,
                depthBlur = depthBlur ?: cfg.depthBlur,
                depthBlurRadius = depthBlurRadius ?: cfg.depthBlurRadius,
                depthBlurFeather = depthBlurFeather ?: cfg.depthBlurFeather,
                depthBlurMode = depthBlurMode ?: cfg.depthBlurMode,
                depthFocusX = depthFocusX ?: cfg.depthFocusX,
                depthFocusY = depthFocusY ?: cfg.depthFocusY,
                depthFocusRange = depthFocusRange ?: cfg.depthFocusRange,
                chromaticAberration = chromaticAberration ?: cfg.chromaticAberration,
                glitchIntensity = glitchIntensity ?: cfg.glitchIntensity,
                vignetteRadius = vignetteRadius ?: cfg.vignetteRadius,
                filmGrain = filmGrain ?: cfg.filmGrain,
                highlightGlow = highlightGlow ?: cfg.highlightGlow,
                sharpen = sharpen ?: cfg.sharpen,
                radialBlur = radialBlur ?: cfg.radialBlur,
                sCurveContrast = sCurveContrast ?: cfg.sCurveContrast,
              ),
            )
          }
        else -> return
      }
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun applyEffectChainPreset(chainId: String) {
    val chain = BuiltInEffectCatalog.findChainById(chainId) ?: return
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result =
      when (clip.kind) {
        ClipKind.VIDEO ->
          engine.updateVideoTransform(current.timeline, clip.clipId) { cfg ->
            chain.applyToVideoConfig(cfg)
          }
        ClipKind.ADJUSTMENT ->
          engine.updateAdjustmentConfig(current.timeline, clip.clipId) { cfg ->
            chain.applyToAdjustmentConfig(cfg)
          }
        else -> return
      }
    commitInspectorMutation(current, result, fromSliderDrag = false)
    _uiState.update { it.copy(lastStatusMessage = "Cadena aplicada: ${chain.name}") }
  }

  fun applyLutPresetToSelected(presetId: String, strength: Float? = null) {
    val isNone = presetId == BuiltInLutPresets.ID_NONE
    val clip = _uiState.value.selectedClip ?: return
    val existingStrength =
      when (clip.kind) {
        ClipKind.VIDEO -> clip.videoConfig?.lutStrength ?: 1.0f
        ClipKind.ADJUSTMENT -> clip.adjustmentConfig?.lutStrength ?: 1.0f
        else -> 1.0f
      }
    val nextStrength = strength ?: if (existingStrength <= 0.02f) 1.0f else existingStrength
    updateSelectedClipColorParams(
      lutPresetId = if (isNone) null else presetId,
      clearLutPreset = isNone,
      lutStrength = if (isNone) 1.0f else nextStrength,
      fromSliderDrag = false,
    )
  }

  fun applyCinemaLookPreset(lookId: String) {
    val look = com.example.core.model.CinemaLookLibrary.findById(lookId) ?: return
    val current = _uiState.value
    val playheadMs = current.timeline.playheadMs
    val targetClip =
      current.selectedClip?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.ADJUSTMENT }
        ?: current.timeline.clips
          .filter { (it.kind == ClipKind.VIDEO || it.kind == ClipKind.ADJUSTMENT) && playheadMs in it.timelineStartMs until it.timelineEndMs }
          .firstOrNull { it.kind == ClipKind.ADJUSTMENT }
        ?: current.timeline.clips
          .filter { it.kind == ClipKind.VIDEO && playheadMs in it.timelineStartMs until it.timelineEndMs }
          .firstOrNull()
        ?: current.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO || it.kind == ClipKind.ADJUSTMENT }
    if (targetClip == null) {
      _uiState.update { it.copy(lastStatusMessage = "Añade un clip de vídeo para aplicar ${look.name}") }
      return
    }
    val result =
      when (targetClip.kind) {
        ClipKind.VIDEO ->
          engine.updateVideoTransform(current.timeline, targetClip.clipId) { cfg ->
            look.applyToVideoConfig(cfg)
          }
        ClipKind.ADJUSTMENT ->
          engine.updateAdjustmentConfig(current.timeline, targetClip.clipId) { cfg ->
            look.applyToAdjustmentConfig(cfg)
          }
        else -> return
      }
    if (result is TimelineOperationResult.Success) {
      pushHistory(current)
      val nextMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(current.executedStepMarks, setOf(targetClip.clipId))
      _uiState.update { state ->
        state.copy(
          timeline = result.newState,
          selectedClipId = targetClip.clipId,
          executedStepMarks = nextMarks,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Look aplicado: ${look.name}",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    } else if (result is TimelineOperationResult.Rejected) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
    }
  }

  fun applyCaptionTemplate(
    templateId: String,
    applyToAll: Boolean = false,
  ) {
    val template = com.example.core.model.CaptionAndTitleLibrary.findById(templateId) ?: return
    val current = _uiState.value
    val selectedSubtitle = current.selectedClip?.takeIf { it.kind == ClipKind.SUBTITLE }
    val subtitleAtPlayhead =
      current.timeline.clips.firstOrNull {
        it.kind == ClipKind.SUBTITLE && current.timeline.playheadMs in it.timelineStartMs until it.timelineEndMs
      }
    val anySubtitle = current.timeline.clips.firstOrNull { it.kind == ClipKind.SUBTITLE }

    if (applyToAll && anySubtitle != null) {
      pushHistory(current)
      val nextTimeline = SubtitleBatchEngine.applyStylePreset(current.timeline, template.stylePreset)
      _uiState.update { state ->
        state.copy(
          timeline = nextTimeline,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Estilo aplicado a todos: ${template.name}",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
      return
    }

    val targetSubtitle = selectedSubtitle ?: subtitleAtPlayhead ?: anySubtitle
    if (targetSubtitle != null) {
      val result =
        engine.updateSubtitleClip(current.timeline, targetSubtitle.clipId) { existing ->
          template.stylePreset.toSubtitleConfig(existing.text.ifBlank { template.samplePreviewText })
        }
      if (result is TimelineOperationResult.Success) {
        pushHistory(current)
        _uiState.update { state ->
          state.copy(
            timeline = result.newState,
            selectedClipId = targetSubtitle.clipId,
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Plantilla aplicada: ${template.name}",
          )
        }
        syncPreviewComposition()
        persistCurrentProjectAsync()
      } else if (result is TimelineOperationResult.Rejected) {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
      }
      return
    }

    // If timeline has no subtitle clips yet, insert a styled sample caption at playhead in one Undo step
    val anchorMs = current.timeline.playheadMs.coerceAtLeast(0L)
    val (preparedTimeline, resolvedTrackId) =
      resolveTargetTrackAndState(
        initialState = current.timeline,
        preferredTrackId = null,
        type = TrackType.SUBTITLE,
        isOverlay = false,
        startMs = anchorMs,
        durationMs = 3_000L,
      )
    val clipId = "clip_sub_${UUID.randomUUID().toString().take(6)}"
    val newClip =
      TimelineClip(
        clipId = clipId,
        trackId = resolvedTrackId,
        kind = ClipKind.SUBTITLE,
        label = template.samplePreviewText.take(24),
        timelineStartMs = anchorMs,
        timelineEndMs = anchorMs + 3_000L,
        subtitleConfig = template.stylePreset.toSubtitleConfig(template.samplePreviewText),
      )
    val inserted = engine.insertClip(preparedTimeline, newClip, ripple = false)
    if (inserted is TimelineOperationResult.Success) {
      pushHistory(current)
      _uiState.update { state ->
        state.copy(
          timeline = inserted.newState,
          selectedClipId = clipId,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Subtítulo añadido: ${template.name}",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    }
  }

  fun insertGraphicOverlayPreset(
    overlayId: String,
    closeSheetOnInsert: Boolean = false,
  ) {
    val preset = com.example.core.model.GraphicOverlayLibrary.findById(overlayId) ?: return
    val current = _uiState.value
    val insertAnchor = current.timeline.playheadMs.coerceAtLeast(0L)
    insertOverlayClipInternal(
      asset = null,
      label = preset.title,
      durationMs = preset.defaultDurationMs,
      overlayKind = if (preset.isLogo) OverlayContentKind.LOGO else OverlayContentKind.STICKER,
      stickerId = preset.id,
      targetTrackId = null,
      anchorMs = insertAnchor,
      keepSheetOpen = !closeSheetOnInsert && current.activeSheet == EditorToolSheet.STUDIO_LIBRARY,
    )
  }

  fun applyMotionPreset(presetId: String) {
    val preset = com.example.core.model.MotionPresetLibrary.findById(presetId) ?: return
    val current = _uiState.value
    val playheadMs = current.timeline.playheadMs
    val targetClip =
      current.selectedClip?.takeIf { it.kind == ClipKind.VIDEO }
        ?: current.timeline.clips.firstOrNull {
          it.kind == ClipKind.VIDEO && playheadMs in it.timelineStartMs until it.timelineEndMs
        }
        ?: current.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO }
    if (targetClip == null) {
      _uiState.update { it.copy(lastStatusMessage = "Añade un clip de vídeo para aplicar ${preset.title}") }
      return
    }
    val generated =
      preset.generateKeyframes(
        clipDurationMs = targetClip.durationMs,
        keyframePrefix = "${targetClip.clipId}_${preset.id}",
      )
    val result = engine.replaceKeyframes(current.timeline, targetClip.clipId, generated)
    if (result is TimelineOperationResult.Success) {
      pushHistory(current)
      _uiState.update { state ->
        state.copy(
          timeline = result.newState,
          selectedClipId = targetClip.clipId,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Movimiento aplicado: ${preset.title} (Bézier)",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    } else if (result is TimelineOperationResult.Rejected) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
    }
  }

  fun saveCustomLutPreset(name: String) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val effective =
      when (clip.kind) {
        ClipKind.VIDEO ->
          clip.videoConfig?.let { BuiltInLutPresets.resolveEffectiveColor(it, current.savedLutPresets) }
        ClipKind.ADJUSTMENT ->
          clip.adjustmentConfig?.let { BuiltInLutPresets.resolveEffectiveColor(it, current.savedLutPresets) }
        else -> null
      } ?: return

    val cleanName = name.trim().ifBlank { "Mi LUT ${current.savedLutPresets.size + 1}" }
    val shortCode =
      cleanName
        .uppercase()
        .filter { it.isLetterOrDigit() }
        .take(4)
        .ifBlank { "USER" }

    val stage =
      com.example.core.model.ColorGradeStageParams(
        brightness = effective.brightness,
        exposure = effective.exposure,
        contrast = effective.contrast,
        saturation = effective.saturation,
        temperature = effective.temperature,
        tint = effective.tint,
        shadows = effective.shadows,
        midtones = effective.midtones,
        highlights = effective.highlights,
        whites = effective.whites,
        blacks = effective.blacks,
        vibrance = effective.vibrance,
        liftX = effective.liftX,
        liftY = effective.liftY,
        gammaX = effective.gammaX,
        gammaY = effective.gammaY,
        gainX = effective.gainX,
        gainY = effective.gainY,
      )

    fun swatchArgb(r0: Double, g0: Double, b0: Double): Long {
      val (rr, gg, bb) = ColorGradingEngine.applyBaseAdjustmentsToRgb(r0, g0, b0, stage)
      val ri = (rr * 255.0).toInt().coerceIn(0, 255)
      val gi = (gg * 255.0).toInt().coerceIn(0, 255)
      val bi = (bb * 255.0).toInt().coerceIn(0, 255)
      return (0xFFL shl 24) or (ri.toLong() shl 16) or (gi.toLong() shl 8) or bi.toLong()
    }

    val newPreset =
      LutPreset(
        id = "custom_lut_${UUID.randomUUID().toString().take(8)}",
        name = cleanName,
        shortCode = shortCode,
        category = "Personal",
        brightness = effective.brightness,
        contrast = effective.contrast,
        saturation = effective.saturation,
        exposure = effective.exposure,
        temperature = effective.temperature,
        vignette = effective.vignette,
        shadowColorArgb = swatchArgb(0.14, 0.16, 0.22),
        midtoneColorArgb = swatchArgb(0.45, 0.48, 0.52),
        highlightColorArgb = swatchArgb(0.84, 0.86, 0.90),
        tint = effective.tint,
        shadows = effective.shadows,
        midtones = effective.midtones,
        highlights = effective.highlights,
        whites = effective.whites,
        blacks = effective.blacks,
        vibrance = effective.vibrance,
        liftX = effective.liftX,
        liftY = effective.liftY,
        gammaX = effective.gammaX,
        gammaY = effective.gammaY,
        gainX = effective.gainX,
        gainY = effective.gainY,
        isCustom = true,
      )
    val nextSaved = current.savedLutPresets + newPreset
    BuiltInLutPresets.syncCustomPresets(nextSaved)
    _uiState.update {
      it.copy(
        savedLutPresets = nextSaved,
        lastStatusMessage = "Preset LUT guardado: $cleanName",
      )
    }
    persistCurrentProjectAsync()
  }

  fun deleteCustomLutPreset(presetId: String) {
    val current = _uiState.value
    if (current.savedLutPresets.none { it.id == presetId }) return
    val nextSaved = current.savedLutPresets.filterNot { it.id == presetId }
    BuiltInLutPresets.syncCustomPresets(nextSaved)
    val cleanedClips =
      current.timeline.clips.map { clip ->
        when (clip.kind) {
          ClipKind.VIDEO ->
            if (clip.videoConfig?.lutPresetId == presetId) {
              clip.copy(videoConfig = clip.videoConfig.copy(lutPresetId = null))
            } else {
              clip
            }
          ClipKind.ADJUSTMENT ->
            if (clip.adjustmentConfig?.lutPresetId == presetId) {
              clip.copy(adjustmentConfig = clip.adjustmentConfig.copy(lutPresetId = null))
            } else {
              clip
            }
          else -> clip
        }
      }
    _uiState.update {
      it.copy(
        savedLutPresets = nextSaved,
        timeline = it.timeline.copy(clips = cleanedClips),
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun updateSelectedClipAudioParams(
    volume: Float? = null,
    pan: Float? = null,
    fadeInMs: Long? = null,
    fadeOutMs: Long? = null,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val baseVol =
      when (clip.kind) {
        ClipKind.VIDEO -> clip.videoConfig?.volume ?: 1.0f
        ClipKind.AUDIO -> clip.audioConfig?.volume ?: 1.0f
        else -> return
      }
    val basePan =
      when (clip.kind) {
        ClipKind.AUDIO -> clip.audioConfig?.pan ?: 0.0f
        else -> 0.0f
      }
    val baseFadeIn =
      when (clip.kind) {
        ClipKind.VIDEO -> clip.videoConfig?.fadeInMs ?: 0L
        ClipKind.AUDIO -> clip.audioConfig?.fadeInMs ?: 0L
      }
    val baseFadeOut =
      when (clip.kind) {
        ClipKind.VIDEO -> clip.videoConfig?.fadeOutMs ?: 0L
        ClipKind.AUDIO -> clip.audioConfig?.fadeOutMs ?: 0L
      }
    val result =
      engine.updateClipAudioPanAndMix(
        state = current.timeline,
        clipId = clip.clipId,
        volume = volume ?: baseVol,
        pan = pan ?: basePan,
        fadeInMs = fadeInMs ?: baseFadeIn,
        fadeOutMs = fadeOutMs ?: baseFadeOut,
      )
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun updateSelectedClipSpeed(speed: Float, fromSliderDrag: Boolean = false) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.updateClipSpeed(current.timeline, clip.clipId, speed)
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun updateSelectedClipSpeedCurve(
    speedCurve: List<SpeedCurvePoint>,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.updateClipSpeedCurve(current.timeline, clip.clipId, speedCurve)
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun applySelectedSpeedRampPreset(presetId: String) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.AUDIO) return
    val result =
      when (presetId) {
        "normal" -> engine.updateClipSpeed(current.timeline, clip.clipId, 1.0f)
        "pulse" ->
          engine.updateClipSpeedCurve(
            current.timeline,
            clip.clipId,
            SpeedCurveEngine.presetRampFastMiddle(peakSpeed = 2.4f, edgeSpeed = 0.65f),
          )
        "hero" ->
          engine.updateClipSpeedCurve(
            current.timeline,
            clip.clipId,
            listOf(
              SpeedCurvePoint(0.0f, 2.0f),
              SpeedCurvePoint(0.45f, 0.55f),
              SpeedCurvePoint(1.0f, 1.6f),
            ),
          )
        "bullet" ->
          engine.updateClipSpeedCurve(
            current.timeline,
            clip.clipId,
            listOf(
              SpeedCurvePoint(0.0f, 0.5f),
              SpeedCurvePoint(0.5f, 3.0f),
              SpeedCurvePoint(1.0f, 0.5f),
            ),
          )
        else -> return
      }
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun setSelectedClipPreserveAudioPitch(preservePitch: Boolean) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.setClipPreserveAudioPitch(current.timeline, clip.clipId, preservePitch)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun openTransitionCutEditor(leftClipId: String, rightClipId: String) {
    val current = _uiState.value
    val left = current.timeline.clips.find { it.clipId == leftClipId } ?: return
    val right = current.timeline.clips.find { it.clipId == rightClipId } ?: return
    if (left.kind != ClipKind.VIDEO || right.kind != ClipKind.VIDEO) return
    val maxDur = minOf(left.durationMs, right.durationMs, 2_500L).coerceAtLeast(100L)
    val existing = left.videoConfig?.transitionOut ?: right.videoConfig?.transitionIn
    _uiState.update {
      it.copy(
        selectedTransitionCut =
          SelectedTransitionCut(
            leftClipId = leftClipId,
            rightClipId = rightClipId,
            currentTransition = existing,
            maxDurationMs = maxDur,
          ),
      )
    }
  }

  fun dismissTransitionCutEditor() {
    _uiState.update { it.copy(selectedTransitionCut = null) }
  }

  fun applyTransitionAtCut(type: TransitionType?, durationMs: Long) {
    val current = _uiState.value
    val cut = current.selectedTransitionCut ?: return
    val transition =
      type?.let {
        ClipTransition(type = it, durationMs = durationMs.coerceIn(100L, cut.maxDurationMs))
      }
    val result = engine.setTransitionAtCut(current.timeline, cut.leftClipId, cut.rightClipId, transition)
    commitInspectorMutation(current, result, fromSliderDrag = false)
    _uiState.update { it.copy(selectedTransitionCut = null) }
  }

  fun commitViewerSubtitleTransform(
    clipId: String,
    horizontalOffsetNormalized: Float? = null,
    verticalOffsetNormalized: Float? = null,
    fontSizeSp: Float? = null,
    fromDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.timeline.clips.find { it.clipId == clipId } ?: return
    if (clip.kind != ClipKind.SUBTITLE) return
    if (current.selectedClipId != clipId) {
      _uiState.update { it.copy(selectedClipId = clipId) }
    }
    val updatedCurrent = _uiState.value
    val result =
      engine.updateSubtitleClip(updatedCurrent.timeline, clipId) { cfg ->
        cfg.copy(
          horizontalOffsetNormalized =
            (horizontalOffsetNormalized ?: cfg.horizontalOffsetNormalized).coerceIn(-0.45f, 0.45f),
          verticalOffsetNormalized =
            (verticalOffsetNormalized ?: cfg.verticalOffsetNormalized).coerceIn(-0.45f, 0.45f),
          fontSizeSp = (fontSizeSp ?: cfg.fontSizeSp).coerceIn(12f, 48f),
        )
      }
    commitInspectorMutation(updatedCurrent, result, fromSliderDrag = fromDrag)
  }

  fun updateSelectedSubtitleInline(
    text: String? = null,
    fontSizeSp: Float? = null,
    alignment: SubtitleAlignment? = null,
    fromSliderDrag: Boolean = false,
    fontFamily: String? = null,
    textColorHex: String? = null,
    backgroundColorHex: String? = null,
    outlineColorHex: String? = null,
    outlineWidthDp: Float? = null,
    verticalOffsetNormalized: Float? = null,
    animation: SubtitleAnimation? = null,
    horizontalOffsetNormalized: Float? = null,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.SUBTITLE) return
    val result =
      engine.updateSubtitleClip(current.timeline, clip.clipId) { cfg ->
        cfg.copy(
          text = text ?: cfg.text,
          fontFamily = fontFamily ?: cfg.fontFamily,
          fontSizeSp = (fontSizeSp ?: cfg.fontSizeSp).coerceIn(12f, 48f),
          textColorHex = textColorHex ?: cfg.textColorHex,
          backgroundColorHex = backgroundColorHex ?: cfg.backgroundColorHex,
          outlineColorHex = outlineColorHex ?: cfg.outlineColorHex,
          outlineWidthDp = (outlineWidthDp ?: cfg.outlineWidthDp).coerceIn(0f, 8f),
          alignment = alignment ?: cfg.alignment,
          verticalOffsetNormalized =
            (verticalOffsetNormalized ?: cfg.verticalOffsetNormalized).coerceIn(-0.45f, 0.45f),
          horizontalOffsetNormalized =
            (horizontalOffsetNormalized ?: cfg.horizontalOffsetNormalized).coerceIn(-0.45f, 0.45f),
          animation = animation ?: cfg.animation,
        )
      }
    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun updateSelectedSubtitleTiming(newStartMs: Long, newEndMs: Long) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.SUBTITLE) return
    val result = engine.updateSubtitleTiming(current.timeline, clip.clipId, newStartMs, newEndMs)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun splitSelectedSubtitle() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.SUBTITLE) return
    val result = engine.splitSubtitleClip(current.timeline, clip.clipId)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun mergeSelectedSubtitleWithNext() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.SUBTITLE) return
    val result = engine.mergeAdjacentSubtitles(current.timeline, clip.clipId)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun autoGenerateSubtitlesForTimeline(seedTranscript: String = "") {
    val current = _uiState.value
    val subTrack =
      current.timeline.tracks.firstOrNull { it.type == TrackType.SUBTITLE }
        ?: Track(trackId = "t_sub", type = TrackType.SUBTITLE, order = 2, name = "Subtítulos")
    val ensuredTimeline =
      if (current.timeline.tracks.any { it.trackId == subTrack.trackId }) {
        current.timeline
      } else {
        current.timeline.copy(tracks = current.timeline.tracks + subTrack)
      }

    val videoBounds =
      ensuredTimeline.clips
        .filter { it.isEnabled && (it.kind == ClipKind.VIDEO || it.kind == ClipKind.AUDIO) }
        .sortedBy { it.timelineStartMs }
        .map { it.timelineStartMs to it.timelineEndMs }

    val baseSpans =
      if (videoBounds.isNotEmpty()) {
        videoBounds
      } else {
        listOf(0L to maxOf(4_500L, ensuredTimeline.totalDurationMs))
      }

    val silences = current.detectedSilences
    val spokenIntervals = mutableListOf<Pair<Long, Long>>()
    for ((spanStart, spanEnd) in baseSpans) {
      var cursor = spanStart
      val overlappingSilences =
        silences.filter { it.endMs > spanStart && it.startMs < spanEnd }.sortedBy { it.startMs }
      for (silence in overlappingSilences) {
        val segEnd = silence.startMs.coerceIn(cursor, spanEnd)
        if (segEnd - cursor >= 400L) {
          splitIntoReadableCaptionWindows(cursor, segEnd, spokenIntervals)
        }
        cursor = maxOf(cursor, silence.endMs)
      }
      if (spanEnd - cursor >= 400L) {
        splitIntoReadableCaptionWindows(cursor, spanEnd, spokenIntervals)
      }
    }

    if (spokenIntervals.isEmpty()) return

    val style = current.savedSubtitleStyles.firstOrNull() ?: BuiltInSubtitleStyles.CLASSIC_CINEMA
    val generated =
      SubtitleBatchEngine.generateAutoSubtitlesForIntervals(
        trackId = subTrack.trackId,
        intervals = spokenIntervals,
        style = style,
        seedTranscript = seedTranscript,
      )
    if (generated.isEmpty()) return

    val updatedTimeline = SubtitleBatchEngine.replaceTrackSubtitles(ensuredTimeline, subTrack.trackId, generated)
    pushHistory(current)
    _uiState.update {
      it.copy(
        timeline = updatedTimeline,
        selectedClipId = generated.first().clipId,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = "Generados ${generated.size} bloques de subtítulo editables",
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  private fun splitIntoReadableCaptionWindows(
    startMs: Long,
    endMs: Long,
    out: MutableList<Pair<Long, Long>>,
  ) {
    val maxWindowMs = 2_600L
    var cursor = startMs
    while (cursor < endMs) {
      val nextEnd = minOf(endMs, cursor + maxWindowMs)
      if (nextEnd - cursor >= 400L) {
        out += cursor to nextEnd
      }
      cursor = nextEnd + 80L
    }
  }

  fun resetInspectorCategory(tab: InspectorTab) {
    val clip = _uiState.value.selectedClip ?: return
    when (tab) {
      InspectorTab.TRANSFORM ->
        updateSelectedClipTransformParams(
          scale = 1.0f,
          rotationDegrees = 0.0f,
          offsetX = 0.0f,
          offsetY = 0.0f,
          opacity = 1.0f,
          fromSliderDrag = false,
        )
      InspectorTab.COLOR_LUT ->
        updateSelectedClipColorParams(
          brightness = 0.0f,
          contrast = 1.0f,
          saturation = 1.0f,
          exposure = 0.0f,
          temperature = 0.0f,
          vignette = 0.0f,
          clearLutPreset = true,
          lutStrength = 1.0f,
          tint = 0.0f,
          shadows = 0.0f,
          midtones = 0.0f,
          highlights = 0.0f,
          blendOpacity = 1.0f,
          whites = 0.0f,
          blacks = 0.0f,
          vibrance = 0.0f,
          liftX = 0.0f,
          liftY = 0.0f,
          gammaX = 0.0f,
          gammaY = 0.0f,
          gainX = 0.0f,
          gainY = 0.0f,
          depthBlur = 0.0f,
          depthBlurRadius = ColorGradeBounds.DEFAULT_DEPTH_BLUR_RADIUS,
          depthBlurFeather = ColorGradeBounds.DEFAULT_DEPTH_BLUR_FEATHER,
          depthBlurMode = DepthBlurMaskMode.RADIAL,
          depthFocusX = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
          depthFocusY = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
          depthFocusRange = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
          chromaticAberration = 0.0f,
          glitchIntensity = 0.0f,
          vignetteRadius = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
          filmGrain = 0.0f,
          highlightGlow = 0.0f,
          sharpen = 0.0f,
          radialBlur = 0.0f,
          sCurveContrast = 0.0f,
          fromSliderDrag = false,
        )
      InspectorTab.AUDIO ->
        updateSelectedClipAudioParams(
          volume = 1.0f,
          pan = 0.0f,
          fadeInMs = 0L,
          fadeOutMs = 0L,
          fromSliderDrag = false,
        )
      InspectorTab.SPEED_SUBTITLES ->
        when (clip.kind) {
          ClipKind.VIDEO, ClipKind.AUDIO -> {
            val current = _uiState.value
            val result = engine.updateClipSpeed(current.timeline, clip.clipId, 1.0f, preserveAudioPitch = true)
            commitInspectorMutation(current, result, fromSliderDrag = false)
          }
          ClipKind.SUBTITLE ->
            updateSelectedSubtitleInline(
              fontSizeSp = 20f,
              alignment = SubtitleAlignment.BOTTOM_CENTER,
              fromSliderDrag = false,
              fontFamily = "sans-serif",
              textColorHex = "#FFFFFF",
              backgroundColorHex = "#80000000",
              outlineColorHex = "#CC000000",
              outlineWidthDp = 2.0f,
              verticalOffsetNormalized = 0.0f,
              animation = SubtitleAnimation.NONE,
            )
          ClipKind.ADJUSTMENT -> Unit
        }
    }
  }

  private fun commitInspectorMutation(
    beforeState: TimelineSkeletonUiState,
    result: TimelineOperationResult,
    fromSliderDrag: Boolean,
  ) {
    when (result) {
      is TimelineOperationResult.Success -> {
        if (fromSliderDrag) {
          if (pendingEditHistorySnapshot == null) {
            pendingEditHistorySnapshot = captureHistorySnapshot(beforeState)
          }
          _uiState.update { it.copy(timeline = result.newState, lastStatusMessage = null) }
          previewController?.updateLiveVisualConfigs(result.newState, beforeState.savedLutPresets)
        } else {
          pushHistory(beforeState)
          val touched = result.affectedClipIds.toSet()
          _uiState.update {
            it.copy(
              timeline = result.newState,
              executedStepMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(it.executedStepMarks, touched),
              canUndo = historyManager.canUndo,
              canRedo = historyManager.canRedo,
              undoStepsCount = historyManager.undoCount,
              redoStepsCount = historyManager.redoCount,
              lastStatusMessage = null,
            )
          }
          syncPreviewComposition()
          persistCurrentProjectAsync()
        }
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(result.reason)) }
      }
    }
  }

  fun toggleRippleEnabled() {
    _uiState.update { state ->
      val nextEnabled = !state.timeline.editOptions.rippleEnabled
      state.copy(timeline = engine.setRippleEnabled(state.timeline, nextEnabled))
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = false)
  }

  fun cycleRippleScope() {
    _uiState.update { state ->
      val nextScope =
        when (state.timeline.editOptions.rippleScope) {
          RippleScope.SAME_TRACK -> RippleScope.ALL_TRACKS
          RippleScope.ALL_TRACKS -> RippleScope.SAME_TRACK
        }
      state.copy(timeline = engine.setRippleScope(state.timeline, nextScope))
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = false)
  }

  fun toggleSelectedClipEnabled() {
    val clipId = _uiState.value.selectedClipId ?: return
    applyOperation { current -> engine.toggleClipEnabled(current.timeline, clipId) }
  }

  fun toggleSelectedClipMuted() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val track = current.timeline.tracks.find { it.trackId == clip.trackId }
    if (track?.isLocked == true) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.TRACK_LOCKED)) }
      return
    }
    if (clip.isLocked) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.CLIP_LOCKED)) }
      return
    }
    val (curVol, fadeInMs, fadeOutMs) =
      when (clip.kind) {
        ClipKind.VIDEO -> {
          val cfg = clip.videoConfig ?: VideoClipConfig()
          Triple(cfg.volume, cfg.fadeInMs, cfg.fadeOutMs)
        }
        ClipKind.AUDIO -> {
          val cfg = clip.audioConfig ?: AudioClipConfig()
          Triple(cfg.volume, cfg.fadeInMs, cfg.fadeOutMs)
        }
        else -> return
      }
    val nextVolume =
      if (curVol > 0.001f) {
        lastNonZeroClipVolumes[clip.clipId] = curVol
        0f
      } else {
        (lastNonZeroClipVolumes[clip.clipId] ?: 1.0f).coerceIn(0.05f, 2.0f)
      }
    applyOperation { state ->
      engine.updateClipAudioMix(
        state = state.timeline,
        clipId = clip.clipId,
        volume = nextVolume,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
      )
    }
  }

  fun updateSelectedClipVolumeQuick(
    volume: Float,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val track = current.timeline.tracks.find { it.trackId == clip.trackId }
    if (track?.isLocked == true) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.TRACK_LOCKED)) }
      return
    }
    if (clip.isLocked) {
      _uiState.update { it.copy(lastStatusMessage = mapRejectionReason(RejectionReason.CLIP_LOCKED)) }
      return
    }
    val (fadeInMs, fadeOutMs) =
      when (clip.kind) {
        ClipKind.VIDEO -> {
          val cfg = clip.videoConfig ?: VideoClipConfig()
          cfg.fadeInMs to cfg.fadeOutMs
        }
        ClipKind.AUDIO -> {
          val cfg = clip.audioConfig ?: AudioClipConfig()
          cfg.fadeInMs to cfg.fadeOutMs
        }
        else -> return
      }
    val clampedVol = volume.coerceIn(0f, 2f)
    if (clampedVol > 0.001f) {
      lastNonZeroClipVolumes[clip.clipId] = clampedVol
    }
    if (!fromSliderDrag) {
      applyOperation { state ->
        engine.updateClipAudioMix(
          state = state.timeline,
          clipId = clip.clipId,
          volume = clampedVol,
          fadeInMs = fadeInMs,
          fadeOutMs = fadeOutMs,
        )
      }
      return
    }
    if (pendingEditHistorySnapshot == null) {
      pendingEditHistorySnapshot = captureHistorySnapshot(current)
    }
    val result =
      engine.updateClipAudioMix(
        state = current.timeline,
        clipId = clip.clipId,
        volume = clampedVol,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
      )
    if (result is TimelineOperationResult.Success) {
      _uiState.update { it.copy(timeline = result.newState, lastStatusMessage = null) }
      syncPreviewComposition()
    }
  }

  fun deleteSelectedClip() {
    val clipId = _uiState.value.selectedClipId ?: return
    applyOperation { current -> engine.deleteClip(current.timeline, clipId) }
  }

  fun duplicateSelectedClip() {
    val current = _uiState.value
    val clipId = current.selectedClipId ?: return
    when (val result = engine.duplicateClip(current.timeline, clipId)) {
      is TimelineOperationResult.Success -> {
        pushHistory(current)
        val duplicatedId = result.affectedClipIds.firstOrNull() ?: current.selectedClipId
        val nextMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(current.executedStepMarks, setOf(clipId))
        _uiState.value =
          current.copy(
            timeline = result.newState,
            selectedClipId = duplicatedId,
            executedStepMarks = nextMarks,
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = null,
          )
        syncPreviewComposition()
        persistCurrentProjectAsync()
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update {
          it.copy(lastStatusMessage = mapRejectionReason(result.reason))
        }
      }
    }
  }

  fun duplicateTrack(trackId: String) {
    val current = _uiState.value
    val sourceTrack = current.timeline.tracks.find { it.trackId == trackId } ?: return
    when (val result = engine.duplicateTrack(current.timeline, trackId = trackId, duplicateClips = true)) {
      is TimelineOperationResult.Success -> {
        pushHistory(current)
        val sourceClipIds = current.timeline.clips.filter { it.trackId == trackId }.mapTo(mutableSetOf()) { it.clipId }
        val nextMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(current.executedStepMarks, sourceClipIds)
        val firstCreatedClipId = result.affectedClipIds.firstOrNull()
        _uiState.value =
          current.copy(
            timeline = result.newState,
            selectedClipId = firstCreatedClipId ?: current.selectedClipId,
            executedStepMarks = nextMarks,
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Pista duplicada: ${sourceTrack.name}",
          )
        syncPreviewComposition()
        persistCurrentProjectAsync()
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update {
          it.copy(lastStatusMessage = mapRejectionReason(result.reason))
        }
      }
    }
  }

  fun addMarkerAtPlayhead(defaultLabelPrefix: String) {
    val current = _uiState.value
    pushHistory(current)
    val markerIndex = current.timeline.markers.size + 1
    val colors = MarkerColor.entries
    val nextColor = colors[(markerIndex - 1) % colors.size]
    val nextTimeline =
      engine.addMarker(
        state = current.timeline,
        positionMs = current.timeline.playheadMs,
        label = "$defaultLabelPrefix $markerIndex",
        color = nextColor,
      )
    _uiState.update { state ->
      state.copy(
        timeline = nextTimeline,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = null,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = false)
    persistCurrentProjectAsync()
  }

  fun jumpToPreviousMarker() {
    val marker = engine.findPreviousMarker(_uiState.value.timeline) ?: return
    seekPlayhead(marker.positionMs)
  }

  fun jumpToNextMarker() {
    val marker = engine.findNextMarker(_uiState.value.timeline) ?: return
    seekPlayhead(marker.positionMs)
  }

  fun undo() {
    val current = _uiState.value
    val previous = historyManager.undo(captureHistorySnapshot(current)) ?: return
    applyRestoredHistorySnapshot(previous, invalidateMarks = true)
  }

  fun redo() {
    val current = _uiState.value
    val next = historyManager.redo(captureHistorySnapshot(current)) ?: return
    applyRestoredHistorySnapshot(next, invalidateMarks = false)
  }

  private fun applyRestoredHistorySnapshot(
    snapshot: EditorHistorySnapshot,
    invalidateMarks: Boolean = false,
  ) {
    _uiState.update { state ->
      val validSelected =
        snapshot.selectedClipId?.takeIf { id -> snapshot.timeline.clips.any { it.clipId == id } }
          ?: snapshot.timeline.clips.firstOrNull()?.clipId
      val validMarker =
        state.selectedMarkerId?.takeIf { id -> snapshot.timeline.markers.any { it.markerId == id } }
      state.copy(
        timeline = snapshot.timeline,
        selectedClipId = validSelected,
        selectedMarkerId = validMarker,
        appliedAiAdjustments = snapshot.appliedAiAdjustments,
        editAnalysisReport = snapshot.editAnalysisReport,
        aiPilotSession = snapshot.aiPilotSession,
        aiPilotMemory = snapshot.aiPilotMemory,
        snapshots = snapshot.snapshots,
        sequences = snapshot.sequences,
        activeSequenceId = snapshot.activeSequenceId,
        selectedExportPreset = snapshot.selectedExportPreset ?: state.selectedExportPreset,
        customExportConfig = snapshot.customExportConfig ?: state.customExportConfig,
        lastSeoMetadata = snapshot.lastSeoMetadata,
        detectedSilences = snapshot.detectedSilences,
        renderSettings = snapshot.renderSettings ?: state.renderSettings,
        canvasSpec = snapshot.canvasSpec ?: state.canvasSpec,
        executedStepMarks = if (invalidateMarks) emptyList() else snapshot.executedStepMarks,
        canRollbackLastAgentRun = snapshot.canRollbackLastAgentRun && lastAgentPreRunRestore != null,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = null,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    persistCurrentProjectAsync()
  }

  // --- Paso 4: Audio (Gain/Fades, Mute/Solo, Ducking, Silence Detection) ---

  fun toggleTrackMute(trackId: String) {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update { state ->
      state.copy(
        timeline = engine.toggleTrackMute(state.timeline, trackId),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun toggleTrackSolo(trackId: String) {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update { state ->
      state.copy(
        timeline = engine.toggleTrackSolo(state.timeline, trackId),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun toggleTrackLocked(trackId: String) {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update { state ->
      state.copy(
        timeline = engine.toggleTrackLocked(state.timeline, trackId),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = null,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = false)
    persistCurrentProjectAsync()
  }

  fun toggleTrackVisible(trackId: String) {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update { state ->
      state.copy(
        timeline = engine.toggleTrackVisible(state.timeline, trackId),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = null,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun updateTrackVolume(
    trackId: String,
    volume: Float,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    if (!fromSliderDrag && pendingEditHistorySnapshot == null) {
      pushHistory(current)
    }
    _uiState.update { state ->
      state.copy(
        timeline = engine.updateTrackVolume(state.timeline, trackId, volume),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    if (!fromSliderDrag) {
      syncPreviewComposition()
      persistCurrentProjectAsync()
    } else {
      syncPreviewComposition(alsoRebuildStore = false)
    }
  }

  fun updateClipAudioMix(clipId: String, volume: Float, fadeInMs: Long, fadeOutMs: Long) {
    val current = _uiState.value
    val result = engine.updateClipAudioMix(current.timeline, clipId, volume, fadeInMs, fadeOutMs)
    if (result is TimelineOperationResult.Success) {
      _uiState.update { it.copy(timeline = result.newState) }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    }
  }

  fun updateDuckingConfig(config: AudioDuckingConfig) {
    _uiState.update { state ->
      state.copy(timeline = engine.setDuckingConfig(state.timeline, config))
    }
    syncPreviewComposition()
  }

  fun analyzeSilencesForClip(clipId: String) {
    val current = _uiState.value
    val clip = current.timeline.clips.find { it.clipId == clipId } ?: return
    val asset = clip.assetId?.let { id -> current.assets.find { it.assetId == id } }
    if (asset == null) {
      _uiState.update {
        it.copy(
          lastStatusMessage = "Importa un clip multimedia local para analizar su audio PCM real",
        )
      }
      return
    }
    val mediaFile = File(projectRootDir, asset.relativePath)
    _uiState.update { it.copy(isAnalyzingSilence = true, lastStatusMessage = null) }

    viewModelScope.launch {
      silenceDetector
        .analyzeAudioFile(mediaFile)
        .onSuccess { silences ->
          _uiState.update {
            it.copy(
              detectedSilences = silences,
              isAnalyzingSilence = false,
              lastStatusMessage =
                if (silences.isEmpty()) "No se detectaron pausas largas en el audio" else null,
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              isAnalyzingSilence = false,
              lastStatusMessage = error.localizedMessage ?: "Error al analizar audio",
            )
          }
        }
    }
  }

  fun removeDetectedSilences(clipId: String) {
    val current = _uiState.value
    if (current.detectedSilences.isEmpty()) return
    pushHistory(current)
    val nextTimeline =
      SilenceDetectorEngine.removeSilenceSegmentsFromClip(
        engine = engine,
        state = current.timeline,
        clipId = clipId,
        silenceSegments = current.detectedSilences,
        ripple = true,
      )
    _uiState.update {
      it.copy(
        timeline = nextTimeline,
        detectedSilences = emptyList(),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  // --- Paso 4: Subtítulos editables en bloque y estilos guardables ---

  fun applySubtitleStyleToAll(preset: SubtitleStylePreset) {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update { state ->
      state.copy(
        timeline = SubtitleBatchEngine.applyStylePreset(state.timeline, preset),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun saveCustomSubtitleStyleFromSelected(name: String) {
    val config = _uiState.value.selectedClip?.subtitleConfig ?: return
    val repo = subtitleStyleRepo ?: return
    viewModelScope.launch {
      repo.saveStyleFromConfig(name, config)
      val refreshed = repo.loadAllStyles()
      _uiState.update { it.copy(savedSubtitleStyles = refreshed) }
    }
  }

  fun generateBatchSubtitles(rawScriptOrSrt: String, style: SubtitleStylePreset) {
    val current = _uiState.value
    pushHistory(current)
    val parsedClips =
      SubtitleBatchEngine.parseScriptOrSrt(
        rawInput = rawScriptOrSrt,
        trackId = "t_sub",
        style = style,
        startAtMs = current.timeline.playheadMs,
      )
    val nextTimeline =
      SubtitleBatchEngine.replaceTrackSubtitles(current.timeline, "t_sub", parsedClips)
    _uiState.update { state ->
      state.copy(
        timeline = nextTimeline,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        selectedClipId = parsedClips.firstOrNull()?.clipId ?: state.selectedClipId,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun saveBatchSubtitleEdits(edits: List<SubtitleBatchEdit>) {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update { state ->
      state.copy(
        timeline = SubtitleBatchEngine.applyBatchEdits(state.timeline, edits),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  // --- Paso 4: Copiado selectivo de atributos e Instantáneas / Duplicado ---

  fun availableAttributesForSelected(): Set<AttributeCategory> =
    _uiState.value.selectedClip?.let { attributeEngine.availableCategoriesFor(it) }.orEmpty()

  fun copySelectedClipAttributes(categories: Set<AttributeCategory>) {
    val clip = _uiState.value.selectedClip ?: return
    val copied = attributeEngine.copyFromClip(clip, categories)
    _uiState.update { it.copy(attributeClipboard = copied) }
  }

  fun pasteAttributesToCompatibleClips(categories: Set<AttributeCategory>) {
    val current = _uiState.value
    val clipboard = current.attributeClipboard ?: return
    val targetIds =
      current.timeline.clips
        .filter { it.clipId != clipboard.sourceClipId }
        .map { it.clipId }
    if (targetIds.isEmpty()) return

    applyOperation {
      attributeEngine.pasteOntoClips(
        state = current.timeline,
        targetClipIds = targetIds,
        clipboard = clipboard,
        categoriesToApply = categories,
      )
    }
  }

  fun createTimelineSnapshot() {
    val current = _uiState.value
    pushHistory(current)
    val snapName = "Instantánea ${current.snapshots.size + 1}"
    projectDoc =
      snapshotManager.createSnapshot(
        project = projectDoc,
        currentTimeline = current.timeline,
        name = snapName,
      )
    _uiState.update {
      it.copy(
        snapshots = projectDoc.snapshots,
        sequences = projectDoc.sequences,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    persistCurrentProjectAsync()
  }

  fun restoreTimelineSnapshot(snapshotId: String) {
    val current = _uiState.value
    val restored = snapshotManager.restoreSnapshot(projectDoc, snapshotId) ?: return
    pushHistory(current)
    projectDoc = restored.first
    _uiState.update {
      it.copy(
        timeline = restored.second,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        selectedClipId = restored.second.clips.firstOrNull()?.clipId,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun duplicateTimelineAsSequence() {
    val current = _uiState.value
    pushHistory(current)
    val nextName = "Versión ${current.sequences.size + 1}"
    val (updatedDoc, newSeq) =
      snapshotManager.duplicateAsSequence(projectDoc, current.timeline, nextName)
    projectDoc = updatedDoc
    _uiState.update {
      it.copy(
        timeline = newSeq.timeline,
        sequences = updatedDoc.sequences,
        activeSequenceId = updatedDoc.activeSequenceId,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = false)
    persistCurrentProjectAsync()
  }

  fun switchTimelineSequence(sequenceId: String) {
    val current = _uiState.value
    val switched =
      snapshotManager.switchSequence(projectDoc, current.timeline, sequenceId) ?: return
    pushHistory(current)
    projectDoc = switched.first
    _uiState.update {
      it.copy(
        timeline = switched.second,
        sequences = projectDoc.sequences,
        activeSequenceId = projectDoc.activeSequenceId,
        selectedClipId = switched.second.clips.firstOrNull()?.clipId,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  // --- Paso 3: Preview Quality, Proxies, Import & Export ---

  fun cyclePreviewQuality() {
    _uiState.update { state ->
      val profiles = PreviewQualityProfile.entries
      val nextIndex = (profiles.indexOf(state.renderSettings.previewQuality) + 1) % profiles.size
      state.copy(
        renderSettings = state.renderSettings.copy(previewQuality = profiles[nextIndex]),
      )
    }
    syncPreviewComposition()
  }

  fun setPreviewQuality(profile: PreviewQualityProfile) {
    if (_uiState.value.renderSettings.previewQuality == profile) return
    _uiState.update { state ->
      state.copy(
        renderSettings = state.renderSettings.copy(previewQuality = profile),
      )
    }
    syncPreviewComposition()
  }

  fun toggleUseProxiesForPreview() {
    _uiState.update { state ->
      state.copy(
        renderSettings =
          state.renderSettings.copy(
            useProxiesForPreview = !state.renderSettings.useProxiesForPreview,
          ),
      )
    }
    syncPreviewComposition()
  }

  fun openRecentProject(projectId: String) {
    syncCurrentDocIntoStore()
    val previousDoc = projectDoc
    val cachedTarget = projectStore[projectId]
    if (cachedTarget != null) {
      applyLoadedProjectDocument(cachedTarget)
    }
    val repo = projectRepository
    if (repo != null) {
      viewModelScope.launch {
        repo.saveProject(previousDoc)
        val diskDoc = repo.loadProject(projectId).getOrNull()
        if (diskDoc != null && (cachedTarget == null || diskDoc.updatedAtIso > cachedTarget.updatedAtIso)) {
          applyLoadedProjectDocument(diskDoc)
        }
        refreshRecentProjectsFromDiskOrStore(projectDoc.projectId)
        refreshCacheStorageStatsInternal()
      }
    } else if (tempCacheStorageManager != null) {
      viewModelScope.launch {
        refreshCacheStorageStatsInternal()
      }
    }
  }

  fun createNewProject(name: String) {
    syncCurrentDocIntoStore()
    val previousDoc = projectDoc
    val now = Instant.now().toString()
    val cleanName = name.trim().ifBlank { "Proyecto ${projectStore.size + 1}" }
    val newTimeline =
      TimelineState(
        tracks =
          listOf(
            Track(trackId = "t_adj", type = TrackType.ADJUSTMENT, order = 0, name = "Ajuste LUT"),
            Track(trackId = "t_sub", type = TrackType.SUBTITLE, order = 1, name = "Subtítulos"),
            Track(trackId = "t_vid", type = TrackType.VIDEO, order = 2, name = "Video 1"),
            Track(trackId = "t_aud", type = TrackType.AUDIO, order = 3, name = "Audio A1"),
          ),
      )
    val newDoc =
      ProjectDocument(
        projectId = "proj_${UUID.randomUUID().toString().take(6)}",
        name = cleanName,
        createdAtIso = now,
        updatedAtIso = now,
        timeline = newTimeline,
        activeSequenceId = "seq_main",
        sequences =
          listOf(
            TimelineSequence(
              sequenceId = "seq_main",
              name = "Principal",
              createdAtIso = now,
              timeline = newTimeline,
            ),
          ),
      )
    projectStore[newDoc.projectId] = newDoc
    projectDoc = newDoc
    BuiltInLutPresets.syncCustomPresets(newDoc.savedLutPresets)
    historyManager.clear()
    cancelAiBackgroundJobs(clearRollbacks = true)
    _uiState.update {
      it.copy(
        projectName = newDoc.name,
        recentProjects = buildRecentSummaries(newDoc.projectId),
        timeline = newDoc.timeline,
        assets = emptyList(),
        selectedClipId = null,
        canUndo = false,
        canRedo = false,
        undoStepsCount = 0,
        redoStepsCount = 0,
        appliedAiAdjustments = emptyList(),
        editAnalysisReport = null,
        isAnalyzingEdits = false,
        isAnalyzingRhythm = false,
        aiPilotSession = null,
        isRunningAiPilot = false,
        aiPilotMemory = emptyList(),
        snapshots = emptyList(),
        sequences = newDoc.sequences,
        activeSequenceId = newDoc.activeSequenceId,
        savedLutPresets = newDoc.savedLutPresets,
        activeSubPanel = EditorToolSubPanel.NONE,
        activeSheet = EditorToolSheet.NONE,
        activeInsertRequest = null,
        selectedTransitionCut = null,
        canvasSpec = newDoc.canvas,
        proposedHookOptions = emptyList(),
        lastStatusMessage = null,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    if (projectRepository != null || tempCacheStorageManager != null) {
      viewModelScope.launch {
        projectRepository?.saveProject(previousDoc)
        projectRepository?.saveProject(newDoc)
        refreshRecentProjectsFromDiskOrStore(newDoc.projectId)
        refreshCacheStorageStatsInternal()
      }
    }
  }

  fun saveProjectNow() {
    syncCurrentDocIntoStore()
    val docSnapshot = projectDoc
    viewModelScope.launch {
      projectRepository?.saveProject(docSnapshot)
      refreshRecentProjectsFromDiskOrStore(docSnapshot.projectId)
      refreshCacheStorageStatsInternal()
    }
  }

  fun togglePlayPausePreview() {
    previewController?.togglePlayPause()
  }

  fun seekToStart() {
    seekPlayhead(0L)
  }

  fun stepFrameBackward() {
    val currentMs = _uiState.value.timeline.playheadMs
    seekPlayhead((currentMs - TimelineViewportErgonomics.FRAME_STEP_30FPS_MS).coerceAtLeast(0L))
  }

  fun stepFrameForward() {
    val timeline = _uiState.value.timeline
    val maxDurationMs = timeline.totalDurationMs.coerceAtLeast(0L)
    val nextMs =
      if (maxDurationMs > 0L) {
        (timeline.playheadMs + TimelineViewportErgonomics.FRAME_STEP_30FPS_MS).coerceAtMost(maxDurationMs)
      } else {
        timeline.playheadMs + TimelineViewportErgonomics.FRAME_STEP_30FPS_MS
      }
    seekPlayhead(nextMs)
  }

  fun togglePreviewLoop() {
    val nextLoop = !_uiState.value.isPreviewLoopEnabled
    previewController?.setLoopEnabled(nextLoop)
    _uiState.update { it.copy(isPreviewLoopEnabled = nextLoop) }
  }

  fun addOrUpdateKeyframeAtPlayhead() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.AUDIO) return
    val playheadMs = current.timeline.playheadMs
    if (playheadMs !in clip.timelineStartMs..clip.timelineEndMs) {
      _uiState.update {
        it.copy(lastStatusMessage = "Coloca el cabezal dentro del clip para fijar un keyframe")
      }
      return
    }
    val offsetMs = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
    addOrUpdateKeyframe(offsetMs = offsetMs)
  }

  fun addOrUpdateKeyframe(
    offsetMs: Long? = null,
    scale: Float? = null,
    opacity: Float? = null,
    offsetX: Float? = null,
    offsetY: Float? = null,
    rotationDegrees: Float? = null,
    volume: Float? = null,
    interpolation: KeyframeInterpolation? = null,
    depthBlur: Float? = null,
    depthFocusX: Float? = null,
    depthFocusY: Float? = null,
    depthFocusRange: Float? = null,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.AUDIO) return
    val targetOffsetMs =
      offsetMs ?: (current.timeline.playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
    val result =
      engine.upsertKeyframe(
        state = current.timeline,
        clipId = clip.clipId,
        offsetMs = targetOffsetMs,
        scale = scale,
        opacity = opacity,
        offsetX = offsetX,
        offsetY = offsetY,
        rotationDegrees = rotationDegrees,
        volume = volume,
        interpolation = interpolation,
        depthBlur = depthBlur,
        depthFocusX = depthFocusX,
        depthFocusY = depthFocusY,
        depthFocusRange = depthFocusRange,
        mergeToleranceMs = 40L,
      )
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun addRackFocusKeyframeAtPlayhead() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO) {
      _uiState.update {
        it.copy(lastStatusMessage = "Los keyframes de rack focus se animan en clips de vídeo")
      }
      return
    }
    val playheadMs = current.timeline.playheadMs
    if (playheadMs !in clip.timelineStartMs..clip.timelineEndMs) {
      _uiState.update {
        it.copy(lastStatusMessage = "Coloca el cabezal dentro del clip para fijar el rack focus")
      }
      return
    }
    val cfg = clip.videoConfig ?: return
    val offsetMs = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
    val evaluated = clip.evaluatePropertiesAt(offsetMs)
    addOrUpdateKeyframe(
      offsetMs = offsetMs,
      depthBlur = if (evaluated.depthBlur > 0.005f) evaluated.depthBlur else cfg.depthBlur,
      depthFocusX = evaluated.depthFocusX,
      depthFocusY = evaluated.depthFocusY,
      depthFocusRange = evaluated.depthFocusRange,
    )
  }

  fun moveSelectedClipKeyframe(keyframeId: String, newOffsetMs: Long) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.moveKeyframe(current.timeline, clip.clipId, keyframeId, newOffsetMs)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun setSelectedKeyframeInterpolation(keyframeId: String, interpolation: KeyframeInterpolation) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.updateKeyframeInterpolation(current.timeline, clip.clipId, keyframeId, interpolation)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun updateSelectedKeyframeBezierControlPoints(
    keyframeId: String,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.updateKeyframeBezierControlPoints(current.timeline, clip.clipId, keyframeId, x1, y1, x2, y2)
    commitInspectorMutation(current, result, fromSliderDrag = fromSliderDrag)
  }

  fun removeKeyframeFromSelected(keyframeId: String) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.removeKeyframe(current.timeline, clip.clipId, keyframeId)
    if (result is TimelineOperationResult.Success) {
      commitInspectorMutation(current, result, fromSliderDrag = false)
    }
  }

  fun clearSelectedClipKeyframes() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val result = engine.clearKeyframes(current.timeline, clip.clipId)
    commitInspectorMutation(current, result, fromSliderDrag = false)
  }

  fun jumpToKeyframe(keyframeId: String) {
    val clip = _uiState.value.selectedClip ?: return
    val target = clip.keyframes().find { it.keyframeId == keyframeId } ?: return
    seekPlayhead(clip.timelineStartMs + target.offsetMs)
  }

  fun jumpToPreviousKeyframe() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val prev = engine.findPreviousKeyframe(current.timeline, clip.clipId)
    if (prev == null) {
      _uiState.update { it.copy(lastStatusMessage = "No hay keyframe anterior en este clip") }
      return
    }
    seekPlayhead(clip.timelineStartMs + prev.offsetMs)
  }

  fun jumpToNextKeyframe() {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    val next = engine.findNextKeyframe(current.timeline, clip.clipId)
    if (next == null) {
      _uiState.update { it.copy(lastStatusMessage = "No hay keyframe siguiente en este clip") }
      return
    }
    seekPlayhead(clip.timelineStartMs + next.offsetMs)
  }

  fun updateSelectedClipTransform(
    scale: Float,
    opacity: Float,
    rotationDegrees: Float,
    fromSliderDrag: Boolean = false,
  ) {
    updateSelectedClipKeyframeProperties(
      scale = scale,
      opacity = opacity,
      rotationDegrees = rotationDegrees,
      fromSliderDrag = fromSliderDrag,
    )
  }

  fun updateSelectedClipKeyframeProperties(
    scale: Float? = null,
    opacity: Float? = null,
    offsetX: Float? = null,
    offsetY: Float? = null,
    rotationDegrees: Float? = null,
    volume: Float? = null,
    interpolation: KeyframeInterpolation? = null,
    depthBlur: Float? = null,
    depthFocusX: Float? = null,
    depthFocusY: Float? = null,
    depthFocusRange: Float? = null,
    bezierX1: Float? = null,
    bezierY1: Float? = null,
    bezierX2: Float? = null,
    bezierY2: Float? = null,
    vignette: Float? = null,
    vignetteRadius: Float? = null,
    filmGrain: Float? = null,
    highlightGlow: Float? = null,
    chromaticAberration: Float? = null,
    sharpen: Float? = null,
    radialBlur: Float? = null,
    sCurveContrast: Float? = null,
    glitchIntensity: Float? = null,
    temperature: Float? = null,
    tint: Float? = null,
    fromSliderDrag: Boolean = false,
  ) {
    val current = _uiState.value
    val clip = current.selectedClip ?: return
    if (clip.kind != ClipKind.VIDEO && clip.kind != ClipKind.AUDIO) return
    val playheadOffset = (current.timeline.playheadMs - clip.timelineStartMs).coerceAtLeast(0L)
    val keyframes = clip.keyframes()
    val targetKf =
      if (current.timeline.playheadMs in clip.timelineStartMs..clip.timelineEndMs) {
        keyframes.firstOrNull { abs(it.offsetMs - playheadOffset) <= 40L }
      } else {
        null
      }

    val safeScale = scale?.coerceIn(KeyframeValidator.MIN_SCALE, KeyframeValidator.MAX_SCALE)
    val safeOpacity = opacity?.coerceIn(KeyframeValidator.MIN_OPACITY, KeyframeValidator.MAX_OPACITY)
    val safeOffsetX = offsetX?.coerceIn(KeyframeValidator.MIN_OFFSET, KeyframeValidator.MAX_OFFSET)
    val safeOffsetY = offsetY?.coerceIn(KeyframeValidator.MIN_OFFSET, KeyframeValidator.MAX_OFFSET)
    val safeRotation =
      rotationDegrees?.coerceIn(KeyframeValidator.MIN_ROTATION_DEGREES, KeyframeValidator.MAX_ROTATION_DEGREES)
    val safeVolume = volume?.coerceIn(KeyframeValidator.MIN_VOLUME, KeyframeValidator.MAX_VOLUME)
    val safeDepthBlur = depthBlur?.let(ColorGradeBounds::clampDepthBlur)
    val safeFocusX = depthFocusX?.let(ColorGradeBounds::clampDepthFocusCoord)
    val safeFocusY = depthFocusY?.let(ColorGradeBounds::clampDepthFocusCoord)
    val safeFocusRange = depthFocusRange?.let(ColorGradeBounds::clampDepthFocusRange)
    val safeBezierX1 = bezierX1?.coerceIn(0f, 1f)
    val safeBezierY1 = bezierY1?.coerceIn(-0.5f, 1.5f)
    val safeBezierX2 = bezierX2?.coerceIn(0f, 1f)
    val safeBezierY2 = bezierY2?.coerceIn(-0.5f, 1.5f)
    val safeVignette = vignette?.let(ColorGradeBounds::clampVignette)
    val safeVignetteRadius = vignetteRadius?.let(ColorGradeBounds::clampVignetteRadius)
    val safeFilmGrain = filmGrain?.let(ColorGradeBounds::clampFilmGrain)
    val safeHighlightGlow = highlightGlow?.let(ColorGradeBounds::clampHighlightGlow)
    val safeChromatic = chromaticAberration?.let(ColorGradeBounds::clampChromaticAberration)
    val safeSharpen = sharpen?.let(ColorGradeBounds::clampSharpen)
    val safeRadialBlur = radialBlur?.let(ColorGradeBounds::clampRadialBlur)
    val safeSCurve = sCurveContrast?.let(ColorGradeBounds::clampSCurveContrast)
    val safeGlitch = glitchIntensity?.let(ColorGradeBounds::clampGlitchIntensity)
    val safeTemperature = temperature?.let(ColorGradeBounds::clampTemperature)
    val safeTint = tint?.let(ColorGradeBounds::clampTint)

    val result: TimelineOperationResult =
      when (clip.kind) {
        ClipKind.VIDEO ->
          engine.updateVideoTransform(current.timeline, clip.clipId) { videoCfg ->
            val updatedKfs =
              if (targetKf != null) {
                videoCfg.keyframes.map { kf ->
                  if (kf.keyframeId == targetKf.keyframeId) {
                    kf.copy(
                      scale = safeScale ?: kf.scale,
                      opacity = safeOpacity ?: kf.opacity,
                      offsetX = safeOffsetX ?: kf.offsetX,
                      offsetY = safeOffsetY ?: kf.offsetY,
                      rotationDegrees = safeRotation ?: kf.rotationDegrees,
                      volume = safeVolume ?: kf.volume,
                      interpolation = interpolation ?: kf.interpolation,
                      depthBlur = safeDepthBlur ?: kf.depthBlur,
                      depthFocusX = safeFocusX ?: kf.depthFocusX,
                      depthFocusY = safeFocusY ?: kf.depthFocusY,
                      depthFocusRange = safeFocusRange ?: kf.depthFocusRange,
                      bezierX1 = safeBezierX1 ?: kf.bezierX1,
                      bezierY1 = safeBezierY1 ?: kf.bezierY1,
                      bezierX2 = safeBezierX2 ?: kf.bezierX2,
                      bezierY2 = safeBezierY2 ?: kf.bezierY2,
                      vignette = safeVignette ?: kf.vignette,
                      vignetteRadius = safeVignetteRadius ?: kf.vignetteRadius,
                      filmGrain = safeFilmGrain ?: kf.filmGrain,
                      highlightGlow = safeHighlightGlow ?: kf.highlightGlow,
                      chromaticAberration = safeChromatic ?: kf.chromaticAberration,
                      sharpen = safeSharpen ?: kf.sharpen,
                      radialBlur = safeRadialBlur ?: kf.radialBlur,
                      sCurveContrast = safeSCurve ?: kf.sCurveContrast,
                      glitchIntensity = safeGlitch ?: kf.glitchIntensity,
                      temperature = safeTemperature ?: kf.temperature,
                      tint = safeTint ?: kf.tint,
                    )
                  } else {
                    kf
                  }
                }
              } else {
                videoCfg.keyframes
              }
            videoCfg.copy(
              scale = safeScale ?: videoCfg.scale,
              opacity = safeOpacity ?: videoCfg.opacity,
              offsetX = safeOffsetX ?: videoCfg.offsetX,
              offsetY = safeOffsetY ?: videoCfg.offsetY,
              rotationDegrees = safeRotation ?: videoCfg.rotationDegrees,
              volume = safeVolume ?: videoCfg.volume,
              depthBlur = safeDepthBlur ?: videoCfg.depthBlur,
              depthFocusX = safeFocusX ?: videoCfg.depthFocusX,
              depthFocusY = safeFocusY ?: videoCfg.depthFocusY,
              depthFocusRange = safeFocusRange ?: videoCfg.depthFocusRange,
              vignette = safeVignette ?: videoCfg.vignette,
              vignetteRadius = safeVignetteRadius ?: videoCfg.vignetteRadius,
              filmGrain = safeFilmGrain ?: videoCfg.filmGrain,
              highlightGlow = safeHighlightGlow ?: videoCfg.highlightGlow,
              chromaticAberration = safeChromatic ?: videoCfg.chromaticAberration,
              sharpen = safeSharpen ?: videoCfg.sharpen,
              radialBlur = safeRadialBlur ?: videoCfg.radialBlur,
              sCurveContrast = safeSCurve ?: videoCfg.sCurveContrast,
              glitchIntensity = safeGlitch ?: videoCfg.glitchIntensity,
              temperature = safeTemperature ?: videoCfg.temperature,
              tint = safeTint ?: videoCfg.tint,
              keyframes = updatedKfs,
            )
          }

        ClipKind.AUDIO -> {
          val cfg = clip.audioConfig ?: AudioClipConfig()
          val updatedKfs =
            if (targetKf != null) {
              cfg.keyframes.map { kf ->
                if (kf.keyframeId == targetKf.keyframeId) {
                  kf.copy(
                    volume = safeVolume ?: kf.volume ?: cfg.volume,
                    interpolation = interpolation ?: kf.interpolation,
                  )
                } else {
                  kf
                }
              }
            } else {
              cfg.keyframes
            }
          val updatedClip =
            clip.copy(
              audioConfig =
                cfg.copy(
                  volume = safeVolume ?: cfg.volume,
                  keyframes = updatedKfs,
                ),
            )
          TimelineOperationResult.Success(
            newState =
              current.timeline.copy(
                clips = current.timeline.clips.map { if (it.clipId == clip.clipId) updatedClip else it },
              ),
            affectedClipIds = listOf(clip.clipId),
          )
        }
      }

    commitInspectorMutation(current, result, fromSliderDrag)
  }

  fun validateAsset(asset: MediaAsset): MediaValidationReport {
    val file = File(projectRootDir, asset.relativePath)
    val exists = file.exists() && file.length() > 0L
    val playableDuration = asset.fingerprint.durationMs >= 200L
    val width = asset.fingerprint.width ?: 0
    val height = asset.fingerprint.height ?: 0
    val resLabel = if (width > 0 && height > 0) "${width}x${height}" else "Resolución desconocida"
    val warnings = buildList {
      if (!exists || asset.relinkState.status != RelinkStatus.ONLINE) {
        add("Archivo ausente en la carpeta portable")
      }
      if (!playableDuration) {
        add("Duración inferior a 200 ms")
      }
      if (!asset.fingerprint.hasAudio) {
        add("Pista sin audio detectado (solo imagen)")
      }
      if (asset.fingerprint.rotationDegrees != 0) {
        add("Rotación metadato: ${asset.fingerprint.rotationDegrees}°")
      }
    }
    return MediaValidationReport(
      isFilePresent = exists,
      isPlayableDuration = playableDuration,
      hasAudioStream = asset.fingerprint.hasAudio,
      resolutionLabel = resLabel,
      warnings = warnings,
    )
  }

  fun importLocalVideo(
    uri: Uri,
    addToTimelineImmediately: Boolean = true,
  ) {
    val probe = mediaProbe ?: return
    probe.tryPersistUriPermission(uri)
    val mediaDirName = resolveMediaDirName()
    _uiState.update { it.copy(isImportingMedia = true, lastStatusMessage = null) }
    viewModelScope.launch {
      probe.importIntoPortableProject(uri, projectRootDir, mediaDirName = mediaDirName)
        .onSuccess { asset ->
          _uiState.update { state ->
            val cleaned =
              if (addToTimelineImmediately && projectDoc.projectId == "proj_demo" && state.assets.isEmpty()) {
                stripUntouchedDemoPlaceholders(state.timeline)
              } else {
                state.timeline
              }
            state.copy(
              assets = state.assets + asset,
              timeline = cleaned,
              isImportingMedia = false,
              lastImportedAssetId = asset.assetId,
              lastStatusMessage = null,
            )
          }
          if (addToTimelineImmediately) {
            appendAssetToTimeline(asset.assetId)
          } else {
            persistCurrentProjectAsync()
          }
          refreshCacheStorageStatsInternal()
        }
        .onFailure { error ->
          val safeMessage =
            when (error) {
              is SecurityException -> "Sin permiso para leer el video seleccionado"
              else -> {
                val msg = error.message.orEmpty()
                if (msg.contains("permiso") || msg.contains("abrir") || msg.contains("vacío")) {
                  msg
                } else {
                  "No se pudo importar el video seleccionado"
                }
              }
            }
          _uiState.update {
            it.copy(
              isImportingMedia = false,
              lastStatusMessage = safeMessage,
            )
          }
        }
    }
  }

  private fun stripUntouchedDemoPlaceholders(timeline: TimelineState): TimelineState {
    if (projectDoc.projectId != "proj_demo") return timeline
    val demoPlaceholderIds = setOf("clip_v1", "clip_v2", "clip_a1")
    val hasUnlinkedPlaceholders =
      timeline.clips.any { it.clipId in demoPlaceholderIds && it.assetId == null }
    if (!hasUnlinkedPlaceholders) return timeline
    val filteredClips =
      timeline.clips.filterNot { it.clipId in demoPlaceholderIds && it.assetId == null }
    val hadAnyRealMediaClip =
      filteredClips.any { it.kind == ClipKind.VIDEO || it.kind == ClipKind.AUDIO }
    val nextPlayhead = if (!hadAnyRealMediaClip) 0L else timeline.playheadMs.coerceAtMost(
      filteredClips.maxOfOrNull { it.timelineEndMs } ?: 0L,
    )
    return timeline.copy(
      clips = filteredClips,
      playheadMs = nextPlayhead,
    )
  }

  fun appendAssetToTimeline(assetId: String) {
    appendAssetsToTimeline(listOf(assetId))
  }

  fun appendAssetsToTimeline(assetIds: List<String>) {
    if (assetIds.isEmpty()) return
    val current = _uiState.value
    val selectedAssets =
      assetIds.distinct().mapNotNull { id ->
        current.assets.find { it.assetId == id }
      }
    if (selectedAssets.isEmpty()) return

    var workingTimeline = current.timeline
    val defaultVideoTrackId =
      workingTimeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && !it.isOverlay }?.trackId
        ?: "t_vid"
    val defaultAudioTrackId =
      workingTimeline.tracksSorted().firstOrNull { it.type == TrackType.AUDIO }?.trackId
        ?: "t_aud"
    var videoAppendStartMs = workingTimeline.clipsForTrack(defaultVideoTrackId).maxOfOrNull { it.timelineEndMs } ?: 0L
    var audioAppendStartMs = workingTimeline.clipsForTrack(defaultAudioTrackId).maxOfOrNull { it.timelineEndMs } ?: 0L
    var lastInsertedClipId: String? = null

    val orderedAssets =
      selectedAssets.filter { it.type != MediaType.AUDIO } +
        selectedAssets.filter { it.type == MediaType.AUDIO }

      val insertedClips = mutableListOf<Pair<TimelineClip, MediaAsset>>()
      for (asset in orderedAssets) {
        val rawDurationMs = asset.fingerprint.durationMs.coerceAtLeast(1_000L)
        val newClip =
          if (asset.type == MediaType.AUDIO) {
            val adaptedDurationMs =
              engine.adaptAudioDurationToMainVideo(
                state = workingTimeline,
                anchorMs = audioAppendStartMs,
                rawAssetDurationMs = rawDurationMs,
              )
            TimelineClip(
              clipId = "clip_aud_${UUID.randomUUID().toString().take(6)}",
              trackId = defaultAudioTrackId,
              kind = ClipKind.AUDIO,
              label = asset.displayName,
              timelineStartMs = audioAppendStartMs,
              timelineEndMs = audioAppendStartMs + adaptedDurationMs,
              sourceInMs = 0L,
              sourceOutMs = adaptedDurationMs,
              assetId = asset.assetId,
              audioConfig = AudioClipConfig(),
            )
          } else {
            TimelineClip(
              clipId = "clip_${UUID.randomUUID().toString().take(6)}",
              trackId = defaultVideoTrackId,
              kind = ClipKind.VIDEO,
              label = asset.displayName,
              timelineStartMs = videoAppendStartMs,
              timelineEndMs = videoAppendStartMs + rawDurationMs,
              sourceInMs = 0L,
              sourceOutMs = rawDurationMs,
              assetId = asset.assetId,
              videoConfig =
                VideoClipConfig(
                  overlayKind =
                    if (asset.type == MediaType.IMAGE) OverlayContentKind.IMAGE else OverlayContentKind.NONE,
                ),
            )
          }
        val inserted = engine.insertClip(workingTimeline, newClip, ripple = false)
        if (inserted is TimelineOperationResult.Success) {
          workingTimeline = inserted.newState
          if (asset.type == MediaType.AUDIO) {
            audioAppendStartMs = newClip.timelineEndMs
          } else {
            videoAppendStartMs = newClip.timelineEndMs
          }
          lastInsertedClipId = newClip.clipId
          insertedClips += newClip to asset
        }
      }

      if (lastInsertedClipId != null) {
        pushHistory(current)
        _uiState.update {
          it.copy(
            timeline = workingTimeline,
            selectedClipId = lastInsertedClipId,
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage =
              if (selectedAssets.size > 1) {
                "${selectedAssets.size} clips añadidos a la línea de tiempo"
              } else {
                null
              },
          )
        }
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
        syncPreviewComposition(alsoRebuildStore = false)
        persistCurrentProjectAsync()
        viewModelScope.launch {
          for ((clip, asset) in insertedClips) {
            agentTriggerBus.publish(
              AgentTriggerEvent.ClipImported(
                clipId = clip.clipId,
                clip = clip,
                asset = asset,
                projectRootDir = projectRootDir,
              ),
            )
          }
        }
      }
  }

  // --- Inserción directa en Playhead y Gestión Dinámica de Pistas ---

  fun resolveMediaDirectory(): File =
    File(projectRootDir, resolveMediaDirName()).apply { mkdirs() }

  private fun resolveMediaDirName(): String = "media"

  fun canRemoveTrack(trackId: String): Boolean =
    engine.canRemoveTrack(_uiState.value.timeline, trackId)

  fun removeTrack(
    trackId: String,
    reassignClips: Boolean = false,
  ) {
    val current = _uiState.value
    val targetTrack = current.timeline.tracks.find { it.trackId == trackId } ?: return
    if (!engine.canRemoveTrack(current.timeline, trackId)) {
      _uiState.update {
        it.copy(lastStatusMessage = "La pista principal ${targetTrack.name} no puede eliminarse")
      }
      return
    }
    val result =
      engine.removeTrack(
        state = current.timeline,
        trackId = trackId,
        reassignClips = reassignClips,
      )
    when (result) {
      is TimelineOperationResult.Success -> {
        pushHistory(current)
        val remainingClips = result.newState.clips
        val nextSelectedClipId =
          current.selectedClipId?.takeIf { id -> remainingClips.any { it.clipId == id } }
            ?: remainingClips.firstOrNull()?.clipId
        val nextSubPanel =
          if (nextSelectedClipId == null && current.activeSubPanel != EditorToolSubPanel.NONE) {
            EditorToolSubPanel.NONE
          } else {
            current.activeSubPanel
          }
        val activeInsertCleared =
          if (current.activeInsertRequest?.targetTrackId == trackId) null else current.activeInsertRequest
        _uiState.update {
          it.copy(
            timeline = result.newState,
            selectedClipId = nextSelectedClipId,
            activeSubPanel = nextSubPanel,
            activeInsertRequest = activeInsertCleared,
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage =
              if (reassignClips) {
                "Pista eliminada y clips movidos: ${targetTrack.name}"
              } else {
                "Pista eliminada: ${targetTrack.name}"
              },
          )
        }
        syncPreviewComposition()
        persistCurrentProjectAsync()
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update {
          it.copy(lastStatusMessage = mapRejectionReason(result.reason))
        }
      }
    }
  }

  fun addTrack(
    type: TrackType,
    isOverlay: Boolean = false,
    customName: String? = null,
  ): Track {
    val current = _uiState.value
    pushHistory(current)
    val (nextTimeline, createdTrack) =
      engine.addTrack(
        state = current.timeline,
        type = type,
        isOverlay = isOverlay,
        customName = customName,
      )
    _uiState.update {
      it.copy(
        timeline = nextTimeline,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = "Pista creada: ${createdTrack.name}",
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
    return createdTrack
  }

  fun openInsertSheet(
    kind: TimelineInsertKind,
    targetTrackId: String? = null,
    anchorMs: Long? = null,
  ) {
    val current = _uiState.value
    val effectiveAnchor = (anchorMs ?: current.timeline.playheadMs).coerceAtLeast(0L)
    val resolvedTrackId = targetTrackId ?: defaultTrackIdForInsertKind(current.timeline, kind)
    _uiState.update {
      it.copy(
        activeInsertRequest =
          TimelineInsertRequest(
            kind = kind,
            targetTrackId = resolvedTrackId,
            anchorMs = effectiveAnchor,
          ),
      )
    }
  }

  fun switchInsertTab(kind: TimelineInsertKind) {
    val current = _uiState.value
    val active = current.activeInsertRequest ?: return
    val currentTrack = active.targetTrackId?.let { id -> current.timeline.tracks.find { it.trackId == id } }
    val keepsTrack =
      when (kind) {
        TimelineInsertKind.AUDIO -> currentTrack?.type == TrackType.AUDIO
        TimelineInsertKind.OVERLAY -> currentTrack?.isOverlay == true
        TimelineInsertKind.EFFECTS -> currentTrack?.type == TrackType.ADJUSTMENT
        TimelineInsertKind.TEXT -> currentTrack?.type == TrackType.SUBTITLE
      }
    val nextTrackId =
      if (keepsTrack) active.targetTrackId else defaultTrackIdForInsertKind(current.timeline, kind)
    _uiState.update {
      it.copy(
        activeInsertRequest =
          active.copy(
            kind = kind,
            targetTrackId = nextTrackId,
          ),
      )
    }
  }

  private fun defaultTrackIdForInsertKind(
    timeline: TimelineState,
    kind: TimelineInsertKind,
  ): String? {
    val sorted = timeline.tracksSorted()
    return when (kind) {
      TimelineInsertKind.AUDIO -> sorted.firstOrNull { !it.isLocked && it.type == TrackType.AUDIO }?.trackId
      TimelineInsertKind.OVERLAY -> sorted.firstOrNull { !it.isLocked && it.isOverlay }?.trackId
      TimelineInsertKind.EFFECTS -> sorted.firstOrNull { !it.isLocked && it.type == TrackType.ADJUSTMENT }?.trackId
      TimelineInsertKind.TEXT -> sorted.firstOrNull { !it.isLocked && it.type == TrackType.SUBTITLE }?.trackId
    }
  }

  fun openInsertForTrack(
    track: Track,
    useTrackEnd: Boolean = false,
  ) {
    val state = _uiState.value.timeline
    val kind =
      when {
        track.type == TrackType.AUDIO -> TimelineInsertKind.AUDIO
        track.type == TrackType.ADJUSTMENT -> TimelineInsertKind.EFFECTS
        track.type == TrackType.SUBTITLE -> TimelineInsertKind.TEXT
        track.type == TrackType.VIDEO -> TimelineInsertKind.OVERLAY
        else -> TimelineInsertKind.OVERLAY
      }
    val anchor =
      if (useTrackEnd) {
        state.clipsForTrack(track.trackId).maxOfOrNull { it.timelineEndMs } ?: state.playheadMs
      } else {
        state.playheadMs
      }
    openInsertSheet(kind = kind, targetTrackId = track.trackId, anchorMs = anchor)
  }

  fun dismissInsertSheet() {
    _uiState.update { it.copy(activeInsertRequest = null) }
  }

  private fun resolveTargetTrackAndState(
    initialState: TimelineState,
    preferredTrackId: String?,
    type: TrackType,
    isOverlay: Boolean,
    startMs: Long,
    durationMs: Long,
  ): Pair<TimelineState, String> {
    val endMs = startMs + durationMs
    val candidates =
      buildList {
        preferredTrackId
          ?.let { id -> initialState.tracks.find { it.trackId == id } }
          ?.takeIf { !it.isLocked }
          ?.let { add(it) }
        initialState.tracksSorted()
          .filter { track ->
            !track.isLocked &&
              track.type == type &&
              (!isOverlay || track.isOverlay) &&
              track.trackId != preferredTrackId
          }
          .forEach { add(it) }
      }

    val nonOverlapping =
      candidates.firstOrNull { track ->
        !engine.hasClipOverlapOnTrack(initialState, track.trackId, startMs, endMs)
      }
    if (nonOverlapping != null) {
      return initialState to nonOverlapping.trackId
    }

    val (expandedState, newTrack) =
      engine.addTrack(
        state = initialState,
        type = type,
        isOverlay = isOverlay,
      )
    return expandedState to newTrack.trackId
  }

  fun importAudioAndInsertAtPlayhead(
    uri: Uri,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
  ) {
    val probe = mediaProbe ?: return
    probe.tryPersistUriPermission(uri)
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    _uiState.update { it.copy(isImportingMedia = true, activeInsertRequest = null, lastStatusMessage = null) }
    viewModelScope.launch {
      probe.importIntoPortableProject(
        sourceUri = uri,
        projectRootDir = projectRootDir,
        mediaDirName = resolveMediaDirName(),
        preferredMediaType = MediaType.AUDIO,
      ).onSuccess { asset ->
        insertAudioAssetAtAnchor(asset = asset, targetTrackId = targetTrackId, anchorMs = insertAnchor)
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isImportingMedia = false,
            lastStatusMessage = err.message ?: "No se pudo importar el audio seleccionado",
          )
        }
      }
    }
  }

  fun extractAudioFromVideoAssetAtPlayhead(
    assetId: String,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
  ) {
    val current = _uiState.value
    val sourceAsset = current.assets.find { it.assetId == assetId } ?: return
    val probe = mediaProbe ?: return
    val videoFile = File(projectRootDir, sourceAsset.relativePath)
    val insertAnchor = (anchorMs ?: current.timeline.playheadMs).coerceAtLeast(0L)
    _uiState.update { it.copy(isImportingMedia = true, activeInsertRequest = null, lastStatusMessage = null) }
    viewModelScope.launch {
      VideoAudioExtractor.extractFromFile(
        sourceVideoFile = videoFile,
        mediaDir = resolveMediaDirectory(),
      ).onSuccess { extracted ->
        val cleanName = "${sourceAsset.displayName.substringBeforeLast('.')} (Audio).m4a"
        val asset =
          probe.probeAndBuildAsset(
            file = extracted.outputFile,
            projectRootDir = projectRootDir,
            mediaType = MediaType.AUDIO,
            displayName = cleanName,
          ).let { built ->
            built.copy(
              fingerprint =
                built.fingerprint.copy(
                  durationMs = maxOf(built.fingerprint.durationMs, extracted.durationMs),
                ),
            )
          }
        insertAudioAssetAtAnchor(asset = asset, targetTrackId = targetTrackId, anchorMs = insertAnchor)
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isImportingMedia = false,
            lastStatusMessage = err.message ?: "El video no tiene pista de audio extraíble",
          )
        }
      }
    }
  }

  fun extractAudioFromVideoUriAtPlayhead(
    context: Context,
    uri: Uri,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
  ) {
    val probe = mediaProbe ?: return
    probe.tryPersistUriPermission(uri)
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    _uiState.update { it.copy(isImportingMedia = true, activeInsertRequest = null, lastStatusMessage = null) }
    viewModelScope.launch {
      VideoAudioExtractor.extractFromUri(
        context = context,
        uri = uri,
        mediaDir = resolveMediaDirectory(),
      ).onSuccess { extracted ->
        val cleanName = "Audio extraído (${extracted.outputFile.nameWithoutExtension.takeLast(4)}).m4a"
        val built =
          probe.probeAndBuildAsset(
            file = extracted.outputFile,
            projectRootDir = projectRootDir,
            mediaType = MediaType.AUDIO,
            displayName = cleanName,
          )
        val asset =
          built.copy(
            fingerprint =
              built.fingerprint.copy(
                durationMs = maxOf(built.fingerprint.durationMs, extracted.durationMs),
              ),
          )
        insertAudioAssetAtAnchor(asset = asset, targetTrackId = targetTrackId, anchorMs = insertAnchor)
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isImportingMedia = false,
            lastStatusMessage = err.message ?: "No se pudo extraer audio del video",
          )
        }
      }
    }
  }

  fun insertRecordedVoiceoverAtPlayhead(
    audioFile: File,
    label: String = "Voz en off",
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
  ) {
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    val probe = mediaProbe
    val relPath =
      runCatching { audioFile.relativeTo(projectRootDir).invariantSeparatorsPath }
        .getOrDefault("media/${audioFile.name}")
    val fp =
      probe?.probeFile(audioFile, fallbackMimeType = "audio/mp4")
        ?: com.example.core.model.MediaFingerprint(
          byteSize = audioFile.length(),
          durationMs = 3_000L,
          partialSha256 = "voice_${audioFile.name}",
          mimeType = "audio/mp4",
          hasAudio = true,
        )
    val asset =
      MediaAsset(
        assetId = "asset_${UUID.randomUUID().toString().take(8)}",
        displayName = label,
        type = MediaType.AUDIO,
        relativePath = relPath,
        fingerprint = fp,
      )
    _uiState.update { it.copy(activeInsertRequest = null) }
    insertAudioAssetAtAnchor(asset = asset, targetTrackId = targetTrackId, anchorMs = insertAnchor)
  }

  fun insertStudioSoundAtPlayhead(
    preset: StudioSoundPreset,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
  ) {
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    val mediaDir = resolveMediaDirectory()
    val wavFile = StudioSoundGenerator.ensureSoundFile(preset = preset, mediaDir = mediaDir)
    val relPath = "${resolveMediaDirName()}/${wavFile.name}"
    val fingerprint =
      mediaProbe?.probeFile(wavFile, fallbackMimeType = "audio/wav")?.let { probed ->
        probed.copy(durationMs = maxOf(probed.durationMs, preset.durationMs))
      } ?: com.example.core.model.MediaFingerprint(
        byteSize = wavFile.length(),
        durationMs = preset.durationMs,
        partialSha256 = "studio_${preset.id}",
        mimeType = "audio/wav",
        hasAudio = true,
      )
    val assetId = "asset_${preset.id}"
    val existingAsset = _uiState.value.assets.find { it.assetId == assetId }
    val asset =
      existingAsset ?: MediaAsset(
        assetId = assetId,
        type = MediaType.AUDIO,
        displayName = preset.title,
        relativePath = relPath,
        fingerprint = fingerprint,
      )
    insertAudioAssetAtAnchor(asset = asset, targetTrackId = targetTrackId, anchorMs = insertAnchor)
  }

  private fun insertAudioAssetAtAnchor(
    asset: MediaAsset,
    targetTrackId: String?,
    anchorMs: Long,
  ) {
    val current = _uiState.value
    val rawDurationMs = asset.fingerprint.durationMs.coerceAtLeast(500L)
    val durationMs =
      engine.adaptAudioDurationToMainVideo(
        state = current.timeline,
        anchorMs = anchorMs,
        rawAssetDurationMs = rawDurationMs,
      )
    val (preparedTimeline, resolvedTrackId) =
      resolveTargetTrackAndState(
        initialState = current.timeline,
        preferredTrackId = targetTrackId,
        type = TrackType.AUDIO,
        isOverlay = false,
        startMs = anchorMs,
        durationMs = durationMs,
      )
    val clipId = "clip_aud_${UUID.randomUUID().toString().take(6)}"
    val newClip =
      TimelineClip(
        clipId = clipId,
        trackId = resolvedTrackId,
        kind = ClipKind.AUDIO,
        label = asset.displayName,
        timelineStartMs = anchorMs,
        timelineEndMs = anchorMs + durationMs,
        sourceInMs = 0L,
        sourceOutMs = durationMs,
        assetId = asset.assetId,
        audioConfig = AudioClipConfig(volume = 1.0f),
      )
    val inserted = engine.insertClip(preparedTimeline, newClip, ripple = false)
    if (inserted is TimelineOperationResult.Success) {
      pushHistory(current)
      val nextAssets = if (current.assets.any { it.assetId == asset.assetId }) current.assets else current.assets + asset
      val adaptedNotice =
        if (durationMs < rawDurationMs) {
          "Audio adaptado al video (${formatAnchorLabel(anchorMs + durationMs)} de ${formatAnchorLabel(rawDurationMs)})"
        } else {
          "Audio insertado en ${formatAnchorLabel(anchorMs)}"
        }
      _uiState.update {
        it.copy(
          assets = nextAssets,
          timeline = inserted.newState,
          selectedClipId = clipId,
          isImportingMedia = false,
          activeInsertRequest = null,
          activeSubPanel = EditorToolSubPanel.ADJUSTMENTS,
          activeInspectorTab = InspectorTab.AUDIO,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = adaptedNotice,
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
      refreshCacheStorageStats()
    } else {
      _uiState.update { it.copy(isImportingMedia = false) }
    }
  }

  fun importOverlayImageAtPlayhead(
    uri: Uri,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
    opacity: Float = 1.0f,
    cropLeft: Float = 0.0f,
    cropTop: Float = 0.0f,
    cropRight: Float = 1.0f,
    cropBottom: Float = 1.0f,
  ) {
    val probe = mediaProbe ?: return
    probe.tryPersistUriPermission(uri)
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    _uiState.update { it.copy(isImportingMedia = true, activeInsertRequest = null, lastStatusMessage = null) }
    viewModelScope.launch {
      probe.importIntoPortableProject(
        sourceUri = uri,
        projectRootDir = projectRootDir,
        mediaDirName = resolveMediaDirName(),
        preferredMediaType = MediaType.IMAGE,
      ).onSuccess { asset ->
        val durationMs = asset.fingerprint.durationMs.coerceAtLeast(MediaProbe.DEFAULT_IMAGE_DURATION_MS)
        insertOverlayClipInternal(
          asset = asset,
          label = asset.displayName,
          durationMs = durationMs,
          overlayKind = OverlayContentKind.IMAGE,
          stickerId = null,
          targetTrackId = targetTrackId,
          anchorMs = insertAnchor,
          opacity = opacity,
          cropLeft = cropLeft,
          cropTop = cropTop,
          cropRight = cropRight,
          cropBottom = cropBottom,
        )
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isImportingMedia = false,
            lastStatusMessage = err.message ?: "No se pudo importar la imagen seleccionada",
          )
        }
      }
    }
  }

  fun insertStickerOrLogoAtPlayhead(
    stickerId: String,
    title: String,
    isLogo: Boolean,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
    durationMs: Long = 3_500L,
    opacity: Float = 1.0f,
    cropLeft: Float = 0.0f,
    cropTop: Float = 0.0f,
    cropRight: Float = 1.0f,
    cropBottom: Float = 1.0f,
  ) {
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    insertOverlayClipInternal(
      asset = null,
      label = title,
      durationMs = durationMs.coerceAtLeast(500L),
      overlayKind = if (isLogo) OverlayContentKind.LOGO else OverlayContentKind.STICKER,
      stickerId = stickerId,
      targetTrackId = targetTrackId,
      anchorMs = insertAnchor,
      opacity = opacity,
      cropLeft = cropLeft,
      cropTop = cropTop,
      cropRight = cropRight,
      cropBottom = cropBottom,
    )
  }

  fun importPipVideoAtPlayhead(
    uri: Uri,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
    opacity: Float = 1.0f,
    cropLeft: Float = 0.0f,
    cropTop: Float = 0.0f,
    cropRight: Float = 1.0f,
    cropBottom: Float = 1.0f,
  ) {
    val probe = mediaProbe ?: return
    probe.tryPersistUriPermission(uri)
    val insertAnchor = (anchorMs ?: _uiState.value.timeline.playheadMs).coerceAtLeast(0L)
    _uiState.update { it.copy(isImportingMedia = true, activeInsertRequest = null, lastStatusMessage = null) }
    viewModelScope.launch {
      probe.importIntoPortableProject(
        sourceUri = uri,
        projectRootDir = projectRootDir,
        mediaDirName = resolveMediaDirName(),
        preferredMediaType = MediaType.VIDEO,
      ).onSuccess { asset ->
        val durationMs = asset.fingerprint.durationMs.coerceAtLeast(1_500L)
        insertOverlayClipInternal(
          asset = asset,
          label = "PiP: ${asset.displayName}",
          durationMs = durationMs,
          overlayKind = OverlayContentKind.VIDEO_PIP,
          stickerId = null,
          targetTrackId = targetTrackId,
          anchorMs = insertAnchor,
          opacity = opacity,
          cropLeft = cropLeft,
          cropTop = cropTop,
          cropRight = cropRight,
          cropBottom = cropBottom,
        )
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isImportingMedia = false,
            lastStatusMessage = err.message ?: "No se pudo importar el video PiP",
          )
        }
      }
    }
  }

  fun insertAssetAsPipAtPlayhead(
    assetId: String,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
    opacity: Float = 1.0f,
    cropLeft: Float = 0.0f,
    cropTop: Float = 0.0f,
    cropRight: Float = 1.0f,
    cropBottom: Float = 1.0f,
  ) {
    val current = _uiState.value
    val asset = current.assets.find { it.assetId == assetId } ?: return
    val insertAnchor = (anchorMs ?: current.timeline.playheadMs).coerceAtLeast(0L)
    val durationMs = asset.fingerprint.durationMs.coerceAtLeast(1_500L)
    val kind = if (asset.type == MediaType.IMAGE) OverlayContentKind.IMAGE else OverlayContentKind.VIDEO_PIP
    insertOverlayClipInternal(
      asset = asset,
      label = if (kind == OverlayContentKind.IMAGE) asset.displayName else "PiP: ${asset.displayName}",
      durationMs = durationMs,
      overlayKind = kind,
      stickerId = null,
      targetTrackId = targetTrackId,
      anchorMs = insertAnchor,
      opacity = opacity,
      cropLeft = cropLeft,
      cropTop = cropTop,
      cropRight = cropRight,
      cropBottom = cropBottom,
    )
  }

  private fun insertOverlayClipInternal(
    asset: MediaAsset?,
    label: String,
    durationMs: Long,
    overlayKind: OverlayContentKind,
    stickerId: String?,
    targetTrackId: String?,
    anchorMs: Long,
    opacity: Float = 1.0f,
    cropLeft: Float = 0.0f,
    cropTop: Float = 0.0f,
    cropRight: Float = 1.0f,
    cropBottom: Float = 1.0f,
    keepSheetOpen: Boolean = false,
  ) {
    val current = _uiState.value
    val (preparedTimeline, resolvedTrackId) =
      resolveTargetTrackAndState(
        initialState = current.timeline,
        preferredTrackId = targetTrackId,
        type = TrackType.VIDEO,
        isOverlay = true,
        startMs = anchorMs,
        durationMs = durationMs,
      )
    val clipId = "clip_ovl_${UUID.randomUUID().toString().take(6)}"
    val initialScale =
      when (overlayKind) {
        OverlayContentKind.VIDEO_PIP -> 0.45f
        OverlayContentKind.IMAGE -> 0.55f
        OverlayContentKind.STICKER, OverlayContentKind.LOGO ->
          com.example.core.model.GraphicOverlayLibrary.findById(stickerId)?.defaultScale ?: 0.50f
        OverlayContentKind.NONE -> 1.0f
      }
    val initialOffsetX = if (overlayKind == OverlayContentKind.VIDEO_PIP) 0.24f else 0.0f
    val initialOffsetY = if (overlayKind == OverlayContentKind.VIDEO_PIP) -0.20f else 0.0f
    val safeLeft = ColorGradeBounds.clampCropLeft(cropLeft)
    val safeTop = ColorGradeBounds.clampCropTop(cropTop)
    val safeRight = ColorGradeBounds.clampCropRight(cropRight, safeLeft)
    val safeBottom = ColorGradeBounds.clampCropBottom(cropBottom, safeTop)
    val newClip =
      TimelineClip(
        clipId = clipId,
        trackId = resolvedTrackId,
        kind = ClipKind.VIDEO,
        label = label,
        timelineStartMs = anchorMs,
        timelineEndMs = anchorMs + durationMs,
        sourceInMs = 0L,
        sourceOutMs = durationMs,
        assetId = asset?.assetId,
        videoConfig =
          VideoClipConfig(
            scale = initialScale,
            opacity = opacity.coerceIn(0.1f, 1.0f),
            offsetX = initialOffsetX,
            offsetY = initialOffsetY,
            overlayKind = overlayKind,
            stickerId = stickerId,
            cropLeft = safeLeft,
            cropTop = safeTop,
            cropRight = safeRight,
            cropBottom = safeBottom,
          ),
      )
    val inserted = engine.insertClip(preparedTimeline, newClip, ripple = false)
    if (inserted is TimelineOperationResult.Success) {
      pushHistory(current)
      val nextAssets =
        if (asset != null && current.assets.none { it.assetId == asset.assetId }) {
          current.assets + asset
        } else {
          current.assets
        }
      _uiState.update {
        it.copy(
          assets = nextAssets,
          timeline = inserted.newState,
          selectedClipId = clipId,
          isImportingMedia = false,
          activeInsertRequest = null,
          activeSubPanel = if (keepSheetOpen) it.activeSubPanel else EditorToolSubPanel.ADJUSTMENTS,
          activeInspectorTab = if (keepSheetOpen) it.activeInspectorTab else InspectorTab.TRANSFORM,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Superposición añadida en ${formatAnchorLabel(anchorMs)}",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
      if (asset != null) refreshCacheStorageStats()
    } else {
      _uiState.update { it.copy(isImportingMedia = false, activeInsertRequest = null) }
    }
  }

  fun insertAdjustmentEffectAtPlayhead(
    label: String,
    config: AdjustmentClipConfig,
    durationMs: Long = 3_000L,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
  ) {
    val current = _uiState.value
    val insertAnchor = (anchorMs ?: current.timeline.playheadMs).coerceAtLeast(0L)
    val safeDuration = durationMs.coerceAtLeast(500L)
    val (preparedTimeline, resolvedTrackId) =
      resolveTargetTrackAndState(
        initialState = current.timeline,
        preferredTrackId = targetTrackId,
        type = TrackType.ADJUSTMENT,
        isOverlay = false,
        startMs = insertAnchor,
        durationMs = safeDuration,
      )
    val clipId = "clip_fx_${UUID.randomUUID().toString().take(6)}"
    val newClip =
      TimelineClip(
        clipId = clipId,
        trackId = resolvedTrackId,
        kind = ClipKind.ADJUSTMENT,
        label = label,
        timelineStartMs = insertAnchor,
        timelineEndMs = insertAnchor + safeDuration,
        adjustmentConfig = ColorGradeBounds.clampAdjustmentColor(config),
      )
    val inserted = engine.insertClip(preparedTimeline, newClip, ripple = false)
    if (inserted is TimelineOperationResult.Success) {
      pushHistory(current)
      _uiState.update {
        it.copy(
          timeline = inserted.newState,
          selectedClipId = clipId,
          activeInsertRequest = null,
          activeSubPanel = EditorToolSubPanel.ADJUSTMENTS,
          activeInspectorTab = InspectorTab.COLOR_LUT,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Efecto '$label' insertado (${safeDuration / 1000.0}s)",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    } else {
      _uiState.update { it.copy(activeInsertRequest = null) }
    }
  }

  fun insertTextSubtitleAtPlayhead(
    text: String,
    stylePreset: SubtitleStylePreset,
    targetTrackId: String? = _uiState.value.activeInsertRequest?.targetTrackId,
    anchorMs: Long? = _uiState.value.activeInsertRequest?.anchorMs,
    durationMs: Long = 3_000L,
  ) {
    val current = _uiState.value
    val insertAnchor = (anchorMs ?: current.timeline.playheadMs).coerceAtLeast(0L)
    val safeDuration = durationMs.coerceAtLeast(500L)
    val cleanText = text.trim().ifBlank { "Nuevo texto" }
    val (preparedTimeline, resolvedTrackId) =
      resolveTargetTrackAndState(
        initialState = current.timeline,
        preferredTrackId = targetTrackId,
        type = TrackType.SUBTITLE,
        isOverlay = false,
        startMs = insertAnchor,
        durationMs = safeDuration,
      )
    val clipId = "clip_sub_${UUID.randomUUID().toString().take(6)}"
    val newClip =
      TimelineClip(
        clipId = clipId,
        trackId = resolvedTrackId,
        kind = ClipKind.SUBTITLE,
        label = cleanText.take(24),
        timelineStartMs = insertAnchor,
        timelineEndMs = insertAnchor + safeDuration,
        subtitleConfig = stylePreset.toSubtitleConfig(cleanText),
      )
    val inserted = engine.insertClip(preparedTimeline, newClip, ripple = false)
    if (inserted is TimelineOperationResult.Success) {
      pushHistory(current)
      _uiState.update {
        it.copy(
          timeline = inserted.newState,
          selectedClipId = clipId,
          activeInsertRequest = null,
          activeSubPanel = EditorToolSubPanel.ADJUSTMENTS,
          activeInspectorTab = InspectorTab.SPEED_SUBTITLES,
          canUndo = historyManager.canUndo,
          canRedo = historyManager.canRedo,
          undoStepsCount = historyManager.undoCount,
          redoStepsCount = historyManager.redoCount,
          lastStatusMessage = "Texto añadido en ${formatAnchorLabel(insertAnchor)}",
        )
      }
      syncPreviewComposition()
      persistCurrentProjectAsync()
    } else {
      _uiState.update { it.copy(activeInsertRequest = null) }
    }
  }

  private fun formatAnchorLabel(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1_000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
  }

  private fun syncCurrentDocIntoStore() {
    val current = _uiState.value
    projectDoc =
      projectDoc.copy(
        name = current.projectName,
        updatedAtIso = Instant.now().toString(),
        timeline = current.timeline,
        assets = current.assets,
        snapshots = current.snapshots,
        sequences = current.sequences,
        activeSequenceId = current.activeSequenceId,
        appliedAiAdjustments = current.appliedAiAdjustments,
        aiPilotMemory = current.aiPilotMemory,
        selectedClipId = current.selectedClipId,
        selectedExportPresetName = current.selectedExportPreset.name,
        exportConfig = current.customExportConfig,
        savedLutPresets = current.savedLutPresets,
      )
    projectStore[projectDoc.projectId] = projectDoc
  }

  private fun persistCurrentProjectAsync() {
    syncCurrentDocIntoStore()
    val snapshot = projectDoc
    _uiState.update { it.copy(recentProjects = buildRecentSummaries(snapshot.projectId)) }
    val repo = projectRepository ?: return
    viewModelScope.launch {
      repo.saveProject(snapshot)
      refreshRecentProjectsFromDiskOrStore(snapshot.projectId)
      refreshCacheStorageStatsInternal()
    }
  }

  private suspend fun initializePersistentProjects() {
    val repo = projectRepository ?: return
    val savedDocs = repo.listRecentProjects()
    if (savedDocs.isEmpty()) {
      repo.saveProject(projectDoc)
      refreshRecentProjectsFromDiskOrStore(projectDoc.projectId)
    } else {
      savedDocs.forEach { doc -> projectStore[doc.projectId] = doc }
      applyLoadedProjectDocument(savedDocs.first())
    }
    refreshCacheStorageStatsInternal()
  }

  private fun applyLoadedProjectDocument(loaded: ProjectDocument) {
    projectStore[loaded.projectId] = loaded
    projectDoc = loaded
    BuiltInLutPresets.syncCustomPresets(loaded.savedLutPresets)
    historyManager.clear()
    cancelAiBackgroundJobs(clearRollbacks = true)
    val resolvedPreset =
      ExportPreset.entries.firstOrNull { it.name == loaded.selectedExportPresetName }
        ?: ExportPreset.HD_1080P_H264
    val resolvedClipId =
      loaded.selectedClipId?.takeIf { id -> loaded.timeline.clips.any { it.clipId == id } }
        ?: loaded.timeline.clips.firstOrNull()?.clipId
    _uiState.update {
      it.copy(
        projectName = loaded.name,
        recentProjects = buildRecentSummaries(loaded.projectId),
        timeline = loaded.timeline,
        assets = loaded.assets,
        selectedClipId = resolvedClipId,
        selectedExportPreset = resolvedPreset,
        customExportConfig = loaded.exportConfig,
        appliedAiAdjustments = loaded.appliedAiAdjustments,
        aiPilotMemory = loaded.aiPilotMemory,
        aiPilotSession = null,
        isRunningAiPilot = false,
        editAnalysisReport = null,
        isAnalyzingEdits = false,
        isAnalyzingRhythm = false,
        canUndo = false,
        canRedo = false,
        undoStepsCount = 0,
        redoStepsCount = 0,
        snapshots = loaded.snapshots,
        sequences = loaded.sequences,
        activeSequenceId = loaded.activeSequenceId,
        savedLutPresets = loaded.savedLutPresets,
        activeSubPanel = EditorToolSubPanel.NONE,
        activeSheet = EditorToolSheet.NONE,
        activeInsertRequest = null,
        selectedTransitionCut = null,
        canvasSpec = loaded.canvas,
        proposedHookOptions = emptyList(),
        lastStatusMessage = null,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
  }

  private suspend fun refreshRecentProjectsFromDiskOrStore(activeId: String) {
    val repo = projectRepository
    if (repo != null) {
      val onDisk = repo.listRecentProjects()
      onDisk.forEach { doc -> projectStore[doc.projectId] = doc }
    }
    _uiState.update { it.copy(recentProjects = buildRecentSummaries(activeId)) }
  }

  private fun buildRecentSummaries(activeId: String): List<RecentProjectSummary> =
    projectStore.values
      .sortedByDescending { it.updatedAtIso }
      .map { doc ->
        val isSavedFile = projectRepository?.projectFileFor(doc.projectId)?.exists() == true
        RecentProjectSummary(
          projectId = doc.projectId,
          name = doc.name,
          updatedAtIso = doc.updatedAtIso,
          clipCount = doc.timeline.clips.size,
          durationMs = doc.timeline.totalDurationMs,
          isActive = doc.projectId == activeId,
          aiAdjustmentCount = doc.appliedAiAdjustments.size,
          isSavedLocally = isSavedFile,
        )
      }

  fun refreshCacheStorageStats() {
    viewModelScope.launch {
      refreshCacheStorageStatsInternal()
    }
  }

  private suspend fun refreshCacheStorageStatsInternal() {
    val manager = tempCacheStorageManager ?: return
    val stats = manager.measureStorage()
    _uiState.update { it.copy(cacheStorageStats = stats) }
  }

  private fun resolveProtectedProjectFilePaths(
    stateAssets: List<MediaAsset>,
    extraDocs: List<ProjectDocument>,
  ): Set<String> {
    val protected = linkedSetOf<String>()
    fun addPath(rawPath: String?) {
      val path = rawPath?.trim().orEmpty()
      if (path.isEmpty()) return
      val file = File(path)
      val resolved = if (file.isAbsolute) file else File(projectRootDir, path)
      protected += resolved.absolutePath
      runCatching { resolved.canonicalPath }.getOrNull()?.let { canonical ->
        protected += canonical
      }
    }
    fun protectTimeline(timeline: TimelineState) {
      timeline.clips.forEach { clip ->
        addPath(clip.adjustmentConfig?.lutRelativePath)
      }
    }
    stateAssets.forEach { asset -> addPath(asset.relativePath) }
    projectStore.values.forEach { doc ->
      doc.assets.forEach { asset -> addPath(asset.relativePath) }
      protectTimeline(doc.timeline)
      doc.snapshots.forEach { snapshot -> protectTimeline(snapshot.timeline) }
      doc.sequences.forEach { sequence -> protectTimeline(sequence.timeline) }
    }
    extraDocs.forEach { doc ->
      doc.assets.forEach { asset -> addPath(asset.relativePath) }
      protectTimeline(doc.timeline)
      doc.snapshots.forEach { snapshot -> protectTimeline(snapshot.timeline) }
      doc.sequences.forEach { sequence -> protectTimeline(sequence.timeline) }
    }
    _uiState.value.assets.forEach { asset -> addPath(asset.relativePath) }
    protectTimeline(_uiState.value.timeline)
    return protected
  }

  fun clearTemporaryCache() {
    val manager = tempCacheStorageManager ?: return
    syncCurrentDocIntoStore()
    val activeJobs =
      exportQueue.value.filter {
        it.status == ExportJobStatus.RUNNING || it.status == ExportJobStatus.QUEUED
      }
    val hasActiveExport = activeJobs.isNotEmpty()
    val activePaths = exportQueueManager?.activeExportFilePaths().orEmpty()
    val preserveDirs =
      buildSet {
        add(TempCacheStorageManager.DIR_MEDIA)
        if (hasActiveExport && activePaths.isEmpty()) {
          add(TempCacheStorageManager.DIR_EXPORT_STAGING)
        }
      }
    val snapshotAssets = _uiState.value.assets
    _uiState.update { it.copy(isClearingCache = true) }
    viewModelScope.launch {
      val savedDocs = runCatching { projectRepository?.listRecentProjects().orEmpty() }.getOrDefault(emptyList())
      val protectedProjectFiles = resolveProtectedProjectFilePaths(snapshotAssets, savedDocs)
      val preserveFiles =
        buildSet {
          addAll(protectedProjectFiles)
          if (hasActiveExport) addAll(activePaths)
        }
      val updatedStats =
        manager.clearTemporaryCachePreservingFiles(
          preserveDirectories = preserveDirs,
          preserveFilePaths = preserveFiles,
        )
      thumbnailCache?.clear()
      waveformCache?.clearMemoryCache()
      _uiState.update { state ->
        val cleanedAssets =
          state.assets.map { asset ->
            if (asset.proxyRelativePath != null) {
              val proxyExists = File(projectRootDir, asset.proxyRelativePath).exists()
              if (!proxyExists) asset.copy(proxyRelativePath = null) else asset
            } else {
              asset
            }
          }
        state.copy(
          assets = cleanedAssets,
          cacheStorageStats = updatedStats,
          isClearingCache = false,
          lastStatusMessage =
            if (hasActiveExport) {
              "Caché temporal limpiada (archivos del proyecto y exportación activa intactos)."
            } else {
              "Caché temporal limpiada. Tus medios y proyectos permanecen intactos."
            },
        )
      }
      persistCurrentProjectAsync()
      syncPreviewComposition()
    }
  }

  fun generateProxiesForAllAssets() {
    val manager = proxyManager ?: return
    val assetsSnapshot = _uiState.value.assets
    if (assetsSnapshot.isEmpty()) {
      _uiState.update {
        it.copy(lastStatusMessage = "Importa un video real primero para generar su proxy")
      }
      return
    }
    val targetHeight = _uiState.value.renderSettings.proxyTargetHeight

    viewModelScope.launch {
      var updatedAssets = assetsSnapshot
      for (asset in assetsSnapshot) {
        manager.generateProxyForAsset(
          asset = asset,
          projectRootDir = projectRootDir,
          targetHeight = targetHeight,
        ).collect { (batchState, updatedAsset) ->
          _uiState.update { it.copy(proxyProgress = batchState) }
          if (updatedAsset != null) {
            updatedAssets =
              updatedAssets.map { existing ->
                if (existing.assetId == updatedAsset.assetId) updatedAsset else existing
              }
          }
        }
      }
      _uiState.update { it.copy(assets = updatedAssets, proxyProgress = null) }
      persistCurrentProjectAsync()
      refreshCacheStorageStatsInternal()
      syncPreviewComposition()
    }
  }

  fun selectExportPreset(preset: ExportPreset) {
    val current = _uiState.value
    val activeFxCount = countActiveVisualComplexity(current.timeline)
    val dynamicBitrate =
      ExportBitrateCalculator.resolveBitrateForPreset(
        preset = preset,
        activeFxComplexityCount = activeFxCount,
      )
    val effectiveConfig =
      preset.config.copy(
        videoBitrateKbps = dynamicBitrate,
        preferHardwareEncoder = current.customExportConfig.preferHardwareEncoder,
        lowLatencyMode = current.customExportConfig.lowLatencyMode,
      )
    _uiState.update {
      it.copy(
        selectedExportPreset = preset,
        customExportConfig = effectiveConfig,
      )
    }
    persistCurrentProjectAsync()
  }

  fun updateExportResolution(resolution: ExportResolutionOption) {
    rebuildCustomExportConfig(resolution = resolution)
  }

  fun updateExportFps(fps: Int) {
    rebuildCustomExportConfig(fps = ExportBitrateCalculator.normalizeFps(fps))
  }

  fun updateExportQualityTier(qualityTier: ExportQualityTier) {
    rebuildCustomExportConfig(qualityTier = qualityTier)
  }

  fun updateExportVideoCodec(codec: VideoCodec) {
    rebuildCustomExportConfig(videoCodec = codec)
  }

  fun updateExportPreferHardware(preferHardware: Boolean) {
    rebuildCustomExportConfig(preferHardwareEncoder = preferHardware)
  }

  fun updateExportLowLatency(lowLatency: Boolean) {
    rebuildCustomExportConfig(lowLatencyMode = lowLatency)
  }

  private fun rebuildCustomExportConfig(
    resolution: ExportResolutionOption? = null,
    fps: Int? = null,
    qualityTier: ExportQualityTier? = null,
    videoCodec: VideoCodec? = null,
    preferHardwareEncoder: Boolean? = null,
    lowLatencyMode: Boolean? = null,
  ) {
    val current = _uiState.value
    val prev = current.customExportConfig
    val isVertical = prev.height >= prev.width
    val targetRes = resolution ?: ExportBitrateCalculator.resolutionOptionFor(prev.width, prev.height)
    val targetFps = fps ?: prev.fps
    val targetTier = qualityTier ?: prev.qualityTier
    val targetCodec = videoCodec ?: prev.videoCodec
    val targetHw = preferHardwareEncoder ?: prev.preferHardwareEncoder
    val targetLowLatency = lowLatencyMode ?: prev.lowLatencyMode
    val nextCfg =
      ExportBitrateCalculator.buildCustomExportConfig(
        resolution = targetRes,
        isVertical = isVertical,
        fps = targetFps,
        videoCodec = targetCodec,
        qualityTier = targetTier,
        preferHardwareEncoder = targetHw,
        lowLatencyMode = targetLowLatency,
        activeFxComplexityCount = countActiveVisualComplexity(current.timeline),
      )
    _uiState.update { it.copy(customExportConfig = nextCfg) }
    persistCurrentProjectAsync()
  }

  private fun countActiveVisualComplexity(timeline: TimelineState): Int {
    val trackById = timeline.tracks.associateBy { it.trackId }
    return timeline.clips.count { clip ->
      clip.isEnabled &&
        (clip.kind == ClipKind.ADJUSTMENT ||
          clip.kind == ClipKind.SUBTITLE ||
          clip.videoConfig?.let {
            val isOverlayTrack = trackById[clip.trackId]?.isOverlay == true
            isOverlayTrack ||
              it.lutPresetId != null ||
              it.depthBlur > 0.005f ||
              it.highlightGlow > 0.005f ||
              it.radialBlur > 0.005f ||
              it.sharpen > 0.005f ||
              it.filmGrain > 0.005f ||
              it.chromaticAberration > 0.005f ||
              it.glitchIntensity > 0.005f ||
              it.vignette > 0.005f ||
              kotlin.math.abs(it.sCurveContrast) > 0.005f ||
              kotlin.math.abs(it.temperature) > 0.005f ||
              kotlin.math.abs(it.tint) > 0.005f ||
              it.transitionIn != null ||
              it.transitionOut != null ||
              it.keyframes.isNotEmpty()
          } == true)
    }
  }

  fun enqueueExportRange(range: ExportRange) {
    val manager = exportQueueManager ?: return
    val current = _uiState.value
    val activeConfig =
      current.customExportConfig.copy(
        videoBitrateKbps =
          ExportBitrateCalculator.calculateDynamicBitrateKbps(
            width = current.customExportConfig.width,
            height = current.customExportConfig.height,
            fps = current.customExportConfig.fps,
            videoCodec = current.customExportConfig.videoCodec,
            qualityTier = current.customExportConfig.qualityTier,
            activeFxComplexityCount = countActiveVisualComplexity(current.timeline),
          ),
      )
    val keptHooks =
      current.timeline.clips
        .filter { it.kind == ClipKind.SUBTITLE && it.appliedByAi }
        .mapNotNull { it.subtitleConfig?.text }
    viewModelScope.launch {
      agentTriggerBus.publish(
        AgentTriggerEvent.PreExportValidation(
          timeline = current.timeline,
          assets = current.assets,
          canvasSpec = current.canvasSpec,
          abBypassHeld = current.viewerAbBypassHeld,
          undoAvailable = historyManager.canUndo,
        ),
      )
      agentTriggerBus.publish(
        AgentTriggerEvent.ProjectExported(
          presetName = current.selectedExportPreset.name,
          width = activeConfig.width,
          height = activeConfig.height,
          aspectLabel = current.canvasSpec.aspectRatioLabel,
          keptHookTexts = keptHooks,
        ),
      )
    }
    manager.enqueue(
      title = "FrameLine_${range.label}",
      range = range,
      exportConfig = activeConfig,
      timelineSnapshot = current.timeline,
      assetsSnapshot = current.assets,
      projectRootDir = projectRootDir,
      appliedAiAdjustmentsSnapshot = current.appliedAiAdjustments,
      aiPilotSessionSnapshot = current.aiPilotSession,
      seoMetadata = current.lastSeoMetadata,
    )
    refreshCacheStorageStats()
  }

  fun enqueueAllMarkerChapters() {
    val manager = exportQueueManager ?: return
    val current = _uiState.value
    val activeConfig =
      current.customExportConfig.copy(
        videoBitrateKbps =
          ExportBitrateCalculator.calculateDynamicBitrateKbps(
            width = current.customExportConfig.width,
            height = current.customExportConfig.height,
            fps = current.customExportConfig.fps,
            videoCodec = current.customExportConfig.videoCodec,
            qualityTier = current.customExportConfig.qualityTier,
            activeFxComplexityCount = countActiveVisualComplexity(current.timeline),
          ),
      )
    viewModelScope.launch {
      agentTriggerBus.publish(
        AgentTriggerEvent.PreExportValidation(
          timeline = current.timeline,
          assets = current.assets,
          canvasSpec = current.canvasSpec,
          abBypassHeld = current.viewerAbBypassHeld,
          undoAvailable = historyManager.canUndo,
        ),
      )
      agentTriggerBus.publish(
        AgentTriggerEvent.ProjectExported(
          presetName = current.selectedExportPreset.name,
          width = activeConfig.width,
          height = activeConfig.height,
          aspectLabel = current.canvasSpec.aspectRatioLabel,
        ),
      )
    }
    manager.enqueueMarkerChapters(
      projectName = "FrameLine",
      exportConfig = activeConfig,
      timelineSnapshot = current.timeline,
      assetsSnapshot = current.assets,
      projectRootDir = projectRootDir,
      appliedAiAdjustmentsSnapshot = current.appliedAiAdjustments,
      aiPilotSessionSnapshot = current.aiPilotSession,
      seoMetadata = current.lastSeoMetadata,
    )
    refreshCacheStorageStats()
  }

  fun cancelExportJob(jobId: String) {
    exportQueueManager?.cancelJob(jobId)
  }

  fun retryExportJob(jobId: String) {
    val current = _uiState.value
    exportQueueManager?.retryJob(
      jobId = jobId,
      updatedTimelineSnapshot = current.timeline,
      updatedAssetsSnapshot = current.assets,
      updatedProjectRootDir = projectRootDir,
      updatedAppliedAiAdjustmentsSnapshot = current.appliedAiAdjustments,
      updatedAiPilotSessionSnapshot = current.aiPilotSession,
    )
  }

  fun clearFinishedExports() {
    exportQueueManager?.clearFinished()
    refreshCacheStorageStats()
  }

  fun ensureEditorSyncedWithRenderPlan() {
    val shared = aiOrchestrator.editorState.value
    val current = _uiState.value
    if (shared.stateRevision > current.stateRevision) {
      val validSelected =
        shared.selectedClipId?.takeIf { id -> shared.timeline.clips.any { it.clipId == id } }
          ?: current.selectedClipId?.takeIf { id -> shared.timeline.clips.any { it.clipId == id } }
      _uiState.update { state ->
        state.copy(
          projectName = shared.projectName,
          timeline = shared.timeline,
          assets = shared.assets,
          selectedClipId = validSelected,
          selectedMarkerId = shared.selectedMarkerId ?: state.selectedMarkerId,
          appliedAiAdjustments = shared.appliedAiAdjustments,
          canvasSpec = shared.canvasSpec,
          selectedExportPreset = shared.selectedExportPreset,
          customExportConfig = shared.customExportConfig,
          detectedSilences = shared.detectedSilences,
          lastSeoMetadata = shared.lastSeoMetadata,
          stateRevision = shared.stateRevision,
          latestRenderPlan = shared.latestRenderPlan ?: stateStore.rebuildRenderPlan(projectRootDir),
        )
      }
    } else if (shared.latestRenderPlan == null || current.latestRenderPlan == null) {
      val rebuilt = stateStore.rebuildRenderPlan(projectRootDir)
      _uiState.update { it.copy(latestRenderPlan = rebuilt) }
    }
    syncPreviewComposition(alsoRebuildStore = false)
  }

  fun setTargetCanvasAspect(
    width: Int,
    height: Int,
    aspectLabel: String = "${width}x${height}",
  ) {
    val current = _uiState.value
    val srcW = current.canvasSpec.width
    val srcH = current.canvasSpec.height
    pushHistory(current)
    val nextCanvas =
      current.canvasSpec.copy(
        width = width.coerceAtLeast(120),
        height = height.coerceAtLeast(120),
        aspectRatioLabel = aspectLabel,
      )
    val nextExportCfg = current.customExportConfig.copy(width = nextCanvas.width, height = nextCanvas.height)
    _uiState.update {
      it.copy(
        canvasSpec = nextCanvas,
        customExportConfig = nextExportCfg,
        executedStepMarks = emptyList(),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    persistCurrentProjectAsync()
    viewModelScope.launch {
      agentTriggerBus.publish(
        AgentTriggerEvent.TargetAspectChanged(
          sourceWidth = srcW,
          sourceHeight = srcH,
          targetWidth = nextCanvas.width,
          targetHeight = nextCanvas.height,
          targetClipId = current.selectedClipId,
          targetAspectLabel = aspectLabel,
        ),
      )
    }
  }

  fun replaceClipSourceAsset(
    clipId: String,
    newAsset: MediaAsset,
  ) {
    val current = _uiState.value
    val targetClip = current.timeline.clips.find { it.clipId == clipId } ?: return
    pushHistory(current)
    val nextAssets = (current.assets.filterNot { it.assetId == newAsset.assetId } + newAsset)
    val newDur = newAsset.fingerprint.durationMs.coerceAtLeast(400L)
    val nextClip =
      targetClip.copy(
        assetId = newAsset.assetId,
        label = newAsset.displayName,
        sourceInMs = 0L,
        sourceOutMs = minOf(targetClip.sourceOutMs.coerceAtLeast(400L), newDur),
      )
    val nextTimeline =
      current.timeline.copy(
        clips = current.timeline.clips.map { if (it.clipId == clipId) nextClip else it },
      )
    _uiState.update {
      it.copy(
        assets = nextAssets,
        timeline = nextTimeline,
        executedStepMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(it.executedStepMarks, setOf(clipId)),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    persistCurrentProjectAsync()
    viewModelScope.launch {
      agentTriggerBus.publish(
        AgentTriggerEvent.SourceClipReplaced(
          clipId = nextClip.clipId,
          clip = nextClip,
          asset = newAsset,
          projectRootDir = projectRootDir,
        ),
      )
    }
  }

  private fun syncUiToStateStore(
    bumpRevision: Boolean = true,
    rebuildRenderPlan: Boolean = true,
  ) {
    val snap = _uiState.value
    val prevSuppression = suppressExternalStoreHistoryCapture
    val prevSyncing = isSyncingToStore
    suppressExternalStoreHistoryCapture = true
    isSyncingToStore = true
    try {
      val committed =
        stateStore.commit(
          bumpRevision = bumpRevision,
          rebuildRenderPlan = rebuildRenderPlan,
          rootDir = projectRootDir,
        ) { prev ->
          prev.copy(
            projectName = snap.projectName,
            timeline = snap.timeline,
            assets = snap.assets,
            selectedClipId = snap.selectedClipId,
            selectedMarkerId = snap.selectedMarkerId,
            appliedAiAdjustments = snap.appliedAiAdjustments,
            canvasSpec = snap.canvasSpec,
            selectedExportPreset = snap.selectedExportPreset,
            customExportConfig = snap.customExportConfig,
            renderSettings = snap.renderSettings,
            savedSubtitleStyles = snap.savedSubtitleStyles,
            savedLutPresets = snap.savedLutPresets,
            detectedSilences = snap.detectedSilences,
            lastSeoMetadata = snap.lastSeoMetadata,
            viewerAbBypassHeld = snap.viewerAbBypassHeld,
            canUndo = snap.canUndo,
            canRedo = snap.canRedo,
            executedStepMarks = snap.executedStepMarks,
            validatedEditPlan =
              qualityGuardAgent.latestValidatedPlan?.let { vp ->
                ValidatedEditPlanDigest(
                  planId = vp.proposal.proposalId,
                  passed = vp.passed,
                  violations = vp.violations,
                  undoRedoCoherent = vp.undoRedoCoherent,
                  abCompareCoherent = vp.abCompareCoherent,
                )
              } ?: prev.validatedEditPlan,
          )
        }
      _uiState.update { state ->
        if (state.stateRevision == committed.stateRevision && state.latestRenderPlan == committed.latestRenderPlan) {
          state
        } else {
          state.copy(
            stateRevision = committed.stateRevision,
            latestRenderPlan = committed.latestRenderPlan,
            executedStepMarks = committed.executedStepMarks,
          )
        }
      }
    } finally {
      suppressExternalStoreHistoryCapture = prevSuppression
      isSyncingToStore = prevSyncing
    }
  }

  private fun syncPreviewComposition(alsoRebuildStore: Boolean = true) {
    if (alsoRebuildStore) {
      syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    }
    val current = _uiState.value
    if (current.assets.isNotEmpty()) {
      previewController?.loadTimelinePreview(
        timeline = current.timeline,
        assets = current.assets,
        projectRootDir = projectRootDir,
        renderSettings = current.renderSettings,
        deviceProfile = current.deviceProfile,
        customLutPresets = current.savedLutPresets,
      )
    }
  }

  // --- Paso 5: Módulo opcional y desactivable de IA Local ---

  fun setLocalAiEnabled(enabled: Boolean) {
    val nextSettings = _uiState.value.localAiSettings.copy(enabled = enabled)
    if (enabled) {
      resourceGuard?.startMonitoring(nextSettings)
    } else {
      dictationJob?.cancel()
      dictationJob = null
      resourceGuard?.stopMonitoring()
    }
    val snap = resourceGuard?.refreshNow(nextSettings) ?: _uiState.value.resourceSnapshot
    val profile = resourceGuard?.resolveDeviceProfile(nextSettings) ?: _uiState.value.deviceProfile
    _uiState.update {
      it.copy(
        localAiSettings = nextSettings,
        resourceSnapshot = snap,
        deviceProfile = profile,
        editAnalysisReport = if (enabled) it.editAnalysisReport else null,
        aiPilotSession = if (enabled) it.aiPilotSession else null,
        isRunningAiPilot = false,
        beatCandidates = if (enabled) it.beatCandidates else emptyList(),
        isDictatingSubtitle = if (enabled) it.isDictatingSubtitle else false,
        partialTranscript = if (enabled) it.partialTranscript else null,
        lastStatusMessage = null,
      )
    }
  }

  fun selectLocalModelProfile(profile: LocalModelProfile) {
    val nextSettings = _uiState.value.localAiSettings.copy(profile = profile)
    val snap = resourceGuard?.refreshNow(nextSettings) ?: _uiState.value.resourceSnapshot
    val deviceProf = resourceGuard?.resolveDeviceProfile(nextSettings) ?: _uiState.value.deviceProfile
    _uiState.update {
      it.copy(localAiSettings = nextSettings, resourceSnapshot = snap, deviceProfile = deviceProf)
    }
  }

  fun setAllowOnBatterySaver(allow: Boolean) {
    val nextSettings = _uiState.value.localAiSettings.copy(allowOnBatterySaver = allow)
    val snap = resourceGuard?.refreshNow(nextSettings) ?: _uiState.value.resourceSnapshot
    val deviceProf = resourceGuard?.resolveDeviceProfile(nextSettings) ?: _uiState.value.deviceProfile
    _uiState.update {
      it.copy(localAiSettings = nextSettings, resourceSnapshot = snap, deviceProfile = deviceProf)
    }
  }

  fun analyzeCurrentClipWithAssistant() {
    val current = _uiState.value
    if (!current.localAiSettings.enabled) {
      _uiState.update { it.copy(lastStatusMessage = "Activa el módulo de IA local primero") }
      return
    }
    val targetClip =
      current.selectedClip
        ?: current.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO && it.isEnabled }
        ?: current.timeline.clips.firstOrNull()
    if (targetClip == null) {
      _uiState.update { it.copy(lastStatusMessage = "No hay clips en la línea de tiempo para analizar") }
      return
    }
    val asset = targetClip.assetId?.let { id -> current.assets.find { it.assetId == id } }
    if (current.isAnalyzingEdits || orchestrationActive.get()) return
    val assistant = localEditAssistant ?: return
    val expectedProjectId = projectDoc.projectId
    val operationsContext = buildOperationsContextSnapshot(current)

    _uiState.update { it.copy(isAnalyzingEdits = true, lastStatusMessage = null) }
    analyzeEditsJob =
      viewModelScope.launch {
        try {
          val analysisResult =
            withContext(workDispatcher) {
              assistant.analyzeForEdits(
                timeline = current.timeline,
                selectedClip = targetClip,
                asset = asset,
                projectRootDir = projectRootDir,
                settings = current.localAiSettings,
                operationsContext = operationsContext,
              )
            }
          analysisResult
            .onSuccess { report ->
              if (projectDoc.projectId != expectedProjectId) return@onSuccess
              _uiState.update {
                it.copy(
                  deviceProfile = report.deviceProfile,
                  editAnalysisReport = report,
                  isAnalyzingEdits = false,
                  lastStatusMessage = null,
                )
              }
            }
            .onFailure { error ->
              if (projectDoc.projectId != expectedProjectId) return@onFailure
              _uiState.update {
                it.copy(
                  isAnalyzingEdits = false,
                  lastStatusMessage = error.localizedMessage ?: "No se pudo analizar el clip",
                )
              }
            }
        } finally {
          _uiState.update { it.copy(isAnalyzingEdits = false) }
        }
      }
  }

  fun applyEditSuggestion(suggestionId: String) {
    val current = _uiState.value
    val report = current.editAnalysisReport ?: return
    val suggestion = report.suggestions.find { it.suggestionId == suggestionId } ?: return
    if (suggestion.status != EditFixStatus.PENDING) return

    var updatedTimeline = current.timeline
    var nextSelectedId = current.selectedClipId
    var applied = false
    var rollbackRecord: AiSuggestionRollback? = null

    when (val payload = suggestion.payload) {
      is EditFixPayload.ColorLightFix -> {
        val overlappingAdj =
          updatedTimeline.clips.firstOrNull {
            it.kind == ClipKind.ADJUSTMENT &&
              it.timelineStartMs < payload.spanEndMs &&
              it.timelineEndMs > payload.spanStartMs
          }
        if (overlappingAdj != null) {
          val previousCfg = overlappingAdj.adjustmentConfig
          val res =
            engine.updateAdjustmentConfig(updatedTimeline, overlappingAdj.clipId) { cfg ->
              cfg.copy(
                brightness = payload.brightness,
                contrast = payload.contrast,
                saturation = payload.saturation,
              )
            }
          if (res is TimelineOperationResult.Success) {
            updatedTimeline = res.newState
            rollbackRecord = AiSuggestionRollback.ModifiedAdjustment(overlappingAdj.clipId, previousCfg)
            applied = true
          }
        } else {
          val adjTrackId =
            updatedTimeline.tracks.firstOrNull { it.type == TrackType.ADJUSTMENT }?.trackId
          if (adjTrackId != null) {
            val adjClip =
              TimelineClip(
                clipId = "clip_ai_lut_${UUID.randomUUID().toString().take(5)}",
                trackId = adjTrackId,
                kind = ClipKind.ADJUSTMENT,
                label = "IA Luz/Color",
                timelineStartMs = payload.spanStartMs,
                timelineEndMs = payload.spanEndMs,
                adjustmentConfig =
                  AdjustmentClipConfig(
                    brightness = payload.brightness,
                    contrast = payload.contrast,
                    saturation = payload.saturation,
                  ),
              )
            val res = engine.insertClip(updatedTimeline, adjClip, ripple = false)
            if (res is TimelineOperationResult.Success) {
              updatedTimeline = res.newState
              rollbackRecord = AiSuggestionRollback.CreatedClip(adjClip.clipId)
              applied = true
            }
          }
        }
      }

      is EditFixPayload.CutMarkersFix -> {
        if (payload.positionsMs.isNotEmpty()) {
          val beforeMarkerIds = updatedTimeline.markers.map { it.markerId }.toSet()
          payload.positionsMs.forEachIndexed { idx, posMs ->
            val label = payload.labels.getOrElse(idx) { "Corte IA ${idx + 1}" }
            updatedTimeline =
              engine.addMarker(
                state = updatedTimeline,
                positionMs = posMs,
                label = label,
                color = MarkerColor.CYAN,
                notes = "Sugerido por LocalEditAssistant",
              )
          }
          val addedIds = updatedTimeline.markers.map { it.markerId }.filterNot { it in beforeMarkerIds }
          rollbackRecord = AiSuggestionRollback.AddedMarkers(addedIds)
          applied = true
        }
      }

      is EditFixPayload.InitialKeyframesFix -> {
        val prevKeyframes =
          updatedTimeline.clips.find { it.clipId == payload.targetClipId }?.videoConfig?.keyframes.orEmpty()
        val res =
          engine.updateVideoTransform(updatedTimeline, payload.targetClipId) { cfg ->
            val merged =
              (cfg.keyframes + payload.keyframes)
                .distinctBy { it.offsetMs }
                .sortedBy { it.offsetMs }
            cfg.copy(keyframes = merged)
          }
        if (res is TimelineOperationResult.Success) {
          updatedTimeline = res.newState
          nextSelectedId = payload.targetClipId
          rollbackRecord = AiSuggestionRollback.AddedKeyframes(payload.targetClipId, prevKeyframes)
          applied = true
        }
      }

      is EditFixPayload.AudioFadeFix -> {
        val targetClip = updatedTimeline.clips.find { it.clipId == payload.targetClipId }
        val res =
          engine.updateClipAudioMix(
            state = updatedTimeline,
            clipId = payload.targetClipId,
            volume = payload.volume,
            fadeInMs = payload.fadeInMs,
            fadeOutMs = payload.fadeOutMs,
          )
        if (res is TimelineOperationResult.Success) {
          updatedTimeline = res.newState
          nextSelectedId = payload.targetClipId
          rollbackRecord =
            AiSuggestionRollback.ModifiedAudioMix(
              targetClipId = payload.targetClipId,
              previousVideoConfig = targetClip?.videoConfig,
              previousAudioConfig = targetClip?.audioConfig,
            )
          applied = true
        }
      }
    }

    if (!applied) return

    if (rollbackRecord != null) {
      aiSuggestionRollbackMap[suggestionId] = rollbackRecord
    }
    pushHistory(current)
    val nextSuggestions =
      report.suggestions.map { item ->
        if (item.suggestionId == suggestionId) item.copy(status = EditFixStatus.APPLIED) else item
      }
    val appliedRecord =
      AppliedAiAdjustment(
        adjustmentId = "ai_adj_${UUID.randomUUID().toString().take(6)}",
        suggestionId = suggestion.suggestionId,
        category = suggestion.category.name,
        title = suggestion.title,
        rationale = suggestion.rationale,
        targetClipId = suggestion.targetClipId,
        parametersSummary = summarizeAiPayload(suggestion.payload),
        appliedAtIso = Instant.now().toString(),
        modeLabel = "Asistente IA",
      )
    aiAdjustmentRevertMap[appliedRecord.adjustmentId] =
      AiAdjustmentRevertSpec.SuggestionAdjustment(suggestionId)
    _uiState.update {
      it.copy(
        timeline = updatedTimeline,
        selectedClipId = nextSelectedId,
        appliedAiAdjustments = it.appliedAiAdjustments + appliedRecord,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        editAnalysisReport = report.copy(suggestions = nextSuggestions),
        lastStatusMessage = "Arreglo aplicado al Editor: ${suggestion.title}",
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  fun revertEditSuggestion(suggestionId: String) {
    val current = _uiState.value
    val report = current.editAnalysisReport ?: return
    val suggestion = report.suggestions.find { it.suggestionId == suggestionId } ?: return
    if (suggestion.status != EditFixStatus.APPLIED) return

    val rollback = aiSuggestionRollbackMap.remove(suggestionId)
    val revertedTimeline =
      when (rollback) {
        is AiSuggestionRollback.CreatedClip ->
          current.timeline.copy(
            clips = current.timeline.clips.filterNot { it.clipId == rollback.clipId },
          )
        is AiSuggestionRollback.ModifiedAdjustment ->
          current.timeline.copy(
            clips =
              current.timeline.clips.map { clip ->
                if (clip.clipId == rollback.clipId) {
                  clip.copy(adjustmentConfig = rollback.previousConfig)
                } else {
                  clip
                }
              },
          )
        is AiSuggestionRollback.AddedMarkers -> {
          val removeSet = rollback.markerIds.toSet()
          current.timeline.copy(
            markers = current.timeline.markers.filterNot { it.markerId in removeSet },
          )
        }
        is AiSuggestionRollback.AddedKeyframes ->
          current.timeline.copy(
            clips =
              current.timeline.clips.map { clip ->
                if (clip.clipId == rollback.targetClipId && clip.videoConfig != null) {
                  clip.copy(videoConfig = clip.videoConfig.copy(keyframes = rollback.previousKeyframes))
                } else {
                  clip
                }
              },
          )
        is AiSuggestionRollback.ModifiedAudioMix ->
          current.timeline.copy(
            clips =
              current.timeline.clips.map { clip ->
                if (clip.clipId == rollback.targetClipId) {
                  clip.copy(
                    videoConfig = rollback.previousVideoConfig ?: clip.videoConfig,
                    audioConfig = rollback.previousAudioConfig ?: clip.audioConfig,
                  )
                } else {
                  clip
                }
              },
          )
        null -> revertSuggestionFallback(current.timeline, suggestion.payload)
      }

    pushHistory(current)
    val nextSuggestions =
      report.suggestions.map { item ->
        if (item.suggestionId == suggestionId) item.copy(status = EditFixStatus.PENDING) else item
      }
    _uiState.update { state ->
      val validSelected =
        state.selectedClipId?.takeIf { id -> revertedTimeline.clips.any { it.clipId == id } }
          ?: revertedTimeline.clips.firstOrNull()?.clipId
      state.copy(
        timeline = revertedTimeline,
        selectedClipId = validSelected,
        appliedAiAdjustments = state.appliedAiAdjustments.filterNot { it.suggestionId == suggestionId },
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        editAnalysisReport = report.copy(suggestions = nextSuggestions),
        lastStatusMessage = "Sugerencia revertida en el Editor: ${suggestion.title}",
      )
    }
    syncPreviewComposition()
    persistCurrentProjectAsync()
  }

  private fun revertSuggestionFallback(
    timeline: TimelineState,
    payload: EditFixPayload,
  ): TimelineState =
    when (payload) {
      is EditFixPayload.ColorLightFix -> {
        val aiClip =
          timeline.clips.firstOrNull {
            it.kind == ClipKind.ADJUSTMENT &&
              it.clipId.startsWith("clip_ai_lut_") &&
              it.timelineStartMs == payload.spanStartMs &&
              it.timelineEndMs == payload.spanEndMs
          }
        if (aiClip != null) {
          timeline.copy(clips = timeline.clips.filterNot { it.clipId == aiClip.clipId })
        } else {
          timeline.copy(
            clips =
              timeline.clips.map { clip ->
                if (clip.kind == ClipKind.ADJUSTMENT &&
                  clip.timelineStartMs < payload.spanEndMs &&
                  clip.timelineEndMs > payload.spanStartMs
                ) {
                  clip.copy(adjustmentConfig = AdjustmentClipConfig())
                } else {
                  clip
                }
              },
          )
        }
      }
      is EditFixPayload.CutMarkersFix -> {
        val posSet = payload.positionsMs.toSet()
        timeline.copy(
          markers =
            timeline.markers.filterNot {
              it.positionMs in posSet && it.notes == "Sugerido por LocalEditAssistant"
            },
        )
      }
      is EditFixPayload.InitialKeyframesFix -> {
        val kfIds = payload.keyframes.map { it.keyframeId }.toSet()
        timeline.copy(
          clips =
            timeline.clips.map { clip ->
              if (clip.clipId == payload.targetClipId && clip.videoConfig != null) {
                clip.copy(
                  videoConfig =
                    clip.videoConfig.copy(
                      keyframes = clip.videoConfig.keyframes.filterNot { it.keyframeId in kfIds },
                    ),
                )
              } else {
                clip
              }
            },
        )
      }
      is EditFixPayload.AudioFadeFix ->
        timeline.copy(
          clips =
            timeline.clips.map { clip ->
              if (clip.clipId == payload.targetClipId) {
                clip.copy(
                  videoConfig = clip.videoConfig?.copy(fadeInMs = 0L, fadeOutMs = 0L),
                  audioConfig = clip.audioConfig?.copy(fadeInMs = 0L, fadeOutMs = 0L),
                )
              } else {
                clip
              }
            },
        )
    }

  private fun summarizeAiPayload(payload: EditFixPayload): String =
    when (payload) {
      is EditFixPayload.ColorLightFix ->
        "Brillo ${payload.brightness}, Contraste ${payload.contrast}, Sat ${payload.saturation}"
      is EditFixPayload.CutMarkersFix ->
        "${payload.positionsMs.size} marcas (${payload.labels.joinToString()})"
      is EditFixPayload.InitialKeyframesFix ->
        "${payload.keyframes.size} keyframes iniciales"
      is EditFixPayload.AudioFadeFix ->
        "FadeIn ${payload.fadeInMs}ms / FadeOut ${payload.fadeOutMs}ms"
    }

  fun dismissEditSuggestion(suggestionId: String) {
    val current = _uiState.value
    val report = current.editAnalysisReport ?: return
    val nextSuggestions =
      report.suggestions.map { item ->
        if (item.suggestionId == suggestionId && item.status == EditFixStatus.PENDING) {
          item.copy(status = EditFixStatus.DISMISSED)
        } else {
          item
        }
      }
    _uiState.update {
      it.copy(editAnalysisReport = report.copy(suggestions = nextSuggestions))
    }
  }

  fun analyzeRhythmAndSilences(clipId: String) {
    val current = _uiState.value
    if (!current.localAiSettings.enabled) {
      _uiState.update { it.copy(lastStatusMessage = "Activa el módulo de IA local primero") }
      return
    }
    val clip = current.timeline.clips.find { it.clipId == clipId } ?: return
    val asset = clip.assetId?.let { id -> current.assets.find { it.assetId == id } }
    if (asset == null) {
      _uiState.update {
        it.copy(
          lastStatusMessage = "Importa un clip multimedia local para analizar ritmo y silencios",
        )
      }
      return
    }
    if (current.isAnalyzingRhythm || orchestrationActive.get()) return
    val engineAi = localAudioAssistEngine ?: return
    val mediaFile = File(projectRootDir, asset.relativePath)
    val expectedProjectId = projectDoc.projectId
    _uiState.update { it.copy(isAnalyzingRhythm = true, lastStatusMessage = null) }

    analyzeRhythmJob =
      viewModelScope.launch {
        try {
          val result =
            withContext(Dispatchers.IO) {
              engineAi.analyzeMediaFile(mediaFile, current.localAiSettings)
            }
          result
            .onSuccess { analysis ->
              if (projectDoc.projectId != expectedProjectId) return@onSuccess
              _uiState.update {
                it.copy(
                  detectedSilences = analysis.silences,
                  beatCandidates = analysis.beats,
                  isAnalyzingRhythm = false,
                  lastStatusMessage =
                    if (analysis.beats.isEmpty() && analysis.silences.isEmpty()) {
                      "Sin pausas largas ni picos de ritmo destacados"
                    } else {
                      null
                    },
                )
              }
            }
            .onFailure { error ->
              if (projectDoc.projectId != expectedProjectId) return@onFailure
              _uiState.update {
                it.copy(
                  isAnalyzingRhythm = false,
                  lastStatusMessage = error.localizedMessage ?: "Error en análisis local",
                )
              }
            }
        } finally {
          _uiState.update { it.copy(isAnalyzingRhythm = false) }
        }
      }
  }

  fun createMarkersFromBeats() {
    val current = _uiState.value
    val candidates = current.beatCandidates
    if (candidates.isEmpty()) return
    val clipOffset = current.selectedClip?.timelineStartMs ?: 0L

    pushHistory(current)
    var updatedTimeline = current.timeline
    candidates.forEachIndexed { idx, beat ->
      updatedTimeline =
        engine.addMarker(
          state = updatedTimeline,
          positionMs = (clipOffset + beat.positionMs).coerceAtLeast(0L),
          label = "Beat ${idx + 1}",
          color = MarkerColor.AMBER,
        )
    }

    _uiState.update {
      it.copy(
        timeline = updatedTimeline,
        beatCandidates = emptyList(),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = null,
      )
    }
    persistCurrentProjectAsync()
  }

  fun isOfflineSpeechSupported(): Boolean =
    localTranscriptionBackend?.isOfflineRecognitionSupported() == true

  fun startOfflineSubtitleDictation() {
    val current = _uiState.value
    if (!current.localAiSettings.enabled) {
      _uiState.update { it.copy(lastStatusMessage = "Activa el módulo de IA local primero") }
      return
    }
    val snap = resourceGuard?.refreshNow(current.localAiSettings) ?: current.resourceSnapshot
    if (!snap.canRunInference) {
      _uiState.update { it.copy(resourceSnapshot = snap, lastStatusMessage = snap.blockReason) }
      return
    }
    val backend = localTranscriptionBackend ?: return
    dictationJob?.cancel()
    dictationJob =
      viewModelScope.launch {
        backend.startOfflineDictation().collect { event ->
          when (event) {
            LocalTranscriptionEvent.Listening ->
              _uiState.update {
                it.copy(isDictatingSubtitle = true, partialTranscript = null, lastStatusMessage = null)
              }
            is LocalTranscriptionEvent.Partial ->
              _uiState.update { it.copy(partialTranscript = event.text) }
            is LocalTranscriptionEvent.Completed -> {
              val state = _uiState.value
              val startMs = state.timeline.playheadMs
              val durationMs = (event.segment.endMs - event.segment.startMs).coerceAtLeast(1_800L)
              val subClip =
                TimelineClip(
                  clipId = "clip_sub_${UUID.randomUUID().toString().take(6)}",
                  trackId = "t_sub",
                  kind = ClipKind.SUBTITLE,
                  label = event.segment.text,
                  timelineStartMs = startMs,
                  timelineEndMs = startMs + durationMs,
                  subtitleConfig = SubtitleClipConfig(text = event.segment.text),
                )
              val inserted = engine.insertClip(state.timeline, subClip, ripple = false)
              if (inserted is TimelineOperationResult.Success) {
                pushHistory(state)
                _uiState.update {
                  it.copy(
                    timeline = inserted.newState,
                    selectedClipId = subClip.clipId,
                    canUndo = historyManager.canUndo,
                    canRedo = historyManager.canRedo,
                    undoStepsCount = historyManager.undoCount,
                    redoStepsCount = historyManager.redoCount,
                    isDictatingSubtitle = false,
                    partialTranscript = null,
                    lastStatusMessage = null,
                  )
                }
                persistCurrentProjectAsync()
              } else {
                _uiState.update { it.copy(isDictatingSubtitle = false, partialTranscript = null) }
              }
            }
            is LocalTranscriptionEvent.UnavailableOrError ->
              _uiState.update {
                it.copy(
                  isDictatingSubtitle = false,
                  partialTranscript = null,
                  lastStatusMessage = event.reason,
                )
              }
          }
        }
      }
  }

  // --- Piloto IA renovado con libre albedrío, visibilidad en vivo y memoria ---

  fun setAiPilotFocusMode(mode: AiPilotFocusMode) {
    _uiState.update { it.copy(aiPilotFocusMode = mode) }
  }

  fun setAiPilotAutonomyLevel(level: AiPilotAutonomyLevel) {
    _uiState.update { it.copy(aiPilotAutonomyLevel = level) }
  }

  fun updateAiPilotInstruction(text: String) {
    _uiState.update { it.copy(aiPilotInstruction = text) }
  }

  fun clearAiPilotMemory() {
    val current = _uiState.value
    pushHistory(current)
    _uiState.update {
      it.copy(
        aiPilotMemory = emptyList(),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = "Memoria del piloto IA reiniciada.",
      )
    }
    persistCurrentProjectAsync()
  }

  fun runAiPilot() {
    val current = _uiState.value
    if (!current.localAiSettings.enabled) {
      _uiState.update { it.copy(lastStatusMessage = "Activa el módulo de IA local primero") }
      return
    }
    val targetClip =
      current.selectedClip
        ?: current.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO && it.isEnabled }
        ?: current.timeline.clips.firstOrNull()
    if (targetClip == null) {
      _uiState.update { it.copy(lastStatusMessage = "Agrega al menos un clip en la línea de tiempo para lanzar el piloto") }
      return
    }

    val snap = resourceGuard?.refreshNow(current.localAiSettings) ?: current.resourceSnapshot
    val profile = resourceGuard?.resolveDeviceProfile(current.localAiSettings) ?: current.deviceProfile
    if (!snap.canRunInference) {
      _uiState.update {
        it.copy(
          resourceSnapshot = snap,
          deviceProfile = profile,
          lastStatusMessage = snap.blockReason ?: "Piloto bloqueado por recursos térmicos/RAM",
        )
      }
      return
    }

    if (!orchestrationActive.compareAndSet(false, true)) return

    val asset = targetClip.assetId?.let { id -> current.assets.find { it.assetId == id } }
    val runningStub =
      AiPilotSessionReport(
        sessionId = "pilot_running",
        focusMode = current.aiPilotFocusMode,
        resolvedStrategy = "Analizando material y evaluando criterio…",
        autonomyLevel = current.aiPilotAutonomyLevel,
        userInstruction = current.aiPilotInstruction.trim(),
        pilotCritiqueHeadline = "El piloto está inspeccionando luminancia, ritmo, audio y memoria del proyecto…",
        instructionStance = com.example.core.ai.api.AiInstructionStance.AUTONOMOUS_INITIATIVE,
        materialDigest = "${current.timeline.totalDurationMs / 1000.0}s · ${current.timeline.clips.size} clips",
        stepsLog = listOf("1/4 Inspeccionando clips y métricas reales…"),
        decisions = emptyList(),
        isRunning = true,
      )
    val expectedProjectId = projectDoc.projectId
    val operationsContext = buildOperationsContextSnapshot(current)
    _uiState.update { it.copy(isRunningAiPilot = true, aiPilotSession = runningStub, lastStatusMessage = null) }

    aiPilotJob =
      viewModelScope.launch {
        try {
          orchestrationMutex.withLock {
            var didMutateForPreview = false
            withContext(workDispatcher) {
              var sampledMetrics: ClipLumaMetrics? = null
              var syncedEditReport = current.editAnalysisReport
              if (localEditAssistant != null) {
                val analysisResult =
                  localEditAssistant.analyzeForEdits(
                    timeline = current.timeline,
                    selectedClip = targetClip,
                    asset = asset,
                    projectRootDir = projectRootDir,
                    settings = current.localAiSettings,
                    operationsContext = operationsContext,
                  )
                analysisResult.onSuccess { report ->
                  sampledMetrics = report.clipMetrics
                  syncedEditReport = report
                }
              }
              if (projectDoc.projectId != expectedProjectId) return@withContext

              val latest = _uiState.value
              val latestTarget =
                latest.timeline.clips.find { it.clipId == targetClip.clipId }
                  ?: latest.selectedClip
                  ?: targetClip
              val targetAsset = latestTarget.assetId?.let { id -> latest.assets.find { it.assetId == id } } ?: asset
              val explicitResMatch = Regex("""(\d{3,4})\s*[x×]\s*(\d{3,4})""").findAll(latest.aiPilotInstruction.lowercase()).lastOrNull()
              val requestedW = explicitResMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
              val requestedH = explicitResMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
              val aiEditEvent =
                AgentTriggerEvent.AiEditRequested(
                  prompt = latest.aiPilotInstruction.ifBlank { "Piloto IA (${latest.aiPilotFocusMode.label})" },
                  focusMode = latest.aiPilotFocusMode,
                  timeline = latest.timeline,
                  targetClip = latestTarget,
                  assets = latest.assets,
                  targetAsset = targetAsset,
                  canvasSpec = latest.canvasSpec,
                  targetWidth = requestedW,
                  targetHeight = requestedH,
                  targetAspectLabel = if (requestedW != null && requestedH != null) "${requestedW}x${requestedH}" else latest.canvasSpec.aspectRatioLabel,
                  projectRootDir = projectRootDir,
                )
              agentTriggerBus.publish(aiEditEvent)
              val generatedHooks = aiRetentionStrategist.latestProposal?.hookOptions.orEmpty()
              aiRetentionStrategist.latestProposal?.let { proposal ->
                agentTriggerBus.publish(
                  AgentTriggerEvent.AiProposalReady(
                    proposal = proposal,
                    timeline = latest.timeline,
                    assets = latest.assets,
                    canvasSpec = latest.canvasSpec,
                    abBypassHeld = latest.viewerAbBypassHeld,
                    undoAvailable = historyManager.canUndo,
                  ),
                )
              }

              val projectMetrics =
                LocalEditAssistant.collectProjectMetrics(
                  timeline = latest.timeline,
                  targetClip = latestTarget,
                  assets = latest.assets,
                  targetAsset = targetAsset,
                )
              val plannedReport =
                LocalAiPilotEngine.planAndCritique(
                  timeline = latest.timeline,
                  targetClip = latestTarget,
                  asset = targetAsset,
                  projectMetrics = projectMetrics,
                  clipMetrics = sampledMetrics,
                  deviceProfile = profile,
                  focusMode = latest.aiPilotFocusMode,
                  autonomyLevel = latest.aiPilotAutonomyLevel,
                  userInstruction = latest.aiPilotInstruction,
                  learnedMemory = latest.aiPilotMemory,
                )

              if (latest.aiPilotAutonomyLevel == AiPilotAutonomyLevel.AUTONOMOUS) {
                val preRunSnapshot = captureHistorySnapshot(latest)
                var workingTimeline = latest.timeline
                var nextSelectedId = latest.selectedClipId
                var nextCanvasSpec = latest.canvasSpec
                var nextExportConfig = latest.customExportConfig
                val newAdjustments = mutableListOf<AppliedAiAdjustment>()
                val finalDecisions = mutableListOf<AiPilotDecisionRecord>()
                val executionLog = plannedReport.stepsLog.toMutableList()
                pilotDecisionRollbackMap.clear()

                for (decision in plannedReport.decisions) {
                  if (decision.actionType == AiPilotActionType.CHALLENGE_NOTICE) {
                    finalDecisions += decision
                    continue
                  }
                  val outcome = executePilotPayloadOnTimeline(workingTimeline, decision.payload, latest.savedSubtitleStyles)
                  if (outcome != null) {
                    workingTimeline =
                      stampPilotTraceability(
                        beforeTimeline = workingTimeline,
                        afterTimeline = outcome.updatedTimeline,
                        actionId = decision.decisionId,
                        summaryLabel = decision.title,
                      )
                    outcome.preferredSelectedClipId?.let { nextSelectedId = it }
                    pilotDecisionRollbackMap[decision.decisionId] = outcome.rollback
                    val executedRecord = decision.copy(verdict = AiPilotDecisionVerdict.EXECUTED)
                    finalDecisions += executedRecord
                    val adjId = "pilot_adj_${UUID.randomUUID().toString().take(6)}"
                    aiAdjustmentRevertMap[adjId] =
                      AiAdjustmentRevertSpec.PilotDecisionAdjustment(
                        decisionId = decision.decisionId,
                        rollback = outcome.rollback,
                      )
                    newAdjustments +=
                      AppliedAiAdjustment(
                        adjustmentId = adjId,
                        suggestionId = decision.decisionId,
                        category = decision.actionType.name,
                        title = decision.title,
                        rationale = decision.reasonWhy,
                        targetClipId = decision.targetClipId,
                        parametersSummary = decision.parametersSummary,
                        appliedAtIso = decision.executedAtIso,
                        modeLabel =
                          ExportAiTraceability.resolvePilotModeLabel(
                            focusMode = plannedReport.focusMode,
                            resolvedStrategy = plannedReport.resolvedStrategy,
                          ),
                        appliedByAi = true,
                        aiActionId = decision.decisionId,
                        summaryLabel = decision.title,
                      )
                    executionLog += "✓ Ejecutado: ${decision.title}"
                    _uiState.update { state ->
                      state.copy(
                        timeline = workingTimeline,
                        selectedClipId = nextSelectedId,
                        appliedAiAdjustments = latest.appliedAiAdjustments + newAdjustments,
                        proposedHookOptions = generatedHooks,
                        aiPilotSession =
                          plannedReport.copy(
                            decisions = finalDecisions,
                            stepsLog = executionLog,
                            isRunning = true,
                          ),
                      )
                    }
                    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
                  } else {
                    finalDecisions += decision.copy(verdict = AiPilotDecisionVerdict.NOTED)
                  }
                }

                val reframePlan = smartReframeAgent.latestPlan
                if (requestedW != null && requestedH != null && reframePlan != null) {
                  val reframeCallId = "pilot_reframe_${UUID.randomUUID().toString().take(6)}"
                  val reframeWorking =
                    aiOrchestrator.stateStore.toWorkingState(
                      projectName = latest.projectName,
                      hardwareProfile = latest.hardwareProfile,
                      rootDir = projectRootDir,
                    ).copy(timeline = workingTimeline, canvasSpec = nextCanvasSpec, customExportConfig = nextExportConfig)
                  val reframePlanResponse =
                    com.example.core.ai.agent.AgentPlanResponse(
                      planId = reframeCallId,
                      reasoningSummary = "Smart Reframe ${reframePlan.targetWidth}x${reframePlan.targetHeight}",
                      toolCalls =
                        listOf(
                          com.example.core.ai.agent.ToolCallInvocation(
                            callId = reframeCallId,
                            toolName = AgentToolName.FRAMING_AND_MOTION,
                            arguments =
                              mapOf(
                                "motionPresetId" to "motion_zoom_in_dramatic",
                                "cropLeft" to reframePlan.cropLeft,
                                "cropTop" to reframePlan.cropTop,
                                "cropRight" to reframePlan.cropRight,
                                "cropBottom" to reframePlan.cropBottom,
                                "targetWidth" to reframePlan.targetWidth,
                                "targetHeight" to reframePlan.targetHeight,
                                "reframeAspectLabel" to reframePlan.aspectLabel,
                              ),
                          ),
                        ),
                      backendUsed = com.example.core.ai.agent.LocalLlmBackendKind.EMBEDDED_HEURISTIC,
                    )
                  val reframeProposal =
                    com.example.core.ai.agent.reactive.AiEditProposal(
                      proposalId = reframeCallId,
                      prompt = latest.aiPilotInstruction,
                      proposedCuts = emptyList(),
                      hookOptions = generatedHooks,
                      reframePlan = reframePlan,
                      toolCalls = reframePlanResponse.toolCalls,
                      planResponse = reframePlanResponse,
                      justificationSummary = "Smart Reframe ${reframePlan.sourceWidth}x${reframePlan.sourceHeight} -> ${reframePlan.targetWidth}x${reframePlan.targetHeight}",
                    )
                  agentTriggerBus.publish(
                    AgentTriggerEvent.AiProposalReady(
                      proposal = reframeProposal,
                      timeline = workingTimeline,
                      assets = latest.assets,
                      canvasSpec = nextCanvasSpec,
                      abBypassHeld = latest.viewerAbBypassHeld,
                      undoAvailable = true,
                    ),
                  )
                  val validatedReframe = qualityGuardAgent.latestValidatedPlan
                  val reframeOutcome =
                    if (validatedReframe != null) {
                      suppressExternalStoreHistoryCapture = true
                      try {
                        agentTriggerBus.publish(
                          AgentTriggerEvent.ValidatedPlanReady(
                            validatedPlan = validatedReframe,
                            workingState = reframeWorking,
                            triggerExportOnFinish = false,
                          ),
                        )
                        aiOrchestrator.lastOutcome
                      } finally {
                        suppressExternalStoreHistoryCapture = false
                      }
                    } else {
                      aiOrchestrator.executePlanAtomicallyOffMain(
                        userPrompt = latest.aiPilotInstruction,
                        plan = reframePlanResponse,
                        initialState = reframeWorking,
                      )
                    }
                  if (reframeOutcome != null && reframeOutcome.report.succeeded) {
                    workingTimeline = reframeOutcome.finalState.timeline
                    nextCanvasSpec = reframeOutcome.finalState.canvasSpec
                    nextExportConfig = reframeOutcome.finalState.customExportConfig
                    reframeOutcome.stepDeltas.forEach { delta ->
                      aiAdjustmentRevertMap[delta.adjustmentId] = AiAdjustmentRevertSpec.AgentStepAdjustment(delta)
                    }
                    newAdjustments += reframeOutcome.generatedAdjustments
                    executionLog += "✓ Encuadre IA: ${reframePlan.sourceWidth}x${reframePlan.sourceHeight} → ${reframePlan.targetWidth}x${reframePlan.targetHeight}"
                  }
                }

                val finalReport =
                  plannedReport.copy(
                    decisions = finalDecisions,
                    stepsLog = executionLog,
                    isRunning = false,
                  )
                if (newAdjustments.isNotEmpty()) {
                  lastPilotPreRunSnapshot = preRunSnapshot
                  pushHistory(latest)
                } else {
                  lastPilotPreRunSnapshot = null
                }

                val combinedAdjustments = latest.appliedAiAdjustments + newAdjustments
                val refreshedOpsSummary =
                  LocalEditAssistant.buildOperationsSummary(
                    timeline = workingTimeline,
                    targetClip = workingTimeline.clips.find { it.clipId == nextSelectedId } ?: latestTarget,
                    operationsContext =
                      LocalAiOperationsContext(
                        appliedAiAdjustments = combinedAdjustments,
                        aiPilotSession = finalReport,
                        aiPilotMemory = latest.aiPilotMemory,
                        undoStepsCount = historyManager.undoCount,
                        redoStepsCount = historyManager.redoCount,
                      ),
                    projectMetrics = projectMetrics,
                    suggestions = syncedEditReport?.suggestions.orEmpty(),
                  )
                syncedEditReport = syncedEditReport?.copy(operationsSummary = refreshedOpsSummary)

                _uiState.update {
                  it.copy(
                    timeline = workingTimeline,
                    selectedClipId = nextSelectedId,
                    canvasSpec = nextCanvasSpec,
                    customExportConfig = nextExportConfig,
                    deviceProfile = profile,
                    editAnalysisReport = syncedEditReport,
                    appliedAiAdjustments = it.appliedAiAdjustments + newAdjustments,
                    proposedHookOptions = generatedHooks,
                    aiPilotSession = finalReport,
                    isRunningAiPilot = false,
                    canUndo = historyManager.canUndo,
                    canRedo = historyManager.canRedo,
                    undoStepsCount = historyManager.undoCount,
                    redoStepsCount = historyManager.redoCount,
                    lastStatusMessage =
                      if (newAdjustments.isNotEmpty()) {
                        "Piloto IA aplicó ${newAdjustments.size} decisiones (${finalReport.resolvedStrategy})"
                      } else {
                        finalReport.pilotCritiqueHeadline
                      },
                  )
                }
                if (newAdjustments.isNotEmpty()) {
                  syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
                  didMutateForPreview = true
                }
              } else {
                pilotDecisionRollbackMap.clear()
                lastPilotPreRunSnapshot = null
                val refreshedOpsSummary =
                  LocalEditAssistant.buildOperationsSummary(
                    timeline = latest.timeline,
                    targetClip = latestTarget,
                    operationsContext =
                      LocalAiOperationsContext(
                        appliedAiAdjustments = latest.appliedAiAdjustments,
                        aiPilotSession = plannedReport,
                        aiPilotMemory = latest.aiPilotMemory,
                        undoStepsCount = historyManager.undoCount,
                        redoStepsCount = historyManager.redoCount,
                      ),
                    projectMetrics = projectMetrics,
                    suggestions = syncedEditReport?.suggestions.orEmpty(),
                  )
                syncedEditReport = syncedEditReport?.copy(operationsSummary = refreshedOpsSummary)
                _uiState.update {
                  it.copy(
                    deviceProfile = profile,
                    editAnalysisReport = syncedEditReport,
                    proposedHookOptions = generatedHooks,
                    aiPilotSession = plannedReport,
                    isRunningAiPilot = false,
                    lastStatusMessage = "Piloto listo en modo Supervisado: revisa y usa Permitir / Denegar.",
                  )
                }
              }
            }
            if (didMutateForPreview) {
              syncPreviewComposition(alsoRebuildStore = false)
              persistCurrentProjectAsync()
            }
          }
        } finally {
          orchestrationActive.set(false)
          _uiState.update { it.copy(isRunningAiPilot = false) }
        }
      }
  }

  fun allowPilotDecision(decisionId: String) {
    val current = _uiState.value
    val session = current.aiPilotSession ?: return
    val decision = session.decisions.find { it.decisionId == decisionId } ?: return

    when (decision.verdict) {
      AiPilotDecisionVerdict.PROPOSED -> {
        val outcome = executePilotPayloadOnTimeline(current.timeline, decision.payload, current.savedSubtitleStyles)
        if (outcome == null) {
          _uiState.update { it.copy(lastStatusMessage = "No se pudo aplicar '${decision.title}' sobre el estado actual") }
          return
        }
        if (lastPilotPreRunSnapshot == null) {
          lastPilotPreRunSnapshot = captureHistorySnapshot(current)
        }
        pushHistory(current)
        pilotDecisionRollbackMap[decisionId] = outcome.rollback
        val updatedDecisions =
          session.decisions.map {
            if (it.decisionId == decisionId) it.copy(verdict = AiPilotDecisionVerdict.ALLOWED) else it
          }
        val adjId = "pilot_adj_${UUID.randomUUID().toString().take(6)}"
        aiAdjustmentRevertMap[adjId] =
          AiAdjustmentRevertSpec.PilotDecisionAdjustment(
            decisionId = decision.decisionId,
            rollback = outcome.rollback,
          )
        val adjRecord =
          AppliedAiAdjustment(
            adjustmentId = adjId,
            suggestionId = decision.decisionId,
            category = decision.actionType.name,
            title = decision.title,
            rationale = decision.reasonWhy,
            targetClipId = decision.targetClipId,
            parametersSummary = decision.parametersSummary,
            appliedAtIso = Instant.now().toString(),
            modeLabel =
              ExportAiTraceability.resolvePilotModeLabel(
                focusMode = session.focusMode,
                resolvedStrategy = session.resolvedStrategy,
              ),
            appliedByAi = true,
            aiActionId = decision.decisionId,
            summaryLabel = decision.title,
          )
        val stampedOutcomeTimeline =
          stampPilotTraceability(
            beforeTimeline = current.timeline,
            afterTimeline = outcome.updatedTimeline,
            actionId = decision.decisionId,
            summaryLabel = decision.title,
          )
        val nextMemory =
          LocalAiPilotEngine.recordLearning(
            existing = current.aiPilotMemory,
            actionType = decision.actionType,
            approved = true,
          )
        _uiState.update {
          it.copy(
            timeline = stampedOutcomeTimeline,
            selectedClipId = outcome.preferredSelectedClipId ?: it.selectedClipId,
            appliedAiAdjustments = it.appliedAiAdjustments + adjRecord,
            aiPilotMemory = nextMemory,
            aiPilotSession =
              session.copy(
                decisions = updatedDecisions,
                stepsLog = session.stepsLog + "✓ Permitido por usuario: ${decision.title}",
              ),
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Permitido y aprendido: ${decision.title}",
          )
        }
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
        syncPreviewComposition(alsoRebuildStore = false)
        persistCurrentProjectAsync()
      }

      AiPilotDecisionVerdict.EXECUTED,
      AiPilotDecisionVerdict.NOTED,
      -> {
        val updatedDecisions =
          session.decisions.map {
            if (it.decisionId == decisionId) it.copy(verdict = AiPilotDecisionVerdict.ALLOWED) else it
          }
        val nextMemory =
          LocalAiPilotEngine.recordLearning(
            existing = current.aiPilotMemory,
            actionType = decision.actionType,
            approved = true,
          )
        _uiState.update {
          it.copy(
            aiPilotMemory = nextMemory,
            aiPilotSession =
              session.copy(
                decisions = updatedDecisions,
                stepsLog = session.stepsLog + "★ Confirmado: ${decision.title}",
              ),
            lastStatusMessage = "Confirmado y reforzado en memoria: ${decision.title}",
          )
        }
        persistCurrentProjectAsync()
      }

      AiPilotDecisionVerdict.ALLOWED,
      AiPilotDecisionVerdict.DENIED,
      -> Unit
    }
  }

  fun denyPilotDecision(decisionId: String) {
    val current = _uiState.value
    val session = current.aiPilotSession ?: return
    val decision = session.decisions.find { it.decisionId == decisionId } ?: return
    if (decision.verdict == AiPilotDecisionVerdict.DENIED) return

    val wasAppliedToTimeline =
      decision.verdict == AiPilotDecisionVerdict.EXECUTED || decision.verdict == AiPilotDecisionVerdict.ALLOWED
    var nextTimeline = current.timeline
    var nextSelectedId = current.selectedClipId
    var mutatedTimeline = false

    if (wasAppliedToTimeline && decision.actionType != AiPilotActionType.CHALLENGE_NOTICE) {
      pushHistory(current)
      val rollback = pilotDecisionRollbackMap.remove(decisionId)
      if (rollback != null) {
        nextTimeline = applyPilotDecisionRollback(current.timeline, rollback)
        nextSelectedId =
          current.selectedClipId?.takeIf { id -> nextTimeline.clips.any { it.clipId == id } }
            ?: nextTimeline.clips.firstOrNull()?.clipId
        mutatedTimeline = true
      }
    }

    val updatedDecisions =
      session.decisions.map {
        if (it.decisionId == decisionId) it.copy(verdict = AiPilotDecisionVerdict.DENIED) else it
      }
    val nextMemory =
      LocalAiPilotEngine.recordLearning(
        existing = current.aiPilotMemory,
        actionType = decision.actionType,
        approved = false,
      )
    _uiState.update { state ->
      state.copy(
        timeline = nextTimeline,
        selectedClipId = nextSelectedId,
        appliedAiAdjustments = state.appliedAiAdjustments.filterNot { it.suggestionId == decisionId },
        aiPilotMemory = nextMemory,
        aiPilotSession =
          session.copy(
            decisions = updatedDecisions,
            stepsLog = state.aiPilotSession?.stepsLog.orEmpty() + "✕ Denegado y aprendido: ${decision.title}",
          ),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage =
          if (mutatedTimeline) "Denegado, revertido y aprendido: ${decision.title}"
          else "Denegado y registrado en memoria: ${decision.title}",
      )
    }
    if (mutatedTimeline) {
      syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
      syncPreviewComposition(alsoRebuildStore = false)
    }
    persistCurrentProjectAsync()
    viewModelScope.launch {
      agentTriggerBus.publish(
        AgentTriggerEvent.AiAdjustmentReverted(
          category = decision.actionType.name,
          adjustmentId = decisionId,
          targetAspectLabel = current.canvasSpec.aspectRatioLabel,
        ),
      )
    }
  }

  fun allowAllProposedPilotDecisions() {
    val current = _uiState.value
    val session = current.aiPilotSession ?: return
    val pending = session.decisions.filter {
      it.verdict == AiPilotDecisionVerdict.PROPOSED && it.actionType != AiPilotActionType.CHALLENGE_NOTICE
    }
    if (pending.isEmpty()) return

    pushHistory(current)
    lastPilotPreRunSnapshot = captureHistorySnapshot(current)
    var workingTimeline = current.timeline
    var nextSelectedId = current.selectedClipId
    val newAdj = mutableListOf<AppliedAiAdjustment>()
    var nextMemory = current.aiPilotMemory
    val allowedIds = mutableSetOf<String>()

    for (decision in pending) {
      val outcome = executePilotPayloadOnTimeline(workingTimeline, decision.payload, current.savedSubtitleStyles)
      if (outcome != null) {
        workingTimeline =
          stampPilotTraceability(
            beforeTimeline = workingTimeline,
            afterTimeline = outcome.updatedTimeline,
            actionId = decision.decisionId,
            summaryLabel = decision.title,
          )
        outcome.preferredSelectedClipId?.let { nextSelectedId = it }
        pilotDecisionRollbackMap[decision.decisionId] = outcome.rollback
        allowedIds += decision.decisionId
        val adjId = "pilot_adj_${UUID.randomUUID().toString().take(6)}"
        aiAdjustmentRevertMap[adjId] =
          AiAdjustmentRevertSpec.PilotDecisionAdjustment(
            decisionId = decision.decisionId,
            rollback = outcome.rollback,
          )
        newAdj +=
          AppliedAiAdjustment(
            adjustmentId = adjId,
            suggestionId = decision.decisionId,
            category = decision.actionType.name,
            title = decision.title,
            rationale = decision.reasonWhy,
            targetClipId = decision.targetClipId,
            parametersSummary = decision.parametersSummary,
            appliedAtIso = Instant.now().toString(),
            modeLabel =
              ExportAiTraceability.resolvePilotModeLabel(
                focusMode = session.focusMode,
                resolvedStrategy = session.resolvedStrategy,
              ),
            appliedByAi = true,
            aiActionId = decision.decisionId,
            summaryLabel = decision.title,
          )
        nextMemory = LocalAiPilotEngine.recordLearning(nextMemory, decision.actionType, approved = true)
      }
    }

    if (allowedIds.isEmpty()) return
    val updatedDecisions =
      session.decisions.map { item ->
        if (item.decisionId in allowedIds) item.copy(verdict = AiPilotDecisionVerdict.ALLOWED) else item
      }
    _uiState.update {
      it.copy(
        timeline = workingTimeline,
        selectedClipId = nextSelectedId,
        appliedAiAdjustments = it.appliedAiAdjustments + newAdj,
        aiPilotMemory = nextMemory,
        aiPilotSession =
          session.copy(
            decisions = updatedDecisions,
            stepsLog = session.stepsLog + "✓ Aprobadas ${allowedIds.size} decisiones del piloto.",
          ),
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = "Plan completo del piloto aplicado (${allowedIds.size} ajustes).",
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    persistCurrentProjectAsync()
  }

  fun rollbackLastAiPilotSession() {
    val current = _uiState.value
    val preRun = lastPilotPreRunSnapshot ?: return
    val currentSession = current.aiPilotSession ?: return
    pushHistory(current)
    pilotDecisionRollbackMap.clear()
    lastPilotPreRunSnapshot = null

    val rolledSession =
      currentSession.copy(
        rolledBack = true,
        decisions =
          currentSession.decisions.map { d ->
            if (d.verdict == AiPilotDecisionVerdict.EXECUTED || d.verdict == AiPilotDecisionVerdict.ALLOWED) {
              d.copy(verdict = AiPilotDecisionVerdict.DENIED)
            } else {
              d
            }
          },
        stepsLog = currentSession.stepsLog + "↩ Sesión completa revertida al estado previo del proyecto.",
      )

    _uiState.update {
      it.copy(
        timeline = preRun.timeline,
        selectedClipId = preRun.selectedClipId,
        appliedAiAdjustments = preRun.appliedAiAdjustments,
        canvasSpec = preRun.canvasSpec ?: it.canvasSpec,
        aiPilotSession = rolledSession,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = "Sesión del piloto IA revertida por completo (puedes usar Rehacer si la quieres de vuelta).",
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    persistCurrentProjectAsync()
  }

  // --- Detector Automático Hardware + Modo Turbo + Orquestador Agéntico Total ---

  fun setHardwareTierOverride(overrideMode: HardwareTierOverride) {
    val profiler = deviceCapabilityProfiler ?: return
    val report = profiler.profile(overrideMode = overrideMode)
    applyHardwareProfileReport(report, adjustDefaultsOnStartup = false)
    _uiState.update {
      it.copy(
        lastStatusMessage = "Perfil hardware: ${report.summaryLabel}",
      )
    }
  }

  fun refreshHardwareProfile() {
    val profiler = deviceCapabilityProfiler ?: return
    val currentOverride = _uiState.value.hardwareTierOverride
    val report = profiler.profile(overrideMode = currentOverride, forceReprobe = true)
    applyHardwareProfileReport(report, adjustDefaultsOnStartup = false)
  }

  private fun applyHardwareProfileReport(
    report: HardwareProfileReport,
    adjustDefaultsOnStartup: Boolean,
  ) {
    val previousState = _uiState.value
    deviceCapabilityProfiler?.applyToRuntimeCaches(
      report = report,
      thumbnailCache = thumbnailCache,
      waveformCache = waveformCache,
    )
    var shouldRebindPreview = false
    _uiState.update { state ->
      val nextRenderSettings =
        if (report.effectiveTier == HardwarePerformanceTier.ULTRA_FLAGSHIP &&
          (adjustDefaultsOnStartup || state.renderSettings.previewQuality == PreviewQualityProfile.BALANCED_540P)
        ) {
          state.renderSettings.copy(previewQuality = PreviewQualityProfile.FHD_1080P_60)
        } else if (report.effectiveTier == HardwarePerformanceTier.SAFE_BASIC &&
          state.renderSettings.previewQuality == PreviewQualityProfile.FHD_1080P_60
        ) {
          state.renderSettings.copy(previewQuality = PreviewQualityProfile.BALANCED_540P)
        } else {
          state.renderSettings
        }
      shouldRebindPreview =
        !adjustDefaultsOnStartup &&
          (
            previousState.hardwareProfile.effectiveTier != report.effectiveTier ||
              previousState.hardwareProfile.useHighpShaders != report.useHighpShaders ||
              state.renderSettings != nextRenderSettings
          )
      state.copy(
        hardwareProfile = report,
        hardwareTierOverride = report.overrideMode,
        deviceProfile = report.toDeviceProfile(),
        renderSettings = nextRenderSettings,
      )
    }
    if (shouldRebindPreview) {
      syncPreviewComposition()
    }
  }

  fun importCubeLutFile(file: File) {
    val parsed = CubeLutParser.parseFile(file).getOrElse { err ->
      _uiState.update { it.copy(lastStatusMessage = "Error .cube LUT: ${err.message}") }
      return
    }
    LutPresetTextureCache.getOrBuildFromCube(parsed)
    val preset = parsed.toLutPreset()
    val updated = (_uiState.value.savedLutPresets.filterNot { it.id == preset.id } + preset)
    BuiltInLutPresets.syncCustomPresets(updated)
    _uiState.update {
      it.copy(
        savedLutPresets = updated,
        lastStatusMessage = "LUT 3D .cube cargado: ${preset.name} (${parsed.size}³)",
      )
    }
    persistCurrentProjectAsync()
  }

  fun updateLocalLlmConfig(config: LocalLlmEndpointConfig) {
    _uiState.update { it.copy(localLlmConfig = config) }
  }

  fun clearAgentChat() {
    _uiState.update { it.copy(agentChatMessages = emptyList(), lastAgentReport = null) }
  }

  fun runAgentMacro(macro: AgentMacroPreset) {
    runAgentCommand(prompt = macro.naturalPrompt, triggerExportOnFinish = true)
  }

  fun runAgentCommand(
    prompt: String,
    triggerExportOnFinish: Boolean = true,
  ) {
    val cleanPrompt = prompt.trim()
    if (cleanPrompt.isEmpty()) return
    val current = _uiState.value
    if (!current.localAiSettings.enabled) {
      _uiState.update { it.copy(lastStatusMessage = "Activa el módulo de IA local primero") }
      return
    }
    if (current.timeline.clips.isEmpty()) {
      _uiState.update { it.copy(lastStatusMessage = "Agrega clips a la línea de tiempo antes de ejecutar el orquestador") }
      return
    }

    if (!orchestrationActive.compareAndSet(false, true)) return

    val expectedProjectId = projectDoc.projectId
    val userMessage = AgentChatMessage(isFromUser = true, text = cleanPrompt)
    val snapshotBefore = _uiState.value
    _uiState.update {
      it.copy(
        isRunningAgent = true,
        agentProgressText = "Planificando herramientas en EditorToolRegistry…",
        agentLiveSteps = emptyList(),
        agentChatMessages = it.agentChatMessages + userMessage,
        lastStatusMessage = null,
      )
    }

    agentJob =
      viewModelScope.launch {
        try {
          orchestrationMutex.withLock {
            var shouldSyncPreview = false
            withContext(workDispatcher) {
              val preRunRestore =
                AgentPreRunRestore(
                  historySnapshot = captureHistorySnapshot(snapshotBefore),
                  selectedExportPreset = snapshotBefore.selectedExportPreset,
                  customExportConfig = snapshotBefore.customExportConfig,
                  seoMetadata = snapshotBefore.lastSeoMetadata,
                  renderSettings = snapshotBefore.renderSettings,
                )
              val selectedTarget =
                snapshotBefore.selectedClip
                  ?: snapshotBefore.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO && it.isEnabled }
              val explicitResMatch = Regex("""(\d{3,4})\s*[x×]\s*(\d{3,4})""").findAll(cleanPrompt.lowercase()).lastOrNull()
              val reqW = explicitResMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
              val reqH = explicitResMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
              agentTriggerBus.publish(
                AgentTriggerEvent.AiEditRequested(
                  prompt = cleanPrompt,
                  focusMode = snapshotBefore.aiPilotFocusMode,
                  timeline = snapshotBefore.timeline,
                  targetClip = selectedTarget,
                  assets = snapshotBefore.assets,
                  targetAsset = selectedTarget?.assetId?.let { id -> snapshotBefore.assets.find { it.assetId == id } },
                  canvasSpec = snapshotBefore.canvasSpec,
                  targetWidth = reqW,
                  targetHeight = reqH,
                  targetAspectLabel = if (reqW != null && reqH != null) "${reqW}x${reqH}" else snapshotBefore.canvasSpec.aspectRatioLabel,
                  projectRootDir = projectRootDir,
                  endpointConfig = snapshotBefore.localLlmConfig,
                  triggerExportOnFinish = triggerExportOnFinish,
                ),
              )
              val hooksFromStrategist = aiRetentionStrategist.latestProposal?.hookOptions.orEmpty()
              aiRetentionStrategist.latestProposal?.let { proposal ->
                agentTriggerBus.publish(
                  AgentTriggerEvent.AiProposalReady(
                    proposal = proposal,
                    timeline = snapshotBefore.timeline,
                    assets = snapshotBefore.assets,
                    canvasSpec = snapshotBefore.canvasSpec,
                    abBypassHeld = snapshotBefore.viewerAbBypassHeld,
                    undoAvailable = historyManager.canUndo || snapshotBefore.timeline.clips.all { it.durationMs > 0L },
                  ),
                )
              }
              val workingInput =
                AgentWorkingState(
                  projectName = snapshotBefore.projectName,
                  timeline = snapshotBefore.timeline,
                  assets = snapshotBefore.assets,
                  selectedClipId = snapshotBefore.selectedClipId,
                  selectedExportPreset = snapshotBefore.selectedExportPreset,
                  customExportConfig = snapshotBefore.customExportConfig,
                  savedSubtitleStyles = snapshotBefore.savedSubtitleStyles,
                  savedLutPresets = snapshotBefore.savedLutPresets,
                  detectedSilences = snapshotBefore.detectedSilences,
                  hardwareProfile = snapshotBefore.hardwareProfile,
                  projectRootDir = projectRootDir,
                  transcriptHint = snapshotBefore.partialTranscript,
                  seoMetadata = snapshotBefore.lastSeoMetadata,
                  canvasSpec = snapshotBefore.canvasSpec,
                  executedStepMarks = stateStore.current.executedStepMarks.ifEmpty { snapshotBefore.executedStepMarks },
                  currentStateRevision = stateStore.current.stateRevision,
                )

              val stepProgressHandler: (com.example.core.ai.agent.AgentStepProgressUpdate) -> Unit = { progress ->
                if (projectDoc.projectId == expectedProjectId) {
                  _uiState.update { state ->
                    val liveState = progress.updatedWorkingState
                    if (liveState != null) {
                      val liveSelected =
                        state.selectedClipId?.takeIf { id -> liveState.timeline.clips.any { it.clipId == id } }
                          ?: liveState.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO }?.clipId
                      state.copy(
                        timeline = liveState.timeline,
                        selectedClipId = liveSelected,
                        canvasSpec = liveState.canvasSpec,
                        selectedExportPreset = liveState.selectedExportPreset,
                        customExportConfig = liveState.customExportConfig,
                        detectedSilences = liveState.detectedSilences,
                        lastSeoMetadata = liveState.seoMetadata,
                        executedStepMarks = liveState.executedStepMarks,
                        proposedHookOptions = hooksFromStrategist.ifEmpty { state.proposedHookOptions },
                        agentProgressText = progress.statusLabel,
                        agentLiveSteps = progress.completedStepsSnapshot,
                      )
                    } else {
                      state.copy(
                        agentProgressText = progress.statusLabel,
                        agentLiveSteps = progress.completedStepsSnapshot,
                      )
                    }
                  }
                }
              }

              val validatedPlan = qualityGuardAgent.latestValidatedPlan
              val outcome =
                if (validatedPlan != null) {
                  suppressExternalStoreHistoryCapture = true
                  try {
                    val executed =
                      agentTriggerBus.publish(
                        AgentTriggerEvent.ValidatedPlanReady(
                          validatedPlan = validatedPlan,
                          workingState = workingInput,
                          triggerExportOnFinish = triggerExportOnFinish,
                          onStepProgress = stepProgressHandler,
                        ),
                      )
                    if (executed.contains(aiOrchestrator.agentName) && aiOrchestrator.lastOutcome != null) {
                      aiOrchestrator.lastOutcome!!
                    } else {
                      aiOrchestrator.runInstruction(
                        userPrompt = cleanPrompt,
                        initialState = workingInput,
                        endpointConfig = snapshotBefore.localLlmConfig,
                        triggerExportOnFinish = triggerExportOnFinish,
                        onStepProgress = stepProgressHandler,
                      )
                    }
                  } finally {
                    suppressExternalStoreHistoryCapture = false
                  }
                } else {
                  suppressExternalStoreHistoryCapture = true
                  try {
                    aiOrchestrator.runInstruction(
                      userPrompt = cleanPrompt,
                      initialState = workingInput,
                      endpointConfig = snapshotBefore.localLlmConfig,
                      triggerExportOnFinish = triggerExportOnFinish,
                      onStepProgress = stepProgressHandler,
                    )
                  } finally {
                    suppressExternalStoreHistoryCapture = false
                  }
                }
              if (projectDoc.projectId != expectedProjectId) return@withContext

              if (!outcome.report.succeeded) {
                val failMsg =
                  AgentChatMessage(
                    isFromUser = false,
                    text = outcome.report.errorMessage ?: "Ejecución cancelada con rollback atómico.",
                    steps = outcome.report.steps,
                    rolledBack = true,
                  )
                _uiState.update {
                  it.copy(
                    timeline = snapshotBefore.timeline,
                    selectedClipId = snapshotBefore.selectedClipId,
                    canvasSpec = snapshotBefore.canvasSpec,
                    selectedExportPreset = snapshotBefore.selectedExportPreset,
                    customExportConfig = snapshotBefore.customExportConfig,
                    detectedSilences = snapshotBefore.detectedSilences,
                    lastSeoMetadata = snapshotBefore.lastSeoMetadata,
                    executedStepMarks = snapshotBefore.executedStepMarks,
                    isRunningAgent = false,
                    agentProgressText = null,
                    agentLiveSteps = emptyList(),
                    lastAgentReport = outcome.report,
                    agentChatMessages = it.agentChatMessages + failMsg,
                    lastStatusMessage = outcome.report.errorMessage,
                  )
                }
                syncUiToStateStore(bumpRevision = false, rebuildRenderPlan = true)
                shouldSyncPreview = true
                return@withContext
              }

              val executedCount = outcome.report.steps.count { it.status == com.example.core.ai.agent.AgentStepStatus.EXECUTED }
              val skippedCount = outcome.report.steps.count { it.status == com.example.core.ai.agent.AgentStepStatus.SKIPPED }
              val didMutate = executedCount > 0 || outcome.finalState.timeline != snapshotBefore.timeline

              if (didMutate) {
                lastAgentPreRunRestore = preRunRestore
                pushHistory(snapshotBefore)
              }
              outcome.stepDeltas.forEach { stepDelta ->
                aiAdjustmentRevertMap[stepDelta.adjustmentId] =
                  AiAdjustmentRevertSpec.AgentStepAdjustment(stepDelta)
              }

              val nextState = outcome.finalState
              val nextSelected =
                snapshotBefore.selectedClipId?.takeIf { id -> nextState.timeline.clips.any { it.clipId == id } }
                  ?: nextState.timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO }?.clipId

              val dispatch = nextState.pendingExportDispatch
              var queuedJobId: String? = null
              if (didMutate && dispatch != null && dispatch.triggerImmediately && exportQueueManager != null) {
                queuedJobId =
                  exportQueueManager.enqueue(
                    title = dispatch.title,
                    range = dispatch.range,
                    exportConfig = dispatch.exportConfig,
                    timelineSnapshot = nextState.timeline,
                    assetsSnapshot = nextState.assets,
                    projectRootDir = projectRootDir,
                    appliedAiAdjustmentsSnapshot = snapshotBefore.appliedAiAdjustments + outcome.generatedAdjustments,
                    aiPilotSessionSnapshot = snapshotBefore.aiPilotSession,
                    seoMetadata = dispatch.seoMetadata,
                  )
              }

              val replyText =
                buildString {
                  if (skippedCount > 0 && executedCount == 0) {
                    append("$skippedCount paso(s) omitidos por idempotencia (sin repetir trabajo ya hecho)")
                  } else {
                    append("${outcome.report.steps.size} herramienta(s) procesadas ($executedCount ejecutadas")
                    if (skippedCount > 0) append(", $skippedCount omitidas por idempotencia")
                    append(")")
                  }
                  if (dispatch != null && didMutate) {
                    append(" · Preset ${dispatch.preset.displayName}")
                  }
                  if (queuedJobId != null) {
                    append(" · Exportación en cola ($queuedJobId)")
                  }
                  if (outcome.report.providerNote != null) {
                    append("\n${outcome.report.providerNote}")
                  }
                }
              val agentMessage =
                AgentChatMessage(
                  isFromUser = false,
                  text = replyText,
                  steps = outcome.report.steps,
                )

              val committedShared = aiOrchestrator.editorState.value
              _uiState.update {
                it.copy(
                  timeline = nextState.timeline,
                  selectedClipId = nextSelected,
                  canvasSpec = nextState.canvasSpec,
                  selectedExportPreset = nextState.selectedExportPreset,
                  customExportConfig = nextState.customExportConfig,
                  detectedSilences = nextState.detectedSilences,
                  appliedAiAdjustments = snapshotBefore.appliedAiAdjustments + outcome.generatedAdjustments,
                  executedStepMarks = nextState.executedStepMarks,
                  proposedHookOptions = hooksFromStrategist.ifEmpty { it.proposedHookOptions },
                  lastSeoMetadata = nextState.seoMetadata,
                  lastAgentReport = outcome.report,
                  agentChatMessages = it.agentChatMessages + agentMessage,
                  isRunningAgent = false,
                  agentProgressText = null,
                  agentLiveSteps = emptyList(),
                  canRollbackLastAgentRun = didMutate || it.canRollbackLastAgentRun,
                  canUndo = historyManager.canUndo,
                  canRedo = historyManager.canRedo,
                  undoStepsCount = historyManager.undoCount,
                  redoStepsCount = historyManager.redoCount,
                  stateRevision = committedShared.stateRevision,
                  latestRenderPlan = committedShared.latestRenderPlan,
                  lastStatusMessage = replyText,
                )
              }
              if (didMutate) {
                syncUiToStateStore(bumpRevision = false, rebuildRenderPlan = false)
                shouldSyncPreview = true
              }
            }
            if (shouldSyncPreview) {
              syncPreviewComposition(alsoRebuildStore = false)
              persistCurrentProjectAsync()
            }
          }
        } finally {
          orchestrationActive.set(false)
          _uiState.update { it.copy(isRunningAgent = false) }
        }
      }
  }

  fun rollbackLastAgentRun() {
    val restore = lastAgentPreRunRestore ?: return
    val current = _uiState.value
    pushHistory(current)
    lastAgentPreRunRestore = null

    val rolledMsg =
      AgentChatMessage(
        isFromUser = false,
        text = "↩ Secuencia agéntica revertida completamente al estado previo.",
        rolledBack = true,
      )
    _uiState.update {
      it.copy(
        timeline = restore.historySnapshot.timeline,
        selectedClipId = restore.historySnapshot.selectedClipId,
        appliedAiAdjustments = restore.historySnapshot.appliedAiAdjustments,
        detectedSilences = restore.historySnapshot.detectedSilences,
        selectedExportPreset = restore.selectedExportPreset,
        customExportConfig = restore.customExportConfig,
        lastSeoMetadata = restore.seoMetadata,
        renderSettings = restore.renderSettings,
        canvasSpec = restore.historySnapshot.canvasSpec ?: it.canvasSpec,
        executedStepMarks = restore.historySnapshot.executedStepMarks,
        isRunningAgent = false,
        agentProgressText = null,
        agentLiveSteps = emptyList(),
        canRollbackLastAgentRun = false,
        agentChatMessages = it.agentChatMessages + rolledMsg,
        canUndo = historyManager.canUndo,
        canRedo = historyManager.canRedo,
        undoStepsCount = historyManager.undoCount,
        redoStepsCount = historyManager.redoCount,
        lastStatusMessage = "Transacción del orquestador revertida con éxito.",
      )
    }
    syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
    syncPreviewComposition(alsoRebuildStore = false)
    persistCurrentProjectAsync()
  }

  /**
   * Surgically reverts a single [AppliedAiAdjustment] (from LocalEditAssistant, AI Pilot, or
   * Agentic Orchestrator) without rolling back sibling AI effects from the same macro.
   * Always records a global Undo step first.
   */
  fun revertSingleAiAdjustment(adjustmentId: String) {
    val current = _uiState.value
    val adjustment = current.appliedAiAdjustments.find { it.adjustmentId == adjustmentId } ?: return
    val spec = aiAdjustmentRevertMap.remove(adjustmentId)

    when (spec) {
      is AiAdjustmentRevertSpec.SuggestionAdjustment -> {
        revertEditSuggestion(spec.suggestionId)
        return
      }
      is AiAdjustmentRevertSpec.PilotDecisionAdjustment -> {
        val session = current.aiPilotSession
        if (session != null && session.decisions.any { it.decisionId == spec.decisionId }) {
          denyPilotDecision(spec.decisionId)
          return
        }
        pushHistory(current)
        val nextTimeline = applyPilotDecisionRollback(current.timeline, spec.rollback)
        val validSelected =
          current.selectedClipId?.takeIf { id -> nextTimeline.clips.any { it.clipId == id } }
            ?: nextTimeline.clips.firstOrNull()?.clipId
        _uiState.update { state ->
          state.copy(
            timeline = nextTimeline,
            selectedClipId = validSelected,
            appliedAiAdjustments = state.appliedAiAdjustments.filterNot { it.adjustmentId == adjustmentId },
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Ajuste IA revertido: ${adjustment.title}",
          )
        }
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
        syncPreviewComposition(alsoRebuildStore = false)
        persistCurrentProjectAsync()
        viewModelScope.launch {
          agentTriggerBus.publish(
            AgentTriggerEvent.SingleAiAdjustmentReverted(
              adjustmentId = adjustmentId,
              reason = "revert_pilot_adjustment",
              alreadySyncedToStore = true,
            ),
          )
          agentTriggerBus.publish(
            AgentTriggerEvent.AiAdjustmentReverted(
              category = adjustment.category,
              adjustmentId = adjustmentId,
              targetAspectLabel = _uiState.value.canvasSpec.aspectRatioLabel,
            ),
          )
        }
        return
      }
      is AiAdjustmentRevertSpec.AgentStepAdjustment -> {
        pushHistory(current)
        val nextTimeline = applyAgentStepRevert(current.timeline, spec.delta)
        val nextCanvasSpec =
          if (spec.delta.toolName == AgentToolName.FRAMING_AND_MOTION && spec.delta.beforeCanvasSpec != null) {
            spec.delta.beforeCanvasSpec
          } else {
            current.canvasSpec
          }
        val nextExportConfig =
          if (spec.delta.toolName == AgentToolName.FRAMING_AND_MOTION && spec.delta.beforeExportConfig != null) {
            spec.delta.beforeExportConfig
          } else {
            current.customExportConfig
          }
        val validSelected =
          current.selectedClipId?.takeIf { id -> nextTimeline.clips.any { it.clipId == id } }
            ?: nextTimeline.clips.firstOrNull()?.clipId
        val validMarker =
          current.selectedMarkerId?.takeIf { id -> nextTimeline.markers.any { it.markerId == id } }
        val invalidatedMarks =
          TimelineEditorStateStore.filterMarksInvalidatedByClips(
            current.executedStepMarks,
            spec.delta.affectedClipIds.toSet(),
          )
        _uiState.update { state ->
          state.copy(
            timeline = nextTimeline,
            selectedClipId = validSelected,
            selectedMarkerId = validMarker,
            canvasSpec = nextCanvasSpec,
            customExportConfig = nextExportConfig,
            executedStepMarks = invalidatedMarks,
            appliedAiAdjustments = state.appliedAiAdjustments.filterNot { it.adjustmentId == adjustmentId },
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Efecto IA eliminado sin revertir el resto: ${adjustment.title}",
          )
        }
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
        syncPreviewComposition(alsoRebuildStore = false)
        persistCurrentProjectAsync()
        viewModelScope.launch {
          agentTriggerBus.publish(
            AgentTriggerEvent.SingleAiAdjustmentReverted(
              adjustmentId = adjustmentId,
              reason = "revert_agent_step",
              alreadySyncedToStore = true,
            ),
          )
          agentTriggerBus.publish(
            AgentTriggerEvent.AiAdjustmentReverted(
              category = adjustment.category,
              adjustmentId = adjustmentId,
              targetAspectLabel = _uiState.value.canvasSpec.aspectRatioLabel,
            ),
          )
        }
        return
      }
      null -> {
        // Fallback if opened from saved project or direct suggestionId match
        val matchingSuggestion =
          current.editAnalysisReport?.suggestions?.find {
            it.suggestionId == adjustment.suggestionId && it.status == EditFixStatus.APPLIED
          }
        if (matchingSuggestion != null) {
          revertEditSuggestion(matchingSuggestion.suggestionId)
          return
        }
        val matchingPilot =
          current.aiPilotSession?.decisions?.find {
            it.decisionId == adjustment.suggestionId &&
              (it.verdict == AiPilotDecisionVerdict.EXECUTED || it.verdict == AiPilotDecisionVerdict.ALLOWED)
          }
        if (matchingPilot != null) {
          denyPilotDecision(matchingPilot.decisionId)
          return
        }
        val targetId = adjustment.targetClipId ?: return
        pushHistory(current)
        val nextTimeline = applyGenericAdjustmentFallbackRevert(current.timeline, adjustment, targetId)
        _uiState.update { state ->
          state.copy(
            timeline = nextTimeline,
            appliedAiAdjustments = state.appliedAiAdjustments.filterNot { it.adjustmentId == adjustmentId },
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = "Ajuste IA revertido: ${adjustment.title}",
          )
        }
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
        syncPreviewComposition(alsoRebuildStore = false)
        persistCurrentProjectAsync()
        viewModelScope.launch {
          agentTriggerBus.publish(
            AgentTriggerEvent.SingleAiAdjustmentReverted(
              adjustmentId = adjustmentId,
              reason = "revert_generic_fallback",
              alreadySyncedToStore = true,
            ),
          )
          agentTriggerBus.publish(
            AgentTriggerEvent.AiAdjustmentReverted(
              category = adjustment.category,
              adjustmentId = adjustmentId,
              targetAspectLabel = _uiState.value.canvasSpec.aspectRatioLabel,
            ),
          )
        }
      }
    }
  }

  private fun applyAgentStepRevert(
    currentTimeline: TimelineState,
    delta: AgentStepTimelineDelta,
  ): TimelineState {
    val beforeClipMap = delta.beforeTimeline.clips.associateBy { it.clipId }
    val afterClipMap = delta.afterTimeline.clips.associateBy { it.clipId }
    val addedClipIds = afterClipMap.keys - beforeClipMap.keys
    val removedClipIds = beforeClipMap.keys - afterClipMap.keys
    val addedMarkerIds =
      delta.afterTimeline.markers.mapTo(mutableSetOf()) { it.markerId } -
        delta.beforeTimeline.markers.mapTo(mutableSetOf()) { it.markerId }

    var clips = currentTimeline.clips.filterNot { it.clipId in addedClipIds }
    if (removedClipIds.isNotEmpty()) {
      clips = clips + removedClipIds.mapNotNull { beforeClipMap[it] }
    }

    clips =
      clips.map { cur ->
        val before = beforeClipMap[cur.clipId]
        val after = afterClipMap[cur.clipId]
        if (before == null || after == null || before == after) {
          cur
        } else {
          when (delta.toolName) {
            AgentToolName.VISUAL_FX_AND_COLOR -> {
              when (cur.kind) {
                ClipKind.ADJUSTMENT -> cur.copy(adjustmentConfig = before.adjustmentConfig)
                ClipKind.VIDEO -> {
                  val b = before.videoConfig
                  val c = cur.videoConfig
                  if (b != null && c != null) {
                    cur.copy(
                      appliedByAi = before.appliedByAi,
                      aiActionId = before.aiActionId,
                      summaryLabel = before.summaryLabel,
                      videoConfig =
                        c.copy(
                          brightness = b.brightness,
                          contrast = b.contrast,
                          saturation = b.saturation,
                          exposure = b.exposure,
                          temperature = b.temperature,
                          tint = b.tint,
                          vibrance = b.vibrance,
                          vignette = b.vignette,
                          vignetteRadius = b.vignetteRadius,
                          filmGrain = b.filmGrain,
                          highlightGlow = b.highlightGlow,
                          sharpen = b.sharpen,
                          radialBlur = b.radialBlur,
                          sCurveContrast = b.sCurveContrast,
                          chromaticAberration = b.chromaticAberration,
                          glitchIntensity = b.glitchIntensity,
                          depthBlur = b.depthBlur,
                          lutPresetId = b.lutPresetId,
                          lutStrength = b.lutStrength,
                        ),
                    )
                  } else {
                    cur
                  }
                }
                else -> cur
              }
            }
            AgentToolName.FRAMING_AND_MOTION -> {
              val b = before.videoConfig
              val c = cur.videoConfig
              if (b != null && c != null) {
                cur.copy(
                  appliedByAi = before.appliedByAi,
                  aiActionId = before.aiActionId,
                  summaryLabel = before.summaryLabel,
                  videoConfig =
                    c.copy(
                      keyframes = b.keyframes,
                      cropLeft = b.cropLeft,
                      cropTop = b.cropTop,
                      cropRight = b.cropRight,
                      cropBottom = b.cropBottom,
                      scale = b.scale,
                      offsetX = b.offsetX,
                      offsetY = b.offsetY,
                      rotationDegrees = b.rotationDegrees,
                      transitionIn = b.transitionIn,
                      transitionOut = b.transitionOut,
                    ),
                )
              } else {
                cur
              }
            }
            AgentToolName.RHYTHM_AND_CUTS -> {
              if (cur.clipId in delta.affectedClipIds ||
                before.speed != after.speed ||
                before.speedCurve != after.speedCurve ||
                before.timelineStartMs != after.timelineStartMs ||
                before.timelineEndMs != after.timelineEndMs
              ) {
                cur.copy(
                  speed = before.speed,
                  speedCurve = before.speedCurve,
                  timelineStartMs = before.timelineStartMs,
                  timelineEndMs = before.timelineEndMs,
                  sourceInMs = before.sourceInMs,
                  sourceOutMs = before.sourceOutMs,
                  videoConfig =
                    cur.videoConfig?.copy(
                      preserveAudioPitch = before.videoConfig?.preserveAudioPitch ?: cur.videoConfig.preserveAudioPitch,
                    ),
                  audioConfig =
                    cur.audioConfig?.copy(
                      preserveAudioPitch = before.audioConfig?.preserveAudioPitch ?: cur.audioConfig.preserveAudioPitch,
                    ),
                )
              } else {
                cur
              }
            }
            AgentToolName.SUBTITLES_AND_AUDIO -> {
              if (cur.kind == ClipKind.SUBTITLE) {
                before
              } else {
                cur.copy(
                  videoConfig =
                    cur.videoConfig?.let { c ->
                      val b = before.videoConfig
                      if (b != null) c.copy(volume = b.volume, fadeInMs = b.fadeInMs, fadeOutMs = b.fadeOutMs) else c
                    },
                  audioConfig =
                    cur.audioConfig?.let { c ->
                      val b = before.audioConfig
                      if (b != null) c.copy(volume = b.volume, pan = b.pan, fadeInMs = b.fadeInMs, fadeOutMs = b.fadeOutMs) else c
                    },
                )
              }
            }
          }
        }
      }

    val nextMarkers =
      if (addedMarkerIds.isNotEmpty()) {
        currentTimeline.markers.filterNot { it.markerId in addedMarkerIds }
      } else {
        currentTimeline.markers
      }
    val nextDucking =
      if (delta.toolName == AgentToolName.SUBTITLES_AND_AUDIO) {
        delta.beforeTimeline.duckingConfig
      } else {
        currentTimeline.duckingConfig
      }
    return currentTimeline.copy(
      clips = clips.sortedBy { it.timelineStartMs },
      markers = nextMarkers,
      duckingConfig = nextDucking,
    )
  }

  private fun applyGenericAdjustmentFallbackRevert(
    timeline: TimelineState,
    adjustment: AppliedAiAdjustment,
    targetClipId: String,
  ): TimelineState =
    timeline.copy(
      clips =
        timeline.clips.mapNotNull { clip ->
          if (clip.clipId != targetClipId) {
            clip
          } else if (clip.clipId.startsWith("clip_ai_") || clip.clipId.startsWith("sub_en_")) {
            null
          } else if (adjustment.category.contains("COLOR", ignoreCase = true) && clip.videoConfig != null) {
            clip.copy(
              videoConfig =
                clip.videoConfig.copy(
                  brightness = 0f,
                  contrast = 1f,
                  saturation = 1f,
                  lutPresetId = null,
                  lutStrength = 1f,
                  filmGrain = 0f,
                  vignette = 0f,
                ),
            )
          } else {
            clip
          }
        },
    )

  private data class PilotExecutionOutcome(
    val updatedTimeline: TimelineState,
    val rollback: PilotDecisionRollback,
    val preferredSelectedClipId: String? = null,
  )

  private fun executePilotPayloadOnTimeline(
    timeline: TimelineState,
    payload: AiPilotActionPayload,
    savedStyles: List<SubtitleStylePreset>,
  ): PilotExecutionOutcome? =
    when (payload) {
      is AiPilotActionPayload.ColorGradeAction -> {
        val overlappingAdj =
          timeline.clips.firstOrNull {
            it.kind == ClipKind.ADJUSTMENT &&
              it.timelineStartMs < payload.spanEndMs &&
              it.timelineEndMs > payload.spanStartMs
          }
        if (overlappingAdj != null) {
          val previousCfg = overlappingAdj.adjustmentConfig
          val res =
            engine.updateAdjustmentConfig(timeline, overlappingAdj.clipId) { cfg ->
              cfg.copy(
                brightness = payload.brightness,
                contrast = payload.contrast,
                saturation = payload.saturation,
                vibrance = payload.vibrance,
                temperature = payload.temperature,
                lutPresetId = payload.lutPresetId,
                lutStrength = payload.lutStrength,
              )
            }
          (res as? TimelineOperationResult.Success)?.let {
            PilotExecutionOutcome(
              updatedTimeline = it.newState,
              rollback = PilotDecisionRollback.ModifiedAdjustment(overlappingAdj.clipId, previousCfg),
            )
          }
        } else {
          val adjTrackId = timeline.tracks.firstOrNull { it.type == TrackType.ADJUSTMENT }?.trackId
          if (adjTrackId != null) {
            val adjClip =
              TimelineClip(
                clipId = "clip_ai_pilot_lut_${UUID.randomUUID().toString().take(5)}",
                trackId = adjTrackId,
                kind = ClipKind.ADJUSTMENT,
                label = "Ajuste LUT · Color",
                timelineStartMs = payload.spanStartMs,
                timelineEndMs = payload.spanEndMs,
                adjustmentConfig =
                  AdjustmentClipConfig(
                    brightness = payload.brightness,
                    contrast = payload.contrast,
                    saturation = payload.saturation,
                    vibrance = payload.vibrance,
                    temperature = payload.temperature,
                    lutPresetId = payload.lutPresetId,
                    lutStrength = payload.lutStrength,
                  ),
              )
            val res = engine.insertClip(timeline, adjClip, ripple = false)
            (res as? TimelineOperationResult.Success)?.let {
              PilotExecutionOutcome(
                updatedTimeline = it.newState,
                rollback = PilotDecisionRollback.CreatedClip(adjClip.clipId),
              )
            }
          } else {
            null
          }
        }
      }

      is AiPilotActionPayload.CutMarkersAction -> {
        if (payload.positionsMs.isEmpty()) {
          null
        } else {
          val beforeIds = timeline.markers.map { it.markerId }.toSet()
          var nextTimeline = timeline
          payload.positionsMs.forEachIndexed { idx, posMs ->
            val label = payload.labels.getOrElse(idx) { "Piloto ${idx + 1}" }
            nextTimeline =
              engine.addMarker(
                state = nextTimeline,
                positionMs = posMs,
                label = label,
                color = MarkerColor.CYAN,
                notes = "Decisión de Piloto IA",
              )
          }
          val addedIds = nextTimeline.markers.map { it.markerId }.filterNot { it in beforeIds }
          PilotExecutionOutcome(
            updatedTimeline = nextTimeline,
            rollback = PilotDecisionRollback.AddedMarkers(addedIds),
          )
        }
      }

      is AiPilotActionPayload.KeyframeMotionAction -> {
        val prevKeyframes =
          timeline.clips.find { it.clipId == payload.targetClipId }?.videoConfig?.keyframes.orEmpty()
        val res =
          engine.updateVideoTransform(timeline, payload.targetClipId) { cfg ->
            val merged =
              (cfg.keyframes + payload.keyframes)
                .distinctBy { it.offsetMs }
                .sortedBy { it.offsetMs }
            cfg.copy(keyframes = merged)
          }
        (res as? TimelineOperationResult.Success)?.let {
          PilotExecutionOutcome(
            updatedTimeline = it.newState,
            rollback = PilotDecisionRollback.AddedKeyframes(payload.targetClipId, prevKeyframes),
            preferredSelectedClipId = payload.targetClipId,
          )
        }
      }

      is AiPilotActionPayload.AudioMixAction -> {
        val targetClip = timeline.clips.find { it.clipId == payload.targetClipId }
        val res =
          engine.updateClipAudioMix(
            state = timeline,
            clipId = payload.targetClipId,
            volume = payload.volume,
            fadeInMs = payload.fadeInMs,
            fadeOutMs = payload.fadeOutMs,
          )
        (res as? TimelineOperationResult.Success)?.let { mixSuccess ->
          val withDucking =
            if (payload.enableDucking) {
              engine.setDuckingConfig(mixSuccess.newState, mixSuccess.newState.duckingConfig.copy(enabled = true))
            } else {
              mixSuccess.newState
            }
          PilotExecutionOutcome(
            updatedTimeline = withDucking,
            rollback =
              PilotDecisionRollback.ModifiedAudioAndDucking(
                targetClipId = payload.targetClipId,
                previousVideoConfig = targetClip?.videoConfig,
                previousAudioConfig = targetClip?.audioConfig,
                previousDuckingConfig = timeline.duckingConfig,
              ),
            preferredSelectedClipId = payload.targetClipId,
          )
        }
      }

      is AiPilotActionPayload.RhythmSpeedAction -> {
        val speedRes = engine.updateClipSpeed(timeline, payload.targetClipId, payload.targetSpeed)
        (speedRes as? TimelineOperationResult.Success)?.let { sped ->
          val pitchRes =
            engine.setClipPreserveAudioPitch(sped.newState, payload.targetClipId, payload.preservePitch)
          val finalState =
            (pitchRes as? TimelineOperationResult.Success)?.newState ?: sped.newState
          PilotExecutionOutcome(
            updatedTimeline = finalState,
            rollback = PilotDecisionRollback.ModifiedClipSpeed(payload.targetClipId, timeline),
            preferredSelectedClipId = payload.targetClipId,
          )
        }
      }

      is AiPilotActionPayload.HookSubtitleAction -> {
        val subTrackId = timeline.tracks.firstOrNull { it.type == TrackType.SUBTITLE }?.trackId
        if (subTrackId == null) {
          null
        } else {
          val style =
            savedStyles.find { it.styleId == payload.styleId }
              ?: savedStyles.firstOrNull()
              ?: BuiltInSubtitleStyles.ALL.first()
          val subClip =
            TimelineClip(
              clipId = "clip_ai_pilot_sub_${UUID.randomUUID().toString().take(5)}",
              trackId = subTrackId,
              kind = ClipKind.SUBTITLE,
              label = payload.text,
              timelineStartMs = payload.startMs,
              timelineEndMs = payload.endMs.coerceAtLeast(payload.startMs + 600L),
              subtitleConfig =
                SubtitleClipConfig(
                  text = payload.text,
                  fontFamily = style.fontFamily,
                  fontSizeSp = style.fontSizeSp,
                  textColorHex = style.textColorHex,
                  backgroundColorHex = style.backgroundColorHex,
                  outlineColorHex = style.outlineColorHex,
                  outlineWidthDp = style.outlineWidthDp,
                  alignment = style.alignment,
                  animation = SubtitleAnimation.POP,
                ),
            )
          val res = engine.insertClip(timeline, subClip, ripple = false)
          (res as? TimelineOperationResult.Success)?.let {
            PilotExecutionOutcome(
              updatedTimeline = it.newState,
              rollback = PilotDecisionRollback.CreatedClip(subClip.clipId),
            )
          }
        }
      }

      is AiPilotActionPayload.CritiqueOnlyAction -> null
    }

  private fun stampPilotTraceability(
    beforeTimeline: TimelineState,
    afterTimeline: TimelineState,
    actionId: String,
    summaryLabel: String,
  ): TimelineState {
    val beforeById = beforeTimeline.clips.associateBy { it.clipId }
    val beforeMarkers = beforeTimeline.markers.mapTo(mutableSetOf()) { it.markerId }
    return afterTimeline.copy(
      clips =
        afterTimeline.clips.map { clip ->
          val prev = beforeById[clip.clipId]
          if (prev == null || prev != clip) {
            clip.copy(
              appliedByAi = true,
              aiActionId = actionId,
              summaryLabel = summaryLabel,
            )
          } else {
            clip
          }
        },
      markers =
        afterTimeline.markers.map { marker ->
          if (marker.markerId !in beforeMarkers) {
            marker.copy(
              appliedByAi = true,
              aiActionId = actionId,
              summaryLabel = summaryLabel,
            )
          } else {
            marker
          }
        },
    )
  }

  private fun ignore(@Suppress("UNUSED_PARAMETER") value: Any?) = Unit

  private fun applyPilotDecisionRollback(
    timeline: TimelineState,
    rollback: PilotDecisionRollback,
  ): TimelineState =
    when (rollback) {
      is PilotDecisionRollback.CreatedClip ->
        timeline.copy(clips = timeline.clips.filterNot { it.clipId == rollback.clipId })
      is PilotDecisionRollback.ModifiedAdjustment ->
        timeline.copy(
          clips =
            timeline.clips.map { clip ->
              if (clip.clipId == rollback.clipId) {
                clip.copy(
                  adjustmentConfig = rollback.previousConfig,
                  appliedByAi = false,
                  aiActionId = null,
                  summaryLabel = null,
                )
              } else {
                clip
              }
            },
        )
      is PilotDecisionRollback.AddedMarkers -> {
        val removeIds = rollback.markerIds.toSet()
        timeline.copy(markers = timeline.markers.filterNot { it.markerId in removeIds })
      }
      is PilotDecisionRollback.AddedKeyframes ->
        timeline.copy(
          clips =
            timeline.clips.map { clip ->
              if (clip.clipId == rollback.targetClipId && clip.videoConfig != null) {
                clip.copy(
                  videoConfig = clip.videoConfig.copy(keyframes = rollback.previousKeyframes),
                  appliedByAi = false,
                  aiActionId = null,
                  summaryLabel = null,
                )
              } else {
                clip
              }
            },
        )
      is PilotDecisionRollback.ModifiedAudioAndDucking ->
        timeline.copy(
          clips =
            timeline.clips.map { clip ->
              if (clip.clipId == rollback.targetClipId) {
                clip.copy(
                  videoConfig = rollback.previousVideoConfig ?: clip.videoConfig,
                  audioConfig = rollback.previousAudioConfig ?: clip.audioConfig,
                  appliedByAi = false,
                  aiActionId = null,
                  summaryLabel = null,
                )
              } else {
                clip
              }
            },
          duckingConfig = rollback.previousDuckingConfig,
        )
      is PilotDecisionRollback.ModifiedClipSpeed -> {
        val restoredClip = rollback.previousTimeline.clips.find { it.clipId == rollback.targetClipId }
        if (restoredClip == null) {
          timeline
        } else {
          timeline.copy(
            clips =
              timeline.clips.map { clip ->
                if (clip.clipId == rollback.targetClipId) restoredClip else clip
              },
          )
        }
      }
    }

  // --- Paso 5: Capa de Ergonomía Híbrida (Táctil / Stylus / Teclado) ---

  fun updateInputMode(mode: InputDeviceMode) {
    if (_uiState.value.ergonomics.inputMode == mode) return
    _uiState.update { it.copy(ergonomics = it.ergonomics.copy(inputMode = mode)) }
  }

  fun zoomTimelineBy(factor: Float) {
    _uiState.update { state ->
      val nextScale = TimelineErgonomicsHelper.clampZoom(state.ergonomics.zoomScale, factor)
      state.copy(ergonomics = state.ergonomics.copy(zoomScale = nextScale))
    }
  }

  fun setTimelineZoom(scale: Float) {
    val clamped =
      scale.coerceIn(
        TimelineViewportErgonomics.MIN_ZOOM,
        TimelineViewportErgonomics.MAX_ZOOM,
      )
    _uiState.update { it.copy(ergonomics = it.ergonomics.copy(zoomScale = clamped)) }
  }

  fun zoomTimelineTrackHeightBy(factor: Float) {
    _uiState.update { state ->
      val nextScale =
        TimelineErgonomicsHelper.clampTrackHeightScale(state.ergonomics.trackHeightScale, factor)
      state.copy(ergonomics = state.ergonomics.copy(trackHeightScale = nextScale))
    }
  }

  fun setTimelineTrackHeightScale(scale: Float) {
    val clamped =
      scale.coerceIn(
        TimelineViewportErgonomics.MIN_TRACK_HEIGHT_SCALE,
        TimelineViewportErgonomics.MAX_TRACK_HEIGHT_SCALE,
      )
    _uiState.update { it.copy(ergonomics = it.ergonomics.copy(trackHeightScale = clamped)) }
  }

  fun resetTimelineZoomAndHeight() {
    _uiState.update {
      it.copy(ergonomics = it.ergonomics.copy(zoomScale = 1.0f, trackHeightScale = 1.0f))
    }
  }

  fun fitTimelineZoom(viewportWidthDp: Float) {
    val durationMs = _uiState.value.timeline.totalDurationMs
    val fitScale =
      TimelineErgonomicsHelper.calculateFitZoomScale(
        viewportWidthDp = viewportWidthDp,
        totalDurationMs = durationMs,
      )
    setTimelineZoom(fitScale)
  }

  fun toggleSnapEnabled() {
    _uiState.update {
      it.copy(ergonomics = it.ergonomics.copy(snapEnabled = !it.ergonomics.snapEnabled))
    }
  }

  fun updateHoverTimelineMs(ms: Long?) {
    if (_uiState.value.ergonomics.hoverTimelineMs == ms) return
    _uiState.update { it.copy(ergonomics = it.ergonomics.copy(hoverTimelineMs = ms)) }
  }

  fun scrubPlayheadWithSnap(rawPositionMs: Long) {
    val current = _uiState.value
    val snapped =
      TimelineErgonomicsHelper.applySnapIfEnabled(
        rawPositionMs = rawPositionMs,
        state = current.timeline,
        thresholdMs = current.ergonomics.inputMode.snapThresholdMs,
        snapEnabled = current.ergonomics.snapEnabled,
      )
    _uiState.update { state ->
      state.copy(
        timeline = engine.seekPlayhead(state.timeline, snapped),
        lastStatusMessage = null,
      )
    }
    previewController?.scrubTo(snapped)
  }

  fun setShortcutsDialogOpen(open: Boolean) {
    _uiState.update { it.copy(showShortcutsDialog = open) }
  }

  fun toggleViewerZoomPanMode() {
    _uiState.update { state ->
      val nextEnabled = !state.viewerViewport.isZoomPanEnabled
      state.copy(
        viewerViewport =
          state.viewerViewport.copy(
            isZoomPanEnabled = nextEnabled,
            isSnappedToCenterX = false,
            isSnappedToCenterY = false,
          ),
      )
    }
  }

  fun toggleViewerRuleOfThirds() {
    _uiState.update { state ->
      state.copy(
        viewerViewport =
          state.viewerViewport.copy(showRuleOfThirds = !state.viewerViewport.showRuleOfThirds),
      )
    }
  }

  fun toggleViewerSafeMargins() {
    _uiState.update { state ->
      state.copy(
        viewerViewport =
          state.viewerViewport.copy(showSafeMargins = !state.viewerViewport.showSafeMargins),
      )
    }
  }

  fun toggleViewerMagneticCenterSnap() {
    _uiState.update { state ->
      val nextSnap = !state.viewerViewport.magneticCenterSnap
      val snapped =
        TimelineErgonomicsHelper.applyViewerCenterSnap(
          rawPanNormalizedX = state.viewerViewport.panNormalizedX,
          rawPanNormalizedY = state.viewerViewport.panNormalizedY,
          zoomScale = state.viewerViewport.zoomScale,
          magneticCenterSnap = nextSnap,
        )
      state.copy(
        viewerViewport =
          state.viewerViewport.copy(
            magneticCenterSnap = nextSnap,
            panNormalizedX = snapped.panNormalizedX,
            panNormalizedY = snapped.panNormalizedY,
            isSnappedToCenterX = snapped.snappedToCenterX,
            isSnappedToCenterY = snapped.snappedToCenterY,
          ),
      )
    }
  }

  fun setViewerTransform(
    zoomScale: Float,
    panNormalizedX: Float,
    panNormalizedY: Float,
  ) {
    _uiState.update { state ->
      val current = state.viewerViewport
      val clampedZoom =
        TimelineErgonomicsHelper.clampViewerZoom(
          currentScale = zoomScale,
          factor = 1.0f,
        )
      val snapped =
        TimelineErgonomicsHelper.applyViewerCenterSnap(
          rawPanNormalizedX = panNormalizedX,
          rawPanNormalizedY = panNormalizedY,
          zoomScale = clampedZoom,
          magneticCenterSnap = current.magneticCenterSnap,
        )
      state.copy(
        viewerViewport =
          current.copy(
            zoomScale = clampedZoom,
            panNormalizedX = snapped.panNormalizedX,
            panNormalizedY = snapped.panNormalizedY,
            isSnappedToCenterX = snapped.snappedToCenterX,
            isSnappedToCenterY = snapped.snappedToCenterY,
          ),
      )
    }
  }

  fun resetViewerViewport() {
    _uiState.update { state ->
      state.copy(
        viewerViewport =
          state.viewerViewport.copy(
            zoomScale = ViewerViewportState.MIN_ZOOM,
            panNormalizedX = 0f,
            panNormalizedY = 0f,
            isSnappedToCenterX = false,
            isSnappedToCenterY = false,
          ),
      )
    }
  }

  fun setViewerAbBypassHeld(held: Boolean) {
    if (_uiState.value.viewerAbBypassHeld == held) return
    _uiState.update { it.copy(viewerAbBypassHeld = held) }
    syncUiToStateStore(bumpRevision = false, rebuildRenderPlan = false)
    previewController?.setAbBypassEnabled(held)
  }

  fun toggleViewerAbBypass() {
    setViewerAbBypassHeld(!_uiState.value.viewerAbBypassHeld)
  }

  fun toggleViewerAbSplit() {
    _uiState.update { it.copy(viewerAbSplitEnabled = !it.viewerAbSplitEnabled) }
  }

  fun setViewerAbSplitFraction(fraction: Float) {
    val clamped = fraction.coerceIn(0.05f, 0.95f)
    _uiState.update { it.copy(viewerAbSplitFraction = clamped) }
  }

  fun toggleViewerHistogram() {
    _uiState.update { it.copy(viewerHistogramEnabled = !it.viewerHistogramEnabled) }
  }

  fun eraserTapClip(clipId: String) {
    applyOperation { current -> engine.toggleClipEnabled(current.timeline, clipId) }
  }

  fun handleShortcutAction(action: ShortcutAction) {
    updateInputMode(InputDeviceMode.KEYBOARD_MOUSE)
    val playheadMs = _uiState.value.timeline.playheadMs
    when (action) {
      ShortcutAction.PLAY_PAUSE -> previewController?.togglePlayPause()
      ShortcutAction.SPLIT_AT_PLAYHEAD -> splitAtPlayhead()
      ShortcutAction.TOGGLE_RIPPLE -> toggleRippleEnabled()
      ShortcutAction.ADD_MARKER -> addMarkerAtPlayhead("Marcador")
      ShortcutAction.TOGGLE_CLIP_ENABLED -> toggleSelectedClipEnabled()
      ShortcutAction.DELETE_CLIP -> deleteSelectedClip()
      ShortcutAction.UNDO -> undo()
      ShortcutAction.REDO -> redo()
      ShortcutAction.STEP_BACK_FRAME ->
        seekPlayhead((playheadMs - TimelineViewportErgonomics.FRAME_STEP_30FPS_MS).coerceAtLeast(0L))
      ShortcutAction.STEP_FORWARD_FRAME ->
        seekPlayhead(playheadMs + TimelineViewportErgonomics.FRAME_STEP_30FPS_MS)
      ShortcutAction.STEP_BACK_COARSE ->
        seekPlayhead((playheadMs - TimelineViewportErgonomics.COARSE_STEP_MS).coerceAtLeast(0L))
      ShortcutAction.STEP_FORWARD_COARSE ->
        seekPlayhead(playheadMs + TimelineViewportErgonomics.COARSE_STEP_MS)
      ShortcutAction.ZOOM_IN -> zoomTimelineBy(1.2f)
      ShortcutAction.ZOOM_OUT -> zoomTimelineBy(0.83f)
      ShortcutAction.PREV_MARKER -> jumpToPreviousMarker()
      ShortcutAction.NEXT_MARKER -> jumpToNextMarker()
    }
  }

  private fun applyOperation(block: (TimelineSkeletonUiState) -> TimelineOperationResult) {
    val current = _uiState.value
    when (val result = block(current)) {
      is TimelineOperationResult.Success -> {
        pushHistory(current)
        val nextSelected =
          current.selectedClipId?.takeIf { id ->
            result.newState.clips.any { it.clipId == id }
          } ?: result.affectedClipIds.firstOrNull { id ->
            result.newState.clips.any { it.clipId == id }
          } ?: result.newState.clips.firstOrNull()?.clipId

        val touchedIds = result.affectedClipIds.toSet()
        _uiState.value =
          current.copy(
            timeline = result.newState,
            selectedClipId = nextSelected,
            executedStepMarks = TimelineEditorStateStore.filterMarksInvalidatedByClips(current.executedStepMarks, touchedIds),
            canUndo = historyManager.canUndo,
            canRedo = historyManager.canRedo,
            undoStepsCount = historyManager.undoCount,
            redoStepsCount = historyManager.redoCount,
            lastStatusMessage = null,
          )
        syncUiToStateStore(bumpRevision = true, rebuildRenderPlan = true)
        syncPreviewComposition(alsoRebuildStore = false)
        persistCurrentProjectAsync()
        val afterOp = _uiState.value
        val candidateId =
          result.affectedClipIds.firstOrNull { id ->
            val prevC = current.timeline.clips.find { it.clipId == id }
            val nextC = result.newState.clips.find { it.clipId == id }
            nextC != null && prevC != nextC && (prevC?.appliedByAi == true || prevC?.durationMs != nextC.durationMs)
          } ?: nextSelected?.takeIf { id ->
            val prevC = current.timeline.clips.find { it.clipId == id }
            val nextC = result.newState.clips.find { it.clipId == id }
            nextC != null && prevC != nextC && (prevC?.appliedByAi == true || prevC?.durationMs != nextC.durationMs)
          }
        if (candidateId != null) {
          val prevC = current.timeline.clips.find { it.clipId == candidateId }
          val nextC = result.newState.clips.find { it.clipId == candidateId }
          if (nextC != null) {
            viewModelScope.launch {
              agentTriggerBus.publish(
                AgentTriggerEvent.ManualOverrideCommitted(
                  clipId = nextC.clipId,
                  trimmedDeltaMs = nextC.durationMs - (prevC?.durationMs ?: nextC.durationMs),
                  originalDurationMs = prevC?.durationMs ?: nextC.durationMs,
                  resultingDurationMs = nextC.durationMs,
                  targetAspectLabel = afterOp.canvasSpec.aspectRatioLabel,
                  targetWidth = afterOp.canvasSpec.width,
                  targetHeight = afterOp.canvasSpec.height,
                  summary = "Edición manual sobre ${nextC.label}",
                ),
              )
            }
          }
        }
      }
      is TimelineOperationResult.Rejected -> {
        _uiState.update {
          it.copy(lastStatusMessage = mapRejectionReason(result.reason))
        }
      }
    }
  }

  private fun captureHistorySnapshot(state: TimelineSkeletonUiState): EditorHistorySnapshot =
    EditorHistorySnapshot(
      timeline = state.timeline,
      selectedClipId = state.selectedClipId,
      appliedAiAdjustments = state.appliedAiAdjustments,
      editAnalysisReport = state.editAnalysisReport,
      snapshots = state.snapshots,
      sequences = state.sequences,
      activeSequenceId = state.activeSequenceId,
      aiPilotSession = state.aiPilotSession,
      aiPilotMemory = state.aiPilotMemory,
      selectedExportPreset = state.selectedExportPreset,
      customExportConfig = state.customExportConfig,
      lastSeoMetadata = state.lastSeoMetadata,
      detectedSilences = state.detectedSilences,
      renderSettings = state.renderSettings,
      canRollbackLastAgentRun = state.canRollbackLastAgentRun,
      canvasSpec = state.canvasSpec,
      stateRevision = state.stateRevision,
      selectedMarkerId = state.selectedMarkerId,
      executedStepMarks = state.executedStepMarks,
    )

  private fun pushHistory(beforeState: TimelineSkeletonUiState) {
    historyManager.record(captureHistorySnapshot(beforeState))
  }

  private fun mapRejectionReason(reason: RejectionReason): String =
    when (reason) {
      RejectionReason.CLIP_NOT_FOUND -> "Clip no encontrado"
      RejectionReason.TRACK_LOCKED -> "La pista está bloqueada"
      RejectionReason.CLIP_LOCKED -> "El clip está bloqueado"
      RejectionReason.NO_CLIP_UNDER_PLAYHEAD -> "Coloca el cabezal sobre el clip para cortar"
      RejectionReason.SEGMENT_TOO_SHORT -> "Segmento demasiado corto (< 100 ms)"
      RejectionReason.INVALID_BOUNDS -> "Límites de origen inválidos"
      RejectionReason.MARKER_NOT_FOUND -> "Marcador no encontrado"
    }

  private fun buildOperationsContextSnapshot(state: TimelineSkeletonUiState): LocalAiOperationsContext =
    LocalAiOperationsContext(
      appliedAiAdjustments = state.appliedAiAdjustments,
      aiPilotSession = state.aiPilotSession,
      aiPilotMemory = state.aiPilotMemory,
      undoStepsCount = historyManager.undoCount,
      redoStepsCount = historyManager.redoCount,
    )

  private fun cancelAiBackgroundJobs(clearRollbacks: Boolean) {
    dictationJob?.cancel()
    dictationJob = null
    analyzeEditsJob?.cancel()
    analyzeEditsJob = null
    analyzeRhythmJob?.cancel()
    analyzeRhythmJob = null
    aiPilotJob?.cancel()
    aiPilotJob = null
    agentJob?.cancel()
    agentJob = null
    if (clearRollbacks) {
      aiSuggestionRollbackMap.clear()
      pilotDecisionRollbackMap.clear()
      aiAdjustmentRevertMap.clear()
      lastPilotPreRunSnapshot = null
      lastAgentPreRunRestore = null
    }
  }

  override fun onCleared() {
    super.onCleared()
    playbackTickerJob?.cancel()
    playbackTickerJob = null
    cancelAiBackgroundJobs(clearRollbacks = true)
    resourceGuard?.stopMonitoring()
    previewController?.disposePermanently()
    thumbnailCache?.clear()
    waveformCache?.clearMemoryCache()
  }

  companion object {
    private const val MAX_UNDO_HISTORY = EditorHistoryManager.DEFAULT_MAX_STEPS

    fun factory(
      engine: TimelineEngine,
      attributeTransferEngine: AttributeTransferEngine,
      snapshotManager: TimelineSnapshotManager,
      silenceDetector: SilenceDetectorEngine,
      subtitleStyleRepository: SubtitleStyleRepository,
      mediaProbe: MediaProbe,
      proxyManager: ProxyManager,
      exportQueueManager: ExportQueueManager,
      previewController: PreviewPlayerController,
      thumbnailCache: VideoThumbnailCache,
      resourceGuard: ResourceGuard,
      localAudioAssistEngine: LocalAudioAssistEngine,
      localEditAssistant: LocalEditAssistEngine,
      localTranscriptionBackend: LocalTranscriptionBackend,
      projectRepository: ProjectRepository,
      tempCacheStorageManager: TempCacheStorageManager,
      projectRootDir: File,
      waveformCache: AudioWaveformCache? = null,
      deviceCapabilityProfiler: DeviceCapabilityProfiler? = null,
      aiOrchestrator: FrameLineAiOrchestrator = FrameLineAiOrchestrator(),
      clipTelemetryAnalyzer: ClipTelemetryAnalyzer = ClipTelemetryAnalyzer(),
      audioCadenceAgent: AudioCadenceAgent = AudioCadenceAgent(silenceDetector),
      smartReframeAgent: SmartReframeAgent = SmartReframeAgent(),
      editorStyleMemoryStore: EditorStyleMemoryStore = EditorStyleMemoryStore(projectRootDir),
      aiRetentionStrategist: AiRetentionStrategist =
        AiRetentionStrategist(
          clipTelemetryAnalyzer = clipTelemetryAnalyzer,
          audioCadenceAgent = audioCadenceAgent,
          smartReframeAgent = smartReframeAgent,
          styleMemoryStore = editorStyleMemoryStore,
        ),
      qualityGuardAgent: QualityGuardAgent = QualityGuardAgent(),
      agentTriggerBus: AgentTriggerBus =
        AgentTriggerBus(
          listOf(
            clipTelemetryAnalyzer,
            audioCadenceAgent,
            smartReframeAgent,
            editorStyleMemoryStore,
            aiRetentionStrategist,
            qualityGuardAgent,
            aiOrchestrator,
          ),
        ),
    ): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return TimelineSkeletonViewModel(
            engine = engine,
            attributeEngine = attributeTransferEngine,
            snapshotManager = snapshotManager,
            silenceDetector = silenceDetector,
            subtitleStyleRepo = subtitleStyleRepository,
            mediaProbe = mediaProbe,
            proxyManager = proxyManager,
            exportQueueManager = exportQueueManager,
            previewController = previewController,
            thumbnailCache = thumbnailCache,
            waveformCache = waveformCache,
            resourceGuard = resourceGuard,
            localAudioAssistEngine = localAudioAssistEngine,
            localEditAssistant = localEditAssistant,
            localTranscriptionBackend = localTranscriptionBackend,
            projectRepository = projectRepository,
            tempCacheStorageManager = tempCacheStorageManager,
            projectRootDir = projectRootDir,
            deviceCapabilityProfiler = deviceCapabilityProfiler,
            workDispatcher = Dispatchers.Default,
            aiOrchestrator = aiOrchestrator,
            clipTelemetryAnalyzer = clipTelemetryAnalyzer,
            audioCadenceAgent = audioCadenceAgent,
            smartReframeAgent = smartReframeAgent,
            editorStyleMemoryStore = editorStyleMemoryStore,
            aiRetentionStrategist = aiRetentionStrategist,
            qualityGuardAgent = qualityGuardAgent,
            agentTriggerBus = agentTriggerBus,
          ) as T
        }
      }

    fun createInitialProjectDocument(): ProjectDocument {
      val now = Instant.now().toString()
      val initialTimeline = createInitialSampleTimeline()
      return ProjectDocument(
        projectId = "proj_demo",
        name = "FrameLine Demo",
        createdAtIso = now,
        updatedAtIso = now,
        timeline = initialTimeline,
        activeSequenceId = "seq_main",
        sequences =
          listOf(
            TimelineSequence(
              sequenceId = "seq_main",
              name = "Principal",
              createdAtIso = now,
              timeline = initialTimeline,
            ),
          ),
      )
    }

    fun createInitialSampleTimeline(): TimelineState {
      val tracks =
        listOf(
          Track(trackId = "t_adj", type = TrackType.ADJUSTMENT, order = 0, name = "Ajuste LUT"),
          Track(trackId = "t_sub", type = TrackType.SUBTITLE, order = 1, name = "Subtítulos"),
          Track(trackId = "t_vid", type = TrackType.VIDEO, order = 2, name = "Video 1"),
          Track(trackId = "t_aud", type = TrackType.AUDIO, order = 3, name = "Audio A1"),
        )

      val clips =
        listOf(
          TimelineClip(
            clipId = "clip_adj1",
            trackId = "t_adj",
            kind = ClipKind.ADJUSTMENT,
            label = "Cinematic Contrast",
            timelineStartMs = 1_000L,
            timelineEndMs = 8_000L,
            adjustmentConfig = AdjustmentClipConfig(contrast = 1.12f, saturation = 1.08f),
          ),
          TimelineClip(
            clipId = "clip_sub1",
            trackId = "t_sub",
            kind = ClipKind.SUBTITLE,
            label = "Hola FrameLine",
            timelineStartMs = 500L,
            timelineEndMs = 4_200L,
            subtitleConfig = SubtitleClipConfig(text = "Hola FrameLine"),
          ),
          TimelineClip(
            clipId = "clip_v1",
            trackId = "t_vid",
            kind = ClipKind.VIDEO,
            label = "Intro_01.mp4",
            timelineStartMs = 0L,
            timelineEndMs = 5_000L,
            sourceInMs = 0L,
            sourceOutMs = 5_000L,
            videoConfig = VideoClipConfig(),
          ),
          TimelineClip(
            clipId = "clip_v2",
            trackId = "t_vid",
            kind = ClipKind.VIDEO,
            label = "B_Roll_02.mp4",
            timelineStartMs = 5_000L,
            timelineEndMs = 9_500L,
            sourceInMs = 1_200L,
            sourceOutMs = 5_700L,
            videoConfig = VideoClipConfig(),
          ),
          TimelineClip(
            clipId = "clip_a1",
            trackId = "t_aud",
            kind = ClipKind.AUDIO,
            label = "Beat_Loop.wav",
            timelineStartMs = 0L,
            timelineEndMs = 9_500L,
            sourceInMs = 0L,
            sourceOutMs = 9_500L,
            audioConfig = AudioClipConfig(volume = 0.8f),
          ),
        )

      val markers =
        listOf(
          TimelineMarker(
            markerId = "m_intro",
            positionMs = 2_500L,
            label = "Golpe de ritmo",
            color = MarkerColor.AMBER,
          ),
          TimelineMarker(
            markerId = "m_cut",
            positionMs = 5_000L,
            label = "Cambio de escena",
            color = MarkerColor.CYAN,
          ),
        )

      return TimelineState(
        playheadMs = 2_500L,
        tracks = tracks,
        clips = clips,
        markers = markers,
        editOptions = EditModeOptions(rippleEnabled = true, rippleScope = RippleScope.SAME_TRACK),
      )
    }
  }
}
