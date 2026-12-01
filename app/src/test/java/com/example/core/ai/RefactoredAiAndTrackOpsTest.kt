package com.example.core.ai

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ai.agent.AgentExecutionReport
import com.example.core.ai.agent.AgentPlanResponse
import com.example.core.ai.agent.AgentPlanningRequest
import com.example.core.ai.agent.AgentStepStatus
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AgentWorkingState
import com.example.core.ai.agent.AiModelBridge
import com.example.core.ai.agent.EditorToolRegistry
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.LocalLlmEndpointConfig
import com.example.core.ai.agent.TimelineEditorState
import com.example.core.ai.agent.TimelineEditorStateStore
import com.example.core.ai.agent.ToolCallInvocation
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.model.ExportPreset
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.GraphicOverlayLibrary
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.LutPreset
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.MotionPresetLibrary
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.core.timeline.TimelineOperationResult
import com.example.ui.ai.AiAssistantScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class RefactoredAiAndTrackOpsTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun fakeResourceGuard(): ResourceGuard =
    object : ResourceGuard {
      override val snapshot: StateFlow<ResourceSnapshot> =
        MutableStateFlow(
          ResourceSnapshot(
            thermalTier = ThermalTier.NORMAL,
            availableRamMb = 4096L,
            isLowMemory = false,
            batteryPercent = 100,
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

  private fun sampleTimelineWithVideo(): Pair<TimelineState, MediaAsset> {
    val asset =
      MediaAsset(
        assetId = "asset_base_1",
        type = MediaType.VIDEO,
        displayName = "Clip_Base.mp4",
        relativePath = "media/clip_base.mp4",
        fingerprint =
          MediaFingerprint(
            byteSize = 2_048L,
            durationMs = 6_000L,
            partialSha256 = "sha_base",
            mimeType = "video/mp4",
            width = 1920,
            height = 1080,
            fps = 30f,
            hasAudio = true,
          ),
      )
    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste"),
            Track("t_ovl", TrackType.VIDEO, 1, "Overlay 1", isOverlay = true),
            Track("t_sub", TrackType.SUBTITLE, 2, "Subtítulos"),
            Track("t_vid", TrackType.VIDEO, 3, "Video 1"),
            Track("t_aud", TrackType.AUDIO, 4, "Audio A1"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "clip_v1",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Clip_Base.mp4",
              assetId = asset.assetId,
              timelineStartMs = 0L,
              timelineEndMs = 6_000L,
              sourceInMs = 0L,
              sourceOutMs = 6_000L,
              videoConfig =
                VideoClipConfig(
                  keyframes =
                    listOf(
                      ClipKeyframe(keyframeId = "kf_init", offsetMs = 0L, scale = 1.0f),
                    ),
                ),
            ),
          ),
      )
    return timeline to asset
  }

  @Test
  fun orchestratorRunsOffMainDisablesUiActionImmediatelyAndBlocksReentrantCommands() {
    val root = Files.createTempDirectory("anr_shield_test_").toFile()
    try {
      val startedLatch = CountDownLatch(1)
      val releaseLatch = CountDownLatch(1)
      val bridgeCallCount = AtomicInteger(0)
      val bridgeThreadName = AtomicReference<String>("")

      val blockingBridge =
        object : AiModelBridge {
          override suspend fun planToolCalls(
            request: AgentPlanningRequest,
            config: LocalLlmEndpointConfig,
          ): Result<AgentPlanResponse> {
            bridgeCallCount.incrementAndGet()
            bridgeThreadName.set(Thread.currentThread().name)
            startedLatch.countDown()
            releaseLatch.await(5, TimeUnit.SECONDS)
            return Result.success(
              AgentPlanResponse(
                planId = "plan_off_main",
                reasoningSummary = "Off-main test plan",
                toolCalls =
                  listOf(
                    ToolCallInvocation(
                      toolName = AgentToolName.VISUAL_FX_AND_COLOR,
                      arguments = mapOf("cinemaLookId" to "look_teal_orange_cine"),
                    ),
                  ),
                backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
              ),
            )
          }
        }

      val stateStore = TimelineEditorStateStore(projectRootDir = root)
      val toolRegistry = EditorToolRegistry(stateStore = stateStore, workDispatcher = Dispatchers.Default, ioDispatcher = Dispatchers.IO)
      val orchestrator =
        FrameLineAiOrchestrator(
          modelBridge = blockingBridge,
          toolRegistry = toolRegistry,
          workDispatcher = Dispatchers.Default,
          stateStore = stateStore,
        )
      val guard = fakeResourceGuard()
      val vm =
        TimelineSkeletonViewModel(
          projectRootDir = root,
          thumbnailCache = VideoThumbnailCache(),
          resourceGuard = guard,
          localEditAssistant = LocalEditAssistant(guard),
          projectRepository = ProjectRepository(root),
          tempCacheStorageManager = TempCacheStorageManager(root, root),
          aiOrchestrator = orchestrator,
          workDispatcher = Dispatchers.Default,
        )
      vm.setLocalAiEnabled(true)

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(480.dp, 920.dp)) {
            AiAssistantScreen(
              uiState = uiState,
              isOfflineSpeechSupported = false,
              onRefreshResources = {},
              onToggleEnabled = vm::setLocalAiEnabled,
              onSelectProfile = vm::selectLocalModelProfile,
              onToggleBatterySaverAllowed = vm::setAllowOnBatterySaver,
              onAnalyzeClipEdits = {},
              onApplySuggestion = {},
              onDismissSuggestion = {},
              onUndo = vm::undo,
              onRedo = vm::redo,
              onAnalyzeRhythmAndSilences = {},
              onCreateBeatMarkers = {},
              onRemoveSilences = {},
              onStartOfflineDictation = {},
              onRunAiPilot = vm::runAiPilot,
              onRunAgentMacro = vm::runAgentMacro,
              onRunAgentCommand = vm::runAgentCommand,
              onRollbackLastAgentRun = vm::rollbackLastAgentRun,
              onUpdateLocalLlmConfig = vm::updateLocalLlmConfig,
              onClearAgentChat = vm::clearAgentChat,
            )
          }
        }
      }
      composeRule.waitForIdle()

      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("run_agentic_command_button"))
      composeRule.onNodeWithTag("run_agentic_command_button").assertIsEnabled().performClick()

      // Wait until off-main worker enters the bridge
      assertTrue("Bridge must start on background thread", startedLatch.await(3, TimeUnit.SECONDS))
      assertFalse(
        "AI planning must NOT execute on Main thread (was: ${bridgeThreadName.get()})",
        bridgeThreadName.get().equals("main", ignoreCase = true),
      )

      // Immediately while running, UI state must report isOrchestrating and buttons must be disabled
      shadowOf(Looper.getMainLooper()).idle()
      assertTrue(vm.uiState.value.isOrchestrating)
      composeRule.onNodeWithTag("run_agentic_command_button").assertIsNotEnabled()
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("run_ai_pilot_button"))
      composeRule.onNodeWithTag("run_ai_pilot_button").assertIsNotEnabled()

      // Reentrant call via ViewModel while locked MUST be dropped (bridgeCallCount stays 1)
      vm.runAgentCommand("Segundo comando reentrante")
      vm.runAiPilot()
      assertEquals(1, bridgeCallCount.get())

      // Release worker and wait for clean completion
      releaseLatch.countDown()
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        !vm.uiState.value.isOrchestrating
      }
      composeRule.waitForIdle()
      assertFalse(vm.uiState.value.isOrchestrating)
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("run_agentic_command_button"))
      composeRule.onNodeWithTag("run_agentic_command_button").assertIsEnabled()
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun idempotencySkipsCompletedStepsForSameRevisionRunsOnlyPendingAndInvalidatesOnUndoOrManualEdit() =
    runBlocking {
      val root = Files.createTempDirectory("idempotency_test_").toFile()
      try {
        val (timeline, asset) = sampleTimelineWithVideo()
        val stateStore =
          TimelineEditorStateStore(
            initialState = TimelineEditorState(timeline = timeline, assets = listOf(asset), selectedClipId = "clip_v1"),
            projectRootDir = root,
          )
        val registry = EditorToolRegistry(stateStore = stateStore)
        val orchestrator = FrameLineAiOrchestrator(toolRegistry = registry, stateStore = stateStore)

        val step1Fx =
          ToolCallInvocation(
            toolName = AgentToolName.VISUAL_FX_AND_COLOR,
            arguments = mapOf("cinemaLookId" to "look_teal_orange_cine", "enableFilmGrain" to 0.25f),
          )
        val step2Motion =
          ToolCallInvocation(
            toolName = AgentToolName.FRAMING_AND_MOTION,
            arguments = mapOf("motionPresetId" to "motion_zoom_in_dramatic"),
          )

        // 1. First execution runs Step 1
        val plan1 =
          AgentPlanResponse(
            planId = "p1",
            reasoningSummary = "Solo FX",
            toolCalls = listOf(step1Fx),
            backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
          )
        val out1 =
          orchestrator.executePlanAtomically(
            userPrompt = "Aplica look",
            plan = plan1,
            initialState = stateStore.toWorkingState(),
          )
        assertTrue(out1.report.succeeded)
        assertEquals(AgentStepStatus.EXECUTED, out1.report.steps.single().status)
        assertEquals(1, stateStore.current.executedStepMarks.size)
        val revAfterFirst = stateStore.current.stateRevision

        // 2. Partial continuation (Step 1 + new Step 2): Step 1 MUST be SKIPPED, Step 2 MUST EXECUTE
        val plan2 =
          AgentPlanResponse(
            planId = "p2",
            reasoningSummary = "FX + Motion",
            toolCalls = listOf(step1Fx, step2Motion),
            backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
          )
        val out2 =
          orchestrator.executePlanAtomically(
            userPrompt = "Continuar con zoom",
            plan = plan2,
            initialState = stateStore.toWorkingState(),
          )
        assertTrue(out2.report.succeeded)
        assertEquals(AgentStepStatus.SKIPPED, out2.report.steps[0].status)
        assertEquals(AgentStepStatus.EXECUTED, out2.report.steps[1].status)
        assertEquals(2, stateStore.current.executedStepMarks.size)
        assertTrue(stateStore.current.stateRevision > revAfterFirst)

        // 3. Repeating identical plan2 immediately skips ALL steps without modifying revision
        val revBeforeRepeat = stateStore.current.stateRevision
        val out3 =
          orchestrator.executePlanAtomically(
            userPrompt = "Repetir plan",
            plan = plan2,
            initialState = stateStore.toWorkingState(),
          )
        assertTrue(out3.report.steps.all { it.status == AgentStepStatus.SKIPPED })
        assertEquals(revBeforeRepeat, stateStore.current.stateRevision)

        // 4. Undo clears idempotency marks so re-running executes cleanly again
        assertTrue(stateStore.undo())
        assertTrue(stateStore.current.executedStepMarks.isEmpty())
        val outAfterUndo =
          orchestrator.executePlanAtomically(
            userPrompt = "Reintentar tras undo",
            plan = plan2,
            initialState = stateStore.toWorkingState(),
          )
        assertTrue(outAfterUndo.report.steps.all { it.status == AgentStepStatus.EXECUTED })
        assertEquals(2, stateStore.current.executedStepMarks.size)

        // 5. Manual edit on affected clip invalidates marks for that clip
        stateStore.invalidateStepMarksForClips(listOf("clip_v1"))
        assertTrue(stateStore.current.executedStepMarks.isEmpty())
      } finally {
        root.deleteRecursively()
      }
    }

  @Test
  fun aiOfflineVisualFxAppliesCubeLutCinemaLookShadersOverlayAndBezierKeyframesWithUndoRedo() =
    runBlocking {
      val root = Files.createTempDirectory("visual_fx_offline_test_").toFile()
      try {
        val (timeline, asset) = sampleTimelineWithVideo()
        val customCubeLut =
          LutPreset(
            id = "custom_lut_tealdusk",
            name = "custom_tealdusk.cube",
            shortCode = "TDSK",
            category = "Cube 3D",
            contrast = 1.18f,
            saturation = 1.12f,
            shadowColorArgb = 0xFF102838L,
            midtoneColorArgb = 0xFF284858L,
            highlightColorArgb = 0xFFFFD8A8L,
            isCustom = true,
          )
        BuiltInLutPresets.syncCustomPresets(listOf(customCubeLut))

        val stateStore =
          TimelineEditorStateStore(
            initialState =
              TimelineEditorState(
                timeline = timeline,
                assets = listOf(asset),
                selectedClipId = "clip_v1",
                savedLutPresets = listOf(customCubeLut),
              ),
            projectRootDir = root,
          )
        val registry = EditorToolRegistry(stateStore = stateStore)
        val orchestrator = FrameLineAiOrchestrator(toolRegistry = registry, stateStore = stateStore)

        val baselineRev = stateStore.current.stateRevision
        val baselineClipsCount = stateStore.current.timeline.clips.size

        val outcome =
          orchestrator.runInstruction(
            userPrompt =
              "Aplica custom_tealdusk.cube con grano, glow halation, letterbox 2.39 y movimiento ken burns",
            initialState = stateStore.toWorkingState(),
            triggerExportOnFinish = false,
          )
        assertTrue(outcome.report.succeeded)

        val after = stateStore.current
        assertTrue(after.stateRevision > baselineRev)
        assertNotNull(after.latestRenderPlan)

        val gradedVideo = after.timeline.clips.first { it.clipId == "clip_v1" }
        val cfg = gradedVideo.videoConfig!!
        assertEquals(customCubeLut.id, cfg.lutPresetId)
        assertTrue(cfg.filmGrain > 0f)
        assertTrue(cfg.highlightGlow > 0f)
        assertTrue(
          "Expected MotionPresetLibrary CubicBezier keyframes",
          cfg.keyframes.any { it.interpolation == KeyframeInterpolation.CUBIC_BEZIER },
        )

        // Overlay clip created from GraphicOverlayLibrary onto overlay track
        val overlayClips = after.timeline.clips.filter { it.videoConfig?.isOverlayContent == true }
        assertEquals(1, overlayClips.size)
        val overlayClip = overlayClips.single()
        assertEquals(GraphicOverlayLibrary.ID_CINEMA_LETTERBOX_239, overlayClip.videoConfig?.stickerId)
        assertTrue(overlayClip.appliedByAi)
        assertTrue(after.timeline.clips.size == baselineClipsCount + 1)

        // Verify undo & redo revert cleanly
        assertTrue(stateStore.undo())
        assertEquals(baselineClipsCount, stateStore.current.timeline.clips.size)
        assertTrue(stateStore.redo())
        assertEquals(baselineClipsCount + 1, stateStore.current.timeline.clips.size)
      } finally {
        BuiltInLutPresets.syncCustomPresets(emptyList())
        root.deleteRecursively()
      }
    }

  @Test
  fun duplicateClipAndDuplicateTrackGenerateUniqueIdsAvoidTimeCollisionsAndSupportUndoRedo() {
    val root = Files.createTempDirectory("duplicate_track_clip_test_").toFile()
    try {
      val (timeline, asset) = sampleTimelineWithVideo()
      val store =
        TimelineEditorStateStore(
          initialState = TimelineEditorState(timeline = timeline, assets = listOf(asset), selectedClipId = "clip_v1"),
          projectRootDir = root,
        )

      val rev0 = store.current.stateRevision
      // Duplicate clip on same track -> no overlap, new unique clipId & keyframeId
      val dupClipRes = store.duplicateClip("clip_v1")
      assertTrue(dupClipRes is TimelineOperationResult.Success)
      val afterDupClip = store.current
      assertTrue(afterDupClip.stateRevision > rev0)
      assertNotNull(afterDupClip.latestRenderPlan)

      val vidClips = afterDupClip.timeline.clipsForTrack("t_vid")
      assertEquals(2, vidClips.size)
      assertEquals(2, vidClips.map { it.clipId }.distinct().size)
      assertTrue(
        "Duplicate clip must not overlap original clip",
        vidClips[1].timelineStartMs >= vidClips[0].timelineEndMs,
      )
      val allKfIds = vidClips.flatMap { it.videoConfig?.keyframes.orEmpty().map { kf -> kf.keyframeId } }
      assertEquals(allKfIds.size, allKfIds.distinct().size)

      // Duplicate track -> new unique trackId, cloned clips with unique IDs on the new track
      val revBeforeTrackDup = afterDupClip.stateRevision
      val tracksBefore = afterDupClip.timeline.tracks.size
      val dupTrackRes = store.duplicateTrack("t_vid", duplicateClips = true)
      assertTrue(dupTrackRes is TimelineOperationResult.Success)

      val afterDupTrack = store.current
      assertTrue(afterDupTrack.stateRevision > revBeforeTrackDup)
      assertEquals(tracksBefore + 1, afterDupTrack.timeline.tracks.size)
      assertEquals(afterDupTrack.timeline.tracks.size, afterDupTrack.timeline.tracks.map { it.trackId }.distinct().size)
      assertEquals(afterDupTrack.timeline.clips.size, afterDupTrack.timeline.clips.map { it.clipId }.distinct().size)

      val duplicatedTrack = afterDupTrack.timeline.tracks.first { it.name.contains("copia", ignoreCase = true) }
      val duplicatedTrackClips = afterDupTrack.timeline.clipsForTrack(duplicatedTrack.trackId)
      assertEquals(2, duplicatedTrackClips.size)
      assertTrue(duplicatedTrackClips[1].timelineStartMs >= duplicatedTrackClips[0].timelineEndMs)

      // Undo reverts duplicated track cleanly; Redo restores it
      assertTrue(store.undo())
      assertEquals(tracksBefore, store.current.timeline.tracks.size)
      assertTrue(store.redo())
      assertEquals(tracksBefore + 1, store.current.timeline.tracks.size)
    } finally {
      root.deleteRecursively()
    }
  }
}
