package com.example.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ergonomics.InputDeviceMode
import com.example.core.media.engine.CompositionCompiler
import com.example.core.media.engine.ExportBitmapLifecycleGuard
import com.example.core.media.engine.PlannedOverlaySegment
import com.example.core.media.model.RenderSettings
import com.example.core.media.probe.CodecCapabilityInfo
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.GlCapabilityInfo
import com.example.core.media.probe.HardwarePerformanceTier
import com.example.core.media.probe.HardwareProbeDataSource
import com.example.core.media.probe.RamCapabilityInfo
import com.example.core.media.probe.RawHardwareInspection
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.CaptionAndTitleLibrary
import com.example.core.model.CinemaLookLibrary
import com.example.core.model.ClipKind
import com.example.core.model.GraphicOverlayLibrary
import com.example.core.model.KeyframeInterpolation
import com.example.core.model.MotionPresetLibrary
import com.example.core.model.OverlayBitmapRasterizer
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineClip
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.StudioHeaderBar
import com.example.ui.editor.StudioLibrariesSheet
import com.example.ui.editor.StudioLibraryTab
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.export.ExportScreen
import com.example.ui.home.HomeScreen
import com.example.ui.theme.FrameLineGlassTheme
import com.example.ui.theme.GlassCard
import com.example.ui.theme.GlassSurfaceConfig
import com.example.ui.theme.GlassTopBar
import com.example.ui.theme.LocalGlassSurfaceConfig
import com.example.ui.theme.MetallicPillButton
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioWarmAmber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ObsidianGlassAndStudioLibrariesTest {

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
            probeDurationMs = 4L,
          )
      },
    )

  private fun readPixels(bitmap: Bitmap): IntArray {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return pixels
  }

  private fun hasNonTransparentPixels(bitmap: Bitmap): Boolean =
    readPixels(bitmap).any { android.graphics.Color.alpha(it) > 0 }

  private fun bitmapsDiffer(a: Bitmap, b: Bitmap): Boolean =
    a.width != b.width || a.height != b.height || !readPixels(a).contentEquals(readPixels(b))

  @Test
  fun frameLineGlassThemeAdaptsToHardwareTierAndUsesTabularNumericTypography() {
    assertEquals("tnum", StudioTabularTypography.timecodeHero.fontFeatureSettings)
    assertEquals("tnum", StudioTabularTypography.specValue.fontFeatureSettings)
    assertEquals("tnum", StudioTabularTypography.rulerTick.fontFeatureSettings)
    assertEquals("tnum", StudioTabularTypography.badgeNumeric.fontFeatureSettings)

    val ultra = GlassSurfaceConfig.forTier(HardwarePerformanceTier.ULTRA_FLAGSHIP)
    val balanced = GlassSurfaceConfig.forTier(HardwarePerformanceTier.BALANCED)
    val safe = GlassSurfaceConfig.forTier(HardwarePerformanceTier.SAFE_BASIC)

    assertEquals(0.38f, ultra.panelAlpha, 0.001f)
    assertEquals(0.46f, ultra.elevatedAlpha, 0.001f)
    assertTrue(ultra.enableBlurAndGlow)
    assertTrue(ultra.enableSpecularSheen)

    assertEquals(0.44f, balanced.panelAlpha, 0.001f)
    assertEquals(0.50f, balanced.elevatedAlpha, 0.001f)
    assertFalse(balanced.enableBlurAndGlow)
    assertTrue(balanced.enableSpecularSheen)

    assertEquals(0.50f, safe.panelAlpha, 0.001f)
    assertEquals(0.55f, safe.elevatedAlpha, 0.001f)
    assertFalse(safe.enableBlurAndGlow)
    assertFalse(safe.enableSpecularSheen)

    var tierState by mutableStateOf(HardwarePerformanceTier.ULTRA_FLAGSHIP)
    var resolvedConfig: GlassSurfaceConfig? = null

    composeRule.setContent {
      FrameLineGlassTheme(hardwareTier = tierState) {
        resolvedConfig = LocalGlassSurfaceConfig.current
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          GlassTopBar(accentColor = StudioElectricCyan) {
            Text(
              text = "00:01:14:28",
              style = StudioTabularTypography.timecodeHero,
              color = StudioElectricCyan,
              modifier = Modifier.padding(8.dp).testTag("test_tabular_timecode"),
            )
          }
          GlassCard(
            accentColor = StudioWarmAmber,
            modifier = Modifier.fillMaxWidth().testTag("test_glass_card"),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Obsidian Glass Ready", color = StudioTextPrimary)
              SpecularDivider()
              MetallicPillButton(
                text = "Render 60FPS",
                icon = Icons.Default.AutoAwesome,
                selected = true,
                onClick = {},
                modifier = Modifier.testTag("test_metallic_pill"),
              )
            }
          }
        }
      }
    }
    composeRule.waitForIdle()
    assertEquals(HardwarePerformanceTier.ULTRA_FLAGSHIP, resolvedConfig?.hardwareTier)
    composeRule.onNodeWithTag("test_tabular_timecode").assertIsDisplayed()
    composeRule.onNodeWithTag("test_glass_card").assertIsDisplayed()
    composeRule.onNodeWithTag("test_metallic_pill").assertIsDisplayed()

    tierState = HardwarePerformanceTier.SAFE_BASIC
    composeRule.waitForIdle()
    assertEquals(HardwarePerformanceTier.SAFE_BASIC, resolvedConfig?.hardwareTier)
    assertFalse(resolvedConfig?.enableSpecularSheen == true)
  }

  @Test
  fun studioHeaderBarDisplaysActiveHardwareTierBadgeAndTimecodeAcrossTiers() {
    var activeTier by mutableStateOf(HardwarePerformanceTier.ULTRA_FLAGSHIP)
    composeRule.setContent {
      FrameLineGlassTheme(hardwareTier = activeTier) {
        StudioHeaderBar(
          projectName = "Reel Master",
          playheadMs = 12_450L,
          totalDurationMs = 45_000L,
          inputMode = InputDeviceMode.TOUCH,
          renderSettings = RenderSettings(),
          canUndo = true,
          canRedo = false,
          onUndo = {},
          onRedo = {},
          onSetPreviewQuality = {},
          onToggleProxies = {},
          onOpenShortcuts = {},
          hardwareTier = activeTier,
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("header_timecode_readout").assertIsDisplayed()
    composeRule.onNode(
      hasText("TURBO", substring = true) and hasAnyAncestor(hasTestTag("editor_hardware_tier_badge")),
    ).assertIsDisplayed()

    activeTier = HardwarePerformanceTier.BALANCED
    composeRule.waitForIdle()
    composeRule.onNode(
      hasText("BALANCED", substring = true) and hasAnyAncestor(hasTestTag("editor_hardware_tier_badge")),
    ).assertIsDisplayed()

    activeTier = HardwarePerformanceTier.SAFE_BASIC
    composeRule.waitForIdle()
    composeRule.onNode(
      hasText("SAFE", substring = true) and hasAnyAncestor(hasTestTag("editor_hardware_tier_badge")),
    ).assertIsDisplayed()
  }

  @Test
  fun allFourOfflineLibrariesProvideCompletePresetsAndValidParityOutputs() {
    // 1. CinemaLookLibrary (>= 10 looks mapped to valid built-in LUT presets)
    assertTrue(CinemaLookLibrary.ALL.size >= 10)
    val expectedLookNames =
      listOf(
        "Teal & Orange Cine",
        "Fuji Velvia Vivid",
        "Kodak Portra Warm",
        "Noir Alto Contraste",
        "Cyberpunk Neon",
        "Golden Hour",
        "Cold Nordic",
        "Vintage 16mm",
        "Clean Rec.709",
        "Moody Documentary",
      )
    val actualLookNames = CinemaLookLibrary.ALL.map { it.name }.toSet()
    expectedLookNames.forEach { expected ->
      assertTrue("Missing look preset $expected", expected in actualLookNames)
    }
    CinemaLookLibrary.ALL.forEach { look ->
      if (look.baseLutId != null) {
        assertNotNull("LUT ${look.baseLutId} not found", BuiltInLutPresets.findById(look.baseLutId))
      }
    }

    // 2. CaptionAndTitleLibrary (>= 8 caption/title templates)
    assertTrue(CaptionAndTitleLibrary.ALL.size >= 8)
    val expectedCaptions =
      listOf(
        "Viral Pop Amarillo/Blanco",
        "Cine Minimalista",
        "Neón Cian",
        "Caja Editorial",
        "Subtítulo Documental",
        "Impacto Hook Rojo",
        "Karaoke Dinámico",
        "Lower-Third Profesional",
      )
    val actualCaptionNames = CaptionAndTitleLibrary.ALL.map { it.name }.toSet()
    expectedCaptions.forEach { expected ->
      assertTrue("Missing caption preset $expected", expected in actualCaptionNames)
    }

    // 3. GraphicOverlayLibrary (8 offline procedural vector/bitmap overlays + TimelineGraphicOverlayBitmapOverlay parity)
    assertEquals(8, GraphicOverlayLibrary.ALL.size)
    val hudClip =
      TimelineClip(
        clipId = "ov_hud_test",
        trackId = "t_overlay",
        kind = ClipKind.VIDEO,
        label = "HUD",
        timelineStartMs = 0L,
        timelineEndMs = 4_000L,
        videoConfig =
          VideoClipConfig(
            overlayKind = OverlayContentKind.LOGO,
            stickerId = GraphicOverlayLibrary.ID_CAMERA_VIEWFINDER_HUD,
            scale = 1.0f,
          ),
      )
    val overlaySeg =
      PlannedOverlaySegment(
        clip = hudClip,
        trackId = "t_overlay",
        trackOrder = 0,
        timelineStartMs = 0L,
        timelineEndMs = 4_000L,
        asset = null,
        mediaSource = null,
        overlayKind = OverlayContentKind.LOGO,
        stickerId = GraphicOverlayLibrary.ID_CAMERA_VIEWFINDER_HUD,
      )
    val compilerOverlay =
      CompositionCompiler.TimelineGraphicOverlayBitmapOverlay(
        overlays = listOf(overlaySeg),
        frameWidth = 960,
        frameHeight = 540,
      )
    try {
      GraphicOverlayLibrary.ALL.forEach { preset ->
        val bmp0 =
          OverlayBitmapRasterizer.renderStickerBitmap(
            stickerId = preset.id,
            widthPx = preset.bitmapWidthPx.coerceAtMost(480),
            heightPx = preset.bitmapHeightPx.coerceAtMost(270),
            elapsedMs = 0L,
            durationMs = preset.defaultDurationMs,
          )
        assertTrue("Preset ${preset.id} rendered empty bitmap", hasNonTransparentPixels(bmp0))
        if (preset.isAnimated) {
          val bmp1 =
            OverlayBitmapRasterizer.renderStickerBitmap(
              stickerId = preset.id,
              widthPx = preset.bitmapWidthPx.coerceAtMost(480),
              heightPx = preset.bitmapHeightPx.coerceAtMost(270),
              elapsedMs = 700L,
              durationMs = preset.defaultDurationMs,
            )
          val p0 = readPixels(bmp0)
          val p1 = readPixels(bmp1)
          assertTrue(
            "Animated preset ${preset.id} did not change between t=0ms and t=700ms (nonZero0=${p0.count { it != 0 }}, nonZero1=${p1.count { it != 0 }})",
            !p0.contentEquals(p1),
          )
          bmp1.recycle()
        }
        bmp0.recycle()
      }

      val frame0 = compilerOverlay.getBitmap(100_000L)
      val frame1 = compilerOverlay.getBitmap(800_000L)
      assertFalse(frame0.isRecycled)
      assertFalse(frame1.isRecycled)
      assertTrue(hasNonTransparentPixels(frame0))
      assertTrue(bitmapsDiffer(frame0, frame1))
    } finally {
      compilerOverlay.release()
      ExportBitmapLifecycleGuard.resetForTesting()
    }

    // 4. MotionPresetLibrary (6 CubicBezier presets)
    assertEquals(6, MotionPresetLibrary.ALL.size)
    val expectedMotions =
      listOf(
        "Zoom In Dramático",
        "Zoom Out Revelación",
        "Pan Izquierda → Derecha",
        "Pulso de Impacto",
        "Rotación Sutil Cine",
        "Ken Burns Suave",
      )
    val actualMotionNames = MotionPresetLibrary.ALL.map { it.title }.toSet()
    expectedMotions.forEach { expected ->
      assertTrue("Missing motion preset $expected", expected in actualMotionNames)
    }
    MotionPresetLibrary.ALL.forEach { preset ->
      val keyframes = preset.generateKeyframes(clipDurationMs = 3_000L)
      assertTrue("Motion ${preset.id} needs at least 2 keyframes", keyframes.size >= 2)
      assertTrue(keyframes.all { it.interpolation == KeyframeInterpolation.CUBIC_BEZIER })
      assertEquals(0L, keyframes.first().offsetMs)
      assertEquals(3_000L, keyframes.last().offsetMs)
    }
  }

  @Test
  fun viewModelAppliesAllFourStudioLibrariesWithOneTapUndoRollback() {
    val root = Files.createTempDirectory("studio_libs_vm_").toFile()
    try {
      val vm =
        TimelineSkeletonViewModel(
          projectRootDir = root,
          projectRepository = ProjectRepository(root),
          tempCacheStorageManager = TempCacheStorageManager(root, root),
          deviceCapabilityProfiler = flagshipProfiler(),
        )

      val baselineBeforeLook = vm.uiState.value.timeline
      val firstVideo = baselineBeforeLook.clips.first { it.kind == ClipKind.VIDEO }
      vm.selectClip(firstVideo.clipId)

      // 1. CinemaLookLibrary
      vm.applyCinemaLookPreset("look_cyberpunk_neon")
      val gradedClip = vm.uiState.value.timeline.clips.first { it.clipId == firstVideo.clipId }
      assertEquals(BuiltInLutPresets.TEAL_ORANGE.id, gradedClip.videoConfig?.lutPresetId)
      assertTrue((gradedClip.videoConfig?.chromaticAberration ?: 0f) > 0.1f)
      assertTrue(vm.uiState.value.canUndo)
      vm.undo()
      assertEquals(baselineBeforeLook, vm.uiState.value.timeline)

      // 2. CaptionAndTitleLibrary
      val baselineBeforeCaption = vm.uiState.value.timeline
      vm.applyCaptionTemplate("cap_neon_cyan", applyToAll = false)
      val styledSubtitle = vm.uiState.value.timeline.clips.first { it.kind == ClipKind.SUBTITLE }
      assertEquals("#00E5FF", styledSubtitle.subtitleConfig?.textColorHex)
      vm.undo()
      assertEquals(baselineBeforeCaption, vm.uiState.value.timeline)

      // 3. GraphicOverlayLibrary
      val baselineBeforeOverlay = vm.uiState.value.timeline
      val initialOverlayCount =
        baselineBeforeOverlay.clips.count { it.videoConfig?.isOverlayContent == true }
      vm.insertGraphicOverlayPreset(GraphicOverlayLibrary.ID_CAMERA_VIEWFINDER_HUD)
      val afterOverlayTimeline = vm.uiState.value.timeline
      assertEquals(
        initialOverlayCount + 1,
        afterOverlayTimeline.clips.count { it.videoConfig?.isOverlayContent == true },
      )
      assertTrue(
        afterOverlayTimeline.clips.any {
          it.videoConfig?.stickerId == GraphicOverlayLibrary.ID_CAMERA_VIEWFINDER_HUD
        },
      )
      vm.undo()
      assertEquals(baselineBeforeOverlay, vm.uiState.value.timeline)

      // 4. MotionPresetLibrary
      val baselineBeforeMotion = vm.uiState.value.timeline
      vm.selectClip(firstVideo.clipId)
      vm.applyMotionPreset("motion_impact_pulse")
      val animatedClip = vm.uiState.value.timeline.clips.first { it.clipId == firstVideo.clipId }
      assertTrue(animatedClip.keyframes().size >= 3)
      assertTrue(animatedClip.keyframes().all { it.interpolation == KeyframeInterpolation.CUBIC_BEZIER })
      vm.undo()
      assertEquals(baselineBeforeMotion, vm.uiState.value.timeline)
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun studioLibrariesSheetNavigatesTabsAppliesPresetsAndTriggersUndo() {
    var appliedLookId: String? = null
    var appliedCaptionPair: Pair<String, Boolean>? = null
    var insertedOverlayId: String? = null
    var appliedMotionId: String? = null
    var undoClicks = 0

    composeRule.setContent {
      FrameLineGlassTheme(hardwareTier = HardwarePerformanceTier.ULTRA_FLAGSHIP) {
        var activeTab by remember { mutableStateOf(StudioLibraryTab.LOOKS) }
        StudioLibrariesSheet(
          activeTab = activeTab,
          selectedClip = null,
          canUndo = true,
          statusMessage = "Listo 100% offline",
          onSelectTab = { activeTab = it },
          onApplyLookPreset = { appliedLookId = it },
          onApplyCaptionTemplate = { id, all -> appliedCaptionPair = id to all },
          onInsertGraphicOverlay = { insertedOverlayId = it },
          onApplyMotionPreset = { appliedMotionId = it },
          onUndo = { undoClicks++ },
          onDismiss = {},
        )
      }
    }
    composeRule.waitForIdle()

    // Tab 1: Looks
    composeRule.onNodeWithTag("studio_library_status_feedback").assertIsDisplayed()
    composeRule.onNodeWithTag("cinema_look_card_look_teal_orange_cine").performClick()
    assertEquals("look_teal_orange_cine", appliedLookId)

    // Tab 2: Captions (toggle apply-all + apply preset)
    composeRule.onNodeWithTag("studio_library_tab_CAPTIONS").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("caption_apply_all_toggle").performClick()
    composeRule.onNodeWithTag("caption_template_card_cap_viral_pop").performClick()
    assertEquals("cap_viral_pop" to true, appliedCaptionPair)

    // Tab 3: Graphic Overlays
    composeRule.onNodeWithTag("studio_library_tab_OVERLAYS").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("graphic_overlay_card_${GraphicOverlayLibrary.ID_CINEMA_LETTERBOX_239}").performClick()
    assertEquals(GraphicOverlayLibrary.ID_CINEMA_LETTERBOX_239, insertedOverlayId)

    // Tab 4: Motion
    composeRule.onNodeWithTag("studio_library_tab_MOTION").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("motion_preset_card_motion_zoom_in_dramatic").performClick()
    assertEquals("motion_zoom_in_dramatic", appliedMotionId)

    // Undo button
    composeRule.onNodeWithTag("studio_library_undo_button").performClick()
    assertEquals(1, undoClicks)
  }

  @Test
  fun homeAndExportScreensPreserveTagsUnderObsidianLiquidGlassTheme() {
    val root = Files.createTempDirectory("glass_screens_").toFile()
    try {
      val vm =
        TimelineSkeletonViewModel(
          projectRootDir = root,
          projectRepository = ProjectRepository(root),
          tempCacheStorageManager = TempCacheStorageManager(root, root),
          deviceCapabilityProfiler = flagshipProfiler(),
        )
      var showExport by mutableStateOf(false)

      composeRule.setContent {
        FrameLineGlassTheme(hardwareTier = HardwarePerformanceTier.ULTRA_FLAGSHIP) {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val queue by vm.exportQueue.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(480.dp, 920.dp)) {
            if (!showExport) {
              HomeScreen(
                uiState = uiState,
                activeExportCount = 0,
                onNavigateTo = {},
                onOpenProject = {},
                onCreateProject = {},
                onSaveProject = {},
              )
            } else {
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
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed()
      composeRule.onNodeWithTag("save_project_button").assertIsDisplayed()

      showExport = true
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("export_hardware_profile_summary").assertIsDisplayed()
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("export_turbo_controls_card"))
      composeRule.onNodeWithTag("export_turbo_controls_card").assertIsDisplayed()
      composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("export_summary_grid"))
      composeRule.onNodeWithTag("export_summary_grid").assertIsDisplayed()
    } finally {
      root.deleteRecursively()
    }
  }
}
