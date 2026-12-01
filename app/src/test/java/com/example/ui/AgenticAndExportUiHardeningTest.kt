package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.model.ExportPreset
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.media.probe.CodecCapabilityInfo
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.GlCapabilityInfo
import com.example.core.media.probe.HardwareProbeDataSource
import com.example.core.media.probe.HardwareTierOverride
import com.example.core.media.probe.RamCapabilityInfo
import com.example.core.media.probe.RawHardwareInspection
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.ai.AiAssistantScreen
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.export.ExportScreen
import com.example.ui.theme.FrameLineTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class AgenticAndExportUiHardeningTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun flagshipProfiler(): DeviceCapabilityProfiler =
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
                supports4k60Decode = true,
                supports1080p60Encode = true,
                supports4k60Encode = true,
                maxConcurrentDecoderInstances = 12,
              ),
            ramInfo = RamCapabilityInfo(12_288L, 5_000L, false),
            probeDurationMs = 5L,
          )
      },
    )

  @Test
  fun exportScreenDisplaysLiveBitrateFpsCodecAndActiveHardwareTierAcrossPresets() {
    val root = Files.createTempDirectory("export_ui_hardening_").toFile()
    try {
      val vm =
        TimelineSkeletonViewModel(
          projectRootDir = root,
          projectRepository = ProjectRepository(root),
          tempCacheStorageManager = TempCacheStorageManager(root, root),
          deviceCapabilityProfiler = flagshipProfiler(),
        )

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val queue by vm.exportQueue.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(480.dp, 900.dp)) {
            ExportScreen(
              uiState = uiState,
              exportQueue = queue,
              onSelectPreset = vm::selectExportPreset,
              onEnqueueRange = vm::enqueueExportRange,
              onEnqueueChapters = vm::enqueueAllMarkerChapters,
              onGenerateProxies = {},
              onCancelJob = vm::cancelExportJob,
              onRetryJob = vm::retryExportJob,
              onClearFinished = vm::clearFinishedExports,
              onRefreshStorageStats = vm::refreshCacheStorageStats,
              onClearTemporaryCache = vm::clearTemporaryCache,
              onSelectResolution = vm::updateExportResolution,
              onSelectFps = vm::updateExportFps,
              onSelectQualityTier = vm::updateExportQualityTier,
              onSelectVideoCodec = vm::updateExportVideoCodec,
              onTogglePreferHardware = vm::updateExportPreferHardware,
              onToggleLowLatency = vm::updateExportLowLatency,
            )
          }
        }
      }
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("export_preset_${ExportPreset.SOCIAL_OPTIMIZED_60FPS.name}")
        .performScrollTo()
        .performClick()
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("export_bitrate_text").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithTag("export_bitrate_text").assertTextContains("Mbps", substring = true)
      composeRule.onNode(hasText("60 fps") and hasAnyAncestor(hasTestTag("export_summary_grid")))
        .performScrollTo()
        .assertIsDisplayed()
      composeRule.onNodeWithText("MP4 · H264").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithTag("export_active_tier_summary")
        .performScrollTo()
        .assertTextContains("Ultra Flagship", substring = true)

      composeRule.onNodeWithTag("export_preset_${ExportPreset.YOUTUBE_MASTER_4K_HEVC.name}")
        .performScrollTo()
        .performClick()
      composeRule.waitForIdle()

      assertEquals(ExportPreset.YOUTUBE_MASTER_4K_HEVC, vm.uiState.value.selectedExportPreset)
      composeRule.onNodeWithText("MP4 · HEVC").performScrollTo().assertIsDisplayed()

      vm.setHardwareTierOverride(HardwareTierOverride.SAFE_BASIC)
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("export_active_tier_summary")
        .performScrollTo()
        .assertTextContains("Básico Seguro", substring = true)
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun aiAssistantScreenShowsEmptyTimelineNoticeAndExecutesMacroWithOneTapRollback() {
    val root = Files.createTempDirectory("agentic_ui_hardening_").toFile()
    try {
      val fakeGuard =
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
      val vm =
        TimelineSkeletonViewModel(
          projectRootDir = root,
          thumbnailCache = VideoThumbnailCache(),
          resourceGuard = fakeGuard,
          localEditAssistant = LocalEditAssistant(fakeGuard),
          projectRepository = ProjectRepository(root),
          tempCacheStorageManager = TempCacheStorageManager(root, root),
          deviceCapabilityProfiler = flagshipProfiler(),
          aiOrchestrator = FrameLineAiOrchestrator(),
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
              onSelectHardwareOverride = vm::setHardwareTierOverride,
              onRefreshHardwareProfile = vm::refreshHardwareProfile,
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

      // Populated timeline macro execution & rollback button visibility
      val baselineTimeline = vm.uiState.value.timeline
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("macro_clean_silences_cinema_look"))
      composeRule.onNodeWithTag("macro_clean_silences_cinema_look").performClick()
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        !vm.uiState.value.isRunningAgent && vm.uiState.value.canRollbackLastAgentRun
      }
      composeRule.waitForIdle()

      assertTrue(vm.uiState.value.canRollbackLastAgentRun)
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("rollback_agentic_run_button"))
      composeRule.onNodeWithTag("rollback_agentic_run_button")
        .assertIsDisplayed()
        .performClick()
      composeRule.waitForIdle()

      assertFalse(vm.uiState.value.canRollbackLastAgentRun)
      assertEquals(baselineTimeline, vm.uiState.value.timeline)

      // Empty timeline notice visibility
      vm.uiState.value.timeline.clips.map { it.clipId }.forEach { clipId ->
        vm.selectClip(clipId)
        vm.deleteSelectedClip()
      }
      composeRule.waitForIdle()
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("agentic_empty_timeline_notice"))
      composeRule.onNodeWithTag("agentic_empty_timeline_notice").assertIsDisplayed()
    } finally {
      root.deleteRecursively()
    }
  }
}
