package com.example.core.media.audio

import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKeyframeEvaluator
import com.example.core.model.DuckingWindow
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class AudioFadeCurve {
  /** Smooth raised-cosine S-curve (`0.5 - 0.5 * cos(pi * t)`), avoiding slope clicks at 0/1. */
  SMOOTH_S_CURVE,

  /** Classic linear amplitude ramp `t`. */
  LINEAR,

  /** Equal-power sine/cosine law (`sin(t * PI / 2)`) keeping constant acoustic power (`sin^2 + cos^2 = 1`). */
  EQUAL_POWER,
}

/**
 * Pure audio mixing rules for track Mute/Solo resolution, basic side-chain ducking,
 * stereo pan balance, and sample-accurate gain + smooth fade-in/fade-out + keyframed volume
 * envelope calculation shared by live preview and export.
 */
object AudioTrackMixer {

  /**
   * Resolves effective audibility per track ID.
   * When any audio-bearing track has `isSolo == true`, non-solo tracks are silenced.
   * Explicit `isMuted == true` always silences the track.
   */
  fun resolveTrackAudibility(tracks: List<Track>): Map<String, Boolean> {
    val audioBearingTracks =
      tracks.filter { it.type == TrackType.VIDEO || it.type == TrackType.AUDIO }
    val anySoloActive = audioBearingTracks.any { it.isSolo }

    return tracks.associate { track ->
      val audible =
        when {
          track.type != TrackType.VIDEO && track.type != TrackType.AUDIO -> false
          track.isMuted -> false
          anySoloActive -> track.isSolo
          else -> true
        }
      track.trackId to audible
    }
  }

  /**
   * Resolves effective track gain multiplier in `[0f..2f]`, returning `0f` if muted or
   * suppressed by another solo track.
   */
  fun resolveEffectiveTrackGain(
    track: Track,
    audibility: Map<String, Boolean>,
  ): Float {
    if (audibility[track.trackId] != true) return 0f
    return track.volume.coerceIn(0f, 2f)
  }

  /**
   * Computes ducking intervals on `state.duckingConfig.targetTrackId` wherever active,
   * audible clips are playing on `state.duckingConfig.triggerTrackId`.
   */
  fun computeDuckingWindows(state: TimelineState): List<DuckingWindow> {
    val config = state.duckingConfig
    if (!config.enabled) return emptyList()

    val audibility = resolveTrackAudibility(state.tracks)
    if (audibility[config.triggerTrackId] != true) return emptyList()
    if (audibility[config.targetTrackId] != true) return emptyList()

    val triggerClips =
      state.clips
        .filter { it.trackId == config.triggerTrackId && it.isEnabled }
        .sortedBy { it.timelineStartMs }

    if (triggerClips.isEmpty()) return emptyList()

    // Merge overlapping/adjacent trigger clips into clean continuous ducking spans
    val merged = mutableListOf<Pair<Long, Long>>()
    for (clip in triggerClips) {
      val last = merged.lastOrNull()
      if (last != null && clip.timelineStartMs <= last.second + config.rampMs) {
        merged[merged.lastIndex] = last.first to max(last.second, clip.timelineEndMs)
      } else {
        merged.add(clip.timelineStartMs to clip.timelineEndMs)
      }
    }

    val clampedAttenuation = config.attenuationFactor.coerceIn(0.05f, 1.0f)
    return merged.map { (start, end) ->
      DuckingWindow(
        startMs = start,
        endMs = end,
        attenuationFactor = clampedAttenuation,
        rampMs = config.rampMs.coerceAtLeast(0L),
      )
    }
  }

  /**
   * Evaluates a normalized fade progress `t in 0f..1f` using [curve].
   */
  fun evaluateFadeCurve(
    progress: Float,
    curve: AudioFadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
  ): Float {
    val t = progress.coerceIn(0f, 1f)
    return when (curve) {
      AudioFadeCurve.LINEAR -> t
      AudioFadeCurve.SMOOTH_S_CURVE -> (0.5 - 0.5 * cos(PI * t.toDouble())).toFloat().coerceIn(0f, 1f)
      AudioFadeCurve.EQUAL_POWER -> sin((PI * 0.5) * t.toDouble()).toFloat().coerceIn(0f, 1f)
    }
  }

  /**
   * Computes normalized fade gain `[0f..1f]` at [clipRelativeMs] inside a clip of [clipDurationMs]
   * combining smooth fade-in and fade-out ramps with [curve] (defaulting to smooth S-curve).
   */
  fun computeFadeGain(
    clipRelativeMs: Long,
    clipDurationMs: Long,
    fadeInMs: Long,
    fadeOutMs: Long,
    curve: AudioFadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
  ): Float {
    if (clipDurationMs <= 0L) return 0f
    val safeOffset = clipRelativeMs.coerceIn(0L, clipDurationMs).toDouble()
    val safeDur = clipDurationMs.toDouble()
    val effFadeIn = fadeInMs.coerceIn(0L, clipDurationMs).toDouble()
    val effFadeOut = fadeOutMs.coerceIn(0L, clipDurationMs).toDouble()
    val inGain =
      if (effFadeIn > 0.0 && safeOffset < effFadeIn) {
        evaluateFadeCurve((safeOffset / effFadeIn).toFloat(), curve)
      } else {
        1f
      }
    val rem = (safeDur - safeOffset).coerceAtLeast(0.0)
    val outGain =
      if (effFadeOut > 0.0 && rem < effFadeOut) {
        evaluateFadeCurve((rem / effFadeOut).toFloat(), curve)
      } else {
        1f
      }
    return (inGain * outGain).coerceIn(0f, 1f)
  }

  /**
   * Splits a scalar [monoGain] into `(leftGain, rightGain)` according to stereo [pan] in `-1f..1f`.
   * Center `0f` yields `(monoGain, monoGain)` exact unity.
   */
  fun computeStereoChannelGains(
    monoGain: Float,
    pan: Float,
  ): Pair<Float, Float> {
    val safePan = pan.coerceIn(-1f, 1f)
    val left = monoGain * (1f - safePan.coerceAtLeast(0f))
    val right = monoGain * (1f + safePan.coerceAtMost(0f))
    return left to right
  }

  /**
   * Returns the linear volume multiplier at [clipOffsetMs] inside a clip of [clipDurationMs],
   * combining base volume, smooth fade-in/fade-out ramps, and any overlapping [duckingWindows].
   */
  fun computeClipEnvelopeGainAt(
    clipStartOnTimelineMs: Long,
    clipOffsetMs: Long,
    clipDurationMs: Long,
    baseVolume: Float,
    fadeInMs: Long,
    fadeOutMs: Long,
    duckingWindows: List<DuckingWindow>,
  ): Float =
    computeClipEnvelopeGainAt(
      clipStartOnTimelineMs = clipStartOnTimelineMs,
      clipOffsetMs = clipOffsetMs,
      clipDurationMs = clipDurationMs,
      baseVolume = baseVolume,
      fadeInMs = fadeInMs,
      fadeOutMs = fadeOutMs,
      duckingWindows = duckingWindows,
      volumeKeyframes = emptyList(),
      trackVolume = 1.0f,
      fadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
    )

  /**
   * Returns the deterministic linear volume multiplier at [clipOffsetMs] inside a clip of
   * [clipDurationMs], combining animated [volumeKeyframes], [trackVolume], smooth
   * fade-in/fade-out ramps, and any overlapping [duckingWindows].
   */
  fun computeClipEnvelopeGainAt(
    clipStartOnTimelineMs: Long,
    clipOffsetMs: Long,
    clipDurationMs: Long,
    baseVolume: Float,
    fadeInMs: Long,
    fadeOutMs: Long,
    duckingWindows: List<DuckingWindow>,
    volumeKeyframes: List<ClipKeyframe> = emptyList(),
    trackVolume: Float = 1.0f,
    fadeCurve: AudioFadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
  ): Float =
    computeClipEnvelopeGainAtDouble(
      clipStartOnTimelineMs = clipStartOnTimelineMs.toDouble(),
      clipOffsetMs = clipOffsetMs.toDouble(),
      clipDurationMs = clipDurationMs.toDouble(),
      baseVolume = baseVolume,
      fadeInMs = fadeInMs,
      fadeOutMs = fadeOutMs,
      duckingWindows = duckingWindows,
      volumeKeyframes = volumeKeyframes,
      trackVolume = trackVolume,
      fadeCurve = fadeCurve,
    )

  /**
   * Sub-millisecond continuous envelope evaluation shared by high-sample-rate (44.1/48 kHz)
   * preview and export audio processors to eliminate 1 ms staircase quantization / zipper noise.
   */
  fun computeClipEnvelopeGainAtDouble(
    clipStartOnTimelineMs: Double,
    clipOffsetMs: Double,
    clipDurationMs: Double,
    baseVolume: Float,
    fadeInMs: Long,
    fadeOutMs: Long,
    duckingWindows: List<DuckingWindow>,
    volumeKeyframes: List<ClipKeyframe> = emptyList(),
    trackVolume: Float = 1.0f,
    fadeCurve: AudioFadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
  ): Float {
    val safeTrackVol = trackVolume.coerceIn(0f, 2f)
    if (clipDurationMs <= 0.0 || safeTrackVol <= 0f) return 0f

    val safeOffset = clipOffsetMs.coerceIn(0.0, clipDurationMs)
    val animatedVolume =
      if (volumeKeyframes.any { it.volume != null }) {
        evaluateVolumeAtDouble(
          offsetMs = safeOffset,
          keyframes = volumeKeyframes,
          baseVolume = baseVolume,
        )
      } else {
        baseVolume
      }
    val effectiveBaseVolume = (animatedVolume * safeTrackVol).coerceIn(0f, 2f)
    if (effectiveBaseVolume <= 0f) return 0f

    val effectiveFadeInMs = fadeInMs.toDouble().coerceIn(0.0, clipDurationMs)
    val fadeInFactor =
      if (effectiveFadeInMs > 0.0 && safeOffset < effectiveFadeInMs) {
        evaluateFadeCurve((safeOffset / effectiveFadeInMs).toFloat(), fadeCurve)
      } else {
        1f
      }

    val remainingMs = (clipDurationMs - safeOffset).coerceAtLeast(0.0)
    val effectiveFadeOutMs = fadeOutMs.toDouble().coerceIn(0.0, clipDurationMs)
    val fadeOutFactor =
      if (effectiveFadeOutMs > 0.0 && remainingMs < effectiveFadeOutMs) {
        evaluateFadeCurve((remainingMs / effectiveFadeOutMs).toFloat(), fadeCurve)
      } else {
        1f
      }

    val timelinePosMs = clipStartOnTimelineMs + safeOffset
    var duckFactor = 1f
    for (window in duckingWindows) {
      val ramp = window.rampMs.toDouble()
      val expandedStart = (window.startMs.toDouble() - ramp).coerceAtLeast(0.0)
      val expandedEnd = window.endMs.toDouble() + ramp
      if (timelinePosMs in expandedStart..expandedEnd) {
        val factor =
          when {
            timelinePosMs < window.startMs.toDouble() && ramp > 0.0 -> {
              val t = evaluateFadeCurve(((timelinePosMs - expandedStart) / ramp).toFloat(), fadeCurve)
              1f - (1f - window.attenuationFactor) * t
            }
            timelinePosMs > window.endMs.toDouble() && ramp > 0.0 -> {
              val t = evaluateFadeCurve(((timelinePosMs - window.endMs.toDouble()) / ramp).toFloat(), fadeCurve)
              window.attenuationFactor + (1f - window.attenuationFactor) * t
            }
            else -> window.attenuationFactor
          }
        duckFactor = min(duckFactor, factor)
      }
    }

    return (effectiveBaseVolume * fadeInFactor * fadeOutFactor * duckFactor).coerceIn(0f, 2f)
  }

  private fun evaluateVolumeAtDouble(
    offsetMs: Double,
    keyframes: List<ClipKeyframe>,
    baseVolume: Float,
  ): Float {
    val safeOffsetMs = offsetMs.coerceAtLeast(0.0)
    if (keyframes.isEmpty()) return baseVolume
    val sorted = keyframes.sortedBy { it.offsetMs }
    val first = sorted.first()
    if (safeOffsetMs <= first.offsetMs.toDouble()) return first.volume ?: baseVolume
    val last = sorted.last()
    if (safeOffsetMs >= last.offsetMs.toDouble()) return last.volume ?: baseVolume

    var leftIndex = 0
    for (i in 0 until sorted.lastIndex) {
      if (sorted[i].offsetMs.toDouble() <= safeOffsetMs && sorted[i + 1].offsetMs.toDouble() >= safeOffsetMs) {
        leftIndex = i
        if (sorted[i].offsetMs < sorted[i + 1].offsetMs) break
      }
    }
    val left = sorted[leftIndex]
    val right = sorted[leftIndex + 1]
    if (safeOffsetMs == right.offsetMs.toDouble()) return right.volume ?: baseVolume
    if (safeOffsetMs == left.offsetMs.toDouble() || right.offsetMs <= left.offsetMs) {
      return left.volume ?: baseVolume
    }
    val span = (right.offsetMs - left.offsetMs).toDouble()
    val rawT = ((safeOffsetMs - left.offsetMs.toDouble()) / span).coerceIn(0.0, 1.0)
    val eased =
      ClipKeyframeEvaluator.applyEasing(
        rawT = rawT,
        interpolation = left.interpolation,
        bezierX1 = left.bezierX1.toDouble(),
        bezierY1 = left.bezierY1.toDouble(),
        bezierX2 = left.bezierX2.toDouble(),
        bezierY2 = left.bezierY2.toDouble(),
      )
    val lv = left.volume ?: baseVolume
    val rv = right.volume ?: baseVolume
    return (lv + (rv - lv) * eased.toFloat()).coerceIn(0f, 2f)
  }

  /**
   * Filters ducking windows relevant to a specific [clip].
   */
  fun duckingWindowsForClip(
    clip: TimelineClip,
    allTargetWindows: List<DuckingWindow>,
  ): List<DuckingWindow> {
    return allTargetWindows.filter { window ->
      (window.startMs - window.rampMs) < clip.timelineEndMs &&
        (window.endMs + window.rampMs) > clip.timelineStartMs
    }
  }
}
