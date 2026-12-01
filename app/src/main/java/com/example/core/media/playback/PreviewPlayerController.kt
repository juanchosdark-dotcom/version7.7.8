package com.example.core.media.playback

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.annotation.OptIn
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.media.audio.AudioFadeCurve
import com.example.core.media.audio.AudioTrackMixer
import com.example.core.media.audio.DynamicPreviewEnvelopeAudioProcessor
import com.example.core.media.audio.PreviewAudioSegmentContext
import com.example.core.media.engine.AdaptiveSharpenZoomBlurGlEffect
import com.example.core.media.engine.AdaptiveSharpenZoomBlurParams
import com.example.core.media.engine.ChromaticGlitchGlEffect
import com.example.core.media.engine.ChromaticGlitchParams
import com.example.core.media.engine.CinematicFinishGlEffect
import com.example.core.media.engine.CinematicFinishParams
import com.example.core.media.engine.ClipTransitionGlEffect
import com.example.core.media.engine.ClipTransitionVisualState
import com.example.core.media.engine.DynamicLiveColorFrameState
import com.example.core.media.engine.DynamicLiveColorGradingGlEffect
import com.example.core.media.engine.KeyframeMedia3Effects
import com.example.core.media.engine.LutPresetTextureCache
import com.example.core.media.engine.SelectiveDepthBlurEffect
import com.example.core.media.engine.SelectiveDepthBlurParams
import com.example.core.media.engine.TimelineRenderPlanner
import com.example.core.media.engine.TurboShaderPrecisionConfig
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.model.MediaUiError
import com.example.core.media.model.MediaUiErrorKind
import com.example.core.media.model.PlaybackDiagnosticNotice
import com.example.core.media.model.RenderSettings
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKind
import com.example.core.model.ColorGradeBounds
import com.example.core.model.ColorGradingEngine
import com.example.core.model.DepthBlurMaskMode
import com.example.core.model.DuckingWindow
import com.example.core.model.EvaluatedClipProperties
import com.example.core.model.LutPreset
import com.example.core.model.MediaAsset
import com.example.core.model.MediaType
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SpeedCurvePoint
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.TrackType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

data class PreviewPlayerState(
  val isPlaying: Boolean = false,
  val isScrubbing: Boolean = false,
  val isLoopEnabled: Boolean = false,
  val hasPlayableMedia: Boolean = false,
  val activeProxyCount: Int = 0,
  val videoRotationDegrees: Int = 0,
  val videoWidth: Int = 0,
  val videoHeight: Int = 0,
  val statusNote: String? = null,
  val diagnosticNotice: PlaybackDiagnosticNotice? = null,
  val uiError: MediaUiError? = null,
  val effectsDisabledFallback: Boolean = false,
) {
  val isPortraitVideo: Boolean
    get() = videoHeight > videoWidth && videoWidth > 0
}

internal data class TimelinePlaybackSegment(
  val clipId: String,
  val windowIndex: Int,
  val timelineStartMs: Long,
  val timelineEndMs: Long,
  val sourceInMs: Long,
  val speed: Float,
  val isHdrOrHighResProtected: Boolean,
  val clip: TimelineClip,
  val audioContext: PreviewAudioSegmentContext,
  val cumulativeStreamStartUs: Long = 0L,
  val preserveAudioPitch: Boolean = true,
  val speedCurve: List<SpeedCurvePoint> = emptyList(),
  val sourceSpanMs: Long = 0L,
)

internal data class AudioPlaybackSegment(
  val clipId: String,
  val trackId: String,
  val windowIndex: Int,
  val timelineStartMs: Long,
  val timelineEndMs: Long,
  val sourceInMs: Long,
  val speed: Float,
  val clip: TimelineClip,
  val audioContext: PreviewAudioSegmentContext,
  val preserveAudioPitch: Boolean = true,
  val speedCurve: List<SpeedCurvePoint> = emptyList(),
  val sourceSpanMs: Long = 0L,
)

private data class TimelineGapWindow(
  val windowIndex: Int,
  val timelineStartMs: Long,
  val timelineEndMs: Long,
)

/**
 * Stability-hardened Media3 [ExoPlayer] controller for multitrack timeline preview.
 *
 * - Plays primary Video V1 + synchronized auxiliary Audio A1 using gap-aligned [MediaSource]
 *   timelines (`SilenceMediaSource` for leading & inter-clip gaps) so A/V tracks stay locked.
 * - Shares [AudioTrackMixer.computeClipEnvelopeGainAt] via [DynamicPreviewEnvelopeAudioProcessor]
 *   across preview and export (track volume, Mute/Solo, keyframed volume, pan, smooth S-curve
 *   fades, and ducking).
 * - Binds to [Lifecycle] via [LifecycleEventObserver] to pause on `ON_PAUSE` and release on `ON_DESTROY`.
 */
@OptIn(UnstableApi::class)
class PreviewPlayerController(
  private val context: Context,
) {

  private class AuxAudioTrackPlayer(
    val trackId: String,
    val processor: DynamicPreviewEnvelopeAudioProcessor = DynamicPreviewEnvelopeAudioProcessor(),
    var player: ExoPlayer? = null,
    var segments: List<AudioPlaybackSegment> = emptyList(),
    var gaps: List<TimelineGapWindow> = emptyList(),
    var totalTimelineMs: Long = 0L,
    var lastResyncWallClockMs: Long = 0L,
  )

  private var exoPlayer: ExoPlayer? = null
  private val auxTrackPlayers: MutableMap<String, AuxAudioTrackPlayer> = linkedMapOf()
  private var currentSegments: List<TimelinePlaybackSegment> = emptyList()
  private var currentVideoGaps: List<TimelineGapWindow> = emptyList()
  private var currentAudioSegments: List<AudioPlaybackSegment> = emptyList()
  private var currentAudioGaps: List<TimelineGapWindow> = emptyList()
  private var auxTotalTimelineMs: Long = 0L

  @Volatile
  private var activeSegmentSnapshot: TimelinePlaybackSegment? = null
  private val previewAudioProcessor = DynamicPreviewEnvelopeAudioProcessor()
  private var lastProfileTier: DeviceMemoryTier = DeviceMemoryTier.BALANCED
  private var boundLifecycle: Lifecycle? = null
  private var lifecycleObserver: LifecycleEventObserver? = null
  private var lastCompiledParams: LastCompileRequest? = null
  private var resumePositionMs: Long = 0L
  private var loopEnabledPreference: Boolean = false
  private var effectsDisabledFallback: Boolean = false
  private var abBypassEnabled: Boolean = false
  private var lastMediaSignature: String = ""
  private var lastStructuralMediaSignature: String = ""
  private val attemptedRecoveryKeys: MutableSet<String> = mutableSetOf()
  private var autoRecoveryAttemptsForRequest: Int = 0
  private var lastLiveEffectStateKey: String? = null
  private var lastLiveEffectConfigSignature: String? = null
  private var currentVideoClipsSnapshot: List<TimelineClip> = emptyList()
  private var pausedMergedAdjustmentOverride: AdjustmentClipConfig? = null
  private var lastScrubDispatchMs: Long = Long.MIN_VALUE
  private var lastScrubWallClockMs: Long = 0L
  private var attachedEffectsDisabledFallback: Boolean? = null
  private var attachedHighpPrecision: Boolean? = null
  private var attachedCropSignature: String? = null
  private val scrubGeneration = AtomicLong(0L)
  private var lastPreviewTickNs: Long = 0L
  internal var videoEffectsApplyCountForTest: Int = 0

  private val controllerJob = SupervisorJob()
  private val bgScope = CoroutineScope(controllerJob + Dispatchers.Default)
  private val mainScope = CoroutineScope(controllerJob + Dispatchers.Main.immediate)
  private var pausedRefreshJob: Job? = null

  private data class LiveTimelineFxSnapshot(
    val timeline: TimelineState = TimelineState(),
    val videoClips: List<TimelineClip> = emptyList(),
    val videoSegments: List<TimelinePlaybackSegment> = emptyList(),
    val activeAdjustmentClips: List<TimelineClip> = emptyList(),
    val customLutPresets: List<LutPreset> = emptyList(),
    val abBypassEnabled: Boolean = false,
    val effectsDisabledFallback: Boolean = false,
    val pausedMergedAdjustmentOverride: AdjustmentClipConfig? = null,
    val lutWarmupEpoch: Int = 0,
  )

  @Volatile
  private var liveFxSnapshot: LiveTimelineFxSnapshot = LiveTimelineFxSnapshot()

  private data class LastCompileRequest(
    val timeline: TimelineState,
    val assets: List<MediaAsset>,
    val projectRootDir: File,
    val renderSettings: RenderSettings,
    val deviceProfile: DeviceProfile,
    val customLutPresets: List<LutPreset> = emptyList(),
  )

  private val _state = MutableStateFlow(PreviewPlayerState())
  val state: StateFlow<PreviewPlayerState> = _state.asStateFlow()

  @Suppress("DEPRECATION")
  fun getOrCreatePlayer(profile: DeviceProfile = DeviceProfile()): ExoPlayer {
    val existing = exoPlayer
    if (existing != null) return existing

    val loadControl = buildLoadControlForProfile(profile)
    val renderersFactory =
      object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
          context: Context,
          enableFloatOutput: Boolean,
          enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink =
          DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(previewAudioProcessor))
            .build()
      }.setEnableDecoderFallback(true)

    val audioAttributes =
      AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    return ExoPlayer.Builder(context, renderersFactory)
      .setLoadControl(loadControl)
      .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
      .setHandleAudioBecomingNoisy(true)
      .build()
      .also { player ->
        lastProfileTier = profile.tier
        player.setSeekParameters(SeekParameters.DEFAULT)
        player.repeatMode =
          if (loopEnabledPreference) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        player.addListener(
          object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
              if (currentSegments.isNotEmpty()) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
                if (!isPlaying) {
                  pauseAllAuxPlayers()
                }
              }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
              if (currentSegments.isEmpty()) return
              when (playbackState) {
                Player.STATE_BUFFERING -> {
                  pauseAllAuxPlayers()
                }
                Player.STATE_READY -> {
                  if (player.playWhenReady) {
                    val posMs = currentPositionMs()
                    auxTrackPlayers.values.forEach { holder ->
                      val aux = holder.player
                      if (aux != null && holder.segments.isNotEmpty() && posMs < holder.totalTimelineMs) {
                        seekHolderTo(holder, posMs, useClosestSync = false)
                        if (!aux.isPlaying) {
                          runCatching { aux.play() }
                        }
                      }
                    }
                  }
                }
                Player.STATE_ENDED -> {
                  if (player.repeatMode != Player.REPEAT_MODE_ALL) {
                    pauseAllAuxPlayers()
                  }
                }
                else -> Unit
              }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
              val windowIdx = player.currentMediaItemIndex
              val seg = currentSegments.firstOrNull { it.windowIndex == windowIdx }
              if (seg != null) {
                activeSegmentSnapshot = seg
                val sourcePos = player.currentPosition.coerceAtLeast(0L)
                val activeSpeed = resolveVideoPlaybackSpeed(seg, sourcePos)
                val offsetInClip = sourceOffsetToTimelineOffset(sourcePos, seg)
                previewAudioProcessor.updateContext(seg.audioContext.copy(anchorClipOffsetMs = offsetInClip))
                runCatching {
                  player.setPlaybackParameters(buildPlaybackParameters(activeSpeed, seg.preserveAudioPitch))
                }
                if (!_state.value.isScrubbing) {
                  syncLiveEffectsIfBoundaryChanged(
                    positionMs = seg.timelineStartMs + offsetInClip,
                    forcePausedRefresh = !player.isPlaying,
                  )
                }
              } else {
                activeSegmentSnapshot = null
                previewAudioProcessor.updateContext(null)
                runCatching { player.setPlaybackParameters(PlaybackParameters.DEFAULT) }
              }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
              if (videoSize.width > 0 && videoSize.height > 0) {
                val unappliedRot =
                  if (videoSize.unappliedRotationDegrees != 0) {
                    ((videoSize.unappliedRotationDegrees % 360) + 360) % 360
                  } else {
                    _state.value.videoRotationDegrees
                  }
                _state.value =
                  _state.value.copy(
                    videoWidth = videoSize.width,
                    videoHeight = videoSize.height,
                    videoRotationDegrees = unappliedRot,
                    uiError = null,
                  )
              }
            }

            override fun onPlayerError(error: PlaybackException) {
              handlePlaybackException(error)
            }
          },
        )
        exoPlayer = player
      }
  }

  @Suppress("DEPRECATION")
  private fun getOrCreateAuxAudioPlayerForTrack(
    holder: AuxAudioTrackPlayer,
    profile: DeviceProfile = DeviceProfile(),
  ): ExoPlayer {
    val existing = holder.player
    if (existing != null) return existing

    val loadControl = buildLoadControlForProfile(profile)
    val renderersFactory =
      object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
          context: Context,
          enableFloatOutput: Boolean,
          enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink =
          DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(holder.processor))
            .build()
      }.setEnableDecoderFallback(true)

    val audioAttributes =
      AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    return ExoPlayer.Builder(context, renderersFactory)
      .setLoadControl(loadControl)
      .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
      .build()
      .also { player ->
        player.setSeekParameters(SeekParameters.DEFAULT)
        player.repeatMode =
          if (loopEnabledPreference) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        player.addListener(
          object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
              if (currentSegments.isEmpty() && currentAudioSegments.isNotEmpty()) {
                _state.value = _state.value.copy(isPlaying = hasAnyAuxPlaying())
              }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
              val windowIdx = player.currentMediaItemIndex
              val seg = holder.segments.firstOrNull { it.windowIndex == windowIdx }
              if (seg != null) {
                val sourcePos = player.currentPosition.coerceAtLeast(0L)
                val activeSpeed = resolveAudioPlaybackSpeed(seg, sourcePos)
                val offsetInClip = audioSourceOffsetToTimelineOffset(sourcePos, seg)
                holder.processor.updateContext(seg.audioContext.copy(anchorClipOffsetMs = offsetInClip))
                runCatching {
                  player.setPlaybackParameters(buildPlaybackParameters(activeSpeed, seg.preserveAudioPitch))
                }
              } else {
                holder.processor.updateContext(null)
                runCatching { player.setPlaybackParameters(PlaybackParameters.DEFAULT) }
              }
            }

            override fun onPlayerError(error: PlaybackException) {
              handlePlaybackException(error)
            }
          },
        )
        holder.player = player
      }
  }

  private fun hasAnyActiveAuxPlayer(): Boolean =
    auxTrackPlayers.values.any { it.player != null && it.segments.isNotEmpty() }

  private fun hasAnyAuxPlaying(): Boolean =
    auxTrackPlayers.values.any { it.player?.isPlaying == true }

  private fun primaryAuxPlayer(): ExoPlayer? =
    auxTrackPlayers.values.firstOrNull { it.player != null && it.segments.isNotEmpty() }?.player

  private fun pauseAllAuxPlayers() {
    auxTrackPlayers.values.forEach { holder ->
      runCatching { holder.player?.pause() }
    }
  }

  /**
   * Attaches a [LifecycleEventObserver] that pauses audio/video immediately on `ON_PAUSE`
   * and frees the hardware decoder on `ON_DESTROY`.
   */
  fun createLifecycleObserver(): LifecycleEventObserver =
    LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_PAUSE,
        Lifecycle.Event.ON_STOP, -> pausePlayback()
        Lifecycle.Event.ON_DESTROY -> release()
        else -> Unit
      }
    }

  fun attachToLifecycle(lifecycle: Lifecycle) {
    if (boundLifecycle === lifecycle && lifecycleObserver != null) return
    detachLifecycle()
    val observer = createLifecycleObserver()
    lifecycle.addObserver(observer)
    boundLifecycle = lifecycle
    lifecycleObserver = observer
  }

  fun detachLifecycle() {
    val observer = lifecycleObserver
    if (observer != null) {
      runCatching { boundLifecycle?.removeObserver(observer) }
    }
    lifecycleObserver = null
    boundLifecycle = null
  }

  /**
   * Restores the compiled Media3 preview after a configuration change / rotation
   * if [exoPlayer] was released during `ON_DESTROY` while the ViewModel survived.
   */
  fun restoreIfNeeded(currentPlayheadMs: Long? = null) {
    if (exoPlayer != null || hasAnyActiveAuxPlayer()) return
    val saved = lastCompiledParams ?: return
    val restoredTimeline =
      currentPlayheadMs?.let { pos ->
        saved.timeline.copy(playheadMs = pos.coerceAtLeast(0L))
      } ?: saved.timeline.copy(playheadMs = resumePositionMs.coerceAtLeast(0L))

    loadTimelinePreview(
      timeline = restoredTimeline,
      assets = saved.assets,
      projectRootDir = saved.projectRootDir,
      renderSettings = saved.renderSettings,
      deviceProfile = saved.deviceProfile,
      customLutPresets = saved.customLutPresets,
    )
  }

  fun isAbBypassEnabled(): Boolean = abBypassEnabled

  fun setAbBypassEnabled(enabled: Boolean) {
    if (abBypassEnabled == enabled) return
    abBypassEnabled = enabled
    val saved = lastCompiledParams
    refreshLiveFxSnapshot(
      timeline = saved?.timeline ?: liveFxSnapshot.timeline,
      videoClips = currentVideoClipsSnapshot,
      videoSegments = currentSegments,
      customLutPresets = saved?.customLutPresets ?: liveFxSnapshot.customLutPresets,
    )
    val player = exoPlayer ?: return
    if (!player.isPlaying && !_state.value.isScrubbing && player.playbackState != Player.STATE_IDLE) {
      schedulePausedFrameRefresh(currentPositionMs().coerceAtLeast(0L))
    }
  }

  fun loadTimelinePreview(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    projectRootDir: File,
    renderSettings: RenderSettings,
    deviceProfile: DeviceProfile = DeviceProfile(),
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
    resetEffectsFallback: Boolean = false,
  ) {
    val mediaSignature = buildMediaRequestSignature(timeline, assets, renderSettings)
    val structuralSignature = buildStructuralMediaSignature(timeline, assets, renderSettings)
    pausedMergedAdjustmentOverride = null
    if (resetEffectsFallback || mediaSignature != lastMediaSignature) {
      effectsDisabledFallback = false
      attemptedRecoveryKeys.clear()
      autoRecoveryAttemptsForRequest = 0
      lastLiveEffectStateKey = null
      lastLiveEffectConfigSignature = null
    }
    lastMediaSignature = mediaSignature

    lastCompiledParams =
      LastCompileRequest(
        timeline = timeline,
        assets = assets,
        projectRootDir = projectRootDir,
        renderSettings = renderSettings,
        deviceProfile = deviceProfile,
        customLutPresets = customLutPresets,
      )
    resumePositionMs = timeline.playheadMs.coerceAtLeast(0L)

    if ((exoPlayer != null || auxTrackPlayers.isNotEmpty()) && lastProfileTier != deviceProfile.tier) {
      // Recreate ExoPlayer with updated memory buffer budget when DeviceProfile tier shifts.
      releasePlayerOnly()
    }

    val assetById = assets.associateBy { it.assetId }
    val trackAudibility = AudioTrackMixer.resolveTrackAudibility(timeline.tracks)
    val trackById = timeline.tracks.associateBy { it.trackId }
    val duckingWindows = AudioTrackMixer.computeDuckingWindows(timeline)
    val mediaSourceFactory = DefaultMediaSourceFactory(context)

    val videoTrack =
      timeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && !it.isOverlay && it.isVisible }
        ?: timeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && it.isVisible }
    val videoClips =
      videoTrack?.let { track ->
        timeline.clipsForTrack(track.trackId).filter { it.isEnabled && it.kind == ClipKind.VIDEO }
      }.orEmpty()

    val videoMediaSources = mutableListOf<MediaSource>()
    val videoSegments = mutableListOf<TimelinePlaybackSegment>()
    val videoGaps = mutableListOf<TimelineGapWindow>()
    var proxyCount = 0
    var hdrOrHighResCount = 0
    var missingFiles = 0
    var firstSourceError: MediaUiError? = null
    var primaryRotation = 0
    var primaryWidth = 0
    var primaryHeight = 0
    var cumulativeStreamUs = 0L
    var videoCursorMs = 0L

    for (rawClip in videoClips.sortedWith(compareBy<TimelineClip>({ it.timelineStartMs }, { -it.timelineEndMs }, { it.clipId }))) {
      val assetId = rawClip.assetId
      if (assetId == null) {
        // Untouched unlinked demo/template placeholder — skip quietly without flagging missing local files.
        continue
      }
      val asset = assetById[assetId]
      if (asset == null) {
        Log.w(TAG, "Video clip ${rawClip.clipId} references unknown assetId=$assetId")
        missingFiles++
        continue
      }

      val resolved = resolveSafePreviewUri(asset, projectRootDir, renderSettings, deviceProfile)
      if (resolved == null) {
        Log.w(TAG, "No local file or valid external URI for clip=${rawClip.clipId}, asset=${asset.assetId}, rel=${asset.relativePath}")
        missingFiles++
        continue
      }

      if (rawClip.timelineStartMs < videoCursorMs &&
        rawClip.timelineEndMs <= videoCursorMs + TimelineRenderPlanner.MIN_RENDER_SEGMENT_MS
      ) {
        continue
      }

      val leftTrimMs = (videoCursorMs - rawClip.timelineStartMs).coerceAtLeast(0L)
      val clipStartMs = if (leftTrimMs > 0L) videoCursorMs else rawClip.timelineStartMs
      val isImage =
        asset.type == MediaType.IMAGE ||
          asset.fingerprint.mimeType.startsWith("image/", ignoreCase = true)
      val clipDurationMs = (rawClip.timelineEndMs - clipStartMs).coerceAtLeast(TimelineRenderPlanner.MIN_RENDER_SEGMENT_MS)
      val effectiveClip =
        if (leftTrimMs > 0L) {
          val oldSpan = rawClip.sourceSpanMs
          val trimmedSpeedCurve =
            if (!isImage && rawClip.hasVariableSpeed && oldSpan > 0L) {
              val srcStartOff =
                SpeedCurveEngine.timelineOffsetMsToSourceMs(
                  timelineOffsetMs = leftTrimMs,
                  sourceSpanMs = oldSpan,
                  baseSpeed = rawClip.speed,
                  speedCurve = rawClip.speedCurve,
                )
              SpeedCurveEngine.sliceCurveForSourceRange(
                speedCurve = rawClip.speedCurve,
                baseSpeed = rawClip.speed,
                oldSourceSpanMs = oldSpan,
                subSourceStartMs = srcStartOff,
                subSourceEndMs = oldSpan,
              )
            } else {
              rawClip.speedCurve
            }
          val trimmedSourceIn =
            if (isImage) {
              0L
            } else if (rawClip.hasVariableSpeed && oldSpan > 0L) {
              rawClip.sourceInMs +
                SpeedCurveEngine.timelineOffsetMsToSourceMs(
                  timelineOffsetMs = leftTrimMs,
                  sourceSpanMs = oldSpan,
                  baseSpeed = rawClip.speed,
                  speedCurve = rawClip.speedCurve,
                )
            } else {
              rawClip.sourceInMs + (leftTrimMs * rawClip.speed).roundToLong()
            }
          rawClip.copy(
            timelineStartMs = clipStartMs,
            sourceInMs = trimmedSourceIn.coerceIn(0L, rawClip.sourceOutMs.coerceAtLeast(1L)),
            sourceOutMs =
              if (isImage) clipDurationMs else rawClip.sourceOutMs.coerceAtLeast(trimmedSourceIn + 100L),
            speedCurve = trimmedSpeedCurve,
            videoConfig =
              rawClip.videoConfig?.copy(
                fadeInMs = (rawClip.videoConfig.fadeInMs - leftTrimMs).coerceIn(0L, clipDurationMs),
                transitionIn = null,
              ),
          )
        } else {
          rawClip
        }

      val assetDurationMs = asset.fingerprint.durationMs
      val rawStartMs = effectiveClip.sourceInMs.coerceAtLeast(0L)
      val rawEndMs = effectiveClip.sourceOutMs.coerceAtLeast(rawStartMs + 100L)
      val endMs =
        if (!isImage && assetDurationMs > 0L) {
          rawEndMs.coerceAtMost(assetDurationMs).coerceAtLeast(100L)
        } else {
          rawEndMs
        }
      val startMs =
        if (!isImage && assetDurationMs > 0L) {
          rawStartMs.coerceAtMost((endMs - 100L).coerceAtLeast(0L))
        } else {
          rawStartMs
        }
      val resolvedMime = resolveMediaMimeType(asset, resolved.uri, isImage = isImage)
      val item =
        MediaItem.Builder()
          .setMediaId(effectiveClip.clipId)
          .setUri(resolved.uri)
          .apply {
            if (resolvedMime != null) {
              setMimeType(resolvedMime)
            }
            if (isImage) {
              setImageDurationMs(clipDurationMs.coerceAtLeast(100L))
            } else {
              setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                  .setStartPositionMs(startMs)
                  .setEndPositionMs(endMs)
                  .build(),
              )
            }
          }
          .build()

      val builtSource =
        try {
          mediaSourceFactory.createMediaSource(item)
        } catch (t: Throwable) {
          Log.e(
            TAG,
            "Failed to create video/image MediaSource for clip=${effectiveClip.clipId}, asset=${asset.assetId}, type=${asset.type}, mime=$resolvedMime, uri=${resolved.uri}",
            t,
          )
          when (t) {
            is FileNotFoundException, is SecurityException -> missingFiles++
            else -> if (firstSourceError == null) firstSourceError = mapThrowableToUiError(t)
          }
          continue
        }

      if (resolved.isProxy) proxyCount++
      if (resolved.isHdrOrHighResProtected) hdrOrHighResCount++
      if (videoSegments.isEmpty()) {
        primaryRotation = asset.fingerprint.rotationDegrees
        val (orientedW, orientedH) = asset.fingerprint.orientedResolution()
        primaryWidth = orientedW ?: 0
        primaryHeight = orientedH ?: 0
      }

      val gapMs = (effectiveClip.timelineStartMs - videoCursorMs).coerceAtLeast(0L)
      if (gapMs > 0L) {
        val gapIdx = videoMediaSources.size
        videoMediaSources += SilenceMediaSource(gapMs * 1_000L)
        videoGaps += TimelineGapWindow(gapIdx, videoCursorMs, effectiveClip.timelineStartMs)
        cumulativeStreamUs += gapMs * 1_000L
      }

      val isTrackAudible = !isImage && (trackAudibility[effectiveClip.trackId] == true)
      val trackVolume = trackById[effectiveClip.trackId]?.volume?.coerceIn(0f, 2f) ?: 1f
      val clipDuckingWindows: List<DuckingWindow> =
        if (!isImage && timeline.duckingConfig.targetTrackId == effectiveClip.trackId) {
          AudioTrackMixer.duckingWindowsForClip(effectiveClip, duckingWindows)
        } else {
          emptyList()
        }
      val vCfg = effectiveClip.videoConfig
      val hasCutTransitionAudio = vCfg?.transitionIn != null || vCfg?.transitionOut != null
      val fadeInMs = max(vCfg?.fadeInMs ?: 0L, vCfg?.transitionIn?.durationMs ?: 0L).coerceIn(0L, effectiveClip.durationMs)
      val fadeOutMs = max(vCfg?.fadeOutMs ?: 0L, vCfg?.transitionOut?.durationMs ?: 0L).coerceIn(0L, effectiveClip.durationMs)
      val videoSourceSpan = if (isImage) clipDurationMs else (endMs - startMs).coerceAtLeast(0L)
      val audioCtx =
        PreviewAudioSegmentContext(
          isTrackAudible = isTrackAudible,
          clipStartOnTimelineMs = effectiveClip.timelineStartMs,
          clipDurationMs = effectiveClip.durationMs,
          clipSpeed = effectiveClip.speed,
          baseVolume = if (isImage) 0f else (vCfg?.volume ?: 1f).coerceIn(0f, 2f),
          trackVolume = trackVolume,
          fadeInMs = fadeInMs,
          fadeOutMs = fadeOutMs,
          volumeKeyframes = effectiveClip.keyframes(),
          duckingWindows = clipDuckingWindows,
          anchorClipOffsetMs = 0L,
          pan = 0.0f,
          fadeCurve = if (hasCutTransitionAudio) AudioFadeCurve.EQUAL_POWER else AudioFadeCurve.SMOOTH_S_CURVE,
          sourceSpanMs = videoSourceSpan,
          speedCurve = effectiveClip.speedCurve,
        )

      val windowIdx = videoMediaSources.size
      videoMediaSources += builtSource
      videoSegments +=
        TimelinePlaybackSegment(
          clipId = effectiveClip.clipId,
          windowIndex = windowIdx,
          timelineStartMs = effectiveClip.timelineStartMs,
          timelineEndMs = effectiveClip.timelineEndMs,
          sourceInMs = startMs,
          speed = if (isImage) 1f else effectiveClip.speed,
          isHdrOrHighResProtected = resolved.isHdrOrHighResProtected,
          clip = effectiveClip,
          audioContext = audioCtx,
          cumulativeStreamStartUs = cumulativeStreamUs,
          preserveAudioPitch = effectiveClip.videoConfig?.preserveAudioPitch ?: true,
          speedCurve = if (isImage) emptyList() else effectiveClip.speedCurve,
          sourceSpanMs = videoSourceSpan,
        )
      cumulativeStreamUs += (effectiveClip.durationMs.coerceAtLeast(100L)) * 1_000L
      videoCursorMs = maxOf(videoCursorMs, effectiveClip.timelineEndMs)
    }

    // Build synchronized multi-track Audio sequences (A1, A2, ...) with SilenceMediaSource gaps
    val audioTracksWithClips =
      timeline.tracksSorted().filter { track ->
        track.type == TrackType.AUDIO &&
          timeline.clipsForTrack(track.trackId).any { it.isEnabled && it.kind == ClipKind.AUDIO }
      }

    data class BuiltAuxTrackPlan(
      val trackId: String,
      val mediaSources: List<MediaSource>,
      val segments: List<AudioPlaybackSegment>,
      val gaps: List<TimelineGapWindow>,
      val totalTimelineMs: Long,
    )

    val builtAuxPlans = mutableListOf<BuiltAuxTrackPlan>()
    val allAuxSegments = mutableListOf<AudioPlaybackSegment>()
    val allAuxGaps = mutableListOf<TimelineGapWindow>()
    var maxAuxCursorMs = 0L

    for (audioTrack in audioTracksWithClips) {
      val audioClips =
        timeline.clipsForTrack(audioTrack.trackId)
          .filter { it.isEnabled && it.kind == ClipKind.AUDIO }
          .sortedWith(compareBy<TimelineClip>({ it.timelineStartMs }, { -it.timelineEndMs }, { it.clipId }))

      val trackSources = mutableListOf<MediaSource>()
      val trackSegments = mutableListOf<AudioPlaybackSegment>()
      val trackGaps = mutableListOf<TimelineGapWindow>()
      var trackCursorMs = 0L

      for (rawClip in audioClips) {
        val assetId = rawClip.assetId ?: continue
        val asset = assetById[assetId]
        if (asset == null) {
          Log.w(TAG, "Audio clip ${rawClip.clipId} references unknown assetId=$assetId")
          missingFiles++
          continue
        }
        val resolved = resolveSafePreviewUri(asset, projectRootDir, renderSettings, deviceProfile)
        if (resolved == null) {
          Log.w(TAG, "No local file or valid external URI for audio clip=${rawClip.clipId}, asset=${asset.assetId}, rel=${asset.relativePath}")
          missingFiles++
          continue
        }

        if (rawClip.timelineStartMs < trackCursorMs &&
          rawClip.timelineEndMs <= trackCursorMs + TimelineRenderPlanner.MIN_RENDER_SEGMENT_MS
        ) {
          continue
        }

        val leftTrimMs = (trackCursorMs - rawClip.timelineStartMs).coerceAtLeast(0L)
        val clipStartMs = if (leftTrimMs > 0L) trackCursorMs else rawClip.timelineStartMs
        val clipDurationMs = (rawClip.timelineEndMs - clipStartMs).coerceAtLeast(TimelineRenderPlanner.MIN_RENDER_SEGMENT_MS)
        val effectiveClip =
          if (leftTrimMs > 0L) {
            val oldSpan = rawClip.sourceSpanMs
            val trimmedCurve =
              if (rawClip.hasVariableSpeed && oldSpan > 0L) {
                val srcOff =
                  SpeedCurveEngine.timelineOffsetMsToSourceMs(
                    timelineOffsetMs = leftTrimMs,
                    sourceSpanMs = oldSpan,
                    baseSpeed = rawClip.speed,
                    speedCurve = rawClip.speedCurve,
                  )
                SpeedCurveEngine.sliceCurveForSourceRange(
                  speedCurve = rawClip.speedCurve,
                  baseSpeed = rawClip.speed,
                  oldSourceSpanMs = oldSpan,
                  subSourceStartMs = srcOff,
                  subSourceEndMs = oldSpan,
                )
              } else {
                rawClip.speedCurve
              }
            val trimmedSourceIn =
              if (rawClip.hasVariableSpeed && oldSpan > 0L) {
                rawClip.sourceInMs +
                  SpeedCurveEngine.timelineOffsetMsToSourceMs(
                    timelineOffsetMs = leftTrimMs,
                    sourceSpanMs = oldSpan,
                    baseSpeed = rawClip.speed,
                    speedCurve = rawClip.speedCurve,
                  )
              } else {
                rawClip.sourceInMs + (leftTrimMs * rawClip.speed).roundToLong()
              }
            rawClip.copy(
              timelineStartMs = clipStartMs,
              sourceInMs = trimmedSourceIn.coerceIn(0L, rawClip.sourceOutMs.coerceAtLeast(1L)),
              sourceOutMs = rawClip.sourceOutMs.coerceAtLeast(trimmedSourceIn + 100L),
              speedCurve = trimmedCurve,
              audioConfig =
                rawClip.audioConfig?.copy(
                  fadeInMs = (rawClip.audioConfig.fadeInMs - leftTrimMs).coerceIn(0L, clipDurationMs),
                ),
            )
          } else {
            rawClip
          }

        val assetDurationMs = asset.fingerprint.durationMs
        val rawStartMs = effectiveClip.sourceInMs.coerceAtLeast(0L)
        val rawEndMs = effectiveClip.sourceOutMs.coerceAtLeast(rawStartMs + 100L)
        val endMs =
          if (assetDurationMs > 0L) {
            rawEndMs.coerceAtMost(assetDurationMs).coerceAtLeast(100L)
          } else {
            rawEndMs
          }
        val startMs =
          if (assetDurationMs > 0L) {
            rawStartMs.coerceAtMost((endMs - 100L).coerceAtLeast(0L))
          } else {
            rawStartMs
          }
        val resolvedMime = resolveMediaMimeType(asset, resolved.uri, isImage = false)
        val item =
          MediaItem.Builder()
            .setMediaId(effectiveClip.clipId)
            .setUri(resolved.uri)
            .apply {
              if (resolvedMime != null) {
                setMimeType(resolvedMime)
              }
            }
            .setClippingConfiguration(
              MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build(),
            )
            .build()

        val builtAudioSource =
          try {
            mediaSourceFactory.createMediaSource(item)
          } catch (t: Throwable) {
            Log.e(
              TAG,
              "Failed to create audio MediaSource for clip=${effectiveClip.clipId}, asset=${asset.assetId}, mime=$resolvedMime, uri=${resolved.uri}",
              t,
            )
            when (t) {
              is FileNotFoundException, is SecurityException -> missingFiles++
              else -> if (firstSourceError == null) firstSourceError = mapThrowableToUiError(t)
            }
            continue
          }

        val gapMs = (effectiveClip.timelineStartMs - trackCursorMs).coerceAtLeast(0L)
        if (gapMs > 0L) {
          val gapIdx = trackSources.size
          trackSources += SilenceMediaSource(gapMs * 1_000L)
          val gw = TimelineGapWindow(gapIdx, trackCursorMs, effectiveClip.timelineStartMs)
          trackGaps += gw
          allAuxGaps += gw
        }

        val isTrackAudible = trackAudibility[effectiveClip.trackId] == true
        val trackVolume = trackById[effectiveClip.trackId]?.volume?.coerceIn(0f, 2f) ?: 1f
        val clipDuckingWindows =
          if (timeline.duckingConfig.targetTrackId == effectiveClip.trackId) {
            AudioTrackMixer.duckingWindowsForClip(effectiveClip, duckingWindows)
          } else {
            emptyList()
          }
        val audioSourceSpan = (endMs - startMs).coerceAtLeast(0L)
        val audioCtx =
          PreviewAudioSegmentContext(
            isTrackAudible = isTrackAudible,
            clipStartOnTimelineMs = effectiveClip.timelineStartMs,
            clipDurationMs = effectiveClip.durationMs,
            clipSpeed = effectiveClip.speed,
            baseVolume = (effectiveClip.audioConfig?.volume ?: 1f).coerceIn(0f, 2f),
            trackVolume = trackVolume,
            fadeInMs = (effectiveClip.audioConfig?.fadeInMs ?: 0L).coerceIn(0L, effectiveClip.durationMs),
            fadeOutMs = (effectiveClip.audioConfig?.fadeOutMs ?: 0L).coerceIn(0L, effectiveClip.durationMs),
            volumeKeyframes = effectiveClip.keyframes(),
            duckingWindows = clipDuckingWindows,
            anchorClipOffsetMs = 0L,
            pan = (effectiveClip.audioConfig?.pan ?: 0f).coerceIn(-1f, 1f),
            fadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
            sourceSpanMs = audioSourceSpan,
            speedCurve = effectiveClip.speedCurve,
          )

        val windowIdx = trackSources.size
        trackSources += builtAudioSource
        val seg =
          AudioPlaybackSegment(
            clipId = effectiveClip.clipId,
            trackId = effectiveClip.trackId,
            windowIndex = windowIdx,
            timelineStartMs = effectiveClip.timelineStartMs,
            timelineEndMs = effectiveClip.timelineEndMs,
            sourceInMs = startMs,
            speed = effectiveClip.speed,
            clip = effectiveClip,
            audioContext = audioCtx,
            preserveAudioPitch = effectiveClip.audioConfig?.preserveAudioPitch ?: true,
            speedCurve = effectiveClip.speedCurve,
            sourceSpanMs = audioSourceSpan,
          )
        trackSegments += seg
        allAuxSegments += seg
        trackCursorMs = maxOf(trackCursorMs, effectiveClip.timelineEndMs)
      }

      if (trackSources.isNotEmpty()) {
        builtAuxPlans +=
          BuiltAuxTrackPlan(
            trackId = audioTrack.trackId,
            mediaSources = trackSources,
            segments = trackSegments,
            gaps = trackGaps,
            totalTimelineMs = trackCursorMs,
          )
        maxAuxCursorMs = maxOf(maxAuxCursorMs, trackCursorMs)
      }
    }

    if (videoMediaSources.isEmpty() && builtAuxPlans.isEmpty()) {
      runCatching {
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        auxTrackPlayers.values.forEach { holder ->
          holder.processor.updateContext(null)
          holder.player?.stop()
          holder.player?.clearMediaItems()
          holder.segments = emptyList()
          holder.gaps = emptyList()
          holder.totalTimelineMs = 0L
        }
      }
      currentSegments = emptyList()
      currentVideoGaps = emptyList()
      currentAudioSegments = emptyList()
      currentAudioGaps = emptyList()
      auxTotalTimelineMs = 0L
      activeSegmentSnapshot = null
      previewAudioProcessor.updateContext(null)
      val error =
        firstSourceError
          ?: if (missingFiles > 0) {
            MediaUiError(
              kind = MediaUiErrorKind.FILE_UNAVAILABLE,
              title = "Archivo multimedia no disponible",
              detail = "Uno o más clips vinculados no se encontraron en la carpeta portable.",
            )
          } else {
            null
          }
      _state.value =
        PreviewPlayerState(
          isLoopEnabled = loopEnabledPreference,
          hasPlayableMedia = false,
          statusNote = error?.detail ?: "No hay medios reproducibles en este rango.",
          uiError = error,
          effectsDisabledFallback = effectsDisabledFallback,
        )
      return
    }

    try {
      val targetAuxIds = builtAuxPlans.mapTo(mutableSetOf()) { it.trackId }
      val canHotUpdateInPlace =
        !resetEffectsFallback &&
          attachedEffectsDisabledFallback == effectsDisabledFallback &&
          (effectsDisabledFallback || attachedHighpPrecision == TurboShaderPrecisionConfig.useHighpPrecision) &&
          structuralSignature.isNotEmpty() &&
          structuralSignature == lastStructuralMediaSignature &&
          lastProfileTier == deviceProfile.tier &&
          (exoPlayer != null || hasAnyActiveAuxPlayer()) &&
          _state.value.uiError == null &&
          currentSegments.size == videoSegments.size &&
          currentVideoGaps.size == videoGaps.size &&
          auxTrackPlayers.keys == targetAuxIds &&
          builtAuxPlans.all { plan ->
            val h = auxTrackPlayers[plan.trackId]
            h != null && h.segments.size == plan.segments.size && h.gaps.size == plan.gaps.size
          }

      if (canHotUpdateInPlace) {
        currentSegments = videoSegments
        currentVideoGaps = videoGaps
        currentAudioSegments = allAuxSegments
        currentAudioGaps = allAuxGaps
        auxTotalTimelineMs = maxAuxCursorMs
        currentVideoClipsSnapshot = videoClips

        val livePosMs = resolveCurrentPositionMsInternal(syncEffects = false).coerceAtLeast(0L)
        val isPrimaryPlaying = exoPlayer?.isPlaying == true
        val targetSyncPosMs =
          if (!isPrimaryPlaying && !_state.value.isScrubbing && abs(livePosMs - timeline.playheadMs) > 15L) {
            timeline.playheadMs.coerceAtLeast(0L)
          } else {
            livePosMs
          }
        val inVideoGap = videoGaps.any { targetSyncPosMs in it.timelineStartMs until it.timelineEndMs }
        val activeSeg =
          if (inVideoGap) {
            null
          } else {
            videoSegments.firstOrNull { targetSyncPosMs in it.timelineStartMs until it.timelineEndMs }
              ?: videoSegments.lastOrNull { targetSyncPosMs >= it.timelineStartMs }
              ?: videoSegments.firstOrNull()
          }
        activeSegmentSnapshot = activeSeg
        if (activeSeg != null) {
          val clipOffset = (targetSyncPosMs - activeSeg.timelineStartMs).coerceIn(0L, activeSeg.clip.durationMs)
          previewAudioProcessor.hotUpdateContext(activeSeg.audioContext.copy(anchorClipOffsetMs = clipOffset))
        } else {
          previewAudioProcessor.hotUpdateContext(null)
        }

        for (plan in builtAuxPlans) {
          val holder = auxTrackPlayers[plan.trackId] ?: continue
          holder.segments = plan.segments
          holder.gaps = plan.gaps
          holder.totalTimelineMs = plan.totalTimelineMs
          val inAuxGap =
            plan.gaps.any { targetSyncPosMs in it.timelineStartMs until it.timelineEndMs } ||
              (plan.totalTimelineMs > 0L && targetSyncPosMs >= plan.totalTimelineMs)
          val activeAuxSeg =
            if (inAuxGap) {
              null
            } else {
              plan.segments.firstOrNull { targetSyncPosMs in it.timelineStartMs until it.timelineEndMs }
            }
          if (activeAuxSeg != null) {
            val auxOffset = (targetSyncPosMs - activeAuxSeg.timelineStartMs).coerceIn(0L, activeAuxSeg.clip.durationMs)
            holder.processor.hotUpdateContext(activeAuxSeg.audioContext.copy(anchorClipOffsetMs = auxOffset))
          } else {
            holder.processor.hotUpdateContext(null)
          }
        }

        refreshLiveFxSnapshot(timeline, videoClips, videoSegments, customLutPresets)
        scheduleAsyncLutWarmup(timeline, videoClips, customLutPresets)
        val nextCropSig = buildCropSignature(activeSeg?.clip ?: videoClips.firstOrNull())
        if (!effectsDisabledFallback && attachedCropSignature != null && nextCropSig != attachedCropSignature) {
          exoPlayer?.let { player ->
            val previewEffects = buildDynamicLivePreviewEffects()
            attachedCropSignature = nextCropSig
            videoEffectsApplyCountForTest++
            runCatching { player.setVideoEffects(previewEffects) }
          }
        }
        val effectsRefreshed = syncLiveEffectsIfBoundaryChanged(targetSyncPosMs, forcePausedRefresh = true)
        if (!effectsRefreshed && !isPrimaryPlaying && !_state.value.isScrubbing && targetSyncPosMs != livePosMs) {
          exoPlayer?.let { player ->
            if (player.playbackState != Player.STATE_IDLE) {
              seekInternal(player, targetSyncPosMs, useClosestSync = false)
            }
          }
        }
        return
      }

      val wasPlayingBeforeReload =
        exoPlayer?.let { it.playWhenReady || it.isPlaying } == true || hasAnyAuxPlaying()

      lastStructuralMediaSignature = structuralSignature
      currentSegments = videoSegments
      currentVideoGaps = videoGaps
      currentAudioSegments = allAuxSegments
      currentAudioGaps = allAuxGaps
      auxTotalTimelineMs = maxAuxCursorMs

      var primaryPlayer: ExoPlayer? = null
      var effectsFailed = false

      if (videoMediaSources.isNotEmpty()) {
        val player = getOrCreatePlayer(deviceProfile)
        lastProfileTier = deviceProfile.tier
        primaryPlayer = player
        currentVideoClipsSnapshot = videoClips
        val initialPlayheadMs = timeline.playheadMs.coerceAtLeast(0L)
        activeSegmentSnapshot =
          videoSegments.firstOrNull { initialPlayheadMs in it.timelineStartMs until it.timelineEndMs }
            ?: videoSegments.firstOrNull()
        refreshLiveFxSnapshot(timeline, videoClips, videoSegments, customLutPresets)
        scheduleAsyncLutWarmup(timeline, videoClips, customLutPresets)
        val nextCropSig = buildCropSignature(activeSegmentSnapshot?.clip ?: videoClips.firstOrNull())
        val previewEffects =
          if (effectsDisabledFallback) {
            emptyList()
          } else {
            buildDynamicLivePreviewEffects()
          }
        lastLiveEffectStateKey = buildLiveEffectStateKey(timeline, videoClips, initialPlayheadMs, customLutPresets)
        lastLiveEffectConfigSignature = buildLiveEffectConfigSignature(timeline, videoClips, initialPlayheadMs, customLutPresets)
        attachedEffectsDisabledFallback = effectsDisabledFallback
        attachedHighpPrecision = if (effectsDisabledFallback) null else TurboShaderPrecisionConfig.useHighpPrecision
        attachedCropSignature = if (effectsDisabledFallback) null else nextCropSig
        videoEffectsApplyCountForTest++
        effectsFailed =
          runCatching { player.setVideoEffects(previewEffects) }
            .onFailure {
              effectsDisabledFallback = true
              attachedEffectsDisabledFallback = true
              attachedHighpPrecision = null
              attachedCropSignature = null
              videoEffectsApplyCountForTest++
              runCatching { player.setVideoEffects(emptyList()) }
            }
            .isFailure
        player.setMediaSources(videoMediaSources, /* resetPosition = */ true)
        player.prepare()
      } else {
        lastProfileTier = deviceProfile.tier
        currentVideoClipsSnapshot = emptyList()
        lastLiveEffectStateKey = null
        lastLiveEffectConfigSignature = null
        attachedEffectsDisabledFallback = null
        attachedHighpPrecision = null
        attachedCropSignature = null
        activeSegmentSnapshot = null
        refreshLiveFxSnapshot(timeline, emptyList(), emptyList(), customLutPresets)
        previewAudioProcessor.updateContext(null)
        runCatching {
          exoPlayer?.stop()
          exoPlayer?.clearMediaItems()
        }
      }

      val activeAuxTrackIds = targetAuxIds
      val obsoleteTracks = auxTrackPlayers.keys.filter { it !in activeAuxTrackIds }
      for (obsoleteId in obsoleteTracks) {
        auxTrackPlayers.remove(obsoleteId)?.let { oldHolder ->
          oldHolder.processor.updateContext(null)
          runCatching {
            oldHolder.player?.stop()
            oldHolder.player?.release()
          }
        }
      }
      for (plan in builtAuxPlans) {
        val holder = auxTrackPlayers.getOrPut(plan.trackId) { AuxAudioTrackPlayer(trackId = plan.trackId) }
        holder.segments = plan.segments
        holder.gaps = plan.gaps
        holder.totalTimelineMs = plan.totalTimelineMs
        val auxPlayer = getOrCreateAuxAudioPlayerForTrack(holder, deviceProfile)
        auxPlayer.setMediaSources(plan.mediaSources, /* resetPosition = */ true)
        auxPlayer.prepare()
      }

      if (primaryPlayer != null) {
        seekInternal(primaryPlayer, timeline.playheadMs, useClosestSync = false)
      } else {
        seekAuxAudioTo(timeline.playheadMs, useClosestSync = false)
      }

      if (wasPlayingBeforeReload) {
        val resumeAtMs = timeline.playheadMs.coerceAtLeast(0L)
        runCatching {
          primaryPlayer?.play()
          auxTrackPlayers.values.forEach { holder ->
            if (resumeAtMs < holder.totalTimelineMs) {
              holder.player?.play()
            }
          }
        }
      }

      val notice =
        when {
          effectsDisabledFallback || effectsFailed ->
            PlaybackDiagnosticNotice(
              message = "Compatibilidad HDR/alta res: filtros GL desactivados en vista previa para proteger el decodificador.",
              isMemoryAdjusted = deviceProfile.tier == DeviceMemoryTier.CONSERVATIVE,
              isHdrProtected = true,
            )
          hdrOrHighResCount > 0 && proxyCount > 0 ->
            PlaybackDiagnosticNotice(
              message = "HDR/alta res protegido con proxy ligero (${deviceProfile.tier.label}).",
              isMemoryAdjusted = deviceProfile.tier == DeviceMemoryTier.CONSERVATIVE,
              isHdrProtected = true,
            )
          hdrOrHighResCount > 0 ->
            PlaybackDiagnosticNotice(
              message = "Clip HDR/4K detectado: reproducción protegida con fallback de decodificador.",
              isHdrProtected = true,
            )
          deviceProfile.tier == DeviceMemoryTier.CONSERVATIVE ->
            PlaybackDiagnosticNotice(
              message = "Búfer ajustado por memoria (${deviceProfile.availableRamMb} MB libres).",
              isMemoryAdjusted = true,
            )
          else -> null
        }

      val partialMissingError =
        firstSourceError
          ?: if (missingFiles > 0) {
            MediaUiError(
              kind = MediaUiErrorKind.FILE_UNAVAILABLE,
              title = "$missingFiles clip(s) sin archivo local",
              detail = "Se omitieron los clips ausentes para evitar bloqueos.",
            )
          } else {
            null
          }

      val activePlaying = primaryPlayer?.isPlaying ?: hasAnyAuxPlaying()
      _state.value =
        PreviewPlayerState(
          isPlaying = activePlaying,
          isLoopEnabled = loopEnabledPreference,
          hasPlayableMedia = true,
          activeProxyCount = proxyCount,
          videoRotationDegrees = primaryRotation,
          videoWidth = primaryWidth,
          videoHeight = primaryHeight,
          statusNote = null,
          diagnosticNotice = notice,
          uiError = partialMissingError,
          effectsDisabledFallback = effectsDisabledFallback || effectsFailed,
        )
    } catch (t: Throwable) {
      Log.e(TAG, "Failed preparing timeline preview", t)
      _state.value =
        PreviewPlayerState(
          isLoopEnabled = loopEnabledPreference,
          hasPlayableMedia = false,
          statusNote = "No se pudo iniciar la vista previa para este clip.",
          uiError = mapThrowableToUiError(t),
          effectsDisabledFallback = effectsDisabledFallback,
        )
    }
  }

  /**
   * Deterministic evaluation of visual keyframe properties at [timelinePositionMs], shared
   * across live preview, 540p/proxy preview, standby monitor, and final export.
   */
  fun evaluateActiveClipPropertiesAt(timelinePositionMs: Long): EvaluatedClipProperties? {
    val segments = currentSegments
    if (segments.isEmpty()) return null
    val match =
      segments.firstOrNull { timelinePositionMs in it.timelineStartMs until it.timelineEndMs }
        ?: segments.lastOrNull { timelinePositionMs >= it.timelineStartMs }
        ?: segments.first()
    val offsetInClipMs = (timelinePositionMs - match.timelineStartMs).coerceIn(0L, match.clip.durationMs)
    return match.clip.evaluatePropertiesAt(offsetInClipMs)
  }

  /**
   * Deterministic evaluation of primary video audio gain (including keyframed volume, track
   * volume, fade-in/out, and ducking) at [timelinePositionMs].
   */
  fun evaluatePreviewAudioGainAt(timelinePositionMs: Long): Float? {
    val segments = currentSegments
    if (segments.isEmpty()) return null
    val inGap = currentVideoGaps.any { timelinePositionMs in it.timelineStartMs until it.timelineEndMs }
    val match =
      segments.firstOrNull { timelinePositionMs in it.timelineStartMs until it.timelineEndMs }
        ?: if (inGap) {
          return 0f
        } else {
          segments.lastOrNull { timelinePositionMs == it.timelineEndMs } ?: return null
        }
    val ctx = match.audioContext
    if (!ctx.isTrackAudible) return 0f
    val offsetInClipMs = (timelinePositionMs - match.timelineStartMs).coerceIn(0L, match.clip.durationMs)
    return AudioTrackMixer.computeClipEnvelopeGainAt(
      clipStartOnTimelineMs = ctx.clipStartOnTimelineMs,
      clipOffsetMs = offsetInClipMs,
      clipDurationMs = ctx.clipDurationMs,
      baseVolume = ctx.baseVolume,
      fadeInMs = ctx.fadeInMs,
      fadeOutMs = ctx.fadeOutMs,
      duckingWindows = ctx.duckingWindows,
      volumeKeyframes = ctx.volumeKeyframes,
      trackVolume = ctx.trackVolume,
      fadeCurve = ctx.fadeCurve,
    )
  }

  /**
   * Deterministic evaluation of auxiliary Track Audio A1 gain at [timelinePositionMs],
   * returning `0f` inside silent gaps or when muted/solo-suppressed, and `null` if no A1 clips exist.
   */
  fun evaluateAuxiliaryAudioGainAt(
    timelinePositionMs: Long,
    trackId: String? = null,
  ): Float? {
    val segments =
      if (trackId == null) currentAudioSegments else currentAudioSegments.filter { it.trackId == trackId }
    if (segments.isEmpty()) return null

    val match = segments.firstOrNull { timelinePositionMs in it.timelineStartMs until it.timelineEndMs }
      ?: return 0f
    val ctx = match.audioContext
    if (!ctx.isTrackAudible) return 0f
    val offsetInClipMs = (timelinePositionMs - match.timelineStartMs).coerceIn(0L, match.clip.durationMs)
    return AudioTrackMixer.computeClipEnvelopeGainAt(
      clipStartOnTimelineMs = ctx.clipStartOnTimelineMs,
      clipOffsetMs = offsetInClipMs,
      clipDurationMs = ctx.clipDurationMs,
      baseVolume = ctx.baseVolume,
      fadeInMs = ctx.fadeInMs,
      fadeOutMs = ctx.fadeOutMs,
      duckingWindows = ctx.duckingWindows,
      volumeKeyframes = ctx.volumeKeyframes,
      trackVolume = ctx.trackVolume,
      fadeCurve = ctx.fadeCurve,
    )
  }

  fun activeAudioSegmentCount(): Int = currentAudioSegments.size

  fun activeAudioGapWindowCount(): Int = currentAudioGaps.size

  private fun buildMediaRequestSignature(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    renderSettings: RenderSettings,
  ): String {
    val assetSig =
      assets.joinToString("|") {
        "${it.assetId}:${it.relativePath}:${it.proxyRelativePath.orEmpty()}:${it.fingerprint.byteSize}:${it.fingerprint.durationMs}"
      }
    val clipSig =
      timeline.clips
        .filter { it.isEnabled && (it.kind == ClipKind.VIDEO || it.kind == ClipKind.AUDIO) }
        .joinToString("|") { "${it.clipId}:${it.assetId.orEmpty()}:${it.sourceInMs}:${it.sourceOutMs}" }
    return "${renderSettings.useProxiesForPreview}#$assetSig#$clipSig"
  }

  private fun buildStructuralMediaSignature(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    renderSettings: RenderSettings,
  ): String {
    val assetById = assets.associateBy { it.assetId }
    val videoTrack =
      timeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && !it.isOverlay && it.isVisible }
        ?: timeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && it.isVisible }
    val vidSig =
      videoTrack?.let { tr ->
        "${tr.trackId}:" +
          timeline.clipsForTrack(tr.trackId)
            .filter { it.isEnabled && it.kind == ClipKind.VIDEO && it.assetId != null }
            .joinToString(";") { c ->
              val a = assetById[c.assetId]
              "${c.clipId}:${c.assetId}:${a?.relativePath.orEmpty()}:${a?.proxyRelativePath.orEmpty()}:${a?.fingerprint?.durationMs}:${c.timelineStartMs}:${c.timelineEndMs}:${c.sourceInMs}:${c.sourceOutMs}:${c.speed}:${c.speedCurve.size}:${c.videoConfig?.preserveAudioPitch}"
            }
      }.orEmpty()
    val audSig =
      timeline.tracksSorted()
        .filter { it.type == TrackType.AUDIO }
        .joinToString("|") { tr ->
          val clips =
            timeline.clipsForTrack(tr.trackId)
              .filter { it.isEnabled && it.kind == ClipKind.AUDIO && it.assetId != null }
          if (clips.isEmpty()) {
            ""
          } else {
            "${tr.trackId}:" +
              clips.joinToString(";") { c ->
                val a = assetById[c.assetId]
                "${c.clipId}:${c.assetId}:${a?.relativePath.orEmpty()}:${a?.fingerprint?.durationMs}:${c.timelineStartMs}:${c.timelineEndMs}:${c.sourceInMs}:${c.sourceOutMs}:${c.speed}:${c.speedCurve.size}:${c.audioConfig?.preserveAudioPitch}"
              }
          }
        }
    return "${renderSettings.useProxiesForPreview}#$vidSig#$audSig"
  }

  private fun resolveActiveVideoClipForEffects(
    videoClips: List<TimelineClip>,
    positionMs: Long,
  ): TimelineClip? =
    videoClips.firstOrNull { positionMs in it.timelineStartMs until it.timelineEndMs }
      ?: videoClips.lastOrNull { positionMs >= it.timelineStartMs }
      ?: videoClips.firstOrNull()

  private fun resolveCoveringAdjustments(
    timeline: TimelineState,
    activeClip: TimelineClip,
    positionMs: Long,
    customLutPresets: List<LutPreset>,
  ): List<TimelineClip> {
    val trackById = timeline.tracks.associateBy { it.trackId }
    return timeline.clips
      .filter { adj ->
        adj.isEnabled &&
          adj.kind == ClipKind.ADJUSTMENT &&
          trackById[adj.trackId]?.isVisible != false &&
          adj.timelineStartMs < activeClip.timelineEndMs &&
          adj.timelineEndMs > activeClip.timelineStartMs &&
          positionMs in adj.timelineStartMs until adj.timelineEndMs &&
          adj.adjustmentConfig?.let { !TimelineRenderPlanner.isNeutralAdjustment(it, customLutPresets) } == true
      }
      .sortedWith(
        compareBy<TimelineClip>(
          { trackById[it.trackId]?.order ?: Int.MAX_VALUE },
          { it.timelineStartMs },
          { it.clipId },
        ),
      )
  }

  internal fun buildLiveEffectStateKey(
    timeline: TimelineState,
    videoClips: List<TimelineClip>,
    positionMs: Long,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
  ): String {
    if (effectsDisabledFallback || abBypassEnabled) {
      return "disabled:$effectsDisabledFallback:$abBypassEnabled"
    }
    val activeClip = resolveActiveVideoClipForEffects(videoClips, positionMs) ?: return "none"
    val adjIds =
      resolveCoveringAdjustments(timeline, activeClip, positionMs, customLutPresets)
        .joinToString(",") { it.clipId }
    return "${activeClip.clipId}|$adjIds"
  }

  private fun buildLiveEffectConfigSignature(
    timeline: TimelineState,
    videoClips: List<TimelineClip>,
    positionMs: Long,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
  ): String {
    if (effectsDisabledFallback || abBypassEnabled) {
      return "disabled:$effectsDisabledFallback:$abBypassEnabled"
    }
    val activeClip = resolveActiveVideoClipForEffects(videoClips, positionMs) ?: return "none"
    val adjs = resolveCoveringAdjustments(timeline, activeClip, positionMs, customLutPresets)
    val lutSig = customLutPresets.joinToString(",") { "${it.id}:${it.hashCode()}" }
    val overrideAdjSig = pausedMergedAdjustmentOverride?.hashCode() ?: 0
    return "${activeClip.videoConfig.hashCode()}|${adjs.joinToString(";") { "${it.clipId}:${it.adjustmentConfig.hashCode()}" }}|$lutSig|$overrideAdjSig"
  }

  private fun hasLiveEffectBoundaryOrConfigChanged(positionMs: Long): Boolean {
    val compiled = lastCompiledParams ?: return false
    val videoClips = currentVideoClipsSnapshot
    if (videoClips.isEmpty()) return false
    val nextKey = buildLiveEffectStateKey(compiled.timeline, videoClips, positionMs, compiled.customLutPresets)
    val nextConfigSig = buildLiveEffectConfigSignature(compiled.timeline, videoClips, positionMs, compiled.customLutPresets)
    return nextKey != lastLiveEffectStateKey || nextConfigSig != lastLiveEffectConfigSignature
  }

  private fun refreshLiveFxSnapshot(
    timeline: TimelineState,
    videoClips: List<TimelineClip>,
    videoSegments: List<TimelinePlaybackSegment>,
    customLutPresets: List<LutPreset>,
    bumpEpoch: Boolean = false,
  ) {
    val trackById = timeline.tracks.associateBy { it.trackId }
    val activeAdjs =
      timeline.clips
        .filter { adj ->
          adj.isEnabled &&
            adj.kind == ClipKind.ADJUSTMENT &&
            trackById[adj.trackId]?.isVisible != false &&
            adj.adjustmentConfig?.let { !TimelineRenderPlanner.isNeutralAdjustment(it, customLutPresets) } == true
        }
        .sortedWith(
          compareBy<TimelineClip>(
            { trackById[it.trackId]?.order ?: Int.MAX_VALUE },
            { it.timelineStartMs },
            { it.clipId },
          ),
        )
    liveFxSnapshot =
      LiveTimelineFxSnapshot(
        timeline = timeline,
        videoClips = videoClips,
        videoSegments = videoSegments,
        activeAdjustmentClips = activeAdjs,
        customLutPresets = customLutPresets,
        abBypassEnabled = abBypassEnabled,
        effectsDisabledFallback = effectsDisabledFallback,
        pausedMergedAdjustmentOverride = pausedMergedAdjustmentOverride,
        lutWarmupEpoch = if (bumpEpoch) liveFxSnapshot.lutWarmupEpoch + 1 else liveFxSnapshot.lutWarmupEpoch,
      )
  }

  private fun scheduleAsyncLutWarmup(
    timeline: TimelineState,
    videoClips: List<TimelineClip>,
    customLutPresets: List<LutPreset>,
  ) {
    val presetsToWarm = mutableListOf<LutPreset>()
    videoClips.forEach { clip ->
      val lutId = clip.videoConfig?.lutPresetId
      val preset =
        BuiltInLutPresets.findById(lutId, customLutPresets)?.takeIf {
          it.id != BuiltInLutPresets.ID_NONE
        }
      if (preset != null && LutPresetTextureCache.getIfCached(preset) == null) {
        presetsToWarm.add(preset)
      }
    }
    timeline.clips.forEach { clip ->
      if (clip.isEnabled && clip.kind == ClipKind.ADJUSTMENT) {
        val lutId = clip.adjustmentConfig?.lutPresetId
        val preset =
          BuiltInLutPresets.findById(lutId, customLutPresets)?.takeIf {
            it.id != BuiltInLutPresets.ID_NONE
          }
        if (preset != null && LutPresetTextureCache.getIfCached(preset) == null) {
          presetsToWarm.add(preset)
        }
      }
    }
    if (presetsToWarm.isEmpty()) return
    val distinctPresets = presetsToWarm.distinctBy { LutPresetTextureCache.cacheKeyFor(it) }
    bgScope.launch {
      var warmedAny = false
      for (preset in distinctPresets) {
        if (LutPresetTextureCache.getOrBuild(preset) != null) {
          warmedAny = true
        }
      }
      if (warmedAny) {
        withContext(Dispatchers.Main.immediate) {
          val snap = liveFxSnapshot
          refreshLiveFxSnapshot(
            timeline = snap.timeline,
            videoClips = snap.videoClips,
            videoSegments = snap.videoSegments,
            customLutPresets = snap.customLutPresets,
            bumpEpoch = true,
          )
          val player = exoPlayer
          if (player != null && !player.isPlaying && !_state.value.isScrubbing && player.playbackState != Player.STATE_IDLE) {
            schedulePausedFrameRefresh(resolveCurrentPositionMsInternal(syncEffects = false).coerceAtLeast(0L))
          }
        }
      }
    }
  }

  private fun schedulePausedFrameRefresh(positionMs: Long) {
    val player = exoPlayer ?: return
    if (player.isPlaying || _state.value.isScrubbing || player.playbackState == Player.STATE_IDLE) return
    val targetPos = positionMs.coerceAtLeast(0L)
    pausedRefreshJob?.cancel()
    pausedRefreshJob =
      mainScope.launch {
        delay(16L)
        val activePlayer = exoPlayer ?: return@launch
        if (!activePlayer.isPlaying && !_state.value.isScrubbing && activePlayer.playbackState != Player.STATE_IDLE) {
          runCatching {
            seekInternal(activePlayer, targetPos, useClosestSync = true)
          }
        }
      }
  }

  internal fun updateLiveVisualConfigs(
    timeline: TimelineState,
    customLutPresets: List<LutPreset> = lastCompiledParams?.customLutPresets ?: liveFxSnapshot.customLutPresets,
  ) {
    val videoTrack =
      timeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && !it.isOverlay && it.isVisible }
        ?: timeline.tracksSorted().firstOrNull { it.type == TrackType.VIDEO && it.isVisible }
    val updatedVideoClips =
      videoTrack?.let { track ->
        timeline.clipsForTrack(track.trackId).filter { it.isEnabled && it.kind == ClipKind.VIDEO }
      } ?: currentVideoClipsSnapshot
    val clipById = timeline.clips.associateBy { it.clipId }
    val updatedSegments =
      currentSegments.map { seg ->
        val freshClip = clipById[seg.clipId]
        if (freshClip != null) seg.copy(clip = freshClip) else seg
      }
    currentVideoClipsSnapshot = updatedVideoClips
    currentSegments = updatedSegments
    activeSegmentSnapshot = activeSegmentSnapshot?.let { active ->
      updatedSegments.firstOrNull { it.clipId == active.clipId }
    }
    lastCompiledParams = lastCompiledParams?.copy(timeline = timeline, customLutPresets = customLutPresets)
    pausedMergedAdjustmentOverride = null
    refreshLiveFxSnapshot(timeline, updatedVideoClips, updatedSegments, customLutPresets)
    scheduleAsyncLutWarmup(timeline, updatedVideoClips, customLutPresets)

    val player = exoPlayer ?: return
    val nextCropSig = buildCropSignature(activeSegmentSnapshot?.clip ?: updatedVideoClips.firstOrNull())
    if (!effectsDisabledFallback && attachedCropSignature != null && nextCropSig != attachedCropSignature) {
      val updatedEffects = buildDynamicLivePreviewEffects()
      attachedCropSignature = nextCropSig
      videoEffectsApplyCountForTest++
      runCatching { player.setVideoEffects(updatedEffects) }
    }
    if (!player.isPlaying && !_state.value.isScrubbing && player.playbackState != Player.STATE_IDLE) {
      val posMs = resolveCurrentPositionMsInternal(syncEffects = false).coerceAtLeast(0L)
      schedulePausedFrameRefresh(posMs)
    }
  }

  private fun syncLiveEffectsIfBoundaryChanged(
    positionMs: Long,
    forcePausedRefresh: Boolean = false,
  ): Boolean {
    val player = exoPlayer ?: return false
    val compiled = lastCompiledParams ?: return false
    val videoClips = currentVideoClipsSnapshot
    if (videoClips.isEmpty()) return false
    val activeClip = resolveActiveVideoClipForEffects(videoClips, positionMs)
    val nextCropSig = buildCropSignature(activeClip)
    val cropChanged =
      !effectsDisabledFallback && attachedCropSignature != null && nextCropSig != attachedCropSignature
    val nextKey = buildLiveEffectStateKey(compiled.timeline, videoClips, positionMs, compiled.customLutPresets)
    val nextConfigSig = buildLiveEffectConfigSignature(compiled.timeline, videoClips, positionMs, compiled.customLutPresets)
    if (!cropChanged && nextKey == lastLiveEffectStateKey && nextConfigSig == lastLiveEffectConfigSignature) return false
    lastLiveEffectStateKey = nextKey
    lastLiveEffectConfigSignature = nextConfigSig
    refreshLiveFxSnapshot(compiled.timeline, videoClips, currentSegments, compiled.customLutPresets)
    scheduleAsyncLutWarmup(compiled.timeline, videoClips, compiled.customLutPresets)
    if (cropChanged) {
      val updatedEffects = buildDynamicLivePreviewEffects(activeClip)
      attachedCropSignature = nextCropSig
      videoEffectsApplyCountForTest++
      runCatching { player.setVideoEffects(updatedEffects) }
    }
    if (forcePausedRefresh && !player.isPlaying && player.playbackState != Player.STATE_IDLE && !_state.value.isScrubbing) {
      schedulePausedFrameRefresh(positionMs)
    }
    return false
  }

  private fun resolveDynamicFrameInputs(
    presentationTimeUs: Long,
  ): Triple<LiveTimelineFxSnapshot, TimelineClip?, Long> {
    val snapshot = liveFxSnapshot
    val seg =
      activeSegmentSnapshot
        ?: snapshot.videoSegments.firstOrNull { candidate ->
          val startUs = candidate.cumulativeStreamStartUs
          val endUs = startUs + candidate.clip.durationMs * 1_000L
          presentationTimeUs in startUs until endUs
        }
        ?: snapshot.videoSegments.firstOrNull()
    if (seg == null) {
      val fallbackClip = snapshot.videoClips.firstOrNull()
      val fallbackOffsetMs =
        if (fallbackClip != null) {
          KeyframeMedia3Effects.presentationTimeUsToClipOffsetMs(
            presentationTimeUs = presentationTimeUs,
            clipDurationMs = fallbackClip.durationMs,
            speed = fallbackClip.speed,
            sourceSpanMs = fallbackClip.sourceSpanMs,
            speedCurve = fallbackClip.speedCurve,
          )
        } else {
          0L
        }
      return Triple(snapshot, fallbackClip, fallbackOffsetMs)
    }
    val liveClip = snapshot.videoClips.firstOrNull { it.clipId == seg.clipId } ?: seg.clip
    val localPresentationUs =
      if (seg.cumulativeStreamStartUs > 0L && presentationTimeUs >= seg.cumulativeStreamStartUs) {
        presentationTimeUs - seg.cumulativeStreamStartUs
      } else {
        presentationTimeUs
      }
    val offsetMs =
      KeyframeMedia3Effects.presentationTimeUsToClipOffsetMs(
        presentationTimeUs = localPresentationUs,
        clipDurationMs = liveClip.durationMs,
        speed = liveClip.speed,
        sourceSpanMs = liveClip.sourceSpanMs,
        speedCurve = liveClip.speedCurve,
      )
    return Triple(snapshot, liveClip, offsetMs)
  }

  private fun buildCropSignature(clip: TimelineClip?): String {
    val cfg = clip?.videoConfig ?: return "none"
    if (!cfg.hasCrop) return "none"
    return "${cfg.cropLeft}:${cfg.cropTop}:${cfg.cropRight}:${cfg.cropBottom}"
  }

  internal fun buildDynamicLivePreviewEffects(
    cropClipOverride: TimelineClip? = null,
  ): List<Effect> {
    val cropClip = cropClipOverride ?: activeSegmentSnapshot?.clip ?: currentVideoClipsSnapshot.firstOrNull()
    val cropEffect = KeyframeMedia3Effects.buildCropEffect(cropClip?.videoConfig)

    val transformEffect =
      MatrixTransformation { presentationTimeUs ->
        val (snapshot, liveClip, offsetMs) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          Matrix()
        } else {
          KeyframeMedia3Effects.buildTransformMatrix(liveClip.evaluatePropertiesAt(offsetMs))
        }
      }

    val colorEffect =
      DynamicLiveColorGradingGlEffect(permanentDynamic = true) { presentationTimeUs ->
        val (snapshot, liveClip, offsetMs) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          DynamicLiveColorFrameState(bypass = true)
        } else {
          val seg =
            activeSegmentSnapshot?.takeIf { it.clipId == liveClip.clipId }
              ?: snapshot.videoSegments.firstOrNull { it.clipId == liveClip.clipId }
          val timelinePosMs = (seg?.timelineStartMs ?: liveClip.timelineStartMs) + offsetMs
          val evaluated = liveClip.evaluatePropertiesAt(offsetMs)
          val coveringAdjs =
            snapshot.activeAdjustmentClips
              .filter { adj ->
                adj.timelineStartMs < liveClip.timelineEndMs &&
                  adj.timelineEndMs > liveClip.timelineStartMs &&
                  timelinePosMs in adj.timelineStartMs until adj.timelineEndMs
              }
              .mapNotNull { it.adjustmentConfig }
          val mergedAdj =
            snapshot.pausedMergedAdjustmentOverride ?: TimelineRenderPlanner.mergeAdjustmentConfigs(
              configs = coveringAdjs,
              customLutPresets = snapshot.customLutPresets,
            )
          val pipeline =
            ColorGradingEngine.buildPipeline(
              videoCfg = liveClip.videoConfig,
              adjustmentCfg = mergedAdj,
              evaluatedClipOpacity = evaluated.opacity,
              customPresets = snapshot.customLutPresets,
            )
          val clipUniforms =
            KeyframeMedia3Effects.buildDynamicColorStageUniforms(
              baseStage = pipeline.clipBaseStage,
              lutStage = pipeline.clipLutStage,
              lutLookup = { LutPresetTextureCache.getIfCached(it) },
            ).let { base ->
              val hasColorKf =
                liveClip.videoConfig?.keyframes?.any {
                  it.temperature != null || it.tint != null || it.sCurveContrast != null
                } == true
              if (hasColorKf) {
                base.copy(
                  temperature = ColorGradeBounds.clampTemperature(evaluated.temperature),
                  tint = ColorGradeBounds.clampTint(evaluated.tint),
                  sCurveContrast = ColorGradeBounds.clampSCurveContrast(evaluated.sCurveContrast),
                )
              } else {
                base
              }
            }
          val adjUniforms =
            if (pipeline.adjustmentBaseStage != null || pipeline.adjustmentLutStage != null) {
              KeyframeMedia3Effects.buildDynamicColorStageUniforms(
                baseStage = pipeline.adjustmentBaseStage,
                lutStage = pipeline.adjustmentLutStage,
                lutLookup = { LutPresetTextureCache.getIfCached(it) },
              )
            } else {
              null
            }
          DynamicLiveColorFrameState(
            bypass = false,
            opacity = pipeline.clipOpacity,
            clipStage = clipUniforms,
            adjustmentStage = adjUniforms,
          )
        }
      }

    val depthBlurEffect =
      SelectiveDepthBlurEffect(permanentDynamic = true) { presentationTimeUs ->
        val (snapshot, liveClip, offsetMs) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          SelectiveDepthBlurParams(strength = 0f)
        } else {
          val seg =
            activeSegmentSnapshot?.takeIf { it.clipId == liveClip.clipId }
              ?: snapshot.videoSegments.firstOrNull { it.clipId == liveClip.clipId }
          val timelinePosMs = (seg?.timelineStartMs ?: liveClip.timelineStartMs) + offsetMs
          val evaluated = liveClip.evaluatePropertiesAt(offsetMs)
          val coveringAdjs =
            snapshot.activeAdjustmentClips
              .filter { adj ->
                adj.timelineStartMs < liveClip.timelineEndMs &&
                  adj.timelineEndMs > liveClip.timelineStartMs &&
                  timelinePosMs in adj.timelineStartMs until adj.timelineEndMs
              }
              .mapNotNull { it.adjustmentConfig }
          val mergedAdj =
            snapshot.pausedMergedAdjustmentOverride ?: TimelineRenderPlanner.mergeAdjustmentConfigs(
              configs = coveringAdjs,
              customLutPresets = snapshot.customLutPresets,
            )
          val adjStage = mergedAdj?.let { ColorGradingEngine.extractAdjustmentBaseStage(it) }
          val adjDepth = adjStage?.depthBlur ?: 0f
          val useAdjOverlay = adjDepth > 0.005f && adjStage != null
          val totalStrength = (evaluated.depthBlur + adjDepth).coerceIn(0f, 1f)
          if (totalStrength <= 0.005f) {
            SelectiveDepthBlurParams(strength = 0f)
          } else {
            val videoCfg = liveClip.videoConfig
            SelectiveDepthBlurParams(
              strength = totalStrength,
              radiusPx540p =
                if (useAdjOverlay) adjStage.depthBlurRadius
                else videoCfg?.depthBlurRadius ?: ColorGradeBounds.DEFAULT_DEPTH_BLUR_RADIUS,
              feather =
                if (useAdjOverlay) adjStage.depthBlurFeather
                else videoCfg?.depthBlurFeather ?: ColorGradeBounds.DEFAULT_DEPTH_BLUR_FEATHER,
              mode =
                if (useAdjOverlay) adjStage.depthBlurMode
                else videoCfg?.depthBlurMode ?: DepthBlurMaskMode.RADIAL,
              focusX = if (useAdjOverlay) adjStage.depthFocusX else evaluated.depthFocusX,
              focusY = if (useAdjOverlay) adjStage.depthFocusY else evaluated.depthFocusY,
              focusRange = if (useAdjOverlay) adjStage.depthFocusRange else evaluated.depthFocusRange,
            )
          }
        }
      }

    val transitionEffect =
      ClipTransitionGlEffect(permanentDynamic = true) { presentationTimeUs ->
        val (snapshot, liveClip, _) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          ClipTransitionVisualState()
        } else {
          val seg =
            activeSegmentSnapshot?.takeIf { it.clipId == liveClip.clipId }
              ?: snapshot.videoSegments.firstOrNull { it.clipId == liveClip.clipId }
          val localPresentationUs =
            if (seg != null && seg.cumulativeStreamStartUs > 0L && presentationTimeUs >= seg.cumulativeStreamStartUs) {
              presentationTimeUs - seg.cumulativeStreamStartUs
            } else {
              presentationTimeUs
            }
          KeyframeMedia3Effects.evaluateTransitionAtPresentationUs(liveClip, localPresentationUs)
        }
      }

    val sharpenZoomEffect =
      AdaptiveSharpenZoomBlurGlEffect(permanentDynamic = true) { presentationTimeUs ->
        val (snapshot, liveClip, offsetMs) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          AdaptiveSharpenZoomBlurParams()
        } else {
          val seg =
            activeSegmentSnapshot?.takeIf { it.clipId == liveClip.clipId }
              ?: snapshot.videoSegments.firstOrNull { it.clipId == liveClip.clipId }
          val timelinePosMs = (seg?.timelineStartMs ?: liveClip.timelineStartMs) + offsetMs
          val evaluated = liveClip.evaluatePropertiesAt(offsetMs)
          val coveringAdjs =
            snapshot.activeAdjustmentClips
              .filter { adj ->
                adj.timelineStartMs < liveClip.timelineEndMs &&
                  adj.timelineEndMs > liveClip.timelineStartMs &&
                  timelinePosMs in adj.timelineStartMs until adj.timelineEndMs
              }
              .mapNotNull { it.adjustmentConfig }
          val mergedAdj =
            snapshot.pausedMergedAdjustmentOverride ?: TimelineRenderPlanner.mergeAdjustmentConfigs(
              configs = coveringAdjs,
              customLutPresets = snapshot.customLutPresets,
            )
          val adjStage = mergedAdj?.let { ColorGradingEngine.extractAdjustmentBaseStage(it) }
          AdaptiveSharpenZoomBlurParams(
            sharpen = ColorGradeBounds.clampSharpen(evaluated.sharpen + (adjStage?.sharpen ?: 0f)),
            radialBlur = ColorGradeBounds.clampRadialBlur(evaluated.radialBlur + (adjStage?.radialBlur ?: 0f)),
          )
        }
      }

    val chromaticGlitchEffect =
      ChromaticGlitchGlEffect(permanentDynamic = true) { presentationTimeUs ->
        val (snapshot, liveClip, offsetMs) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          ChromaticGlitchParams()
        } else {
          val seg =
            activeSegmentSnapshot?.takeIf { it.clipId == liveClip.clipId }
              ?: snapshot.videoSegments.firstOrNull { it.clipId == liveClip.clipId }
          val timelinePosMs = (seg?.timelineStartMs ?: liveClip.timelineStartMs) + offsetMs
          val evaluated = liveClip.evaluatePropertiesAt(offsetMs)
          val coveringAdjs =
            snapshot.activeAdjustmentClips
              .filter { adj ->
                adj.timelineStartMs < liveClip.timelineEndMs &&
                  adj.timelineEndMs > liveClip.timelineStartMs &&
                  timelinePosMs in adj.timelineStartMs until adj.timelineEndMs
              }
              .mapNotNull { it.adjustmentConfig }
          val mergedAdj =
            snapshot.pausedMergedAdjustmentOverride ?: TimelineRenderPlanner.mergeAdjustmentConfigs(
              configs = coveringAdjs,
              customLutPresets = snapshot.customLutPresets,
            )
          val pipeline =
            ColorGradingEngine.buildPipeline(
              videoCfg = liveClip.videoConfig,
              adjustmentCfg = mergedAdj,
              customPresets = snapshot.customLutPresets,
            )
          val adjStage = mergedAdj?.let { ColorGradingEngine.extractAdjustmentBaseStage(it) }
          val lutVignetteFloor =
            (
              (pipeline.clipLutStage.takeIf { it.hasLutApplication }?.let { (it.activeLut?.vignette ?: 0f) * it.lutStrength } ?: 0f) +
                (pipeline.adjustmentLutStage?.takeIf { it.hasLutApplication }?.let { (it.activeLut?.vignette ?: 0f) * it.lutStrength } ?: 0f)
            ).coerceAtLeast(0f)
          ChromaticGlitchParams(
            chromaticAberration =
              ColorGradeBounds.clampChromaticAberration(
                evaluated.chromaticAberration + (adjStage?.chromaticAberration ?: 0f),
              ),
            glitchIntensity =
              ColorGradeBounds.clampGlitchIntensity(
                evaluated.glitchIntensity + (adjStage?.glitchIntensity ?: 0f),
              ),
            vignette =
              ColorGradeBounds.clampVignette(
                (evaluated.vignette + (adjStage?.vignette ?: 0f)).coerceAtLeast(lutVignetteFloor),
              ),
            vignetteRadius =
              ColorGradeBounds.clampVignetteRadius(
                adjStage?.vignetteRadius ?: evaluated.vignetteRadius,
              ),
          )
        }
      }

    val cinematicFinishEffect =
      CinematicFinishGlEffect(permanentDynamic = true) { presentationTimeUs ->
        val (snapshot, liveClip, offsetMs) = resolveDynamicFrameInputs(presentationTimeUs)
        if (snapshot.abBypassEnabled || snapshot.effectsDisabledFallback || liveClip == null) {
          CinematicFinishParams()
        } else {
          val seg =
            activeSegmentSnapshot?.takeIf { it.clipId == liveClip.clipId }
              ?: snapshot.videoSegments.firstOrNull { it.clipId == liveClip.clipId }
          val timelinePosMs = (seg?.timelineStartMs ?: liveClip.timelineStartMs) + offsetMs
          val evaluated = liveClip.evaluatePropertiesAt(offsetMs)
          val coveringAdjs =
            snapshot.activeAdjustmentClips
              .filter { adj ->
                adj.timelineStartMs < liveClip.timelineEndMs &&
                  adj.timelineEndMs > liveClip.timelineStartMs &&
                  timelinePosMs in adj.timelineStartMs until adj.timelineEndMs
              }
              .mapNotNull { it.adjustmentConfig }
          val mergedAdj =
            snapshot.pausedMergedAdjustmentOverride ?: TimelineRenderPlanner.mergeAdjustmentConfigs(
              configs = coveringAdjs,
              customLutPresets = snapshot.customLutPresets,
            )
          val adjStage = mergedAdj?.let { ColorGradingEngine.extractAdjustmentBaseStage(it) }
          CinematicFinishParams(
            filmGrain = ColorGradeBounds.clampFilmGrain(evaluated.filmGrain + (adjStage?.filmGrain ?: 0f)),
            highlightGlow =
              ColorGradeBounds.clampHighlightGlow(
                evaluated.highlightGlow + (adjStage?.highlightGlow ?: 0f),
              ),
          )
        }
      }

    return listOfNotNull(
      cropEffect,
      transformEffect,
      colorEffect,
      depthBlurEffect,
      transitionEffect,
      sharpenZoomEffect,
      chromaticGlitchEffect,
      cinematicFinishEffect,
    )
  }

  internal fun buildLivePreviewEffects(
    timeline: TimelineState,
    videoClips: List<TimelineClip>,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
    atPositionMs: Long? = null,
  ): List<Effect> {
    if (abBypassEnabled) return emptyList()
    val evalPos = atPositionMs ?: timeline.playheadMs
    val activeClip = resolveActiveVideoClipForEffects(videoClips, evalPos) ?: return emptyList()

    val coveringAdjustments =
      resolveCoveringAdjustments(timeline, activeClip, evalPos, customLutPresets)
        .mapNotNull { it.adjustmentConfig }

    val adjustment =
      pausedMergedAdjustmentOverride ?: TimelineRenderPlanner.mergeAdjustmentConfigs(
        configs = coveringAdjustments,
        customLutPresets = customLutPresets,
      )

    val anyHasKeyframes = videoClips.any { it.videoConfig?.keyframes?.isNotEmpty() == true }
    val anyHasAnimatedOpacity =
      videoClips.any { clip ->
        val cfg = clip.videoConfig
        cfg != null && (cfg.opacity < 0.999f || cfg.keyframes.any { it.opacity < 0.999f })
      }

    val anyHasTransition =
      videoClips.any { clip ->
        clip.videoConfig?.transitionIn != null || clip.videoConfig?.transitionOut != null
      }

    return runCatching {
      KeyframeMedia3Effects.buildEffectsWithEvaluator(
        videoCfg = activeClip.videoConfig,
        adjustment = adjustment,
        hasKeyframesOverride = anyHasKeyframes || activeClip.videoConfig?.keyframes?.isNotEmpty() == true,
        hasAnimatedOpacityOverride = anyHasAnimatedOpacity,
        customLutPresets = customLutPresets,
        hasTransitionOverride = anyHasTransition,
        transitionEvaluator =
          if (anyHasTransition) {
            { presentationTimeUs ->
              val seg = activeSegmentSnapshot
              if (seg != null) {
                val localPresentationUs =
                  if (seg.cumulativeStreamStartUs > 0L && presentationTimeUs >= seg.cumulativeStreamStartUs) {
                    presentationTimeUs - seg.cumulativeStreamStartUs
                  } else {
                    presentationTimeUs
                  }
                KeyframeMedia3Effects.evaluateTransitionAtPresentationUs(seg.clip, localPresentationUs)
              } else {
                KeyframeMedia3Effects.evaluateTransitionAtPresentationUs(activeClip, presentationTimeUs)
              }
            }
          } else {
            null
          },
      ) { presentationTimeUs ->
        val seg = activeSegmentSnapshot
        if (seg != null) {
          val localPresentationUs =
            if (seg.cumulativeStreamStartUs > 0L && presentationTimeUs >= seg.cumulativeStreamStartUs) {
              presentationTimeUs - seg.cumulativeStreamStartUs
            } else {
              presentationTimeUs
            }
          KeyframeMedia3Effects.evaluateClipAtPresentationUs(seg.clip, localPresentationUs)
        } else {
          KeyframeMedia3Effects.evaluateClipAtPresentationUs(activeClip, presentationTimeUs)
        }
      }
    }.getOrElse { emptyList() }
  }

  fun beginScrubbing() {
    val activePlayer = exoPlayer ?: primaryAuxPlayer() ?: return
    if (_state.value.isScrubbing) return
    runCatching {
      if (activePlayer.isPlaying) activePlayer.pause()
      exoPlayer?.setSeekParameters(SeekParameters.CLOSEST_SYNC)
      auxTrackPlayers.values.forEach { holder ->
        holder.player?.let { aux ->
          if (aux.isPlaying) aux.pause()
          aux.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
      }
    }.onFailure { err ->
      _state.value = _state.value.copy(uiError = mapThrowableToUiError(err))
      return
    }
    lastScrubDispatchMs = Long.MIN_VALUE
    lastScrubWallClockMs = 0L
    _state.value = _state.value.copy(isScrubbing = true, isPlaying = false)
  }

  fun scrubTo(timelinePositionMs: Long) {
    if (exoPlayer == null && !hasAnyActiveAuxPlayer()) return
    if (!_state.value.isScrubbing) {
      beginScrubbing()
    }
    val profile = lastCompiledParams?.deviceProfile ?: DeviceProfile()
    val minIntervalMs =
      when (profile.tier) {
        DeviceMemoryTier.CONSERVATIVE -> 48L
        DeviceMemoryTier.BALANCED -> 24L
        DeviceMemoryTier.PERFORMANCE -> 12L
      }
    val now = System.currentTimeMillis()
    val clamped = timelinePositionMs.coerceAtLeast(0L)
    val boundaryChanged = hasLiveEffectBoundaryOrConfigChanged(clamped)
    if (
      !boundaryChanged &&
      lastScrubDispatchMs != Long.MIN_VALUE &&
      abs(clamped - lastScrubDispatchMs) < 350L &&
      (now - lastScrubWallClockMs) < minIntervalMs
    ) {
      return
    }
    lastScrubDispatchMs = clamped
    lastScrubWallClockMs = now
    resumePositionMs = clamped
    pausedRefreshJob?.cancel()
    val scrubGen = scrubGeneration.incrementAndGet()
    runCatching {
      val primary = exoPlayer
      if (scrubGen != scrubGeneration.get()) return
      if (primary != null && currentSegments.isNotEmpty()) {
        syncLiveEffectsIfBoundaryChanged(clamped, forcePausedRefresh = false)
        seekInternal(primary, clamped, useClosestSync = true)
      } else {
        seekAuxAudioTo(clamped, useClosestSync = true)
      }
    }.onFailure { err ->
      _state.value = _state.value.copy(uiError = mapThrowableToUiError(err))
    }
  }

  fun endScrubbing(finalTimelinePositionMs: Long) {
    if (exoPlayer == null && !hasAnyActiveAuxPlayer()) return
    val clamped = finalTimelinePositionMs.coerceAtLeast(0L)
    lastScrubDispatchMs = Long.MIN_VALUE
    resumePositionMs = clamped
    runCatching {
      exoPlayer?.setSeekParameters(SeekParameters.EXACT)
      auxTrackPlayers.values.forEach { it.player?.setSeekParameters(SeekParameters.EXACT) }
      val primary = exoPlayer
      if (primary != null && currentSegments.isNotEmpty()) {
        syncLiveEffectsIfBoundaryChanged(clamped, forcePausedRefresh = false)
        seekInternal(primary, clamped, useClosestSync = false)
      } else {
        seekAuxAudioTo(clamped, useClosestSync = false)
      }
    }.onFailure { err ->
      _state.value = _state.value.copy(uiError = mapThrowableToUiError(err))
    }
    _state.value = _state.value.copy(isScrubbing = false)
  }

  fun seekTo(timelinePositionMs: Long) {
    if (exoPlayer == null && !hasAnyActiveAuxPlayer()) return
    val clamped = timelinePositionMs.coerceAtLeast(0L)
    resumePositionMs = clamped
    val closest = _state.value.isScrubbing
    runCatching {
      val primary = exoPlayer
      if (primary != null && currentSegments.isNotEmpty()) {
        syncLiveEffectsIfBoundaryChanged(clamped, forcePausedRefresh = false)
        seekInternal(primary, clamped, useClosestSync = closest)
      } else {
        seekAuxAudioTo(clamped, useClosestSync = closest)
      }
    }.onFailure { err ->
      _state.value = _state.value.copy(uiError = mapThrowableToUiError(err))
    }
  }

  /**
   * Immediately synchronizes active clip/adjustment/LUT parameters and forces a visible frame
   * decode when the player is paused, so slider drags, keyframe edits, and boundary changes
   * reflect at once without waiting for playback or a periodic UI ticker.
   */
  fun refreshPausedPreviewAt(
    timelinePositionMs: Long,
    activeVideoClip: TimelineClip? = null,
    activeAdjustmentClip: TimelineClip? = null,
    customLutPresets: List<LutPreset>? = null,
  ) {
    val player = exoPlayer ?: return
    if (player.isPlaying || _state.value.isScrubbing || currentSegments.isEmpty()) return
    val compiled = lastCompiledParams ?: return
    val clampedPos = timelinePositionMs.coerceAtLeast(0L)

    var updatedTimeline = compiled.timeline
    if (activeVideoClip != null && activeVideoClip.kind == ClipKind.VIDEO) {
      val existingClip = currentVideoClipsSnapshot.firstOrNull { it.clipId == activeVideoClip.clipId }
      if (existingClip != null && existingClip.videoConfig != activeVideoClip.videoConfig) {
        currentVideoClipsSnapshot =
          currentVideoClipsSnapshot.map { clip ->
            if (clip.clipId == activeVideoClip.clipId) {
              clip.copy(videoConfig = activeVideoClip.videoConfig)
            } else {
              clip
            }
          }
        currentSegments =
          currentSegments.map { seg ->
            if (seg.clipId == activeVideoClip.clipId) {
              seg.copy(clip = seg.clip.copy(videoConfig = activeVideoClip.videoConfig))
            } else {
              seg
            }
          }
        if (activeSegmentSnapshot?.clipId == activeVideoClip.clipId) {
          activeSegmentSnapshot = currentSegments.firstOrNull { it.clipId == activeVideoClip.clipId }
        }
        updatedTimeline =
          updatedTimeline.copy(
            clips =
              updatedTimeline.clips.map { clip ->
                if (clip.clipId == activeVideoClip.clipId) {
                  clip.copy(videoConfig = activeVideoClip.videoConfig)
                } else {
                  clip
                }
              },
          )
      }
    }

    val nextPresets = customLutPresets ?: compiled.customLutPresets
    val activeClipAtPos = resolveActiveVideoClipForEffects(currentVideoClipsSnapshot, clampedPos)
    val coveringAdjustments =
      if (activeClipAtPos != null) {
        resolveCoveringAdjustments(updatedTimeline, activeClipAtPos, clampedPos, nextPresets)
      } else {
        emptyList()
      }
    if (activeAdjustmentClip != null && activeAdjustmentClip.kind == ClipKind.ADJUSTMENT) {
      if (coveringAdjustments.size > 1 &&
        clampedPos in activeAdjustmentClip.timelineStartMs until activeAdjustmentClip.timelineEndMs
      ) {
        pausedMergedAdjustmentOverride = activeAdjustmentClip.adjustmentConfig
      } else {
        pausedMergedAdjustmentOverride = null
        val existingAdj = updatedTimeline.clips.firstOrNull { it.clipId == activeAdjustmentClip.clipId }
        if (existingAdj != null && existingAdj.adjustmentConfig != activeAdjustmentClip.adjustmentConfig) {
          updatedTimeline =
            updatedTimeline.copy(
              clips =
                updatedTimeline.clips.map { clip ->
                  if (clip.clipId == activeAdjustmentClip.clipId) {
                    clip.copy(adjustmentConfig = activeAdjustmentClip.adjustmentConfig)
                  } else {
                    clip
                  }
                },
            )
        }
      }
    } else {
      pausedMergedAdjustmentOverride = null
    }

    if (updatedTimeline !== compiled.timeline || nextPresets != compiled.customLutPresets) {
      lastCompiledParams = compiled.copy(timeline = updatedTimeline, customLutPresets = nextPresets)
    }

    resumePositionMs = clampedPos
    refreshLiveFxSnapshot(updatedTimeline, currentVideoClipsSnapshot, currentSegments, nextPresets)
    scheduleAsyncLutWarmup(updatedTimeline, currentVideoClipsSnapshot, nextPresets)
    val effectsSeeked = syncLiveEffectsIfBoundaryChanged(clampedPos, forcePausedRefresh = true)
    if (!effectsSeeked && player.playbackState != Player.STATE_IDLE) {
      val currentPos = resolveCurrentPositionMsInternal(syncEffects = false)
      if (abs(currentPos - clampedPos) > 15L) {
        runCatching {
          seekInternal(player, clampedPos, useClosestSync = false)
        }
      }
    }
  }

  fun togglePlayPause() {
    if (!_state.value.hasPlayableMedia) return
    val primary = exoPlayer?.takeIf { currentSegments.isNotEmpty() }
    val firstAux = primaryAuxPlayer()
    val master = primary ?: firstAux ?: return

    runCatching {
      if (master.playbackState == Player.STATE_ENDED) {
        seekTo(0L)
      }
      if (master.isPlaying || hasAnyAuxPlaying()) {
        primary?.pause()
        pauseAllAuxPlayers()
      } else {
        val posMs = currentPositionMs()
        val primaryReady = primary == null || primary.playbackState == Player.STATE_READY
        primary?.setSeekParameters(SeekParameters.DEFAULT)
        auxTrackPlayers.values.forEach { holder ->
          val aux = holder.player
          if (aux != null && holder.segments.isNotEmpty() && posMs < holder.totalTimelineMs) {
            aux.setSeekParameters(SeekParameters.DEFAULT)
            seekHolderTo(holder, posMs, useClosestSync = false)
            if (primaryReady) {
              aux.play()
            }
          }
        }
        primary?.play()
      }
    }.onFailure { err ->
      _state.value = _state.value.copy(isPlaying = false, uiError = mapThrowableToUiError(err))
    }
  }

  fun setLoopEnabled(enabled: Boolean) {
    loopEnabledPreference = enabled
    val mode = if (enabled) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
    runCatching {
      exoPlayer?.repeatMode = mode
      auxTrackPlayers.values.forEach { it.player?.repeatMode = mode }
    }
    _state.value = _state.value.copy(isLoopEnabled = enabled)
  }

  fun toggleLoop(): Boolean {
    val next = !loopEnabledPreference
    setLoopEnabled(next)
    return next
  }

  fun pausePlayback() {
    val currentPos = currentPositionMs()
    resumePositionMs = currentPos
    runCatching {
      exoPlayer?.let { player ->
        if (player.isPlaying) player.pause()
      }
      pauseAllAuxPlayers()
    }
    _state.value = _state.value.copy(isPlaying = false, isScrubbing = false)
  }

  fun retryLastPreview() {
    val request = lastCompiledParams
    effectsDisabledFallback = false
    attemptedRecoveryKeys.clear()
    autoRecoveryAttemptsForRequest = 0
    _state.value = _state.value.copy(uiError = null, statusNote = null, diagnosticNotice = null)
    if (request == null) return
    loadTimelinePreview(
      timeline = request.timeline,
      assets = request.assets,
      projectRootDir = request.projectRootDir,
      renderSettings = request.renderSettings,
      deviceProfile = request.deviceProfile,
      customLutPresets = request.customLutPresets,
      resetEffectsFallback = true,
    )
  }

  fun clearError() {
    _state.value = _state.value.copy(uiError = null, statusNote = null, diagnosticNotice = null)
  }

  fun currentPositionMs(): Long = resolveCurrentPositionMsInternal(syncEffects = true)

  private fun resolveCurrentPositionMsInternal(syncEffects: Boolean): Long {
    val primary = exoPlayer
    if (primary != null && currentSegments.isNotEmpty()) {
      return runCatching {
        if (primary.isPlaying) {
          val nowNs = System.nanoTime()
          if (lastPreviewTickNs > 0L) {
            val deltaMs = (nowNs - lastPreviewTickNs).toFloat() / 1_000_000f
            if (deltaMs in 2f..500f) {
              val activeFps = activeSegmentSnapshot?.clip?.let { 30 } ?: 30
              EngineTelemetryTracker.recordPreviewFrame(deltaMs, activeFps)
            }
          }
          lastPreviewTickNs = nowNs
        } else {
          lastPreviewTickNs = 0L
        }
        val windowIdx = primary.currentMediaItemIndex
        val seg = currentSegments.firstOrNull { it.windowIndex == windowIdx }
        if (seg != null) {
          val sourcePos = primary.currentPosition.coerceAtLeast(0L)
          val timelineOffset = sourceOffsetToTimelineOffset(sourcePos, seg)
          val masterTimelineMs = (seg.timelineStartMs + timelineOffset).coerceAtMost(seg.timelineEndMs)
          if (syncEffects && !_state.value.isScrubbing) {
            syncLiveEffectsIfBoundaryChanged(masterTimelineMs, forcePausedRefresh = !primary.isPlaying)
          }
          if (seg.speedCurve.size >= 2 && primary.isPlaying) {
            val targetSpeed = resolveVideoPlaybackSpeed(seg, sourcePos)
            val currentParamSpeed = primary.playbackParameters.speed
            if (abs(currentParamSpeed - targetSpeed) > 0.04f) {
              runCatching {
                primary.setPlaybackParameters(buildPlaybackParameters(targetSpeed, seg.preserveAudioPitch))
              }
            }
          }
          syncAuxPlayerDriftIfNeeded(masterTimelineMs, isPrimaryPlaying = primary.isPlaying)
          masterTimelineMs
        } else {
          val gap = currentVideoGaps.firstOrNull { it.windowIndex == windowIdx }
          if (gap != null) {
            val masterTimelineMs =
              (gap.timelineStartMs + primary.currentPosition.coerceAtLeast(0L)).coerceAtMost(gap.timelineEndMs)
            syncAuxPlayerDriftIfNeeded(masterTimelineMs, isPrimaryPlaying = primary.isPlaying)
            masterTimelineMs
          } else {
            primary.currentPosition.coerceAtLeast(0L)
          }
        }
      }.getOrDefault(resumePositionMs)
    }

    val firstHolder = auxTrackPlayers.values.firstOrNull { it.player != null && it.segments.isNotEmpty() }
    val aux = firstHolder?.player
    if (aux != null) {
      return runCatching {
        val windowIdx = aux.currentMediaItemIndex
        val seg = firstHolder.segments.firstOrNull { it.windowIndex == windowIdx }
        val masterMs =
          if (seg != null) {
            val sourcePos = aux.currentPosition.coerceAtLeast(0L)
            val timelineOffset = audioSourceOffsetToTimelineOffset(sourcePos, seg)
            (seg.timelineStartMs + timelineOffset).coerceAtMost(seg.timelineEndMs)
          } else {
            val gap = firstHolder.gaps.firstOrNull { it.windowIndex == windowIdx }
            if (gap != null) {
              (gap.timelineStartMs + aux.currentPosition.coerceAtLeast(0L)).coerceAtMost(gap.timelineEndMs)
            } else {
              aux.currentPosition.coerceAtLeast(0L)
            }
          }
        if (aux.isPlaying) {
          syncAuxPlayerDriftIfNeeded(masterMs, isPrimaryPlaying = true, masterAuxTrackId = firstHolder.trackId)
        }
        masterMs
      }.getOrDefault(resumePositionMs)
    }

    return resumePositionMs
  }

  private fun syncAuxPlayerDriftIfNeeded(
    masterTimelineMs: Long,
    isPrimaryPlaying: Boolean,
    masterAuxTrackId: String? = null,
  ) {
    for (holder in auxTrackPlayers.values) {
      if (holder.trackId == masterAuxTrackId) continue
      val aux = holder.player ?: continue
      if (holder.segments.isEmpty()) continue
      if (!isPrimaryPlaying || masterTimelineMs >= holder.totalTimelineMs) {
        if (aux.isPlaying && masterTimelineMs >= holder.totalTimelineMs) {
          runCatching { aux.pause() }
        }
        continue
      }
      if (!aux.isPlaying) {
        seekHolderTo(holder, masterTimelineMs, useClosestSync = false)
        runCatching { aux.play() }
        continue
      }
      val auxWindowIdx = aux.currentMediaItemIndex
      val auxSeg = holder.segments.firstOrNull { it.windowIndex == auxWindowIdx }
      if (auxSeg != null && auxSeg.speedCurve.size >= 2) {
        val auxSourcePos = aux.currentPosition.coerceAtLeast(0L)
        val targetSpeed = resolveAudioPlaybackSpeed(auxSeg, auxSourcePos)
        if (abs(aux.playbackParameters.speed - targetSpeed) > 0.04f) {
          runCatching {
            aux.setPlaybackParameters(buildPlaybackParameters(targetSpeed, auxSeg.preserveAudioPitch))
          }
        }
      }
      val auxTimelineMs =
        auxSeg?.let { seg ->
          val offset = audioSourceOffsetToTimelineOffset(aux.currentPosition.coerceAtLeast(0L), seg)
          (seg.timelineStartMs + offset).coerceAtMost(seg.timelineEndMs)
        } ?: holder.gaps.firstOrNull { it.windowIndex == auxWindowIdx }?.let { gap ->
          (gap.timelineStartMs + aux.currentPosition.coerceAtLeast(0L)).coerceAtMost(gap.timelineEndMs)
        } ?: continue

      val nowMs = SystemClock.elapsedRealtime()
      if (
        abs(auxTimelineMs - masterTimelineMs) > A_V_SYNC_DRIFT_THRESHOLD_MS &&
        (nowMs - holder.lastResyncWallClockMs) >= AUX_RESYNC_COOLDOWN_MS
      ) {
        holder.lastResyncWallClockMs = nowMs
        seekHolderTo(holder, masterTimelineMs, useClosestSync = false)
      }
    }
  }

  /**
   * Releases ExoPlayer and hardware decoders on `ON_DESTROY` while keeping compiled metadata
   * so configuration changes / rotation can restore preview position seamlessly.
   */
  fun release() {
    pausedRefreshJob?.cancel()
    pausedRefreshJob = null
    resumePositionMs = currentPositionMs()
    detachLifecycle()
    releasePlayerOnly()
    attachedEffectsDisabledFallback = null
    attachedHighpPrecision = null
    attachedCropSignature = null
    currentSegments = emptyList()
    currentVideoGaps = emptyList()
    currentAudioSegments = emptyList()
    currentAudioGaps = emptyList()
    auxTotalTimelineMs = 0L
    _state.value =
      PreviewPlayerState(
        isLoopEnabled = loopEnabledPreference,
        effectsDisabledFallback = effectsDisabledFallback,
      )
  }

  /**
   * Permanent cleanup invoked when the owning [androidx.lifecycle.ViewModel] is cleared.
   */
  fun disposePermanently() {
    pausedRefreshJob?.cancel()
    pausedRefreshJob = null
    controllerJob.cancel()
    lastCompiledParams = null
    lastMediaSignature = ""
    lastStructuralMediaSignature = ""
    pausedMergedAdjustmentOverride = null
    attemptedRecoveryKeys.clear()
    autoRecoveryAttemptsForRequest = 0
    resumePositionMs = 0L
    loopEnabledPreference = false
    effectsDisabledFallback = false
    attachedEffectsDisabledFallback = null
    attachedHighpPrecision = null
    attachedCropSignature = null
    release()
  }

  private fun releasePlayerOnly() {
    runCatching {
      exoPlayer?.stop()
      exoPlayer?.clearVideoSurface()
      exoPlayer?.release()
    }
    auxTrackPlayers.values.forEach { holder ->
      runCatching {
        holder.processor.updateContext(null)
        holder.player?.stop()
        holder.player?.release()
      }
    }
    auxTrackPlayers.clear()
    exoPlayer = null
  }

  private fun seekInternal(
    player: ExoPlayer,
    timelinePositionMs: Long,
    useClosestSync: Boolean,
  ) {
    val clamped = timelinePositionMs.coerceAtLeast(0L)
    seekAuxAudioTo(clamped, useClosestSync = useClosestSync)

    val segments = currentSegments
    val gaps = currentVideoGaps
    if (segments.isEmpty() && gaps.isEmpty()) {
      player.seekTo(clamped)
      return
    }

    val matchGap = gaps.firstOrNull { clamped in it.timelineStartMs until it.timelineEndMs }
    if (matchGap != null) {
      activeSegmentSnapshot = null
      previewAudioProcessor.updateContext(null)
      runCatching { player.setPlaybackParameters(PlaybackParameters.DEFAULT) }
      player.setSeekParameters(if (useClosestSync) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
      player.seekTo(matchGap.windowIndex, (clamped - matchGap.timelineStartMs).coerceAtLeast(0L))
      return
    }

    val match =
      segments.firstOrNull { clamped in it.timelineStartMs until it.timelineEndMs }
        ?: segments.lastOrNull { clamped >= it.timelineStartMs }
        ?: segments.first()

    val offsetInClipMs =
      (clamped - match.timelineStartMs).coerceIn(0L, (match.timelineEndMs - match.timelineStartMs).coerceAtLeast(0L))
    val targetWindowPos = timelineOffsetToSourceOffset(offsetInClipMs, match)
    val activeSpeed = resolveVideoPlaybackSpeed(match, targetWindowPos)
    activeSegmentSnapshot = match
    previewAudioProcessor.updateContext(match.audioContext.copy(anchorClipOffsetMs = offsetInClipMs))
    runCatching {
      player.setPlaybackParameters(buildPlaybackParameters(activeSpeed, match.preserveAudioPitch))
    }
    player.setSeekParameters(if (useClosestSync) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
    player.seekTo(match.windowIndex, targetWindowPos)
  }

  private fun seekAuxAudioTo(
    timelinePositionMs: Long,
    useClosestSync: Boolean,
  ) {
    auxTrackPlayers.values.forEach { holder ->
      seekHolderTo(holder, timelinePositionMs, useClosestSync)
    }
  }

  private fun seekHolderTo(
    holder: AuxAudioTrackPlayer,
    timelinePositionMs: Long,
    useClosestSync: Boolean,
  ) {
    val aux = holder.player ?: return
    val segments = holder.segments
    val gaps = holder.gaps
    if (segments.isEmpty() && gaps.isEmpty()) return

    val clamped = timelinePositionMs.coerceAtLeast(0L)
    if (clamped >= holder.totalTimelineMs && holder.totalTimelineMs > 0L) {
      holder.processor.updateContext(null)
      if (aux.isPlaying) runCatching { aux.pause() }
      return
    }

    val matchGap = gaps.firstOrNull { clamped in it.timelineStartMs until it.timelineEndMs }
    if (matchGap != null) {
      holder.processor.updateContext(null)
      runCatching { aux.setPlaybackParameters(PlaybackParameters.DEFAULT) }
      aux.setSeekParameters(if (useClosestSync) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
      aux.seekTo(matchGap.windowIndex, (clamped - matchGap.timelineStartMs).coerceAtLeast(0L))
      return
    }

    val match =
      segments.firstOrNull { clamped in it.timelineStartMs until it.timelineEndMs }
        ?: segments.lastOrNull { clamped >= it.timelineStartMs }
        ?: segments.first()

    val offsetInClipMs =
      (clamped - match.timelineStartMs).coerceIn(0L, (match.timelineEndMs - match.timelineStartMs).coerceAtLeast(0L))
    val targetWindowPos = audioTimelineOffsetToSourceOffset(offsetInClipMs, match)
    val activeSpeed = resolveAudioPlaybackSpeed(match, targetWindowPos)
    holder.processor.updateContext(match.audioContext.copy(anchorClipOffsetMs = offsetInClipMs))
    runCatching {
      aux.setPlaybackParameters(buildPlaybackParameters(activeSpeed, match.preserveAudioPitch))
    }
    aux.setSeekParameters(if (useClosestSync) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
    aux.seekTo(match.windowIndex, targetWindowPos)
  }

  private fun buildPlaybackParameters(speed: Float, preservePitch: Boolean): PlaybackParameters {
    val safeSpeed = speed.coerceIn(0.25f, 4.0f)
    val pitch = if (preservePitch) 1.0f else safeSpeed
    return PlaybackParameters(safeSpeed, pitch)
  }

  private fun resolveVideoPlaybackSpeed(seg: TimelinePlaybackSegment, sourceOffsetMs: Long): Float =
    if (seg.speedCurve.size >= 2 && seg.sourceSpanMs > 0L) {
      SpeedCurveEngine.instantaneousSpeedAtSourceMs(sourceOffsetMs, seg.sourceSpanMs, seg.speed, seg.speedCurve)
    } else {
      seg.speed.coerceIn(0.25f, 4.0f)
    }

  private fun resolveAudioPlaybackSpeed(seg: AudioPlaybackSegment, sourceOffsetMs: Long): Float =
    if (seg.speedCurve.size >= 2 && seg.sourceSpanMs > 0L) {
      SpeedCurveEngine.instantaneousSpeedAtSourceMs(sourceOffsetMs, seg.sourceSpanMs, seg.speed, seg.speedCurve)
    } else {
      seg.speed.coerceIn(0.25f, 4.0f)
    }

  private fun sourceOffsetToTimelineOffset(sourceOffsetMs: Long, seg: TimelinePlaybackSegment): Long =
    if (seg.speedCurve.size >= 2 && seg.sourceSpanMs > 0L) {
      SpeedCurveEngine.sourceOffsetMsToTimelineMs(sourceOffsetMs, seg.sourceSpanMs, seg.speed, seg.speedCurve)
        .coerceIn(0L, seg.clip.durationMs)
    } else {
      (sourceOffsetMs.coerceAtLeast(0L) / seg.speed.coerceIn(0.25f, 4.0f).toDouble())
        .roundToLong()
        .coerceIn(0L, seg.clip.durationMs)
    }

  private fun timelineOffsetToSourceOffset(timelineOffsetMs: Long, seg: TimelinePlaybackSegment): Long =
    if (seg.speedCurve.size >= 2 && seg.sourceSpanMs > 0L) {
      SpeedCurveEngine.timelineOffsetMsToSourceMs(timelineOffsetMs, seg.sourceSpanMs, seg.speed, seg.speedCurve)
        .coerceAtLeast(0L)
    } else {
      (timelineOffsetMs * seg.speed.coerceIn(0.25f, 4.0f)).roundToLong().coerceAtLeast(0L)
    }

  private fun audioSourceOffsetToTimelineOffset(sourceOffsetMs: Long, seg: AudioPlaybackSegment): Long =
    if (seg.speedCurve.size >= 2 && seg.sourceSpanMs > 0L) {
      SpeedCurveEngine.sourceOffsetMsToTimelineMs(sourceOffsetMs, seg.sourceSpanMs, seg.speed, seg.speedCurve)
        .coerceIn(0L, seg.clip.durationMs)
    } else {
      (sourceOffsetMs.coerceAtLeast(0L) / seg.speed.coerceIn(0.25f, 4.0f).toDouble())
        .roundToLong()
        .coerceIn(0L, seg.clip.durationMs)
    }

  private fun audioTimelineOffsetToSourceOffset(timelineOffsetMs: Long, seg: AudioPlaybackSegment): Long =
    if (seg.speedCurve.size >= 2 && seg.sourceSpanMs > 0L) {
      SpeedCurveEngine.timelineOffsetMsToSourceMs(timelineOffsetMs, seg.sourceSpanMs, seg.speed, seg.speedCurve)
        .coerceAtLeast(0L)
    } else {
      (timelineOffsetMs * seg.speed.coerceIn(0.25f, 4.0f)).roundToLong().coerceAtLeast(0L)
    }

  private fun hasAvailableProxyFallback(request: LastCompileRequest): Boolean =
    request.assets.any { asset ->
      val proxyPath = asset.proxyRelativePath?.takeIf { it.isNotBlank() } ?: return@any false
      val proxyFile = File(request.projectRootDir, proxyPath)
      proxyFile.exists() && proxyFile.canRead() && proxyFile.length() > 0L
    }

  internal fun handlePlaybackException(error: PlaybackException) {
    val uiError = mapPlaybackExceptionToUiError(error)
    val currentReq = lastCompiledParams
    val canRetryAutomatically = autoRecoveryAttemptsForRequest < MAX_AUTO_RECOVERY_ATTEMPTS

    // Fallback 1: If GL VideoFrameProcessor failed (common on HDR / 10-bit surfaces), retry without GL effects
    val hdrKey = "hdr_fallback:$lastMediaSignature"
    if (
      canRetryAutomatically &&
      uiError.kind == MediaUiErrorKind.HDR_COMPATIBILITY_FALLBACK &&
      !effectsDisabledFallback &&
      currentReq != null &&
      attemptedRecoveryKeys.add(hdrKey)
    ) {
      autoRecoveryAttemptsForRequest++
      effectsDisabledFallback = true
      loadTimelinePreview(
        timeline = currentReq.timeline,
        assets = currentReq.assets,
        projectRootDir = currentReq.projectRootDir,
        renderSettings = currentReq.renderSettings,
        deviceProfile = currentReq.deviceProfile,
        customLutPresets = currentReq.customLutPresets,
      )
      return
    }

    // Fallback 2: If HDR/high-res or decoder failed and real proxy files exist on disk, retry with proxies
    val proxyKey = "proxy_fallback:$lastMediaSignature"
    if (
      canRetryAutomatically &&
      uiError.kind == MediaUiErrorKind.UNSUPPORTED_FORMAT_OR_DECODER &&
      currentReq != null &&
      !currentReq.renderSettings.useProxiesForPreview &&
      hasAvailableProxyFallback(currentReq) &&
      attemptedRecoveryKeys.add(proxyKey)
    ) {
      autoRecoveryAttemptsForRequest++
      effectsDisabledFallback = true
      loadTimelinePreview(
        timeline = currentReq.timeline,
        assets = currentReq.assets,
        projectRootDir = currentReq.projectRootDir,
        renderSettings = currentReq.renderSettings.copy(useProxiesForPreview = true),
        deviceProfile = currentReq.deviceProfile,
        customLutPresets = currentReq.customLutPresets,
      )
      _state.value =
        _state.value.copy(
          diagnosticNotice =
            PlaybackDiagnosticNotice(
              message = "Decodificador saturado: cambiado automáticamente a modo proxy compatible.",
              isMemoryAdjusted = true,
              isHdrProtected = true,
            ),
        )
      return
    }

    _state.value =
      _state.value.copy(
        isPlaying = false,
        isScrubbing = false,
        statusNote = uiError.detail,
        uiError = uiError,
      )
  }

  private data class ResolvedPreviewSource(
    val uri: Uri,
    val isProxy: Boolean,
    val isHdrOrHighResProtected: Boolean,
  )

  private fun resolveSafePreviewUri(
    asset: MediaAsset,
    projectRootDir: File,
    renderSettings: RenderSettings,
    deviceProfile: DeviceProfile,
  ): ResolvedPreviewSource? {
    val shouldPreferProxy =
      renderSettings.useProxiesForPreview ||
        (asset.fingerprint.isHdr && deviceProfile.tier != DeviceMemoryTier.PERFORMANCE) ||
        (asset.fingerprint.isHighResolution && deviceProfile.tier == DeviceMemoryTier.CONSERVATIVE)

    val isProtected = asset.fingerprint.isHdr || asset.fingerprint.isHighResolution

    if (shouldPreferProxy && !asset.proxyRelativePath.isNullOrBlank()) {
      val proxyFile = File(projectRootDir, asset.proxyRelativePath)
      if (proxyFile.exists() && proxyFile.canRead() && proxyFile.length() > 0L) {
        return ResolvedPreviewSource(
          uri = Uri.fromFile(proxyFile),
          isProxy = true,
          isHdrOrHighResProtected = isProtected,
        )
      }
    }

    val localPath = asset.relativePath.trim()
    if (localPath.isNotEmpty()) {
      val localFile = File(localPath).let { if (it.isAbsolute) it else File(projectRootDir, localPath) }
      if (localFile.exists() && localFile.canRead() && localFile.length() > 0L) {
        return ResolvedPreviewSource(
          uri = Uri.fromFile(localFile),
          isProxy = false,
          isHdrOrHighResProtected = isProtected,
        )
      }
    }

    val extUri = asset.externalSourceUri?.trim()
    if (!extUri.isNullOrBlank()) {
      val parsedUri = Uri.parse(extUri)
      val scheme = parsedUri.scheme?.lowercase(Locale.US)
      if (scheme == ContentResolver.SCHEME_CONTENT || scheme == ContentResolver.SCHEME_FILE) {
        if (scheme == ContentResolver.SCHEME_FILE) {
          val extFile = parsedUri.path?.let { File(it) }
          if (extFile == null || !extFile.exists() || !extFile.canRead() || extFile.length() <= 0L) {
            return null
          }
        }
        tryPersistContentUriPermission(parsedUri)
        return ResolvedPreviewSource(
          uri = parsedUri,
          isProxy = false,
          isHdrOrHighResProtected = isProtected,
        )
      }
    }
    return null
  }

  private fun tryPersistContentUriPermission(uri: Uri) {
    if (!ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) return
    runCatching {
      context.contentResolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
    }.onFailure { err ->
      Log.d(TAG, "Persistable permission unavailable for fallback URI $uri: ${err.message}")
    }
  }

  private fun resolveMediaMimeType(
    asset: MediaAsset,
    uri: Uri,
    isImage: Boolean,
  ): String? {
    val fpMime =
      asset.fingerprint.mimeType
        .trim()
        .lowercase(Locale.US)
        .takeIf { it.isNotBlank() && it != "application/octet-stream" && !it.endsWith("/*") }
    if (fpMime != null) {
      if (!isImage || fpMime.startsWith("image/")) {
        return fpMime
      }
    }
    val candidates = listOfNotNull(uri.lastPathSegment, asset.relativePath, asset.displayName)
    for (name in candidates) {
      val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
      if (ext.isNotBlank() && ext != name.lowercase(Locale.US)) {
        val mapped =
          when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "avif" -> "image/avif"
            "bmp" -> "image/bmp"
            "gif" -> "image/gif"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "3gp" -> "video/3gpp"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a", "aac" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
          }
        if (mapped != null) return mapped
      }
    }
    if (ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) {
      val resolved = runCatching { context.contentResolver.getType(uri) }.getOrNull()
      if (!resolved.isNullOrBlank() && !resolved.endsWith("/*")) return resolved
    }
    return when {
      isImage -> "image/png"
      asset.type == MediaType.AUDIO -> "audio/mp4"
      else -> "video/mp4"
    }
  }

  companion object {
    private const val TAG = "PreviewPlayerController"
    private const val A_V_SYNC_DRIFT_THRESHOLD_MS = 110L
    private const val AUX_RESYNC_COOLDOWN_MS = 450L
    private const val MAX_AUTO_RECOVERY_ATTEMPTS = 2

    fun buildLoadControlForProfile(profile: DeviceProfile): DefaultLoadControl {
      val (minBufferMs, maxBufferMs) =
        when (profile.tier) {
          DeviceMemoryTier.CONSERVATIVE -> 1_500 to 4_000
          DeviceMemoryTier.BALANCED -> 2_500 to 8_000
          DeviceMemoryTier.PERFORMANCE -> 5_000 to 15_000
        }
      return DefaultLoadControl.Builder()
        .setBufferDurationsMs(
          minBufferMs,
          maxBufferMs,
          /* bufferForPlaybackMs = */ 500,
          /* bufferForPlaybackAfterRebufferMs = */ 1_000,
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()
    }

    fun mapPlaybackExceptionToUiError(error: PlaybackException): MediaUiError =
      mapPlaybackErrorCodeToUiError(
        errorCode = error.errorCode,
        errorCodeName = error.errorCodeName,
        cause = error.cause,
      )

    fun mapPlaybackErrorCodeToUiError(
      errorCode: Int,
      errorCodeName: String = "",
      cause: Throwable? = null,
    ): MediaUiError {
      if (cause is OutOfMemoryError) {
        return MediaUiError(
          kind = MediaUiErrorKind.MEMORY_PRESSURE_ADJUSTED,
          title = "Límite de memoria alcanzado",
          detail = "Reduce la calidad de vista previa a 360p o genera proxies para liberar RAM.",
        )
      }
      return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, ->
          MediaUiError(
            kind = MediaUiErrorKind.FILE_UNAVAILABLE,
            title = "Archivo multimedia inaccesible",
            detail =
              if (errorCodeName.isNotBlank()) {
                "No se puede leer el clip desde almacenamiento ($errorCodeName)."
              } else {
                "No se puede leer el clip desde almacenamiento."
              },
          )

        PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED,
        PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED, ->
          MediaUiError(
            kind = MediaUiErrorKind.HDR_COMPATIBILITY_FALLBACK,
            title = "Compatibilidad HDR / GPU",
            detail = "El procesador de video no toleró los efectos sobre este formato; usa modo proxy si persiste.",
          )

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, ->
          MediaUiError(
            kind = MediaUiErrorKind.UNSUPPORTED_FORMAT_OR_DECODER,
            title = "Formato o decodificador no soportado",
            detail = "El decodificador de hardware rechazó este clip (prueba generar proxies 540p).",
          )

        else ->
          MediaUiError(
            kind = MediaUiErrorKind.PLAYBACK_GENERAL,
            title = "Error de reproducción",
            detail = "No se pudo reproducir el video seleccionado.",
          )
      }
    }

    fun mapThrowableToUiError(t: Throwable): MediaUiError =
      when (t) {
        is OutOfMemoryError ->
          MediaUiError(
            kind = MediaUiErrorKind.MEMORY_PRESSURE_ADJUSTED,
            title = "Límite de memoria alcanzado",
            detail = "Reduce la calidad de vista previa a 360p o genera proxies para liberar RAM.",
          )
        is SecurityException ->
          MediaUiError(
            kind = MediaUiErrorKind.FILE_UNAVAILABLE,
            title = "Acceso al archivo denegado",
            detail = "Vuelve a seleccionar el video desde Medios para renovar el acceso.",
          )
        is FileNotFoundException ->
          MediaUiError(
            kind = MediaUiErrorKind.FILE_UNAVAILABLE,
            title = "Archivo multimedia no encontrado",
            detail = t.message?.takeIf { it.isNotBlank() } ?: "No se encontró el archivo del clip para reproducir.",
          )
        is IllegalArgumentException,
        is IllegalStateException,
        is UnsupportedOperationException,
        is IOException, -> {
          val rawMsg = t.message?.takeIf { it.isNotBlank() }
          val isDecodeOrFormat =
            t is IllegalArgumentException ||
              t is UnsupportedOperationException ||
              rawMsg?.contains("mime", ignoreCase = true) == true ||
              rawMsg?.contains("image", ignoreCase = true) == true ||
              rawMsg?.contains("format", ignoreCase = true) == true ||
              rawMsg?.contains("extractor", ignoreCase = true) == true ||
              rawMsg?.contains("codec", ignoreCase = true) == true ||
              rawMsg?.contains("decoder", ignoreCase = true) == true
          if (isDecodeOrFormat) {
            MediaUiError(
              kind = MediaUiErrorKind.UNSUPPORTED_FORMAT_OR_DECODER,
              title = "Formato o decodificador incompatible",
              detail = rawMsg ?: "No se pudo decodificar este formato o imagen en la vista previa.",
            )
          } else {
            MediaUiError(
              kind = MediaUiErrorKind.PLAYBACK_GENERAL,
              title = "Fallo al preparar vista previa",
              detail = rawMsg ?: "No se pudo preparar la vista previa del medio seleccionado.",
            )
          }
        }
        else ->
          MediaUiError(
            kind = MediaUiErrorKind.PLAYBACK_GENERAL,
            title = "Fallo al preparar vista previa",
            detail = t.message?.takeIf { it.isNotBlank() } ?: "No se pudo preparar la vista previa del video seleccionado.",
          )
      }
  }
}
