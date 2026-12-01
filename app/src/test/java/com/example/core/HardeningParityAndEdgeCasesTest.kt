package com.example.core

import android.app.Application
import android.graphics.Bitmap
import androidx.media3.effect.MatrixTransformation
import androidx.test.core.app.ApplicationProvider
import com.example.core.ai.agent.AgentMacroPreset
import com.example.core.ai.agent.AgentPlanningRequest
import com.example.core.ai.agent.AgentStepProgressUpdate
import com.example.core.ai.agent.AgentToolName
import com.example.core.ai.agent.AgentWorkingState
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.LocalHttpLlmBridge
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.LocalLlmEndpointConfig
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.export.ExportJobStatus
import com.example.core.export.ExportQueueManager
import com.example.core.export.ExportRange
import com.example.core.export.GallerySaveHelper
import com.example.core.export.SeoExportMetadata
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.engine.AdaptiveSharpenZoomBlurGlEffect
import com.example.core.media.engine.ChromaticGlitchGlEffect
import com.example.core.media.engine.CinematicFinishGlEffect
import com.example.core.media.engine.CompositionCompiler
import com.example.core.media.engine.DynamicLiveColorGradingGlEffect
import com.example.core.media.engine.ExportBitmapLifecycleGuard
import com.example.core.media.engine.KeyframeMedia3Effects
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.Media3EngineBackend
import com.example.core.media.engine.MediaEngineBackend
import com.example.core.media.engine.PlannedMediaSource
import com.example.core.media.engine.RenderProgress
import com.example.core.media.engine.SelectiveDepthBlurEffect
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.engine.TransitionVisualMath
import com.example.core.media.engine.TurboShaderPrecisionConfig
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.media.probe.CodecCapabilityInfo
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.GlCapabilityInfo
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.media.probe.HardwareProbeDataSource
import com.example.core.media.probe.HardwareTierOverride
import com.example.core.media.probe.RamCapabilityInfo
import com.example.core.media.probe.RawHardwareInspection
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.BuiltInEffectCatalog
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.ClipTransition
import com.example.core.model.CubeLutParser
import com.example.core.model.CubeLutRegistry
import com.example.core.model.DepthBlurMaskMode
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.ShaderEffectType
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.TransitionType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.core.timeline.TimelineEngine
import com.example.ui.editor.OverlayPreviewBitmapCache
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.net.ServerSocket
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HardeningParityAndEdgeCasesTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private val testDispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    CubeLutRegistry.clear()
    LutPresetTextureCache.clear()
    OverlayPreviewBitmapCache.clear()
    EngineTelemetryTracker.reset()
    ExportBitmapLifecycleGuard.resetForTesting()
    TurboShaderPrecisionConfig.useHighpPrecision = false
  }

  @After
  fun tearDown() {
    CubeLutRegistry.clear()
    LutPresetTextureCache.clear()
    OverlayPreviewBitmapCache.clear()
    ExportBitmapLifecycleGuard.resetForTesting()
    EngineTelemetryTracker.reset()
    TurboShaderPrecisionConfig.useHighpPrecision = false
    Dispatchers.resetMain()
  }

  @Test
  fun previewAndExportProduceIdenticalUniformsAcrossAll8ShadersCubeLutOpacityVignetteFloorAndCubicBezier() {
    val cubeFile = tempFolder.newFile("cinema_custom.cube")
    cubeFile.writeText(
      buildString {
        appendLine("TITLE \"Cinema Custom 2x2x2\"")
        appendLine("LUT_3D_SIZE 2")
        for (b in 0..1) {
          for (g in 0..1) {
            for (r in 0..1) {
              val rr = (r * 0.92f + 0.04f).coerceIn(0f, 1f)
              val gg = (g * 0.88f + 0.03f).coerceIn(0f, 1f)
              val bb = (b * 0.82f + 0.02f).coerceIn(0f, 1f)
              appendLine("$rr $gg $bb")
            }
          }
        }
      },
    )
    val parsedCube = CubeLutParser.parseFile(cubeFile).getOrThrow()
    val packedCube = LutPresetTextureCache.getOrBuildFromCube(parsedCube)
    assertNotNull(packedCube)
    val customPresets = BuiltInLutPresets.registeredCustomPresets()

    val clip =
      TimelineClip(
        clipId = "v_parity",
        trackId = "t_v1",
        kind = ClipKind.VIDEO,
        label = "Parity Clip",
        timelineStartMs = 0L,
        timelineEndMs = 4_000L,
        sourceInMs = 0L,
        sourceOutMs = 4_000L,
        assetId = "asset_1",
        videoConfig =
          VideoClipConfig(
            lutPresetId = BuiltInLutPresets.FILM_2383.id, // has lut vignette floor = 0.25f
            lutStrength = 0.85f,
            opacity = 0.995f, // sub-1.0 threshold parity (< 0.999f)
            depthBlur = 0.25f,
            depthBlurMode = DepthBlurMaskMode.RADIAL,
            vignette = 0.10f,
            filmGrain = 0.30f,
            highlightGlow = 0.35f,
            chromaticAberration = 0.22f,
            sharpen = 0.45f,
            radialBlur = 0.28f,
            sCurveContrast = 0.40f,
            glitchIntensity = 0.18f,
            temperature = 0.16f,
            tint = -0.12f,
            keyframes =
              listOf(
                ClipKeyframe(
                  keyframeId = "k0",
                  offsetMs = 0L,
                  scale = 1.0f,
                  offsetX = 0.0f,
                  offsetY = 0.0f,
                  rotationDegrees = 0f,
                  opacity = 0.995f,
                  interpolation = KeyframeInterpolation.CUBIC_BEZIER,
                  bezierX1 = 0.16f,
                  bezierY1 = 1.0f,
                  bezierX2 = 0.30f,
                  bezierY2 = 1.0f,
                  vignette = 0.05f, // below FILM_2383 lut floor (0.25 * 0.85 = 0.2125)
                  filmGrain = 0.10f,
                  highlightGlow = 0.15f,
                  chromaticAberration = 0.10f,
                  sharpen = 0.20f,
                  radialBlur = 0.10f,
                  sCurveContrast = 0.20f,
                  glitchIntensity = 0.05f,
                  temperature = 0.05f,
                  tint = -0.05f,
                ),
                ClipKeyframe(
                  keyframeId = "k1",
                  offsetMs = 2_000L,
                  scale = 1.45f,
                  offsetX = 0.18f,
                  offsetY = -0.14f,
                  rotationDegrees = 12f,
                  opacity = 0.65f,
                  vignette = 0.65f,
                  filmGrain = 0.55f,
                  highlightGlow = 0.60f,
                  chromaticAberration = 0.45f,
                  sharpen = 0.80f,
                  radialBlur = 0.40f,
                  sCurveContrast = 0.70f,
                  glitchIntensity = 0.35f,
                  temperature = 0.30f,
                  tint = -0.20f,
                ),
              ),
          ),
      )

    val adjustmentClip =
      TimelineClip(
        clipId = "adj_cube",
        trackId = "t_adj",
        kind = ClipKind.ADJUSTMENT,
        label = "Cube LUT Adj",
        timelineStartMs = 0L,
        timelineEndMs = 4_000L,
        adjustmentConfig =
          AdjustmentClipConfig(
            lutPresetId = parsedCube.id,
            lutStrength = 0.65f,
            contrast = 1.08f,
            blendOpacity = 1.0f,
          ),
      )

    val timeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste"),
            Track("t_v1", TrackType.VIDEO, 1, "Video 1"),
          ),
        clips = listOf(clip, adjustmentClip),
        playheadMs = 500L,
      )

    // All 8 shader specs resolved identically
    assertEquals(8, BuiltInEffectCatalog.SHADER_SPECS.size)
    val activeSpecs = KeyframeMedia3Effects.resolveActiveShaderSpecs(clip.videoConfig, adjustmentClip.adjustmentConfig, customPresets)
    assertEquals(8, activeSpecs.size)
    assertEquals(ShaderEffectType.entries.toSet(), activeSpecs.map { it.type }.toSet())

    val exportEffects =
      KeyframeMedia3Effects.buildEffectsForClip(
        clip = clip,
        adjustment = adjustmentClip.adjustmentConfig,
        customLutPresets = customPresets,
      )
    val app = ApplicationProvider.getApplicationContext<Application>()
    val controller = PreviewPlayerController(app)
    try {
      controller.updateLiveVisualConfigs(timeline, customPresets)
      val dynamicPreviewEffects = controller.buildDynamicLivePreviewEffects(clip)
      val staticPreviewEffects =
        controller.buildLivePreviewEffects(
          timeline = timeline,
          videoClips = listOf(clip),
          customLutPresets = customPresets,
          atPositionMs = 500L,
        )

      for (sampleUs in listOf(0L, 500_000L, 1_500_000L, 2_500_000L)) {
        val expM = FloatArray(9)
        val dynM = FloatArray(9)
        val staM = FloatArray(9)
        exportEffects.filterIsInstance<MatrixTransformation>().first().getMatrix(sampleUs).getValues(expM)
        dynamicPreviewEffects.filterIsInstance<MatrixTransformation>().first().getMatrix(sampleUs).getValues(dynM)
        staticPreviewEffects.filterIsInstance<MatrixTransformation>().first().getMatrix(sampleUs).getValues(staM)
        assertArrayEquals("Transform mismatch at ${sampleUs}us", expM, dynM, 0.0001f)
        assertArrayEquals("Static transform mismatch at ${sampleUs}us", expM, staM, 0.0001f)

        val expColor = exportEffects.filterIsInstance<DynamicLiveColorGradingGlEffect>().first().evaluateFrameState(sampleUs)
        val dynColor = dynamicPreviewEffects.filterIsInstance<DynamicLiveColorGradingGlEffect>().first().evaluateFrameState(sampleUs)
        val staColor = staticPreviewEffects.filterIsInstance<DynamicLiveColorGradingGlEffect>().first().evaluateFrameState(sampleUs)
        assertEquals("Opacity mismatch at ${sampleUs}us", expColor.opacity, dynColor.opacity, 0.0001f)
        assertEquals("Static opacity mismatch at ${sampleUs}us", expColor.opacity, staColor.opacity, 0.0001f)
        assertEquals(expColor.clipStage.temperature, dynColor.clipStage.temperature, 0.0001f)
        assertEquals(expColor.clipStage.tint, dynColor.clipStage.tint, 0.0001f)
        assertEquals(expColor.clipStage.sCurveContrast, dynColor.clipStage.sCurveContrast, 0.0001f)
        assertEquals(expColor.clipStage.lutStrength, dynColor.clipStage.lutStrength, 0.0001f)
        assertEquals(expColor.adjustmentStage?.lutData?.key, dynColor.adjustmentStage?.lutData?.key)

        val expDepth = exportEffects.filterIsInstance<SelectiveDepthBlurEffect>().first().evaluateParams(sampleUs)
        val dynDepth = dynamicPreviewEffects.filterIsInstance<SelectiveDepthBlurEffect>().first().evaluateParams(sampleUs)
        assertEquals(expDepth, dynDepth)

        val expSharp = exportEffects.filterIsInstance<AdaptiveSharpenZoomBlurGlEffect>().first().evaluateParams(sampleUs)
        val dynSharp = dynamicPreviewEffects.filterIsInstance<AdaptiveSharpenZoomBlurGlEffect>().first().evaluateParams(sampleUs)
        assertEquals(expSharp, dynSharp)

        val expChroma = exportEffects.filterIsInstance<ChromaticGlitchGlEffect>().first().evaluateParams(sampleUs)
        val dynChroma = dynamicPreviewEffects.filterIsInstance<ChromaticGlitchGlEffect>().first().evaluateParams(sampleUs)
        assertEquals(expChroma, dynChroma)
        if (sampleUs == 0L) {
          // Keyframe vignette is 0.05f, LUT floor is 0.25f * 0.85f = 0.2125f -> floor wins in both!
          assertTrue("Expected LUT vignette floor >= 0.21f, got ${expChroma.vignette}", expChroma.vignette >= 0.21f)
        }

        val expFinish = exportEffects.filterIsInstance<CinematicFinishGlEffect>().first().evaluateParams(sampleUs)
        val dynFinish = dynamicPreviewEffects.filterIsInstance<CinematicFinishGlEffect>().first().evaluateParams(sampleUs)
        assertEquals(expFinish, dynFinish)
      }
    } finally {
      controller.release()
    }
  }

  @Test
  fun safeBasicTierStrictlyEnforces48MbBudgetAcrossLutOverlayAndThumbnailCaches() {
    val safeProfiler =
      DeviceCapabilityProfiler(
        object : HardwareProbeDataSource {
          override fun inspect(budgetTimeoutMs: Long): RawHardwareInspection =
            RawHardwareInspection(
              glInfo = GlCapabilityInfo("PowerVR GE8320", "OpenGL ES 3.2", 4096, supportsEs3 = true, supportsHighpFragment = false),
              codecInfo = CodecCapabilityInfo(supportsHwH264Decode = true, maxConcurrentDecoderInstances = 1),
              ramInfo = RamCapabilityInfo(totalRamMb = 2048L, availableRamMb = 512L, isLowRamDevice = true),
              probeDurationMs = 4L,
            )
        },
      )

    val report = safeProfiler.profile(HardwareTierOverride.AUTO)
    assertEquals(HardwarePerformanceTier.SAFE_BASIC, report.effectiveTier)
    assertEquals(48, report.unlockedCacheBudgetMb)

    val thumbCache = VideoThumbnailCache()
    val wfCache = AudioWaveformCache(tempFolder.newFolder("safe_wf"))
    safeProfiler.applyToRuntimeCaches(report, thumbCache, wfCache)

    val mb = 1024L * 1024L
    assertFalse(TurboShaderPrecisionConfig.useHighpPrecision)
    assertEquals(12L * mb, LutPresetTextureCache.currentBudgetBytes())
    assertEquals(36 * 1024, thumbCache.currentBudgetKb())
    assertEquals(36L * mb, CompositionCompiler.TimelineGraphicOverlayBitmapOverlay.currentEffectiveOverlayCacheBudgetBytes())
    assertEquals(12 * 1024, OverlayPreviewBitmapCache.currentBudgetKb())
    assertEquals(36L * mb, EngineTelemetryTracker.snapshot().bitmapCacheBudgetBytes)

    // Verify cleanup clears entries and telemetry counters cleanly
    val tmpBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
    OverlayPreviewBitmapCache.put("k_test", tmpBmp)
    assertNotNull(OverlayPreviewBitmapCache.get("k_test"))
    OverlayPreviewBitmapCache.clear()
    assertNull(OverlayPreviewBitmapCache.get("k_test"))
    LutPresetTextureCache.getOrBuild(BuiltInLutPresets.FILM_2383)
    LutPresetTextureCache.clear()
    assertEquals(0, LutPresetTextureCache.entryCount())
  }

  @Test
  fun emptyTimelineOrchestratorGuardsGracefullyAndUnreachableHttpBridgeFallsBackSilently() {
    val orchestrator = FrameLineAiOrchestrator()
    val emptyState =
      AgentWorkingState(
        projectName = "EmptyProj",
        timeline = TimelineState(tracks = listOf(Track("v1", TrackType.VIDEO, 0, "V1")), clips = emptyList()),
        assets = emptyList(),
        selectedClipId = null,
        selectedExportPreset = ExportPreset.HD_1080P_H264,
        customExportConfig = ExportPreset.HD_1080P_H264.config,
      )
    val updates = mutableListOf<AgentStepProgressUpdate>()

    val emptyOutcome =
      runBlocking {
        orchestrator.runInstruction(
          userPrompt = "Prepara este video para Shorts",
          initialState = emptyState,
          onStepProgress = { updates.add(it) },
        )
      }
    assertFalse(emptyOutcome.report.succeeded)
    assertFalse(emptyOutcome.report.rolledBackOnError)
    assertEquals(emptyState, emptyOutcome.finalState)
    assertTrue(emptyOutcome.report.errorMessage?.contains("añade al menos un clip") == true)
    assertTrue(updates.isEmpty())

    // Test unreachable HTTP bridge falls back smoothly on Dispatchers.IO without leaking raw exception messages
    val unusedPort = ServerSocket(0).use { it.localPort }
    val httpBridge = LocalHttpLlmBridge()
    val planResult =
      runBlocking {
        httpBridge.planToolCalls(
          request =
            AgentPlanningRequest(
              userPrompt = "Limpia silencios y pon Look Cine",
              projectName = "Demo",
              totalDurationMs = 8_000L,
              videoClipCount = 2,
              audioClipCount = 1,
              subtitleClipCount = 1,
              hasExistingSubtitles = true,
              hardwareTierLabel = "Balanceado",
            ),
          config =
            LocalLlmEndpointConfig(
              backendKind = LocalLlmBackendKind.OLLAMA_HTTP,
              baseUrl = "http://127.0.0.1:$unusedPort",
              timeoutMs = 450,
              fallbackToEmbeddedOnError = true,
            ),
        )
      }
    val plan = planResult.getOrThrow()
    assertTrue(plan.usedFallback)
    assertEquals(LocalLlmBackendKind.EMBEDDED_HEURISTIC, plan.backendUsed)
    assertNotNull(plan.providerNote)
    assertFalse(plan.providerNote!!.contains("Exception", ignoreCase = true))
    assertFalse(plan.providerNote.contains("127.0.0.1"))
    assertTrue(plan.toolCalls.isNotEmpty())
  }

  @Test
  fun orchestratorEmitsSequentialStepProgressAndSingleTapUndoRevertsMacroStateCompletely() = runTest {
    val root = tempFolder.newFolder("vm_undo_macro")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val fakeResourceGuard =
      object : ResourceGuard {
        override val snapshot: StateFlow<ResourceSnapshot> =
          MutableStateFlow(
            ResourceSnapshot(ThermalTier.NORMAL, 4096L, isLowMemory = false, batteryPercent = 100, isPowerSaveMode = false, canRunInference = true),
          )
        override val deviceProfile: StateFlow<DeviceProfile> =
          MutableStateFlow(DeviceProfile(tier = DeviceMemoryTier.PERFORMANCE))
        override fun refreshNow(settings: LocalAiSettings): ResourceSnapshot = snapshot.value
        override fun resolveDeviceProfile(settings: LocalAiSettings): DeviceProfile = deviceProfile.value
        override fun startMonitoring(settings: LocalAiSettings) = Unit
        override fun stopMonitoring() = Unit
      }
    val fakeBackend =
      object : MediaEngineBackend {
        override fun renderTimeline(
          timeline: TimelineState,
          assets: List<MediaAsset>,
          projectRootDir: File,
          renderTarget: MediaRenderTarget,
          outputFile: File,
        ): Flow<RenderProgress> = flow {
          outputFile.parentFile?.mkdirs()
          outputFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
          emit(RenderProgress.Completed(outputFile, outputFile.length(), timeline.totalDurationMs))
        }
        override fun transcodeProxy(sourceFile: File, proxyOutputFile: File, targetHeight: Int): Flow<RenderProgress> =
          flow { emit(RenderProgress.Cancelled) }
        override fun cancelActiveRender() = Unit
      }
    val queue = ExportQueueManager(fakeBackend, GallerySaveHelper(context, testDispatcher), TestScope(testScheduler))
    val testRegistry =
      com.example.core.ai.agent.EditorToolRegistry(
        workDispatcher = testDispatcher,
        ioDispatcher = testDispatcher,
      )
    val testOrchestrator =
      FrameLineAiOrchestrator(
        modelBridge = com.example.core.ai.agent.LocalHttpLlmBridge(workDispatcher = testDispatcher),
        toolRegistry = testRegistry,
        workDispatcher = testDispatcher,
      )
    val vm =
      TimelineSkeletonViewModel(
        exportQueueManager = queue,
        thumbnailCache = VideoThumbnailCache(),
        resourceGuard = fakeResourceGuard,
        localEditAssistant = LocalEditAssistant(fakeResourceGuard, workDispatcher = testDispatcher),
        projectRepository = ProjectRepository(root, ioDispatcher = testDispatcher),
        tempCacheStorageManager = TempCacheStorageManager(root, root, ioDispatcher = testDispatcher),
        projectRootDir = root,
        aiOrchestrator = testOrchestrator,
        workDispatcher = testDispatcher,
      )
    advanceUntilIdle()

    // Direct orchestrator progress stream check
    val progressEvents = mutableListOf<AgentStepProgressUpdate>()
    val directState =
      AgentWorkingState(
        projectName = "ProgressTest",
        timeline = TimelineSkeletonViewModel.createInitialSampleTimeline(),
        assets = emptyList(),
        selectedClipId = "clip_v1",
        selectedExportPreset = ExportPreset.HD_1080P_H264,
        customExportConfig = ExportPreset.HD_1080P_H264.config,
      )
    val directOutcome =
      FrameLineAiOrchestrator().runInstruction(
        userPrompt = AgentMacroPreset.AUTO_SHORT_VIRAL_ES_EN.naturalPrompt,
        initialState = directState,
        triggerExportOnFinish = false,
        onStepProgress = { progressEvents.add(it) },
      )
    assertTrue(directOutcome.report.succeeded)
    assertTrue(progressEvents.size >= directOutcome.report.steps.size * 2)
    assertEquals(AgentToolName.RHYTHM_AND_CUTS, progressEvents.first().toolName)
    assertEquals(directOutcome.report.steps.size, progressEvents.last().totalSteps)

    // ViewModel macro + toolbar undo() single-tap revert check
    vm.setLocalAiEnabled(true)
    val baselineTimeline = vm.uiState.value.timeline
    val baselinePreset = vm.uiState.value.selectedExportPreset
    val baselineConfig = vm.uiState.value.customExportConfig
    val baselineSilences = vm.uiState.value.detectedSilences

    vm.runAgentMacro(AgentMacroPreset.AUTO_SHORT_VIRAL_ES_EN)
    advanceUntilIdle()

    val afterMacro = vm.uiState.value
    assertEquals(ExportPreset.SOCIAL_OPTIMIZED_60FPS, afterMacro.selectedExportPreset)
    assertNotNull(afterMacro.lastSeoMetadata)
    assertTrue(afterMacro.canUndo)
    assertNotEquals(baselineTimeline, afterMacro.timeline)
    assertNull(afterMacro.agentProgressText)

    vm.undo()
    advanceUntilIdle()

    val afterUndo = vm.uiState.value
    assertEquals(baselineTimeline, afterUndo.timeline)
    assertEquals(baselinePreset, afterUndo.selectedExportPreset)
    assertEquals(baselineConfig, afterUndo.customExportConfig)
    assertNull(afterUndo.lastSeoMetadata)
    assertEquals(baselineSilences, afterUndo.detectedSilences)
    assertFalse(afterUndo.canRollbackLastAgentRun)
  }

  @Test
  fun seoJsonSidecarWritesUtf8WithFullRenderPerformanceMetricsAndCleansUpOnMidCancel() = runTest {
    val root = tempFolder.newFolder("seo_utf8_cancel")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val channel = Channel<RenderProgress>(Channel.UNLIMITED)
    var useChannel = false
    val backend =
      object : MediaEngineBackend {
        var lastOut: File? = null
        override fun renderTimeline(
          timeline: TimelineState,
          assets: List<MediaAsset>,
          projectRootDir: File,
          renderTarget: MediaRenderTarget,
          outputFile: File,
        ): Flow<RenderProgress> {
          lastOut = outputFile
          if (useChannel) {
            outputFile.parentFile?.mkdirs()
            File(outputFile.parentFile, ".${outputFile.nameWithoutExtension}_s1${Media3EngineBackend.STAGING_TEMP_SUFFIX}")
              .writeBytes(ByteArray(512))
            return channel.receiveAsFlow()
          }
          return flow {
            emit(RenderProgress.Preparing)
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x70))
            emit(RenderProgress.Completed(outputFile, durationMs = 5_400L, fileSizeBytes = outputFile.length()))
          }
        }
        override fun transcodeProxy(sourceFile: File, proxyOutputFile: File, targetHeight: Int): Flow<RenderProgress> =
          flow { emit(RenderProgress.Cancelled) }
        override fun cancelActiveRender() {
          channel.trySend(RenderProgress.Cancelled)
          channel.close()
        }
      }

    EngineTelemetryTracker.recordExportMetrics(renderWallMs = 1_500L, renderedMediaDurationMs = 5_400L, targetFps = 60)
    EngineTelemetryTracker.recordEncoderSelection("c2.qti.hevc.encoder", isHardware = true)
    EngineTelemetryTracker.updateBitmapCacheStats(usedBytes = 4L * 1024L * 1024L, budgetBytes = 64L * 1024L * 1024L)

    val queue = ExportQueueManager(backend, GallerySaveHelper(context, testDispatcher), TestScope(testScheduler))
    val seo =
      SeoExportMetadata(
        title = "Edición Cinematográfica 4K · Acción Rápida",
        description = "Gradación Kodak 2383 con audio masterizado y subtítulos bilingües.",
        hashtags = listOf("#Shorts", "#Filmmaking", "#ColorGrading", "#4K60fps"),
        targetPlatform = "YouTube",
        language = "en",
      )
    val jobId =
      queue.enqueue(
        title = "utf8_master",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.YOUTUBE_MASTER_4K_HEVC.config,
        timelineSnapshot = TimelineSkeletonViewModel.createInitialSampleTimeline(),
        assetsSnapshot = emptyList(),
        projectRootDir = root,
        seoMetadata = seo,
      )
    advanceUntilIdle()

    val completed = queue.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.COMPLETED, completed.status)
    val sidecar = File(completed.seoSidecarFilePath!!)
    assertTrue(sidecar.exists())
    val json = JSONObject(sidecar.readText(Charsets.UTF_8))
    assertEquals("Edición Cinematográfica 4K · Acción Rápida", json.getString("title"))
    assertEquals("Gradación Kodak 2383 con audio masterizado y subtítulos bilingües.", json.getString("description"))
    assertEquals(5_400L, json.getLong("durationMs"))
    assertEquals(2160, json.getInt("width"))
    assertEquals(3840, json.getInt("height"))
    assertEquals(60, json.getInt("fps"))
    assertEquals("HEVC", json.getString("videoCodec"))
    assertTrue(json.getInt("videoBitrateKbps") > 30_000)
    val perf = json.getJSONObject("renderPerformance")
    assertEquals(1_500L, perf.getLong("renderTimeMs"))
    assertTrue(perf.getDouble("renderFps") > 0.0)
    assertTrue(perf.getLong("peakCacheBytes") >= 4L * 1024L * 1024L)
    assertEquals("c2.qti.hevc.encoder", perf.getString("encoderName"))
    assertTrue(perf.getBoolean("hardwareAccelerated"))
    assertFalse(perf.getBoolean("fallbackApplied"))

    // Mid-progress cancel cleanup test
    useChannel = true
    val cancelJobId =
      queue.enqueue(
        title = "cancel_midway",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.SOCIAL_OPTIMIZED_60FPS.config,
        timelineSnapshot = TimelineSkeletonViewModel.createInitialSampleTimeline(),
        assetsSnapshot = emptyList(),
        projectRootDir = root,
        seoMetadata = seo,
      )
    channel.trySend(RenderProgress.Preparing)
    channel.trySend(RenderProgress.Running(48))
    advanceUntilIdle()

    val stagedOut = backend.lastOut!!
    val stagedTmp = File(stagedOut.parentFile, ".${stagedOut.nameWithoutExtension}_s1${Media3EngineBackend.STAGING_TEMP_SUFFIX}")
    assertTrue(stagedTmp.exists())

    queue.cancelJob(cancelJobId)
    advanceUntilIdle()

    assertEquals(ExportJobStatus.CANCELLED, queue.queue.value.first { it.jobId == cancelJobId }.status)
    assertFalse(stagedTmp.exists())
    assertFalse(stagedOut.exists())
    assertFalse(File(stagedOut.parentFile, "${stagedOut.nameWithoutExtension}.seo.json").exists())
  }

  @Test
  fun edgeCases_shortClipDualTransitionsScaleProportionallyAndHotTierOverrideRebindsPreview() {
    // 1. Short clip with simultaneous transitionIn + transitionOut exceeding clipDurationMs
    val inTrans = ClipTransition(TransitionType.CROSS_DISSOLVE, durationMs = 700L)
    val outTrans = ClipTransition(TransitionType.SLIDE_LEFT, durationMs = 700L)
    val shortDurationMs = 400L

    val atStart = TransitionVisualMath.evaluate(inTrans, outTrans, offsetMs = 50L, clipDurationMs = shortDurationMs)
    val atEnd = TransitionVisualMath.evaluate(inTrans, outTrans, offsetMs = 350L, clipDurationMs = shortDurationMs)
    assertTrue("Expected fade-in active at 50ms on short clip, got ${atStart.alpha}", atStart.alpha < 0.99f)
    assertTrue("Expected slide-out active at 350ms on short clip, got ${atEnd.slideOffsetXFraction}", abs(atEnd.slideOffsetXFraction) > 0.01f)

    // Verify TimelineEngine + TimelineRenderPlanner preserve positive duration even on short adjacent clips
    val c1 =
      TimelineClip(
        clipId = "c1",
        trackId = "v1",
        kind = ClipKind.VIDEO,
        label = "Short 1",
        timelineStartMs = 0L,
        timelineEndMs = 450L,
        sourceInMs = 0L,
        sourceOutMs = 450L,
        assetId = "a1",
        videoConfig = VideoClipConfig(transitionIn = inTrans),
      )
    val c2 =
      TimelineClip(
        clipId = "c2",
        trackId = "v1",
        kind = ClipKind.VIDEO,
        label = "Short 2",
        timelineStartMs = 450L,
        timelineEndMs = 900L,
        sourceInMs = 0L,
        sourceOutMs = 450L,
        assetId = "a1",
        videoConfig = VideoClipConfig(transitionOut = outTrans),
      )
    val engineTimeline = TimelineState(tracks = listOf(Track("v1", TrackType.VIDEO, 0, "V1")), clips = listOf(c1, c2))
    val transRes =
      TimelineEngine().setTransitionAtCut(
        state = engineTimeline,
        outgoingClipId = "c1",
        incomingClipId = "c2",
        transition = ClipTransition(TransitionType.CROSS_DISSOLVE, durationMs = 800L),
      ) as com.example.core.timeline.TimelineOperationResult.Success
    val asset =
      MediaAsset(
        assetId = "a1",
        type = MediaType.VIDEO,
        displayName = "short.mp4",
        relativePath = "media/short.mp4",
        fingerprint = MediaFingerprint(byteSize = 10L, durationMs = 1_000L, partialSha256 = "sha", mimeType = "video/mp4"),
      )
    val plan =
      TimelineRenderPlanner.buildPlan(
        timeline = transRes.newState,
        assets = listOf(asset),
        sourceResolver = { PlannedMediaSource(externalUri = "file:///tmp/short.mp4") },
      )
    assertTrue(plan.totalPlannedDurationMs > 0L)
    assertTrue(plan.primaryVideoSegments.all { it.targetTimelineEndMs > it.targetTimelineStartMs })

    // 2. Rapid hot switching of HardwareTierOverride updates TurboShaderPrecisionConfig & forces preview effect rebind
    val root = tempFolder.newFolder("hot_tier_rebind")
    val mediaFile = File(root, "media/clip.mp4").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
    }
    val realAsset =
      MediaAsset(
        assetId = "a_hot",
        type = MediaType.VIDEO,
        displayName = "clip.mp4",
        relativePath = "media/clip.mp4",
        fingerprint = MediaFingerprint(mediaFile.length(), 3_000L, "sha", "video/mp4", 1080, 1920, 30f),
      )
    val hotClip =
      TimelineClip(
        clipId = "v_hot",
        trackId = "v1",
        kind = ClipKind.VIDEO,
        label = "Hot Clip",
        timelineStartMs = 0L,
        timelineEndMs = 3_000L,
        sourceInMs = 0L,
        sourceOutMs = 3_000L,
        assetId = "a_hot",
      )
    val hotTimeline = TimelineState(tracks = listOf(Track("v1", TrackType.VIDEO, 0, "V1")), clips = listOf(hotClip))

    val midProfiler =
      DeviceCapabilityProfiler(
        object : HardwareProbeDataSource {
          override fun inspect(budgetTimeoutMs: Long): RawHardwareInspection =
            RawHardwareInspection(
              glInfo = GlCapabilityInfo("Mali-G57", "OpenGL ES 3.2", 8192, supportsEs3 = true, supportsHighpFragment = true),
              codecInfo = CodecCapabilityInfo(supportsHwH264Encode = true, supportsHwH264Decode = true, maxConcurrentDecoderInstances = 4),
              ramInfo = RamCapabilityInfo(totalRamMb = 6_144L, availableRamMb = 2_400L, isLowRamDevice = false),
              probeDurationMs = 4L,
            )
        },
      )
    val app = ApplicationProvider.getApplicationContext<Application>()
    val controller = PreviewPlayerController(app)
    try {
      val autoReport = midProfiler.profile(HardwareTierOverride.AUTO)
      midProfiler.applyToRuntimeCaches(autoReport)
      controller.loadTimelinePreview(
        timeline = hotTimeline,
        assets = listOf(realAsset),
        projectRootDir = root,
        renderSettings = RenderSettings(),
        deviceProfile = autoReport.toDeviceProfile(),
      )
      val initialApplies = controller.videoEffectsApplyCountForTest
      assertEquals(1, initialApplies)
      assertFalse(TurboShaderPrecisionConfig.useHighpPrecision)

      val ultraReport = midProfiler.profile(HardwareTierOverride.ULTRA_FLAGSHIP)
      midProfiler.applyToRuntimeCaches(ultraReport)
      controller.loadTimelinePreview(
        timeline = hotTimeline,
        assets = listOf(realAsset),
        projectRootDir = root,
        renderSettings = RenderSettings(),
        deviceProfile = ultraReport.toDeviceProfile(),
      )
      assertTrue(TurboShaderPrecisionConfig.useHighpPrecision)
      assertEquals(2, controller.videoEffectsApplyCountForTest)

      val safeReport = midProfiler.profile(HardwareTierOverride.SAFE_BASIC)
      midProfiler.applyToRuntimeCaches(safeReport)
      controller.loadTimelinePreview(
        timeline = hotTimeline,
        assets = listOf(realAsset),
        projectRootDir = root,
        renderSettings = RenderSettings(),
        deviceProfile = safeReport.toDeviceProfile(),
      )
      assertFalse(TurboShaderPrecisionConfig.useHighpPrecision)
      assertEquals(3, controller.videoEffectsApplyCountForTest)

      val backUltraReport = midProfiler.profile(HardwareTierOverride.ULTRA_FLAGSHIP)
      midProfiler.applyToRuntimeCaches(backUltraReport)
      controller.loadTimelinePreview(
        timeline = hotTimeline,
        assets = listOf(realAsset),
        projectRootDir = root,
        renderSettings = RenderSettings(),
        deviceProfile = backUltraReport.toDeviceProfile(),
      )
      assertTrue(TurboShaderPrecisionConfig.useHighpPrecision)
      assertEquals(4, controller.videoEffectsApplyCountForTest)
    } finally {
      controller.release()
    }
  }
}
