package com.example.core.ai

import com.example.core.ai.agent.AgentExecutionReport
import com.example.core.ai.agent.AgentMacroPreset
import com.example.core.ai.agent.AgentPlanResponse
import com.example.core.ai.agent.AgentStepStatus
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AgentWorkingState
import com.example.core.ai.agent.AiModelBridge
import com.example.core.ai.agent.EditorToolRegistry
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.LocalHttpLlmBridge
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.ToolCallInvocation
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.ai.local.LocalRhythmAndSilenceAssistant
import com.example.core.ai.local.LocalSpeechTranscriptionService
import com.example.core.export.ExportQueueManager
import com.example.core.export.GallerySaveHelper
import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.media.engine.MediaEngineBackend
import com.example.core.media.engine.RenderProgress
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.media.probe.CodecCapabilityInfo
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.GlCapabilityInfo
import com.example.core.media.probe.HardwareProbeDataSource
import com.example.core.media.probe.HardwareTierOverride
import com.example.core.media.probe.MediaProbe
import com.example.core.media.probe.RamCapabilityInfo
import com.example.core.media.probe.RawHardwareInspection
import com.example.core.media.proxy.ProxyManager
import com.example.core.model.BuiltInSubtitleStyles
import com.example.core.model.ClipKind
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.MarkerColor
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.SubtitleAnimation
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.core.subtitles.SubtitleStyleRepository
import com.example.core.timeline.AttributeTransferEngine
import com.example.core.timeline.TimelineEngine
import com.example.core.timeline.TimelineSnapshotManager
import com.example.ui.editor.TimelineSkeletonViewModel
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgenticOrchestratorAndToolsTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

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
  fun naturalLanguageShortsCommandChainsAllToolsAndTranslatesSubtitlesEsToEn() = runTest {
    val orchestrator = FrameLineAiOrchestrator()
    val timeline = TimelineSkeletonViewModel.createInitialSampleTimeline()
    val initialState =
      AgentWorkingState(
        projectName = "ShortDemo",
        timeline = timeline,
        assets = emptyList(),
        selectedClipId = "clip_v1",
        selectedExportPreset = ExportPreset.HD_1080P_H264,
        customExportConfig = ExportPreset.HD_1080P_H264.config,
      )

    val outcome =
      orchestrator.runInstruction(
        userPrompt =
          "Corta las pausas largas, ponle un zoom suave al inicio, traduce mis subtítulos al inglés " +
            "con estilo llamativo y déjalo listo para Shorts",
        initialState = initialState,
        triggerExportOnFinish = true,
      )

    val report: AgentExecutionReport = outcome.report
    assertTrue(report.succeeded)
    assertFalse(report.rolledBackOnError)

    val executedTools = report.steps.map { it.toolName }
    assertTrue(executedTools.contains(AgentToolName.RHYTHM_AND_CUTS))
    assertTrue(executedTools.contains(AgentToolName.FRAMING_AND_MOTION))
    assertTrue(executedTools.contains(AgentToolName.VISUAL_FX_AND_COLOR))
    assertTrue(executedTools.contains(AgentToolName.SUBTITLES_AND_AUDIO))
    assertEquals(4, executedTools.size)
    assertTrue(report.steps.all { it.status == AgentStepStatus.EXECUTED })

    // Verify CubicBezier zoom keyframe was added on primary video clip
    val primaryVideo = outcome.finalState.timeline.clips.first { it.kind == ClipKind.VIDEO }
    assertTrue(primaryVideo.videoConfig?.keyframes?.any { it.interpolation == KeyframeInterpolation.CUBIC_BEZIER } == true)

    // Verify transition inserted between clips
    val videoClips = outcome.finalState.timeline.clips.filter { it.kind == ClipKind.VIDEO }
    assertTrue(videoClips.any { it.videoConfig?.transitionIn != null })

    // Verify bilingual Spanish -> English subtitle translation & bold POP Shorts styling
    val subClips = outcome.finalState.timeline.clips.filter { it.kind == ClipKind.SUBTITLE }
    assertTrue(subClips.isNotEmpty())
    val joinedSubText = subClips.mapNotNull { it.subtitleConfig?.text }.joinToString(" ")
    assertTrue(joinedSubText.contains("Hello", ignoreCase = true) || joinedSubText.contains("Watch", ignoreCase = true))
    assertTrue(subClips.all { it.subtitleConfig?.animation == SubtitleAnimation.POP })

    // Verify audio ducking enabled
    assertTrue(outcome.finalState.timeline.duckingConfig.enabled)

    // Verify Social 60fps + English SEO JSON prepared
    assertEquals(ExportPreset.SOCIAL_OPTIMIZED_60FPS, outcome.finalState.selectedExportPreset)
    assertEquals(60, outcome.finalState.customExportConfig.fps)
    assertNotNull(outcome.finalState.seoMetadata)
    assertEquals("en", outcome.finalState.seoMetadata!!.language)
    assertTrue(outcome.finalState.seoMetadata.hashtags.any { it.contains("Shorts", ignoreCase = true) })
  }

  @Test
  fun parsesStrictJsonToolCallsFromOllamaAndLlamaCppSchemas() {
    val schemasJson = AiModelBridge.toolSchemasJson()
    assertTrue(schemasJson.contains("ritmo_y_cortes"))
    assertTrue(schemasJson.contains("encuadre_y_movimiento"))
    assertTrue(schemasJson.contains("efectos_visuales_y_color"))
    assertTrue(schemasJson.contains("subtitulos_y_audio"))

    val ollamaJson =
      """
      {
        "message": {
          "role": "assistant",
          "tool_calls": [
            {
              "function": {
                "name": "ritmo_y_cortes",
                "arguments": {"removeSilences": true, "splitClip": true}
              }
            },
            {
              "function": {
                "name": "efectos_visuales_y_color",
                "arguments": {"cinemaLookId": "look_teal_orange_cine", "enableFilmGrain": 0.25}
              }
            }
          ]
        }
      }
      """.trimIndent()
    val ollamaPlan =
      AiModelBridge.parseStrictToolCallsJson(ollamaJson, LocalLlmBackendKind.OLLAMA_HTTP).getOrThrow()
    assertEquals(2, ollamaPlan.toolCalls.size)
    assertEquals(AgentToolName.RHYTHM_AND_CUTS, ollamaPlan.toolCalls[0].toolName)
    assertEquals(AgentToolName.VISUAL_FX_AND_COLOR, ollamaPlan.toolCalls[1].toolName)
    assertEquals("look_teal_orange_cine", ollamaPlan.toolCalls[1].arguments["cinemaLookId"])

    val openAiJson =
      """
      {
        "choices": [
          {
            "message": {
              "tool_calls": [
                {
                  "id": "call_1",
                  "type": "function",
                  "function": {
                    "name": "subtitulos_y_audio",
                    "arguments": "{\"exportPreset\":\"YOUTUBE_MASTER_4K_HEVC\",\"fps\":60,\"generateSeoJson\":true}"
                  }
                }
              ]
            }
          }
        ]
      }
      """.trimIndent()
    val llamaPlan =
      AiModelBridge.parseStrictToolCallsJson(openAiJson, LocalLlmBackendKind.LLAMA_CPP_HTTP).getOrThrow()
    assertEquals(1, llamaPlan.toolCalls.size)
    assertEquals(AgentToolName.SUBTITLES_AND_AUDIO, llamaPlan.toolCalls[0].toolName)
    assertEquals("YOUTUBE_MASTER_4K_HEVC", llamaPlan.toolCalls[0].arguments["exportPreset"])
  }

  @Test
  fun rollsBackAtomicallyWhenAnyToolFailsMidChain() {
    val orchestrator = FrameLineAiOrchestrator()
    val timeline = TimelineSkeletonViewModel.createInitialSampleTimeline()
    val initialState =
      AgentWorkingState(
        projectName = "AtomicRollbackTest",
        timeline = timeline,
        assets = emptyList(),
        selectedClipId = "clip_v1",
        selectedExportPreset = ExportPreset.HD_1080P_H264,
        customExportConfig = ExportPreset.HD_1080P_H264.config,
      )

    // Step 1 mutates timeline, Step 2 specifies invalid 0 clips/failure by injecting an empty timeline in custom plan
    val failingPlan =
      AgentPlanResponse(
        planId = "plan_fail",
        reasoningSummary = "Test atomic rollback",
        backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
        toolCalls =
          listOf(
            ToolCallInvocation(
              toolName = AgentToolName.VISUAL_FX_AND_COLOR,
              arguments = mapOf("cinemaLookId" to "look_teal_orange_cine"),
            ),
            ToolCallInvocation(
              toolName = AgentToolName.SUBTITLES_AND_AUDIO,
              arguments = mapOf("exportPreset" to "SOCIAL_OPTIMIZED_60FPS"),
            ),
            // Empty-video failure test: force RHYTHM_AND_CUTS failure on state with no video clips
            ToolCallInvocation(
              toolName = AgentToolName.RHYTHM_AND_CUTS,
              arguments = mapOf("speedMultiplier" to 2.0f),
            ),
          ),
      )

    val emptyVideoTimeline = timeline.copy(clips = timeline.clips.filter { it.kind != ClipKind.VIDEO })
    val emptyVideoState = initialState.copy(timeline = emptyVideoTimeline)
    val outcome =
      orchestrator.executePlanAtomically(
        userPrompt = "Test rollback",
        plan = failingPlan,
        initialState = emptyVideoState,
      )

    // First step throws because no video clips -> total rollback, state untouched!
    assertFalse(outcome.report.succeeded)
    assertTrue(outcome.report.rolledBackOnError)
    assertEquals(emptyVideoState, outcome.finalState)
    assertNull(outcome.finalState.seoMetadata)

    // Now test failure AFTER a prior step already mutated state (step 1 succeeds, step 2 fails)
    val twoStepFail =
      AgentPlanResponse(
        planId = "plan_mid_fail",
        reasoningSummary = "Fail on step 2 after step 1 mutated state",
        backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
        toolCalls =
          listOf(
            ToolCallInvocation(
              toolName = AgentToolName.SUBTITLES_AND_AUDIO,
              arguments = mapOf("translateSubtitles" to true, "boldViralStyle" to true),
            ),
            ToolCallInvocation(
              toolName = AgentToolName.VISUAL_FX_AND_COLOR,
              arguments = mapOf("cinemaLookId" to "look_teal_orange_cine"),
            ),
          ),
      )
    val midFailOutcome =
      orchestrator.executePlanAtomically(
        userPrompt = "Fail on step 2",
        plan = twoStepFail,
        initialState = emptyVideoState,
      )
    assertFalse(midFailOutcome.report.succeeded)
    assertTrue(midFailOutcome.report.rolledBackOnError)
    assertEquals(AgentStepStatus.ROLLED_BACK, midFailOutcome.report.steps[0].status)
    assertEquals(AgentStepStatus.FAILED, midFailOutcome.report.steps[1].status)
    assertEquals(emptyVideoState, midFailOutcome.finalState)
  }

  @Test
  fun viewModelRunsMacrosCommitsSingleUndoAndSupportsFullRollback() = runTest {
    val root = tempFolder.newFolder("vm_agent_root")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val fakeResourceGuard =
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
    val fakeProfiler =
      DeviceCapabilityProfiler(
        object : HardwareProbeDataSource {
          override fun inspect(budgetTimeoutMs: Long): RawHardwareInspection =
            RawHardwareInspection(
              glInfo = GlCapabilityInfo("Adreno 750", "OpenGL ES 3.2", 16384, supportsEs3 = true, supportsHighpFragment = true),
              codecInfo =
                CodecCapabilityInfo(
                  supportsHwHevcEncode = true,
                  supportsHwHevcDecode = true,
                  supportsHwH264Encode = true,
                  supportsHwH264Decode = true,
                  supports1080p60Encode = true,
                  supports4k60Decode = true,
                  supports4k60Encode = true,
                  maxConcurrentDecoderInstances = 8,
                ),
              ramInfo = RamCapabilityInfo(12288L, 4800L, false),
              probeDurationMs = 4L,
            )
        },
      )
    val fakeBackend =
      object : MediaEngineBackend {
        override fun renderTimeline(
          timeline: TimelineState,
          assets: List<MediaAsset>,
          projectRootDir: File,
          renderTarget: MediaRenderTarget,
          outputFile: File,
        ): Flow<RenderProgress> =
          flow {
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
            emit(RenderProgress.Completed(outputFile, outputFile.length(), timeline.totalDurationMs))
          }
        override fun transcodeProxy(
          sourceFile: File,
          proxyOutputFile: File,
          targetHeight: Int,
        ): Flow<RenderProgress> = flow { emit(RenderProgress.Cancelled) }

        override fun cancelActiveRender() = Unit
      }
    val exportQueue =
      ExportQueueManager(
        backend = fakeBackend,
        gallerySaveHelper = GallerySaveHelper(context, ioDispatcher = testDispatcher),
        scope = kotlinx.coroutines.test.TestScope(testScheduler),
      )
    val testRegistry = EditorToolRegistry(workDispatcher = testDispatcher, ioDispatcher = testDispatcher)
    val testOrchestrator =
      FrameLineAiOrchestrator(
        modelBridge = LocalHttpLlmBridge(workDispatcher = testDispatcher),
        toolRegistry = testRegistry,
        workDispatcher = testDispatcher,
      )
    val vm =
      TimelineSkeletonViewModel(
        exportQueueManager = exportQueue,
        thumbnailCache = VideoThumbnailCache(),
        resourceGuard = fakeResourceGuard,
        localEditAssistant = LocalEditAssistant(fakeResourceGuard, workDispatcher = testDispatcher),
        projectRepository = ProjectRepository(root, ioDispatcher = testDispatcher),
        tempCacheStorageManager = TempCacheStorageManager(root, root, ioDispatcher = testDispatcher),
        projectRootDir = root,
        deviceCapabilityProfiler = fakeProfiler,
        aiOrchestrator = testOrchestrator,
        workDispatcher = testDispatcher,
      )
    advanceUntilIdle()

    vm.setLocalAiEnabled(true)
    val baselineTimeline = vm.uiState.value.timeline
    val baselinePreset = vm.uiState.value.selectedExportPreset

    vm.runAgentMacro(AgentMacroPreset.PREPARE_MASTER_4K_60FPS)
    advanceUntilIdle()

    val afterRun = vm.uiState.value
    assertEquals(ExportPreset.YOUTUBE_MASTER_4K_HEVC, afterRun.selectedExportPreset)
    assertNotNull(afterRun.lastSeoMetadata)
    assertTrue(afterRun.canRollbackLastAgentRun)
    assertTrue(afterRun.canUndo)
    assertTrue(exportQueue.queue.value.isNotEmpty())

    // Single rollback restores exact timeline, preset, and clears SEO metadata
    vm.rollbackLastAgentRun()
    advanceUntilIdle()
    val afterRollback = vm.uiState.value
    assertEquals(baselineTimeline, afterRollback.timeline)
    assertEquals(baselinePreset, afterRollback.selectedExportPreset)
    assertNull(afterRollback.lastSeoMetadata)
    assertFalse(afterRollback.canRollbackLastAgentRun)

    // Manual hardware override test via ViewModel
    vm.setHardwareTierOverride(HardwareTierOverride.SAFE_BASIC)
    assertEquals(30, vm.uiState.value.hardwareProfile.maxRecommendedFps)
  }

  @Test
  fun silentVideoPreInspectionSkipsAudioMixingAndEmitsLuminousMarkers() = runTest {
    val orchestrator = FrameLineAiOrchestrator()
    val silentAsset =
      MediaAsset(
        assetId = "asset_silent",
        type = MediaType.VIDEO,
        displayName = "Broll_Mudo.mp4",
        relativePath = "media/broll_mudo.mp4",
        fingerprint =
          MediaFingerprint(
            byteSize = 1024L,
            durationMs = 8_000L,
            partialSha256 = "abc123",
            mimeType = "video/mp4",
            width = 1080,
            height = 1920,
            fps = 30f,
            hasAudio = false,
          ),
      )
    val silentTimeline =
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
              clipId = "clip_silent_1",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Broll_Mudo.mp4",
              assetId = silentAsset.assetId,
              timelineStartMs = 0L,
              timelineEndMs = 8_000L,
              sourceInMs = 0L,
              sourceOutMs = 8_000L,
              videoConfig = VideoClipConfig(),
            ),
          ),
      )

    val outcome =
      orchestrator.runInstruction(
        userPrompt =
          "Analiza silencios, acelera ritmo 1.15x, aplica look cine y mezcla audio con fade",
        initialState =
          AgentWorkingState(
            projectName = "SilentCheck",
            timeline = silentTimeline,
            assets = listOf(silentAsset),
            selectedClipId = "clip_silent_1",
            selectedExportPreset = ExportPreset.HD_1080P_H264,
            customExportConfig = ExportPreset.HD_1080P_H264.config,
          ),
      )

    assertTrue(outcome.report.succeeded)
    assertFalse(outcome.finalState.timeline.duckingConfig.enabled)
    val audioStep = outcome.report.steps.firstOrNull { it.toolName == AgentToolName.SUBTITLES_AND_AUDIO }
    assertNotNull(audioStep)
    assertEquals(AgentStepStatus.SKIPPED, audioStep!!.status)
    assertTrue(audioStep.summary.contains("sin pista de audio", ignoreCase = true))
    assertTrue(
      "Expected luminous cyan AI markers to be inserted",
      outcome.finalState.timeline.markers.any { it.color == MarkerColor.CYAN },
    )
  }
}
