package com.example.core.timeline

import android.os.Looper
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.media.engine.PlannedMediaSource
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.model.AudioClipConfig
import com.example.core.model.ClipKind
import com.example.core.model.EditModeOptions
import com.example.core.model.MarkerColor
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.RippleScope
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LumaSyncAndMarkerEngineTest {

  private fun createViewModel(rootDir: File): TimelineSkeletonViewModel {
    val guard =
      object : ResourceGuard {
        override val snapshot: StateFlow<ResourceSnapshot> =
          MutableStateFlow(
            ResourceSnapshot(
              ThermalTier.NORMAL,
              4096L,
              isLowMemory = false,
              batteryPercent = 95,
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
    return TimelineSkeletonViewModel(
      projectRootDir = rootDir,
      thumbnailCache = VideoThumbnailCache(),
      resourceGuard = guard,
      localEditAssistant = LocalEditAssistant(guard),
      projectRepository = ProjectRepository(rootDir),
      tempCacheStorageManager = TempCacheStorageManager(rootDir, rootDir),
      aiOrchestrator = FrameLineAiOrchestrator(),
    )
  }

  @Test
  fun speedAndSpeedCurveRippleShiftDownstreamMarkersClampFadesAndKeepRenderPlanCoherent() {
    val engine = TimelineEngine()
    val assetVideo =
      MediaAsset(
        assetId = "v_src",
        type = MediaType.VIDEO,
        displayName = "Clip.mp4",
        relativePath = "media/clip.mp4",
        fingerprint =
          MediaFingerprint(
            byteSize = 1024L,
            durationMs = 8_000L,
            partialSha256 = "v_hash",
            mimeType = "video/mp4",
            width = 1920,
            height = 1080,
            fps = 30f,
            hasAudio = true,
          ),
      )
    val assetAudio =
      MediaAsset(
        assetId = "a_src",
        type = MediaType.AUDIO,
        displayName = "Beat.m4a",
        relativePath = "media/beat.m4a",
        fingerprint =
          MediaFingerprint(
            byteSize = 512L,
            durationMs = 8_000L,
            partialSha256 = "a_hash",
            mimeType = "audio/mp4",
            hasAudio = true,
          ),
      )
    val initialState =
      TimelineState(
        editOptions = EditModeOptions(rippleEnabled = true, rippleScope = RippleScope.ALL_TRACKS),
        tracks =
          listOf(
            Track("t_sub", TrackType.SUBTITLE, 0, "Subtítulos"),
            Track("t_ov", TrackType.VIDEO, 1, "Overlay", isOverlay = true),
            Track("t_vid", TrackType.VIDEO, 2, "Video 1"),
            Track("t_aud", TrackType.AUDIO, 3, "Audio A1"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "v1",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Clip 1",
              assetId = assetVideo.assetId,
              timelineStartMs = 0L,
              timelineEndMs = 4_000L,
              sourceInMs = 0L,
              sourceOutMs = 4_000L,
              videoConfig = VideoClipConfig(fadeInMs = 1_500L, fadeOutMs = 1_500L),
            ),
            TimelineClip(
              clipId = "v2",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Clip 2",
              assetId = assetVideo.assetId,
              timelineStartMs = 4_000L,
              timelineEndMs = 6_000L,
              sourceInMs = 4_000L,
              sourceOutMs = 6_000L,
              videoConfig = VideoClipConfig(),
            ),
            TimelineClip(
              clipId = "s_down",
              trackId = "t_sub",
              kind = ClipKind.SUBTITLE,
              label = "Sub",
              timelineStartMs = 4_200L,
              timelineEndMs = 5_600L,
              subtitleConfig = SubtitleClipConfig(text = "Hola"),
            ),
            TimelineClip(
              clipId = "ov_down",
              trackId = "t_ov",
              kind = ClipKind.VIDEO,
              label = "Logo",
              timelineStartMs = 4_100L,
              timelineEndMs = 5_500L,
              videoConfig = VideoClipConfig(overlayKind = OverlayContentKind.LOGO, stickerId = "logo"),
            ),
            TimelineClip(
              clipId = "a1",
              trackId = "t_aud",
              kind = ClipKind.AUDIO,
              label = "Música",
              assetId = assetAudio.assetId,
              timelineStartMs = 0L,
              timelineEndMs = 4_000L,
              sourceInMs = 0L,
              sourceOutMs = 4_000L,
              audioConfig = AudioClipConfig(fadeInMs = 600L, fadeOutMs = 600L),
            ),
          ),
        markers =
          listOf(
            TimelineMarker(markerId = "m_inside", positionMs = 1_500L, label = "Beat 1"),
            TimelineMarker(markerId = "m_downstream", positionMs = 4_500L, label = "Beat 2"),
          ),
      )

    // Speed up v1 to 2.0x -> duration becomes 2000ms (delta = -2000ms)
    val speedResult = engine.updateClipSpeed(initialState, "v1", newSpeed = 2.0f, ripple = true, scope = RippleScope.ALL_TRACKS)
    assertTrue(speedResult is TimelineOperationResult.Success)
    val spedState = (speedResult as TimelineOperationResult.Success).newState
    val updatedV1 = spedState.clips.first { it.clipId == "v1" }
    val updatedV2 = spedState.clips.first { it.clipId == "v2" }
    val updatedSub = spedState.clips.first { it.clipId == "s_down" }
    val updatedOv = spedState.clips.first { it.clipId == "ov_down" }
    val insideMarker = spedState.markers.first { it.markerId == "m_inside" }
    val downstreamMarker = spedState.markers.first { it.markerId == "m_downstream" }

    assertEquals(2_000L, updatedV1.durationMs)
    val updatedV1Config = requireNotNull(updatedV1.videoConfig)
    assertTrue("fadeIn + fadeOut must clamp within new 2000ms duration", (updatedV1Config.fadeInMs + updatedV1Config.fadeOutMs) <= 2_000L)
    assertEquals(2_000L, updatedV2.timelineStartMs)
    assertEquals(2_200L, updatedSub.timelineStartMs)
    assertEquals(2_100L, updatedOv.timelineStartMs)
    assertEquals(1_500L, insideMarker.positionMs)
    assertEquals(2_500L, downstreamMarker.positionMs)

    // Speed curve ramp also preserves marker ripple sync & valid render plan
    val rampResult =
      engine.updateClipSpeedCurve(
        state = spedState,
        clipId = "v1",
        speedCurve = SpeedCurveEngine.presetRampFastMiddle(peakSpeed = 2.5f, edgeSpeed = 1.0f),
        ripple = true,
        scope = RippleScope.ALL_TRACKS,
      )
    assertTrue(rampResult is TimelineOperationResult.Success)
    val rampedState = (rampResult as TimelineOperationResult.Success).newState

    val plan =
      TimelineRenderPlanner.buildPlan(
        timeline = rampedState,
        assets = listOf(assetVideo, assetAudio),
        sourceResolver = { asset -> PlannedMediaSource(externalUri = "file:///${asset.relativePath}") },
      )
    assertEquals(2, plan.primaryVideoSegments.size)
    assertEquals(1, plan.subtitleOverlays.size)
    assertEquals(1, plan.overlaySegments.size)
    assertEquals(1, plan.audioTracks.size)
    assertTrue(plan.primaryVideoSegments[0].targetTimelineEndMs <= plan.primaryVideoSegments[1].targetTimelineStartMs + 50L)
  }

  @Test
  fun singleMarkerInspectionEditDeleteAndAudioAvailabilityWorkAtomicallyWithUndoRedo() {
    val tempRoot = Files.createTempDirectory("frameline_luma_engine_unit_").toFile()
    try {
      val vm = createViewModel(tempRoot)
      val initialPlayhead = vm.uiState.value.timeline.playheadMs
      val existingIds = vm.uiState.value.timeline.markers.map { it.markerId }.toSet()
      vm.addMarkerAtPlayhead("Corte")
      val markerId = vm.uiState.value.timeline.markers.first { it.markerId !in existingIds }.markerId

      vm.selectMarker(markerId, seekToMarker = true)
      assertEquals(markerId, vm.uiState.value.selectedMarkerId)
      assertNull(vm.uiState.value.selectedClipId)

      vm.nudgeSelectedMarker(250L)
      assertEquals(initialPlayhead + 250L, vm.uiState.value.selectedMarker!!.positionMs)

      vm.updateSelectedMarker(label = "Drop Principal", color = MarkerColor.CYAN)
      assertEquals("Drop Principal", vm.uiState.value.selectedMarker!!.label)
      assertEquals(MarkerColor.CYAN, vm.uiState.value.selectedMarker!!.color)

      // Deleting one marker does not disturb clips and can be undone/redone cleanly
      val clipsBefore = vm.uiState.value.timeline.clips
      vm.deleteSelectedMarker()
      assertNull(vm.uiState.value.selectedMarkerId)
      assertFalse(vm.uiState.value.timeline.markers.any { it.markerId == markerId })
      assertEquals(clipsBefore, vm.uiState.value.timeline.clips)

      vm.undo()
      assertTrue(vm.uiState.value.timeline.markers.any { it.markerId == markerId })
      vm.redo()
      assertFalse(vm.uiState.value.timeline.markers.any { it.markerId == markerId })

      // Verify audio availability detection excludes graphic overlays & silent clips
      val graphicOverlay =
        TimelineClip(
          clipId = "ov_img",
          trackId = "t_vid",
          kind = ClipKind.VIDEO,
          label = "PNG Logo",
          timelineStartMs = 0L,
          timelineEndMs = 2_000L,
          videoConfig = VideoClipConfig(overlayKind = OverlayContentKind.LOGO, stickerId = "frameline_logo"),
        )
      assertFalse(vm.isClipAudioAvailable(graphicOverlay))
      val audioClip = vm.uiState.value.timeline.clips.first { it.kind == ClipKind.AUDIO }
      assertTrue(vm.isClipAudioAvailable(audioClip))
      assertNotNull(vm.uiState.value.timeline.clips.first { it.kind == ClipKind.VIDEO })
      shadowOf(Looper.getMainLooper()).idle()
    } finally {
      tempRoot.deleteRecursively()
    }
  }
}
