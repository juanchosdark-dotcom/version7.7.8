package com.example.core.ai

import com.example.core.ai.agent.AgentPlanResponse
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AgentWorkingState
import com.example.core.ai.agent.EditorToolRegistry
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.TimelineEditorStateStore
import com.example.core.ai.agent.ToolCallInvocation
import com.example.core.ai.agent.reactive.AgentTriggerBus
import com.example.core.ai.agent.reactive.AgentTriggerEvent
import com.example.core.ai.agent.reactive.AiEditProposal
import com.example.core.ai.agent.reactive.AiRetentionStrategist
import com.example.core.ai.agent.reactive.AudioCadenceAgent
import com.example.core.ai.agent.reactive.ClipTelemetryAnalyzer
import com.example.core.ai.agent.reactive.EditorStyleMemoryStore
import com.example.core.ai.agent.reactive.LightweightFrameSampler
import com.example.core.ai.agent.reactive.ProxySampleResult
import com.example.core.ai.agent.reactive.QualityGuardAgent
import com.example.core.ai.agent.reactive.SmartReframeAgent
import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.media.model.ExportPreset
import com.example.core.model.AudioClipConfig
import com.example.core.model.CanvasSpec
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.timeline.TimelineEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentTriggerGuardTest {

  private class SpyProxySampler : LightweightFrameSampler {
    var callCount: Int = 0
    var lastRequestedMaxWidth: Int = 0
    var lastRequestedMaxHeight: Int = 0
    var lastRequestedFps: Float = 0f

    override fun sampleClipProxy(
      clip: TimelineClip,
      asset: MediaAsset?,
      projectRootDir: File,
      maxWidthPx: Int,
      maxHeightPx: Int,
      targetFps: Float,
    ): ProxySampleResult {
      callCount++
      lastRequestedMaxWidth = maxWidthPx
      lastRequestedMaxHeight = maxHeightPx
      lastRequestedFps = targetFps
      return ProxySampleResult(
        sampledWidthPx = maxWidthPx.coerceAtMost(ClipTelemetryAnalyzer.MAX_PROXY_WIDTH_PX),
        sampledHeightPx = maxHeightPx.coerceAtMost(ClipTelemetryAnalyzer.MAX_PROXY_HEIGHT_PX),
        sampledFps = targetFps.coerceIn(1.0f, 2.0f),
        frameLuminanceDeltas = listOf(0.24f, 0.28f, 0.01f, 0.01f, 0.22f),
        timestampsMs = listOf(0L, 1_000L, 2_000L, 3_000L, 4_000L),
        loadedRawBytesIntoMemory = false,
      )
    }
  }

  private fun baseTimeline(
    videoHasAudio: Boolean = true,
    withSubtitleOutsideSafeZone: Boolean = false,
  ): Pair<TimelineState, List<MediaAsset>> {
    val mainAsset =
      MediaAsset(
        assetId = "asset_heavy",
        type = MediaType.VIDEO,
        displayName = "Camera_640MB.mp4",
        relativePath = "media/camera_640mb.mp4",
        fingerprint =
          MediaFingerprint(
            byteSize = 640L * 1024L * 1024L,
            durationMs = 8_000L,
            partialSha256 = "sha_640mb_v1",
            mimeType = "video/mp4",
            width = 2400,
            height = 1800,
            fps = 30f,
            hasAudio = videoHasAudio,
          ),
      )
    val subClip =
      TimelineClip(
        clipId = "sub_1",
        trackId = "t_sub",
        kind = ClipKind.SUBTITLE,
        label = "Hook",
        timelineStartMs = 0L,
        timelineEndMs = 2_400L,
        subtitleConfig =
          SubtitleClipConfig(
            text = "Hola",
            verticalOffsetNormalized = if (withSubtitleOutsideSafeZone) 0.92f else 0.18f,
            horizontalOffsetNormalized = if (withSubtitleOutsideSafeZone) -0.88f else 0.0f,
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
              clipId = "vid_1",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Camera_640MB.mp4",
              assetId = mainAsset.assetId,
              timelineStartMs = 0L,
              timelineEndMs = 8_000L,
              sourceInMs = 0L,
              sourceOutMs = 8_000L,
              videoConfig = VideoClipConfig(),
            ),
            subClip,
          ),
      )
    return timeline to listOf(mainAsset)
  }

  @Test
  fun allSevenAgentsIgnoreIdleAndPlaybackTickWithZeroRuns() =
    runBlocking {
      val tempDir = Files.createTempDirectory("frameline_guard_idle_").toFile()
      try {
        val sampler = SpyProxySampler()
        val telemetry = ClipTelemetryAnalyzer(sampler)
        val audio = AudioCadenceAgent(SilenceDetectorEngine())
        val reframe = SmartReframeAgent()
        val memory = EditorStyleMemoryStore(tempDir)
        val strategist = AiRetentionStrategist(telemetry, audio, reframe, memory)
        val quality = QualityGuardAgent()
        val store = TimelineEditorStateStore(projectRootDir = tempDir)
        val orchestrator = FrameLineAiOrchestrator(toolRegistry = EditorToolRegistry(stateStore = store), stateStore = store)
        val allAgents = listOf(telemetry, audio, reframe, memory, strategist, quality, orchestrator)
        val bus = AgentTriggerBus(allAgents)

        val idleExecuted = bus.publish(AgentTriggerEvent.Idle)
        val tick1Executed = bus.publish(AgentTriggerEvent.PlaybackTick(250L))
        val tick2Executed = bus.publish(AgentTriggerEvent.PlaybackTick(1_500L))

        assertTrue(idleExecuted.isEmpty())
        assertTrue(tick1Executed.isEmpty())
        assertTrue(tick2Executed.isEmpty())
        allAgents.forEach { agent ->
          assertFalse("${agent.agentName} must not run on Idle", agent.shouldRun(AgentTriggerEvent.Idle))
          assertFalse("${agent.agentName} must not run on PlaybackTick", agent.shouldRun(AgentTriggerEvent.PlaybackTick(500L)))
          assertEquals("${agent.agentName} runCount must stay 0", 0, agent.runCount)
        }
        assertEquals(0, sampler.callCount)
      } finally {
        tempDir.deleteRecursively()
      }
    }

  @Test
  fun clipTelemetryRunsOnlyOnUncachedHashAndUsesLightweightProxyWithoutLoadingRawBytes() =
    runBlocking {
      val tempDir = Files.createTempDirectory("frameline_guard_telemetry_").toFile()
      try {
        val sampler = SpyProxySampler()
        val telemetry = ClipTelemetryAnalyzer(sampler)
        val (timeline, assets) = baseTimeline()
        val clip = timeline.clips.first { it.kind == ClipKind.VIDEO }
        val asset = assets.first()

        val firstEvent = AgentTriggerEvent.ClipImported(clip.clipId, clip, asset, tempDir)
        assertTrue(telemetry.shouldRun(firstEvent))
        assertTrue(telemetry.onEvent(firstEvent))
        assertEquals(1, telemetry.runCount)
        assertEquals(1, sampler.callCount)

        val report = telemetry.getReportForClip(clip.clipId)
        assertNotNull(report)
        assertTrue(report!!.sampledWidthPx <= 320)
        assertTrue(report.sampledHeightPx <= 240)
        assertTrue(report.sampledFps in 1.0f..2.0f)
        assertFalse(report.loadedRawBytesIntoMemory)

        // Same sourceHash must hit cache and NOT re-run
        assertFalse(telemetry.shouldRun(firstEvent))
        assertFalse(telemetry.onEvent(firstEvent))
        assertEquals(1, telemetry.runCount)
        assertEquals(1, sampler.callCount)

        // Replacing source clip with a new sourceHash triggers fresh proxy telemetry analysis
        val replacedAsset =
          asset.copy(
            assetId = "asset_replaced",
            fingerprint = asset.fingerprint.copy(partialSha256 = "sha_new_hash_v2"),
          )
        val replacedClip = clip.copy(assetId = replacedAsset.assetId)
        val replaceEvent = AgentTriggerEvent.SourceClipReplaced(replacedClip.clipId, replacedClip, replacedAsset, tempDir)
        assertTrue(telemetry.shouldRun(replaceEvent))
        assertTrue(telemetry.onEvent(replaceEvent))
        assertEquals(2, telemetry.runCount)
        assertEquals(2, sampler.callCount)
      } finally {
        tempDir.deleteRecursively()
      }
    }

  @Test
  fun audioCadenceAndSmartReframeEnforceStrictPreconditionsAndSafeClamping() =
    runBlocking {
      val audioAgent = AudioCadenceAgent(SilenceDetectorEngine())
      val reframeAgent = SmartReframeAgent()

      // AudioCadenceAgent skips clips without linked audio
      val (mutedTimeline, mutedAssets) = baseTimeline(videoHasAudio = false)
      val mutedClip = mutedTimeline.clips.first { it.kind == ClipKind.VIDEO }
      val mutedOverlayClip = mutedClip.copy(videoConfig = VideoClipConfig(overlayKind = OverlayContentKind.IMAGE))
      assertFalse(audioAgent.shouldRun(AgentTriggerEvent.ClipImported(mutedClip.clipId, mutedClip, mutedAssets.first())))
      assertFalse(audioAgent.shouldRun(AgentTriggerEvent.ClipImported(mutedOverlayClip.clipId, mutedOverlayClip, null)))
      assertFalse(
        audioAgent.shouldRun(
          AgentTriggerEvent.AiEditRequested(prompt = "master audio", timeline = mutedTimeline, assets = mutedAssets),
        ),
      )
      assertEquals(0, audioAgent.runCount)

      // AudioCadenceAgent runs when linked audio exists and clamps fades safely
      val (audioTimeline, audioAssets) = baseTimeline(videoHasAudio = true)
      val audioVidClip = audioTimeline.clips.first { it.kind == ClipKind.VIDEO }.copy(timelineEndMs = 1_500L, sourceOutMs = 1_500L)
      val audioImportEvent = AgentTriggerEvent.ClipImported(audioVidClip.clipId, audioVidClip, audioAssets.first())
      assertTrue(audioAgent.shouldRun(audioImportEvent))
      val cadenceReport = audioAgent.analyzeClip(audioVidClip, audioAssets.first(), requestedFadeInMs = 2_000L, requestedFadeOutMs = 2_000L)
      assertTrue(cadenceReport.suggestedFadeInMs + cadenceReport.suggestedFadeOutMs <= audioVidClip.durationMs)
      val (clampedIn, clampedOut) = TimelineEngine.clampFades(8_000L, 8_000L, 2_000L)
      assertTrue(clampedIn + clampedOut <= 2_000L)

      // SmartReframeAgent ignores identical resolution & aspect ratio
      val sameAspectEvent =
        AgentTriggerEvent.TargetAspectChanged(
          sourceWidth = 1920,
          sourceHeight = 1080,
          targetWidth = 1920,
          targetHeight = 1080,
          targetClipId = "vid_1",
        )
      assertFalse(reframeAgent.shouldRun(sameAspectEvent))
      assertEquals(0, reframeAgent.runCount)

      // SmartReframeAgent triggers when 2400x1800 -> 1100x1200
      val diffAspectEvent =
        AgentTriggerEvent.TargetAspectChanged(
          sourceWidth = 2400,
          sourceHeight = 1800,
          targetWidth = 1100,
          targetHeight = 1200,
          targetClipId = "vid_1",
          targetAspectLabel = "1100x1200",
        )
      assertTrue(reframeAgent.shouldRun(diffAspectEvent))
      assertTrue(reframeAgent.onEvent(diffAspectEvent))
      assertEquals(1, reframeAgent.runCount)
      val plan = reframeAgent.latestPlan!!
      assertEquals(1100, plan.targetWidth)
      assertEquals(1200, plan.targetHeight)
      assertTrue(plan.cropLeft > 0f && plan.cropRight < 1f)
    }

  @Test
  fun styleMemoryReadsOnlyOnRequestWritesOnlyOnMutationEventsAndPersistsJson() =
    runBlocking {
      val tempDir = Files.createTempDirectory("frameline_guard_memory_").toFile()
      try {
        val store = EditorStyleMemoryStore(tempDir)
        val (timeline, assets) = baseTimeline()

        // Read event: AiEditRequested -> readCount=1, writeCount=0, file does not get created
        assertTrue(store.onEvent(AgentTriggerEvent.AiEditRequested(prompt = "edita", timeline = timeline, assets = assets)))
        assertEquals(1, store.readCount)
        assertEquals(0, store.writeCount)
        assertFalse(store.memoryFile.exists())

        // Write event 1: AiAdjustmentReverted
        assertTrue(store.onEvent(AgentTriggerEvent.AiAdjustmentReverted(category = "GLITCH", adjustmentId = "adj_1")))
        assertEquals(1, store.writeCount)
        assertTrue(store.memoryFile.exists())
        assertEquals(1, store.latestProfile.revertedEffectCategories["GLITCH"])

        // Write event 2: ManualOverrideCommitted
        assertTrue(
          store.onEvent(
            AgentTriggerEvent.ManualOverrideCommitted(
              clipId = "vid_1",
              trimmedDeltaMs = -1_000L,
              originalDurationMs = 8_000L,
              resultingDurationMs = 6_000L,
              targetAspectLabel = "1100x1200",
              targetWidth = 1100,
              targetHeight = 1200,
            ),
          ),
        )
        assertEquals(2, store.writeCount)

        // Write event 3: ProjectExported
        assertTrue(
          store.onEvent(
            AgentTriggerEvent.ProjectExported(
              presetName = "Shorts",
              width = 1100,
              height = 1200,
              aspectLabel = "1100x1200",
              keptHookTexts = listOf("Mira el cambio exacto en 3 segundos"),
            ),
          ),
        )
        assertEquals(3, store.writeCount)

        // Re-instantiate store from same directory and verify persistence on AiEditRequested
        val reloadedStore = EditorStyleMemoryStore(tempDir)
        assertTrue(reloadedStore.onEvent(AgentTriggerEvent.AiEditRequested(prompt = "nuevo", timeline = timeline, assets = assets)))
        assertEquals(1, reloadedStore.readCount)
        assertEquals(0, reloadedStore.writeCount)
        assertEquals(1100, reloadedStore.latestProfile.preferredTargetWidth)
        assertEquals(1200, reloadedStore.latestProfile.preferredTargetHeight)
        assertEquals(1, reloadedStore.latestProfile.revertedEffectCategories["GLITCH"])
        assertTrue(reloadedStore.latestProfile.keptHooks.contains("Mira el cambio exacto en 3 segundos"))
      } finally {
        tempDir.deleteRecursively()
      }
    }

  @Test
  fun strategistQualityGuardAndOrchestratorEnforceStrictTriggersAndSanitizeViolations() =
    runBlocking {
      val tempDir = Files.createTempDirectory("frameline_guard_strategist_").toFile()
      try {
        val sampler = SpyProxySampler()
        val telemetry = ClipTelemetryAnalyzer(sampler)
        val audio = AudioCadenceAgent(SilenceDetectorEngine())
        val reframe = SmartReframeAgent()
        val memory = EditorStyleMemoryStore(tempDir)
        val strategist = AiRetentionStrategist(telemetry, audio, reframe, memory)
        val quality = QualityGuardAgent()
        val stateStore = TimelineEditorStateStore(projectRootDir = tempDir)
        val toolRegistry = EditorToolRegistry(stateStore = stateStore)
        val orchestrator = FrameLineAiOrchestrator(toolRegistry = toolRegistry, stateStore = stateStore)

        val (timeline, assets) = baseTimeline(videoHasAudio = true, withSubtitleOutsideSafeZone = true)

        // Strategist MUST ignore non-AiEditRequested events
        assertFalse(strategist.shouldRun(AgentTriggerEvent.ClipImported("vid_1", timeline.clips.first(), assets.first(), tempDir)))
        assertFalse(strategist.shouldRun(AgentTriggerEvent.PreExportValidation(timeline, assets, CanvasSpec())))
        assertEquals(0, strategist.runCount)

        val editEvent =
          AgentTriggerEvent.AiEditRequested(
            prompt = "Reencuadra 2400x1800 a 1100x1200 y mejora retención",
            timeline = timeline,
            targetClip = timeline.clips.first(),
            assets = assets,
            targetAsset = assets.first(),
            targetWidth = 1100,
            targetHeight = 1200,
            targetAspectLabel = "1100x1200",
            projectRootDir = tempDir,
          )
        assertTrue(reframe.onEvent(editEvent))
        assertTrue(strategist.shouldRun(editEvent))
        val proposal = strategist.propose(editEvent)
        assertEquals(1, strategist.runCount)
        assertTrue(proposal.proposedCuts.isNotEmpty())
        assertTrue(proposal.hookOptions.size in 2..3)
        assertEquals(proposal.hookOptions.size, proposal.hookOptions.map { it.angle }.distinct().size)
        assertTrue(proposal.hookOptions.all { it.justification.isNotBlank() && it.text.isNotBlank() })

        // QualityGuard MUST ignore unrelated events and detect/sanitize unsafe timeline/calls on AiProposalReady
        assertFalse(quality.shouldRun(editEvent))
        val brokenClip =
          timeline.clips.first().copy(
            timelineEndMs = 400L, // short clip so excessive fades trigger sanitization
            speed = 9.0f, // out-of-range speed
            videoConfig = VideoClipConfig(fadeInMs = 2_000L, fadeOutMs = 2_000L), // exceeds 400ms
          )
        val driftAudio =
          TimelineClip(
            clipId = "aud_drift",
            trackId = "t_aud",
            kind = ClipKind.AUDIO,
            label = "Drifting Audio",
            timelineStartMs = 0L,
            timelineEndMs = 5_000L,
            audioConfig = AudioClipConfig(fadeInMs = 4_000L, fadeOutMs = 4_000L),
          )
        val unsafeTimeline = timeline.copy(clips = listOf(brokenClip, timeline.clips[1], driftAudio))
        val unsafeProposal =
          AiEditProposal(
            proposalId = "prop_unsafe",
            prompt = "test",
            proposedCuts = emptyList(),
            hookOptions = proposal.hookOptions,
            reframePlan = reframe.latestPlan,
            toolCalls =
              listOf(
                ToolCallInvocation(
                  toolName = AgentToolName.RHYTHM_AND_CUTS,
                  arguments = mapOf("maxClipDurationMs" to 0L, "speedMultiplier" to 9.0f),
                ),
                ToolCallInvocation(
                  toolName = AgentToolName.SUBTITLES_AND_AUDIO,
                  arguments = mapOf("fadeInMs" to 9_000L, "fadeOutMs" to 9_000L),
                ),
              ),
            planResponse =
              AgentPlanResponse(
                planId = "plan_unsafe",
                reasoningSummary = "unsafe",
                toolCalls = emptyList(),
                backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
              ),
            justificationSummary = "test",
          )
        val proposalReadyEvent =
          AgentTriggerEvent.AiProposalReady(
            proposal = unsafeProposal,
            timeline = unsafeTimeline,
            assets = assets,
            canvasSpec = CanvasSpec(width = 1100, height = 1200, aspectRatioLabel = "1100x1200"),
            abBypassHeld = false,
            undoAvailable = true,
          )
        assertTrue(quality.shouldRun(proposalReadyEvent))
        assertTrue(quality.onEvent(proposalReadyEvent))
        val validated = quality.latestValidatedPlan!!
        assertFalse(validated.passed)
        assertTrue(validated.violations.isNotEmpty())
        assertTrue(validated.validatedTimeline.clips.all { it.durationMs > 0L })
        assertTrue(validated.validatedTimeline.clips.all { it.speed in 0.25f..4.0f })
        val sanitizedCutArgs = validated.sanitizedToolCalls.first { it.toolName == AgentToolName.RHYTHM_AND_CUTS }.arguments
        assertTrue((sanitizedCutArgs["maxClipDurationMs"] as Long) >= 400L)
        assertTrue((sanitizedCutArgs["speedMultiplier"] as Float) in 0.25f..4.0f)
        val sanitizedSub = validated.validatedTimeline.clips.first { it.kind == ClipKind.SUBTITLE }.subtitleConfig!!
        assertTrue(sanitizedSub.verticalOffsetNormalized in -0.42f..0.42f)
        assertTrue(sanitizedSub.horizontalOffsetNormalized in -0.42f..0.42f)
        assertTrue(validated.undoRedoCoherent)
        assertTrue(validated.abCompareCoherent)

        // Orchestrator (#7) runs ONLY on ValidatedPlanReady or SingleAiAdjustmentReverted
        assertFalse(orchestrator.shouldRun(editEvent))
        assertFalse(orchestrator.shouldRun(proposalReadyEvent))
        val validPlanEvent =
          AgentTriggerEvent.ValidatedPlanReady(
            validatedPlan = validated,
            workingState =
              AgentWorkingState(
                projectName = "Test",
                timeline = timeline,
                assets = assets,
                selectedClipId = "vid_1",
                selectedExportPreset = ExportPreset.HD_1080P_H264,
                customExportConfig = ExportPreset.HD_1080P_H264.config,
                projectRootDir = tempDir,
              ),
          )
        assertTrue(orchestrator.shouldRun(validPlanEvent))
        assertTrue(orchestrator.shouldRun(AgentTriggerEvent.SingleAiAdjustmentReverted("adj_1")))

        val revBefore = stateStore.current.stateRevision
        val bus = AgentTriggerBus(listOf(orchestrator))
        val executedAgents = bus.publish(validPlanEvent)
        assertEquals(listOf("FrameLineAiOrchestrator"), executedAgents)
        assertEquals(1, orchestrator.runCount)
        assertTrue(stateStore.current.stateRevision > revBefore)
        assertNotNull(stateStore.current.latestRenderPlan)
        assertTrue(stateStore.canUndo)
      } finally {
        tempDir.deleteRecursively()
      }
    }
}
