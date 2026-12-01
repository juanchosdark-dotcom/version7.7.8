package com.example.ui

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ai.agent.EditorToolRegistry
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.TimelineEditorStateStore
import com.example.core.ai.agent.reactive.AgentTriggerBus
import com.example.core.ai.agent.reactive.AiRetentionStrategist
import com.example.core.ai.agent.reactive.AudioCadenceAgent
import com.example.core.ai.agent.reactive.ClipTelemetryAnalyzer
import com.example.core.ai.agent.reactive.EditorStyleMemoryStore
import com.example.core.ai.agent.reactive.QualityGuardAgent
import com.example.core.ai.agent.reactive.SmartReframeAgent
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.ProjectDocument
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineSequence
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineGlassTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class AiToEditorSyncTest {

  @get:Rule
  val composeRule = createComposeRule()

  private data class SyncHarness(
    val stateStore: TimelineEditorStateStore,
    val toolRegistry: EditorToolRegistry,
    val orchestrator: FrameLineAiOrchestrator,
    val styleMemoryStore: EditorStyleMemoryStore,
    val viewModel: TimelineSkeletonViewModel,
  )

  private fun createHarness(rootDir: File): SyncHarness {
    val guard =
      object : ResourceGuard {
        override val snapshot: StateFlow<ResourceSnapshot> =
          MutableStateFlow(
            ResourceSnapshot(
              thermalTier = ThermalTier.NORMAL,
              availableRamMb = 4096L,
              isLowMemory = false,
              batteryPercent = 96,
              isPowerSaveMode = false,
              canRunInference = true,
            ),
          )
        override val deviceProfile: StateFlow<DeviceProfile> =
          MutableStateFlow(DeviceProfile(tier = DeviceMemoryTier.PERFORMANCE))

        override fun refreshNow(settings: LocalAiSettings): ResourceSnapshot = snapshot.value
        override fun resolveDeviceProfile(settings: LocalAiSettings): DeviceProfile = deviceProfile.value
        override fun startMonitoring(settings: LocalAiSettings) = Unit
        override fun stopMonitoring() = Unit
      }

    val stateStore = TimelineEditorStateStore(projectRootDir = rootDir)
    val toolRegistry = EditorToolRegistry(stateStore = stateStore)
    val orchestrator = FrameLineAiOrchestrator(toolRegistry = toolRegistry, stateStore = stateStore)
    val silenceDetector = SilenceDetectorEngine()
    val clipTelemetryAnalyzer = ClipTelemetryAnalyzer()
    val audioCadenceAgent = AudioCadenceAgent(silenceDetector)
    val smartReframeAgent = SmartReframeAgent()
    val styleMemoryStore = EditorStyleMemoryStore(rootDir)
    val retentionStrategist =
      AiRetentionStrategist(
        clipTelemetryAnalyzer = clipTelemetryAnalyzer,
        audioCadenceAgent = audioCadenceAgent,
        smartReframeAgent = smartReframeAgent,
        styleMemoryStore = styleMemoryStore,
      )
    val qualityGuardAgent = QualityGuardAgent()
    val bus =
      AgentTriggerBus(
        listOf(
          clipTelemetryAnalyzer,
          audioCadenceAgent,
          smartReframeAgent,
          styleMemoryStore,
          retentionStrategist,
          qualityGuardAgent,
          orchestrator,
        ),
      )

    val viewModel =
      TimelineSkeletonViewModel(
        silenceDetector = silenceDetector,
        thumbnailCache = VideoThumbnailCache(),
        resourceGuard = guard,
        localEditAssistant = LocalEditAssistant(guard),
        projectRepository = ProjectRepository(rootDir),
        tempCacheStorageManager = TempCacheStorageManager(rootDir, rootDir),
        projectRootDir = rootDir,
        aiOrchestrator = orchestrator,
        clipTelemetryAnalyzer = clipTelemetryAnalyzer,
        audioCadenceAgent = audioCadenceAgent,
        smartReframeAgent = smartReframeAgent,
        editorStyleMemoryStore = styleMemoryStore,
        aiRetentionStrategist = retentionStrategist,
        qualityGuardAgent = qualityGuardAgent,
        agentTriggerBus = bus,
      )

    return SyncHarness(stateStore, toolRegistry, orchestrator, styleMemoryStore, viewModel)
  }

  private fun seed2400x1800Project(
    rootDir: File,
    vm: TimelineSkeletonViewModel,
  ): String {
    val asset =
      MediaAsset(
        assetId = "asset_2400x1800",
        type = MediaType.VIDEO,
        displayName = "Clip_4_3_Master.mp4",
        relativePath = "media/clip_4_3.mp4",
        fingerprint =
          MediaFingerprint(
            byteSize = 48_000_000L,
            durationMs = 8_000L,
            partialSha256 = "hash_2400x1800_master",
            mimeType = "video/mp4",
            width = 2400,
            height = 1800,
            fps = 30f,
            hasAudio = true,
          ),
      )
    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste LUT"),
            Track("t_sub", TrackType.SUBTITLE, 1, "Subtítulos"),
            Track("t_vid", TrackType.VIDEO, 2, "Video 1"),
            Track("t_aud", TrackType.AUDIO, 3, "Audio A1"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "vid_main",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Clip_4_3_Master.mp4",
              assetId = asset.assetId,
              timelineStartMs = 0L,
              timelineEndMs = 8_000L,
              sourceInMs = 0L,
              sourceOutMs = 8_000L,
              videoConfig = VideoClipConfig(),
            ),
            TimelineClip(
              clipId = "sub_init",
              trackId = "t_sub",
              kind = ClipKind.SUBTITLE,
              label = "Sub Inicial",
              timelineStartMs = 200L,
              timelineEndMs = 2_400L,
              subtitleConfig = SubtitleClipConfig(text = "Hola equipo"),
            ),
          ),
      )
    val repo = ProjectRepository(rootDir)
    val now = "2026-11-30T11:00:00Z"
    val doc =
      ProjectDocument(
        projectId = "proj_sync_test",
        name = "FrameLine Sync Test",
        createdAtIso = now,
        updatedAtIso = "2099-01-01T00:00:00Z",
        assets = listOf(asset),
        timeline = timeline,
        activeSequenceId = "seq_main",
        sequences = listOf(TimelineSequence("seq_main", "Principal", now, timeline)),
        selectedClipId = "vid_main",
      )
    runBlocking { repo.saveProject(doc) }
    vm.openRecentProject(doc.projectId)
    val loadDeadline = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < loadDeadline &&
      vm.editorState.value.timeline.clips.none { it.clipId == "vid_main" }
    ) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(10L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertTrue(
      "Expected vid_main to load from repo; clips=${vm.editorState.value.timeline.clips.map { it.clipId }}",
      vm.editorState.value.timeline.clips.any { it.clipId == "vid_main" },
    )
    return "vid_main"
  }

  @Test
  fun sharedStateFlowInstanceIsIdenticalAcrossOrchestratorRegistryAndViewModel() {
    val tempRoot = Files.createTempDirectory("frameline_same_flow_").toFile()
    try {
      val harness = createHarness(tempRoot)
      assertSame(harness.orchestrator.editorState, harness.toolRegistry.editorState)
      assertSame(harness.orchestrator.editorState, harness.viewModel.editorState)
      assertSame(harness.stateStore.state, harness.viewModel.editorState)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun aiEditsPropagateAtomicallyToEditorScreenRenderPlanWithTraceabilityManualTrimAndIndividualRevert() {
    val tempRoot = Files.createTempDirectory("frameline_sync_e2e_").toFile()
    try {
      val harness = createHarness(tempRoot)
      val vm = harness.viewModel
      vm.setLocalAiEnabled(true)
      val videoClipId = seed2400x1800Project(tempRoot, vm)

      val baselineUi = vm.uiState.value
      val baselineRevision = vm.editorState.value.stateRevision
      val baselineTimeline = baselineUi.timeline

      // Trigger AI edit BEFORE entering EditorScreen (reproduces Piloto IA -> EditorScreen navigation)
      vm.runAgentCommand(
        prompt =
          "Corta las pausas largas, encuadra de 2400x1800 a 1100x1200, " +
            "acelera ritmo 1.25x, aplica look cine con grano y traduce subtítulos",
        triggerExportOnFinish = false,
      )

      val deadlineMs = System.currentTimeMillis() + 6_000L
      while (System.currentTimeMillis() < deadlineMs &&
        (vm.uiState.value.isRunningAgent || !vm.uiState.value.canRollbackLastAgentRun)
      ) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      shadowOf(Looper.getMainLooper()).idle()

      val afterShared = vm.editorState.value
      val afterUi = vm.uiState.value
      assertTrue("FrameLineAiOrchestrator must execute via ValidatedPlanReady", harness.orchestrator.runCount >= 1)
      assertTrue("stateRevision must increment", afterShared.stateRevision > baselineRevision)
      assertEquals(afterShared.stateRevision, afterUi.stateRevision)
      assertNotNull(afterShared.latestRenderPlan)
      assertNotNull(afterShared.validatedEditPlan)
      assertTrue(afterUi.proposedHookOptions.size in 2..3)

      // Verify TimelineRenderPlan and CanvasSpec reflect 1100x1200 reframe, cut/speed, look, and markers
      assertEquals(1100, afterShared.canvasSpec.width)
      assertEquals(1200, afterShared.canvasSpec.height)
      val updatedVideo =
        afterShared.timeline.clips.firstOrNull { it.clipId == videoClipId }
          ?: error("Missing $videoClipId in afterShared.timeline.clips=${afterShared.timeline.clips.map { it.clipId }}")
      assertTrue(updatedVideo.videoConfig?.hasCrop == true)
      assertTrue(updatedVideo.speed > 1.05f)
      assertTrue(updatedVideo.appliedByAi)
      assertNotNull(updatedVideo.aiActionId)
      assertFalse(updatedVideo.summaryLabel.isNullOrBlank())
      assertTrue(afterShared.timeline.markers.isNotEmpty())
      assertTrue(afterShared.timeline.markers.any { it.appliedByAi && !it.aiActionId.isNullOrBlank() && !it.summaryLabel.isNullOrBlank() })
      val renderVideoClip =
        afterShared.latestRenderPlan!!.primaryVideoSegments.firstOrNull()?.clip
          ?: error("Empty primaryVideoSegments in latestRenderPlan")
      assertTrue(renderVideoClip.videoConfig?.hasCrop == true)

      // Clear selection so EditorScreen renders top-level AI pills cleanly on open
      vm.selectClip(null)

      // Now mount EditorScreen AFTER edits have already occurred
      composeRule.setContent {
        FrameLineGlassTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(1080.dp, 760.dp)) {
            EditorScreen(
              uiState = uiState,
              previewState = previewState,
              viewModel = vm,
              onOpenMediaPicker = {},
            )
          }
        }
      }
      composeRule.waitForIdle()

      // Visual indicators must be immediately visible in EditorScreen without re-triggering
      composeRule.onNodeWithTag("clip_ai_badge_$videoClipId").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_crop_frame").assertIsDisplayed()
      val adjustments = vm.uiState.value.appliedAiAdjustments
      assertTrue("Must have multiple traceable AI adjustments", adjustments.size >= 2)
      assertTrue(adjustments.all { it.appliedByAi && !it.aiActionId.isNullOrBlank() && it.summaryLabel.isNotBlank() })
      composeRule.onNodeWithTag("ai_adjustment_pill_${adjustments.first().adjustmentId}").assertIsDisplayed()

      // "Comparar (Mantener)" bypasses crop/look on hold and restores on release
      composeRule.onNodeWithTag("viewer_compare_hold_button").performTouchInput { down(center) }
      composeRule.waitForIdle()
      assertTrue(vm.uiState.value.viewerAbBypassHeld)
      composeRule.onNodeWithTag("viewer_ab_bypass_badge").assertIsDisplayed()
      composeRule.onNodeWithTag("viewer_compare_hold_button").performTouchInput { up() }
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.viewerAbBypassHeld)
      composeRule.onNodeWithTag("viewer_crop_frame").assertIsDisplayed()

      // Manual edit (trim) on AI-modified clip works and records manual override memory
      vm.selectClip(videoClipId)
      composeRule.waitForIdle()
      val preTrimRev = vm.editorState.value.stateRevision
      val preTrimEnd =
        (vm.uiState.value.timeline.clips.firstOrNull { it.clipId == videoClipId }
          ?: error("Missing $videoClipId pre-trim; clips=${vm.uiState.value.timeline.clips.map { it.clipId }}"))
          .sourceOutMs
      vm.updateSelectedClipTrimRange(startMs = 200L, endMs = (preTrimEnd - 400L).coerceAtLeast(800L))
      composeRule.waitForIdle()
      val trimmedVideo =
        vm.uiState.value.timeline.clips.firstOrNull { it.clipId == videoClipId }
          ?: error("Missing $videoClipId post-trim; clips=${vm.uiState.value.timeline.clips.map { it.clipId }}")
      assertEquals(200L, trimmedVideo.sourceInMs)
      assertTrue(vm.editorState.value.stateRevision > preTrimRev)
      assertTrue(harness.styleMemoryStore.memoryFile.exists())

      // Individual AI adjustment revert removes ONLY that single adjustment and restores reframe canvas when reverting FRAMING_AND_MOTION
      val adjCountBefore = vm.uiState.value.appliedAiAdjustments.size
      val targetRevertAdj =
        vm.uiState.value.appliedAiAdjustments.firstOrNull { it.category == "FRAMING_AND_MOTION" }
          ?: vm.uiState.value.appliedAiAdjustments.last()
      val targetRevertId = targetRevertAdj.adjustmentId
      vm.revertSingleAiAdjustment(targetRevertId)
      composeRule.waitForIdle()
      assertEquals(adjCountBefore - 1, vm.uiState.value.appliedAiAdjustments.size)
      assertTrue(vm.uiState.value.appliedAiAdjustments.none { it.adjustmentId == targetRevertId })
      if (targetRevertAdj.category == "FRAMING_AND_MOTION") {
        assertEquals(baselineUi.canvasSpec.width, vm.editorState.value.canvasSpec.width)
        assertEquals(baselineUi.canvasSpec.height, vm.editorState.value.canvasSpec.height)
      }

      // Undo / Redo remains atomic and synchronized with TimelineEditorStateStore
      val postRevertTimeline = vm.editorState.value.timeline
      assertTrue(vm.uiState.value.canUndo)
      vm.undo()
      composeRule.waitForIdle()
      assertTrue(vm.uiState.value.appliedAiAdjustments.any { it.adjustmentId == targetRevertId })
      assertTrue(vm.uiState.value.canRedo)
      vm.redo()
      composeRule.waitForIdle()
      assertEquals(postRevertTimeline, vm.editorState.value.timeline)

      // Walk back to baseline via undo to prove intact stack back to initial project
      while (vm.uiState.value.canUndo) {
        vm.undo()
      }
      composeRule.waitForIdle()
      assertEquals(baselineTimeline.clips.map { it.clipId to it.durationMs }, vm.uiState.value.timeline.clips.map { it.clipId to it.durationMs })
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun toolRegistryExecuteSyncsToStoreAndViewModelWithRevisionRenderPlanAndUndoRedo() {
    val tempRoot = Files.createTempDirectory("frameline_registry_sync_").toFile()
    try {
      val harness = createHarness(tempRoot)
      val vm = harness.viewModel
      val videoClipId = seed2400x1800Project(tempRoot, vm)
      val baselineRevision = harness.stateStore.current.stateRevision
      val baselineCanvas = harness.stateStore.current.canvasSpec

      val working = harness.stateStore.toWorkingState(rootDir = tempRoot)
      val result =
        harness.toolRegistry.execute(
          invocation =
            com.example.core.ai.agent.ToolCallInvocation(
              toolName = com.example.core.ai.agent.AgentToolName.FRAMING_AND_MOTION,
              arguments =
                mapOf(
                  "motionPresetId" to "motion_zoom_in_dramatic",
                  "targetWidth" to 1100,
                  "targetHeight" to 1200,
                  "reframeAspectLabel" to "1100x1200",
                ),
            ),
          state = working,
          syncToStore = true,
        )
      assertTrue(result.isSuccess)
      shadowOf(Looper.getMainLooper()).idle()

      val afterStore = harness.stateStore.current
      assertTrue(afterStore.stateRevision > baselineRevision)
      assertEquals(1100, afterStore.canvasSpec.width)
      assertEquals(1200, afterStore.canvasSpec.height)
      assertNotNull(afterStore.latestRenderPlan)
      assertTrue(harness.stateStore.canUndo)
      assertTrue(afterStore.appliedAiAdjustments.any { it.appliedByAi && !it.aiActionId.isNullOrBlank() && it.summaryLabel.isNotBlank() })

      // Shared collector updates TimelineSkeletonViewModel UI state and Undo stack automatically
      val afterVm = vm.uiState.value
      assertEquals(afterStore.stateRevision, afterVm.stateRevision)
      assertEquals(1100, afterVm.canvasSpec.width)
      assertEquals(1200, afterVm.canvasSpec.height)
      assertTrue(afterVm.timeline.clips.first { it.clipId == videoClipId }.videoConfig?.hasCrop == true)
      assertTrue(afterVm.canUndo)

      vm.undo()
      shadowOf(Looper.getMainLooper()).idle()
      assertEquals(baselineCanvas.width, vm.editorState.value.canvasSpec.width)
      assertEquals(baselineCanvas.height, vm.editorState.value.canvasSpec.height)
      assertTrue(vm.uiState.value.canRedo)

      vm.redo()
      shadowOf(Looper.getMainLooper()).idle()
      assertEquals(1100, vm.editorState.value.canvasSpec.width)
      assertEquals(1200, vm.editorState.value.canvasSpec.height)
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
