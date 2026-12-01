package com.example.core

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.core.media.engine.KeyframeMedia3Effects
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.AudioClipConfig
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKind
import com.example.core.model.ColorGradeStageParams
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.editor.TimelineSkeletonViewModel
import com.example.ui.theme.FrameLineTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1280dp")
class Module1FxAndLongAudioTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun fxActivationModificationAndBypassDoNotRebuildExoPlayerEffectsPipeline() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val controller = PreviewPlayerController(context)
    val tempRoot = Files.createTempDirectory("frameline_mod1_fx_").toFile()
    try {
      val mediaDir = File(tempRoot, "media").apply { mkdirs() }
      val imgFile = File(mediaDir, "frame.png").apply { writeBytes(ByteArray(256) { 0x42 }) }
      val asset =
        MediaAsset(
          assetId = "vid_asset",
          type = MediaType.IMAGE,
          displayName = "frame.png",
          relativePath = "media/frame.png",
          fingerprint = MediaFingerprint(256L, 6_000L, "fxh", "image/png"),
        )
      val baseVideo =
        TimelineClip(
          clipId = "v1",
          trackId = "t_vid",
          assetId = "vid_asset",
          kind = ClipKind.VIDEO,
          label = "Base",
          timelineStartMs = 0L,
          timelineEndMs = 6_000L,
          sourceInMs = 0L,
          sourceOutMs = 6_000L,
          videoConfig = VideoClipConfig(),
        )
      val baseTimeline =
        TimelineState(
          tracks =
            listOf(
              Track("t_vid", TrackType.VIDEO, 0, "Video 1"),
              Track("t_adj", TrackType.ADJUSTMENT, 1, "Ajustes"),
            ),
          clips = listOf(baseVideo),
          playheadMs = 500L,
        )

      controller.loadTimelinePreview(
        timeline = baseTimeline,
        assets = listOf(asset),
        projectRootDir = tempRoot,
        renderSettings = RenderSettings(useProxiesForPreview = false),
      )
      assertEquals(1, controller.videoEffectsApplyCountForTest)
      assertNull(controller.state.value.uiError)

      // Activating an FX adjustment clip must update uniforms in-place with zero setVideoEffects rebuilds
      val fxClip =
        TimelineClip(
          clipId = "fx1",
          trackId = "t_adj",
          kind = ClipKind.ADJUSTMENT,
          label = "Cinematic FX",
          timelineStartMs = 1_500L,
          timelineEndMs = 3_500L,
          sourceInMs = 0L,
          sourceOutMs = 2_000L,
          adjustmentConfig =
            AdjustmentClipConfig(
              contrast = 1.25f,
              saturation = 1.35f,
              chromaticAberration = 0.4f,
              glitchIntensity = 0.25f,
              lutPresetId = BuiltInLutPresets.TEAL_ORANGE.id,
              lutStrength = 0.8f,
            ),
        )
      val fxTimeline = baseTimeline.copy(clips = listOf(baseVideo, fxClip))
      controller.loadTimelinePreview(
        timeline = fxTimeline,
        assets = listOf(asset),
        projectRootDir = tempRoot,
        renderSettings = RenderSettings(useProxiesForPreview = false),
      )
      assertEquals(1, controller.videoEffectsApplyCountForTest)

      // Real-time slider adjustments and crossing FX clip boundaries must never rebuild GL effects
      val tweakedFx =
        fxTimeline.copy(
          clips =
            listOf(
              baseVideo.copy(videoConfig = VideoClipConfig(brightness = 0.18f, contrast = 1.12f)),
              fxClip.copy(adjustmentConfig = fxClip.adjustmentConfig?.copy(depthBlur = 0.55f, glitchIntensity = 0.6f)),
            ),
        )
      controller.updateLiveVisualConfigs(tweakedFx)
      controller.seekTo(500L)
      controller.currentPositionMs()
      controller.seekTo(2_200L)
      controller.currentPositionMs()
      controller.seekTo(4_500L)
      controller.currentPositionMs()
      controller.setAbBypassEnabled(true)
      controller.setAbBypassEnabled(false)

      assertEquals(1, controller.videoEffectsApplyCountForTest)
      assertNull(controller.state.value.uiError)

      // Async-safe 3D LUT packing produces exact 289x17 RGBA texture data without endianness errors
      val packedLut = LutPresetTextureCache.getOrBuild(BuiltInLutPresets.TEAL_ORANGE)
      assertNotNull(packedLut)
      assertEquals(17, packedLut!!.size)
      assertEquals(289, packedLut.textureWidth)
      assertEquals(17, packedLut.textureHeight)
      assertEquals(289 * 17 * 4, packedLut.rgbaBytes.size)

      val stageUniforms =
        KeyframeMedia3Effects.buildDynamicColorStageUniforms(
          baseStage = ColorGradeStageParams(brightness = 0.2f, contrast = 1.15f),
          lutStage =
            ColorGradeStageParams(
              lutStrength = 0.75f,
              activeLut = BuiltInLutPresets.TEAL_ORANGE,
            ),
        )
      assertFalse(stageUniforms.isIdentity)
      assertNotNull(stageUniforms.lutData)
      assertEquals(0.75f, stageUniforms.lutStrength, 0.001f)
      assertTrue(imgFile.exists())
    } finally {
      controller.disposePermanently()
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun longAudioAutoAdaptsNonDestructivelyTo28sVideoAndExtendsWhenMoreVideoAdded() {
    val tempRoot = Files.createTempDirectory("frameline_mod1_long_audio_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      val video28s =
        MediaAsset(
          assetId = "vid_28s",
          type = MediaType.VIDEO,
          displayName = "clip_28s.mp4",
          relativePath = "media/clip_28s.mp4",
          fingerprint = MediaFingerprint(4_096L, 28_000L, "v28", "video/mp4"),
        )
      val video17s =
        MediaAsset(
          assetId = "vid_17s",
          type = MediaType.VIDEO,
          displayName = "clip_17s.mp4",
          relativePath = "media/clip_17s.mp4",
          fingerprint = MediaFingerprint(2_048L, 17_000L, "v17", "video/mp4"),
        )
      val song3Min =
        MediaAsset(
          assetId = "aud_3m",
          type = MediaType.AUDIO,
          displayName = "song_3min.m4a",
          relativePath = "media/song_3min.m4a",
          fingerprint = MediaFingerprint(8_192L, 180_000L, "a180", "audio/mp4"),
        )

      // Set up a clean 28s main video timeline with no pre-existing audio
      val baseState =
        TimelineState(
          tracks =
            listOf(
              Track("t_vid", TrackType.VIDEO, 0, "Video 1"),
              Track("t_aud", TrackType.AUDIO, 1, "Audio 1"),
            ),
          clips =
            listOf(
              TimelineClip(
                clipId = "v_28s",
                trackId = "t_vid",
                kind = ClipKind.VIDEO,
                label = "Main 28s",
                timelineStartMs = 0L,
                timelineEndMs = 28_000L,
                sourceInMs = 0L,
                sourceOutMs = 28_000L,
                assetId = "vid_28s",
                videoConfig = VideoClipConfig(),
              ),
            ),
          playheadMs = 0L,
        )
      injectVmState(vm, baseState, listOf(video28s, video17s, song3Min), selectedClipId = "v_28s")

      // Insert 3-minute audio -> auto-adapted non-destructively to 28_000ms
      vm.appendAssetsToTimeline(listOf("aud_3m"))
      val adaptedAudio = vm.uiState.value.timeline.clips.first { it.kind == ClipKind.AUDIO }
      assertEquals(0L, adaptedAudio.timelineStartMs)
      assertEquals(28_000L, adaptedAudio.timelineEndMs)
      assertEquals(0L, adaptedAudio.sourceInMs)
      assertEquals(28_000L, adaptedAudio.sourceOutMs)
      // Asset source duration stays 180_000ms (non-destructive!)
      assertEquals(180_000L, vm.uiState.value.assets.first { it.assetId == "aud_3m" }.fingerprint.durationMs)
      assertEquals(180_000L, vm.maxSourceDurationForClip(adaptedAudio))

      // Add another 17s video clip -> main video becomes 45_000ms
      vm.appendAssetsToTimeline(listOf("vid_17s"))
      // Now drag/extend the audio right edge manually up to 45_000ms using preserved reserve
      vm.selectClip(adaptedAudio.clipId)
      vm.beginClipEditTransaction()
      vm.trimSelectedClipEdge(
        clipId = adaptedAudio.clipId,
        isStartEdge = false,
        rawTargetMs = 45_000L,
        fromDrag = false,
      )
      val extendedAudio = vm.uiState.value.timeline.clips.first { it.clipId == adaptedAudio.clipId }
      assertEquals(45_000L, extendedAudio.timelineEndMs)
      assertEquals(45_000L, extendedAudio.sourceOutMs)

      // Undo restores adapted 28s tail cleanly; Redo restores 45s tail
      vm.undo()
      assertEquals(28_000L, vm.uiState.value.timeline.clips.first { it.clipId == adaptedAudio.clipId }.timelineEndMs)
      vm.redo()
      assertEquals(45_000L, vm.uiState.value.timeline.clips.first { it.clipId == adaptedAudio.clipId }.timelineEndMs)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun audioContextualOneTapActionsFitSplitRepeatSpeedFitWithUndoRedo() {
    val tempRoot = Files.createTempDirectory("frameline_mod1_audio_ops_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      val song3Min =
        MediaAsset(
          assetId = "aud_3m",
          type = MediaType.AUDIO,
          displayName = "song_3min.m4a",
          relativePath = "media/song_3min.m4a",
          fingerprint = MediaFingerprint(8_192L, 180_000L, "a180", "audio/mp4"),
        )
      val jingle6s =
        MediaAsset(
          assetId = "aud_6s",
          type = MediaType.AUDIO,
          displayName = "jingle_6s.m4a",
          relativePath = "media/jingle_6s.m4a",
          fingerprint = MediaFingerprint(1_024L, 6_000L, "a6", "audio/mp4"),
        )

      val timeline =
        TimelineState(
          tracks =
            listOf(
              Track("t_vid", TrackType.VIDEO, 0, "Video 1"),
              Track("t_aud", TrackType.AUDIO, 1, "Audio 1"),
            ),
          clips =
            listOf(
              TimelineClip(
                clipId = "v1",
                trackId = "t_vid",
                kind = ClipKind.VIDEO,
                label = "Video 15s",
                timelineStartMs = 0L,
                timelineEndMs = 15_000L,
                sourceInMs = 0L,
                sourceOutMs = 15_000L,
                videoConfig = VideoClipConfig(),
              ),
              TimelineClip(
                clipId = "a_overlong",
                trackId = "t_aud",
                kind = ClipKind.AUDIO,
                label = "Overlong 40s",
                timelineStartMs = 0L,
                timelineEndMs = 40_000L,
                sourceInMs = 0L,
                sourceOutMs = 40_000L,
                assetId = "aud_3m",
                audioConfig = AudioClipConfig(),
              ),
            ),
          playheadMs = 6_000L,
        )
      injectVmState(vm, timeline, listOf(song3Min, jingle6s), selectedClipId = "a_overlong")

      // 1a. Fit audio -> trims excess 40s -> 15s (non-destructive)
      vm.fitSelectedAudioToMainVideo()
      val trimmed = vm.uiState.value.timeline.clips.first { it.clipId == "a_overlong" }
      assertEquals(15_000L, trimmed.timelineEndMs)
      assertEquals(15_000L, trimmed.sourceOutMs)
      assertTrue(vm.uiState.value.canUndo)

      // 1b. If video grows to 25s, Fit audio extends audio from 15s -> 25s using reserve
      val grownClips =
        vm.uiState.value.timeline.clips.map {
          if (it.clipId == "v1") it.copy(timelineEndMs = 25_000L, sourceOutMs = 25_000L) else it
        }
      injectVmState(
        vm,
        vm.uiState.value.timeline.copy(clips = grownClips),
        listOf(song3Min, jingle6s),
        selectedClipId = "a_overlong",
      )
      vm.fitSelectedAudioToMainVideo()
      val extended = vm.uiState.value.timeline.clips.first { it.clipId == "a_overlong" }
      assertEquals(25_000L, extended.timelineEndMs)
      assertEquals(25_000L, extended.sourceOutMs)
      vm.undo()
      assertEquals(15_000L, vm.uiState.value.timeline.clips.first { it.clipId == "a_overlong" }.timelineEndMs)
      vm.redo()
      assertEquals(25_000L, vm.uiState.value.timeline.clips.first { it.clipId == "a_overlong" }.timelineEndMs)

      // 2. Split audio at playhead (playhead = 6_000ms)
      vm.seekPlayhead(6_000L)
      vm.splitSelectedAudioAtPlayhead()
      val splitAudios = vm.uiState.value.timeline.clips.filter { it.kind == ClipKind.AUDIO }.sortedBy { it.timelineStartMs }
      assertEquals(2, splitAudios.size)
      assertEquals(0L to 6_000L, splitAudios[0].timelineStartMs to splitAudios[0].timelineEndMs)
      assertEquals(6_000L to 25_000L, splitAudios[1].timelineStartMs to splitAudios[1].timelineEndMs)
      vm.undo()
      assertEquals(1, vm.uiState.value.timeline.clips.count { it.kind == ClipKind.AUDIO })

      // 3. Repeat/Loop a short 6s audio clip across 15s video
      val loopTimeline =
        TimelineState(
          tracks = timeline.tracks,
          clips =
            listOf(
              timeline.clips.first { it.clipId == "v1" },
              TimelineClip(
                clipId = "a_short",
                trackId = "t_aud",
                kind = ClipKind.AUDIO,
                label = "Short 6s",
                timelineStartMs = 0L,
                timelineEndMs = 6_000L,
                sourceInMs = 0L,
                sourceOutMs = 6_000L,
                assetId = "aud_6s",
                audioConfig = AudioClipConfig(),
              ),
            ),
        )
      injectVmState(vm, loopTimeline, listOf(song3Min, jingle6s), selectedClipId = "a_short")
      vm.repeatSelectedAudioToMainVideo()
      val looped = vm.uiState.value.timeline.clips.filter { it.kind == ClipKind.AUDIO }.sortedBy { it.timelineStartMs }
      assertEquals(3, looped.size)
      assertEquals(0L to 6_000L, looped[0].timelineStartMs to looped[0].timelineEndMs)
      assertEquals(6_000L to 12_000L, looped[1].timelineStartMs to looped[1].timelineEndMs)
      assertEquals(12_000L to 15_000L, looped[2].timelineStartMs to looped[2].timelineEndMs)
      vm.undo()
      assertEquals(1, vm.uiState.value.timeline.clips.count { it.kind == ClipKind.AUDIO })

      // 4. Speed-fit a short 6s audio clip to 15s video (0.4x speed, pitch preserved)
      vm.speedFitSelectedAudioToMainVideo()
      val speedFitted = vm.uiState.value.timeline.clips.first { it.clipId == "a_short" }
      assertEquals(15_000L, speedFitted.timelineEndMs)
      assertEquals(0.4f, speedFitted.speed, 0.01f)
      assertEquals(true, speedFitted.audioConfig?.preserveAudioPitch)
      vm.undo()
      assertEquals(6_000L, vm.uiState.value.timeline.clips.first { it.clipId == "a_short" }.timelineEndMs)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun audioContextualDockDisplaysOneTapAudioActionsWithoutBreakingExistingTags() {
    val tempRoot = Files.createTempDirectory("frameline_mod1_ui_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)
      // Make clip_a1 shorter (4.5s) than the 9.5s main video so speed-fit modifies it cleanly
      val shorterAudioState =
        vm.uiState.value.timeline.copy(
          clips =
            vm.uiState.value.timeline.clips.map { clip ->
              if (clip.clipId == "clip_a1") {
                clip.copy(timelineEndMs = 4_500L, sourceOutMs = 4_500L)
              } else {
                clip
              }
            },
        )
      injectVmState(vm, shorterAudioState, vm.uiState.value.assets, selectedClipId = "clip_a1")

      composeRule.setContent {
        FrameLineTheme {
          val uiState by vm.uiState.collectAsStateWithLifecycle()
          val previewState by vm.previewState.collectAsStateWithLifecycle()
          Box(modifier = Modifier.size(440.dp, 920.dp)) {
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
      // All existing audio/dock tags remain intact
      composeRule.onNodeWithTag("contextual_dock_mode_label").assertIsDisplayed()
      composeRule.onNodeWithTag("split_button").assertExists()
      composeRule.onNodeWithTag("open_trim_panel_button").assertExists()
      composeRule.onNodeWithTag("open_keyframes_panel_button").assertExists()
      composeRule.onNodeWithTag("open_audio_tools_chip").assertExists()
      composeRule.onNodeWithTag("delete_clip_button").assertExists()

      // New 1-tap audio contextual actions appear
      composeRule.onNodeWithTag("audio_fit_to_video_button").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithTag("audio_split_playhead_button").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithTag("audio_repeat_fit_button").performScrollTo().performClick()
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("audio_repeat_fit_menu").assertIsDisplayed()
      composeRule.onNodeWithTag("audio_repeat_loop_option").assertIsDisplayed()
      composeRule.onNodeWithTag("audio_speed_fit_option").assertIsDisplayed().performClick()
      composeRule.waitForIdle()

      // Tapping Encajar velocidad updates clip_a1 to main video end (9_500ms) cleanly with Undo available
      val updatedAudio = vm.uiState.value.timeline.clips.first { it.clipId == "clip_a1" }
      assertEquals(9_500L, updatedAudio.timelineEndMs)
      assertTrue(vm.uiState.value.canUndo)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  private fun injectVmState(
    vm: TimelineSkeletonViewModel,
    timeline: TimelineState,
    assets: List<MediaAsset>,
    selectedClipId: String?,
  ) {
    @Suppress("UNCHECKED_CAST")
    val stateFlow =
      TimelineSkeletonViewModel::class.java.getDeclaredField("_uiState").apply { isAccessible = true }
        .get(vm) as MutableStateFlow<TimelineSkeletonUiState>
    stateFlow.value =
      stateFlow.value.copy(
        timeline = timeline,
        assets = assets,
        selectedClipId = selectedClipId,
      )
  }
}
