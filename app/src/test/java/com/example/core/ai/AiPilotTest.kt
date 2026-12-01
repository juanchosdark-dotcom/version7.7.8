package com.example.core.ai

import com.example.core.ai.api.AiInstructionStance
import com.example.core.ai.api.AiPilotActionPayload
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.ClipLumaMetrics
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.DeviceResourceGuard
import com.example.core.ai.local.LocalAiPilotEngine
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class AiPilotTest {

  private val testDispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `pilot refuses destructive overexposure and glitch on bright clip and calibrates highlights safely`() {
    val timeline = TimelineSkeletonViewModel.createInitialSampleTimeline()
    val clipV2 = timeline.clips.first { it.clipId == "clip_v2" }
    val projectMetrics = LocalEditAssistant.collectProjectMetrics(timeline, clipV2)
    val brightMetrics =
      ClipLumaMetrics(
        sampledFrames = 5,
        averageLuma = 0.72f,
        contrastSpread = 0.22f,
        darkFrameRatio = 0.0f,
        highlightsClippedRatio = 0.28f,
      )

    val report =
      LocalAiPilotEngine.planAndCritique(
        timeline = timeline,
        targetClip = clipV2,
        asset = null,
        projectMetrics = projectMetrics,
        clipMetrics = brightMetrics,
        deviceProfile = DeviceProfile(tier = DeviceMemoryTier.BALANCED),
        focusMode = AiPilotFocusMode.FREE,
        autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
        userInstruction = "Sobreexponer y glitch al máx",
        learnedMemory = emptyList(),
      )

    assertEquals(AiInstructionStance.MATIZED, report.instructionStance)
    val challenge = report.decisions.firstOrNull { it.actionType == AiPilotActionType.CHALLENGE_NOTICE }
    assertNotNull(challenge)
    assertEquals(AiPilotDecisionVerdict.NOTED, challenge!!.verdict)
    assertTrue(challenge.reasonWhy.contains("quemar", ignoreCase = true))

    val colorDecision = report.decisions.first { it.actionType == AiPilotActionType.COLOR_GRADE }
    val colorPayload = colorDecision.payload as AiPilotActionPayload.ColorGradeAction
    assertTrue(colorPayload.brightness < 0f)
  }

  @Test
  fun `pilot rejects 3x speed in long video and rejects stripping subtitles or muting audio`() {
    val longTimeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste"),
            Track("t_sub", TrackType.SUBTITLE, 1, "Subtítulos"),
            Track("t_vid", TrackType.VIDEO, 2, "Video V1"),
            Track("t_aud", TrackType.AUDIO, 3, "Audio A1"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "clip_long",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Charla_larga.mp4",
              timelineStartMs = 0L,
              timelineEndMs = 42_000L,
              sourceInMs = 0L,
              sourceOutMs = 42_000L,
              videoConfig = VideoClipConfig(),
            ),
            TimelineClip(
              clipId = "sub_keep",
              trackId = "t_sub",
              kind = ClipKind.SUBTITLE,
              label = "Subtítulo",
              timelineStartMs = 0L,
              timelineEndMs = 4_000L,
            ),
          ),
      )
    val target = longTimeline.clips.first { it.clipId == "clip_long" }
    val metrics = LocalEditAssistant.collectProjectMetrics(longTimeline, target)

    val report =
      LocalAiPilotEngine.planAndCritique(
        timeline = longTimeline,
        targetClip = target,
        asset = null,
        projectMetrics = metrics,
        clipMetrics = null,
        deviceProfile = DeviceProfile(tier = DeviceMemoryTier.BALANCED),
        focusMode = AiPilotFocusMode.FREE,
        autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
        userInstruction = "Acelerar 3x y sin subtítulos y silencia todo",
        learnedMemory = emptyList(),
      )

    assertEquals(AiInstructionStance.REJECTED_BY_PILOT, report.instructionStance)
    assertTrue(report.resolvedStrategy.contains("Video largo"))
    val critiques = report.decisions.filter { it.actionType == AiPilotActionType.CHALLENGE_NOTICE }
    assertTrue(critiques.size >= 2)
    assertFalse(report.decisions.any { it.actionType == AiPilotActionType.RHYTHM_SPEED_SHORT })
    assertTrue(report.decisions.any { it.actionType == AiPilotActionType.AUDIO_MIX_AND_FADES })
  }

  @Test
  fun `pilot adds hook subtitle and motion automatically in Short 30s mode without subtitles`() {
    val shortNoSubs =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste"),
            Track("t_sub", TrackType.SUBTITLE, 1, "Subtítulos"),
            Track("t_vid", TrackType.VIDEO, 2, "Video V1"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "clip_short",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Truco_rapido.mp4",
              timelineStartMs = 0L,
              timelineEndMs = 8_000L,
              sourceInMs = 0L,
              sourceOutMs = 8_000L,
              videoConfig = VideoClipConfig(),
            ),
          ),
      )
    val target = shortNoSubs.clips.first()
    val metrics = LocalEditAssistant.collectProjectMetrics(shortNoSubs, target)

    val report =
      LocalAiPilotEngine.planAndCritique(
        timeline = shortNoSubs,
        targetClip = target,
        asset = null,
        projectMetrics = metrics,
        clipMetrics = null,
        deviceProfile = DeviceProfile(),
        focusMode = AiPilotFocusMode.FREE,
        autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
        userInstruction = "",
        learnedMemory = emptyList(),
      )

    assertEquals(AiInstructionStance.AUTONOMOUS_INITIATIVE, report.instructionStance)
    assertTrue(report.resolvedStrategy.contains("Short"))
    assertTrue(report.decisions.any { it.actionType == AiPilotActionType.HOOK_SUBTITLE })
    assertTrue(report.decisions.any { it.actionType == AiPilotActionType.KEYFRAME_MOTION })
    assertTrue(report.decisions.any { it.actionType == AiPilotActionType.RHYTHM_SPEED_SHORT })
  }

  @Test
  fun `viewmodel runs autonomous pilot, reverts denied decision, learns avoidance memory and rolls back`() =
    runTest(testDispatcher) {
      val fakeGuard = FakeResourceGuard()
      val assistant = LocalEditAssistant(fakeGuard, workDispatcher = testDispatcher)
      val vm =
        TimelineSkeletonViewModel(
          resourceGuard = fakeGuard,
          localEditAssistant = assistant,
          workDispatcher = testDispatcher,
        )

      vm.setLocalAiEnabled(true)
      vm.selectClip("clip_v2")
      vm.setAiPilotFocusMode(AiPilotFocusMode.SHORT_30S)
      vm.setAiPilotAutonomyLevel(AiPilotAutonomyLevel.AUTONOMOUS)
      vm.updateAiPilotInstruction("Acelerar 3x y sin subtítulos")

      assertEquals("Acelerar 3x y sin subtítulos", vm.uiState.value.aiPilotInstruction)

      vm.runAiPilot()
      advanceUntilIdle()

      val session1 = vm.uiState.value.aiPilotSession
      assertNotNull(session1)
      assertFalse(session1!!.isRunning)
      assertTrue(session1.stepsLog.any { it.contains("Material analizado") })
      assertTrue(session1.stepsLog.any { it.contains("Ejecutado:") })
      assertTrue(session1.decisions.any { it.actionType == AiPilotActionType.CHALLENGE_NOTICE && it.verdict == AiPilotDecisionVerdict.NOTED })

      val motionDecision = session1.decisions.first { it.actionType == AiPilotActionType.KEYFRAME_MOTION }
      assertEquals(AiPilotDecisionVerdict.EXECUTED, motionDecision.verdict)
      assertEquals(2, vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.videoConfig?.keyframes?.size)

      // Deny the motion decision -> reverts its keyframes and records OUTCOME_AVOID in memory
      vm.denyPilotDecision(motionDecision.decisionId)
      assertTrue(vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.videoConfig?.keyframes.isNullOrEmpty())
      val deniedDecision =
        vm.uiState.value.aiPilotSession!!.decisions.first { it.decisionId == motionDecision.decisionId }
      assertEquals(AiPilotDecisionVerdict.DENIED, deniedDecision.verdict)
      assertTrue(
        vm.uiState.value.aiPilotMemory.any {
          it.topic == AiPilotActionType.KEYFRAME_MOTION.memoryTopic &&
            it.outcome == LocalAiPilotEngine.OUTCOME_AVOID
        },
      )

      // Full rollback restores timeline prior to session1 while preserving learned memory, and undo restores session1
      val preRollbackMarkersCount = vm.uiState.value.timeline.markers.size
      vm.rollbackLastAiPilotSession()
      assertTrue(vm.uiState.value.aiPilotSession!!.rolledBack)
      assertTrue(vm.uiState.value.timeline.markers.size < preRollbackMarkersCount)
      assertTrue(vm.uiState.value.appliedAiAdjustments.isEmpty())
      assertTrue(
        vm.uiState.value.aiPilotMemory.any {
          it.topic == AiPilotActionType.KEYFRAME_MOTION.memoryTopic &&
            it.outcome == LocalAiPilotEngine.OUTCOME_AVOID
        },
      )

      vm.undo()
      assertFalse(vm.uiState.value.aiPilotSession!!.rolledBack)
      assertEquals(preRollbackMarkersCount, vm.uiState.value.timeline.markers.size)

      // Redo returns to rolled-back clean timeline while preserving learned avoidance memory
      vm.redo()
      assertTrue(vm.uiState.value.aiPilotSession!!.rolledBack)

      // Re-run pilot -> respects learned memory and skips KEYFRAME_MOTION automatically
      vm.updateAiPilotInstruction("")
      vm.runAiPilot()
      advanceUntilIdle()
      val session2 = vm.uiState.value.aiPilotSession!!
      assertFalse(session2.decisions.any { it.actionType == AiPilotActionType.KEYFRAME_MOTION })
      assertTrue(session2.stepsLog.any { it.contains("Memoria aplicada", ignoreCase = true) })
      assertTrue(session2.decisions.any { it.verdict == AiPilotDecisionVerdict.EXECUTED })
    }

  @Test
  fun `supervised pilot proposes actions, batch approval applies and persists learned memory to json`() =
    runTest(testDispatcher) {
      val tempRoot = Files.createTempDirectory("frameline_pilot_persist_").toFile()
      val filesDir = File(tempRoot, "files")
      try {
        val repo = ProjectRepository(File(filesDir, "projects"), ioDispatcher = testDispatcher)
        val fakeGuard = FakeResourceGuard()
        val assistant = LocalEditAssistant(fakeGuard, workDispatcher = testDispatcher)
        val vm =
          TimelineSkeletonViewModel(
            resourceGuard = fakeGuard,
            localEditAssistant = assistant,
            projectRepository = repo,
            projectRootDir = tempRoot,
            workDispatcher = testDispatcher,
          )
        advanceUntilIdle()

        vm.setLocalAiEnabled(true)
        vm.selectClip("clip_v2")
        vm.setAiPilotFocusMode(AiPilotFocusMode.SHORT_30S)
        vm.setAiPilotAutonomyLevel(AiPilotAutonomyLevel.SUPERVISED)

        val clipCountBefore = vm.uiState.value.timeline.clips.size
        vm.runAiPilot()
        advanceUntilIdle()

        val proposedSession = vm.uiState.value.aiPilotSession!!
        val actionable = proposedSession.decisions.filter { it.actionType != AiPilotActionType.CHALLENGE_NOTICE }
        assertTrue(actionable.isNotEmpty())
        assertTrue(actionable.all { it.verdict == AiPilotDecisionVerdict.PROPOSED })
        assertEquals(clipCountBefore, vm.uiState.value.timeline.clips.size)
        assertTrue(vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.videoConfig?.keyframes.isNullOrEmpty())

        vm.allowAllProposedPilotDecisions()
        advanceUntilIdle()

        val allowedSession = vm.uiState.value.aiPilotSession!!
        assertTrue(
          allowedSession.decisions
            .filter { it.actionType != AiPilotActionType.CHALLENGE_NOTICE }
            .all { it.verdict == AiPilotDecisionVerdict.ALLOWED },
        )
        assertEquals(2, vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }.videoConfig?.keyframes?.size)
        assertTrue(vm.uiState.value.aiPilotMemory.any { it.outcome == LocalAiPilotEngine.OUTCOME_PREFER })

        val activeId = vm.uiState.value.recentProjects.first { it.isActive }.projectId
        val reloaded = repo.loadProject(activeId).getOrThrow()
        assertTrue(reloaded.aiPilotMemory.any { it.outcome == LocalAiPilotEngine.OUTCOME_PREFER })
      } finally {
        tempRoot.deleteRecursively()
      }
    }

  @Test
  fun `pilot hook subtitle strips numeric camera and internal track IDs and adapts to English audience`() {
    val numericLabelTimeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste"),
            Track("t_sub", TrackType.SUBTITLE, 1, "Subtítulos"),
            Track("t_vid_19383829", TrackType.VIDEO, 2, "Video 19383829"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "clip_19383829",
              trackId = "t_vid_19383829",
              kind = ClipKind.VIDEO,
              label = "VID_20261129_19383829.mp4",
              timelineStartMs = 0L,
              timelineEndMs = 8_000L,
              sourceInMs = 0L,
              sourceOutMs = 8_000L,
              videoConfig = VideoClipConfig(),
            ),
          ),
      )
    val clipNumeric = numericLabelTimeline.clips.first()
    val metricsNumeric = LocalEditAssistant.collectProjectMetrics(numericLabelTimeline, clipNumeric)

    val spanishReport =
      LocalAiPilotEngine.planAndCritique(
        timeline = numericLabelTimeline,
        targetClip = clipNumeric,
        asset = null,
        projectMetrics = metricsNumeric,
        clipMetrics = null,
        deviceProfile = DeviceProfile(),
        focusMode = AiPilotFocusMode.SHORT_30S,
        autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
        userInstruction = "",
        learnedMemory = emptyList(),
      )
    val spanishHook =
      spanishReport.decisions
        .first { it.actionType == AiPilotActionType.HOOK_SUBTITLE }
        .payload as AiPilotActionPayload.HookSubtitleAction
    assertFalse("Must never leak numeric ID: ${spanishHook.text}", spanishHook.text.contains(Regex("\\d")))
    assertFalse(spanishHook.text.contains("VID", ignoreCase = true))
    assertFalse(spanishHook.text.contains("clip", ignoreCase = true))
    assertTrue(spanishHook.text == "Espera a ver esto" || spanishHook.text == "No te pierdas el final")

    val englishReport =
      LocalAiPilotEngine.planAndCritique(
        timeline =
          numericLabelTimeline.copy(
            clips =
              listOf(
                clipNumeric.copy(label = "Morning_Routine_19383829.mp4"),
              ),
          ),
        targetClip = clipNumeric.copy(label = "Morning_Routine_19383829.mp4"),
        asset = null,
        projectMetrics = metricsNumeric,
        clipMetrics = null,
        deviceProfile = DeviceProfile(),
        focusMode = AiPilotFocusMode.SHORT_30S,
        autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
        userInstruction = "Optimiza Short para audiencia en ingles",
        learnedMemory = emptyList(),
      )
    val englishHook =
      englishReport.decisions
        .first { it.actionType == AiPilotActionType.HOOK_SUBTITLE }
        .payload as AiPilotActionPayload.HookSubtitleAction
    assertFalse("Must never leak numeric ID: ${englishHook.text}", englishHook.text.contains(Regex("\\d")))
    assertEquals("Watch this: Morning Routine", englishHook.text)
  }

  @Test
  fun `pilot omits audio mixing decisions and logs inspection when target video has no audio track`() {
    val silentAsset =
      MediaAsset(
        assetId = "asset_no_audio",
        type = MediaType.VIDEO,
        displayName = "Timelaps.mp4",
        relativePath = "media/timelaps.mp4",
        fingerprint =
          MediaFingerprint(
            byteSize = 512L,
            durationMs = 8_000L,
            partialSha256 = "noaud",
            mimeType = "video/mp4",
            width = 1080,
            height = 1920,
            fps = 30f,
            hasAudio = false,
          ),
      )
    val silentClip =
      TimelineClip(
        clipId = "clip_mudo",
        trackId = "t_vid",
        kind = ClipKind.VIDEO,
        label = "Timelaps.mp4",
        assetId = silentAsset.assetId,
        timelineStartMs = 0L,
        timelineEndMs = 8_000L,
        sourceInMs = 0L,
        sourceOutMs = 8_000L,
        videoConfig = VideoClipConfig(),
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
        clips = listOf(silentClip),
      )
    val metrics =
      LocalEditAssistant.collectProjectMetrics(
        timeline = timeline,
        targetClip = silentClip,
        assets = listOf(silentAsset),
        targetAsset = silentAsset,
      )
    assertFalse(metrics.selectedClipHasAudio)

    val report =
      LocalAiPilotEngine.planAndCritique(
        timeline = timeline,
        targetClip = silentClip,
        asset = silentAsset,
        projectMetrics = metrics,
        clipMetrics = null,
        deviceProfile = DeviceProfile(),
        focusMode = AiPilotFocusMode.SHORT_30S,
        autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
        userInstruction = "Hazlo dinámico con audio y color",
        learnedMemory = emptyList(),
      )

    assertFalse(report.decisions.any { it.actionType == AiPilotActionType.AUDIO_MIX_AND_FADES })
    assertTrue(report.stepsLog.any { it.contains("no tiene pista de audio", ignoreCase = true) })
  }

  private class FakeResourceGuard : ResourceGuard {
    private val _snapshot =
      MutableStateFlow(
        ResourceSnapshot(
          thermalTier = ThermalTier.NORMAL,
          availableRamMb = 1_800L,
          isLowMemory = false,
          batteryPercent = 85,
          isPowerSaveMode = false,
          canRunInference = true,
          blockReason = null,
        ),
      )
    override val snapshot: StateFlow<ResourceSnapshot> = _snapshot

    private val _deviceProfile = MutableStateFlow(DeviceProfile())
    override val deviceProfile: StateFlow<DeviceProfile> = _deviceProfile

    override fun refreshNow(settings: LocalAiSettings): ResourceSnapshot {
      val reason =
        DeviceResourceGuard.evaluatePolicy(
          settings = settings,
          thermalTier = ThermalTier.NORMAL,
          isLowMemory = false,
          isPowerSave = false,
          batteryPercent = 85,
        )
      val nextSnap = _snapshot.value.copy(canRunInference = reason == null, blockReason = reason)
      _snapshot.value = nextSnap
      _deviceProfile.value =
        DeviceResourceGuard.buildDeviceProfile(
          snapshot = nextSnap,
          totalRamMb = 4_096L,
          isLowRamDevice = false,
          settings = settings,
        )
      return nextSnap
    }

    override fun resolveDeviceProfile(settings: LocalAiSettings): DeviceProfile {
      refreshNow(settings)
      return _deviceProfile.value
    }

    override fun startMonitoring(settings: LocalAiSettings) {
      refreshNow(settings)
    }

    override fun stopMonitoring() = Unit
  }
}
